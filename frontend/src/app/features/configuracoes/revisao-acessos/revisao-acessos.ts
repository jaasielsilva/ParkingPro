import { DatePipe } from '@angular/common';
import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { MatIconModule } from '@angular/material/icon';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import {
  AcessosApi,
  Decisao,
  DecisaoInput,
  DetalheRevisao,
  ItemRevisao,
  ResumoRevisao,
  SituacaoRevisao,
} from '../../../core/api/acessos.api';
import { baixarArquivo, mensagemDeErro } from '../../../core/api/format';
import { PAPEL_ROTULO, Papel } from '../../../core/auth/auth.models';
import { FeedbackService } from '../../../core/feedback/feedback.service';
import { TAMANHO_PAGINA } from '../../../core/i18n/paginator-pt';
import { Feedback } from '../../../shared/feedback/feedback';
import { PageHeader } from '../../../shared/page-header/page-header';

/** Revisao periodica de acesso: decidir pessoa a pessoa, concluir e guardar a evidencia. */
@Component({
  selector: 'app-revisao-acessos',
  imports: [DatePipe, Feedback, MatIconModule, MatPaginatorModule, PageHeader, ReactiveFormsModule, RouterLink],
  templateUrl: './revisao-acessos.html',
  styleUrl: './revisao-acessos.scss',
  host: { class: 'pp-tela-lista' },
})
export class RevisaoAcessos implements OnInit {
  private readonly api = inject(AcessosApi);
  private readonly feedback = inject(FeedbackService);

  protected readonly rotulo = PAPEL_ROTULO;
  protected readonly papeis = Object.keys(PAPEL_ROTULO) as Papel[];

  protected readonly situacao = signal<SituacaoRevisao | null>(null);
  /** A revisao na tela: a aberta, ou uma do historico (so leitura). */
  protected readonly detalhe = signal<DetalheRevisao | null>(null);
  protected readonly historico = signal<ResumoRevisao[]>([]);
  protected readonly total = signal(0);
  protected readonly pagina = signal(0);
  protected readonly tamanho = signal(TAMANHO_PAGINA);
  protected readonly carregando = signal(true);
  protected readonly ocupado = signal(false);
  protected readonly erro = signal('');

  protected readonly aberta = computed(() => this.detalhe()?.revisao.status === 'ABERTA');
  /** Pessoa com o formulario de mudanca aberto, e qual mudanca. */
  protected readonly mudando = signal<{ id: number; decisao: Decisao } | null>(null);
  protected readonly form = inject(FormBuilder).nonNullable.group({ novoPapel: '' as Papel | '', justificativa: '' });

  ngOnInit(): void {
    this.carregar();
  }

  protected abrir(): void {
    this.executar(this.api.abrir(), (d) => {
      this.mostrar(d);
      void this.feedback.sucesso('Revisão aberta');
      this.carregarSituacao();
    });
  }

  protected ver(id: number): void {
    this.executar(this.api.revisao(id), (d) => this.mostrar(d));
  }

  protected fechar(): void {
    this.detalhe.set(null);
    const aberta = this.situacao()?.abertaId;
    if (aberta) this.ver(aberta);
  }

  protected manter(i: ItemRevisao): void {
    this.decidir(i, { decisao: 'MANTER', novoPapel: null, justificativa: null });
  }

  protected iniciarMudanca(i: ItemRevisao, decisao: Decisao): void {
    this.form.reset();
    this.mudando.set({ id: i.id, decisao });
  }

  protected confirmarMudanca(i: ItemRevisao, decisao: Decisao): void {
    const { novoPapel, justificativa } = this.form.getRawValue();
    this.erro.set('');
    if (!justificativa.trim() || (decisao === 'ALTERAR_PAPEL' && !novoPapel)) {
      // O sinal acabou de ser limpo: espera a tela ver o vazio, senao a mesma mensagem nao reaparece.
      setTimeout(() =>
        this.erro.set(decisao === 'ALTERAR_PAPEL' ? 'Escolha o novo papel e informe a justificativa.' : 'Informe a justificativa.'),
      );
      return;
    }
    this.decidir(i, { decisao, novoPapel: decisao === 'ALTERAR_PAPEL' ? (novoPapel as Papel) : null, justificativa: justificativa.trim() });
  }

  protected async concluir(): Promise<void> {
    const id = this.detalhe()!.revisao.id;
    const sim = await this.feedback.confirmar({
      titulo: 'Concluir a revisão?',
      mensagem: 'Depois de concluída, ela não pode mais ser alterada.',
      confirmar: 'Concluir',
    });
    if (!sim) return;
    this.executar(
      this.api.concluir(id),
      (d) => {
        this.mostrar(d);
        void this.feedback.sucesso('Revisão concluída');
        this.pagina.set(0);
        this.carregarSituacao();
        this.carregarHistorico();
      },
      id,
    );
  }

  /** O arquivo e montado no servidor, que registra quem exportou. */
  protected exportar(id: number): void {
    this.executar(this.api.evidencia(id), (arquivo) => baixarArquivo(`revisao-de-acesso-${id}.csv`, arquivo));
  }

  protected mudarPagina(e: PageEvent): void {
    this.pagina.set(e.pageIndex);
    this.tamanho.set(e.pageSize);
    this.carregarHistorico();
  }

  protected resultado(i: ItemRevisao): string {
    if (i.decisao === 'ALTERAR_PAPEL') return `Papel alterado para ${this.rotulo[i.novoPapel!]}`;
    if (i.decisao === 'REMOVER_ACESSO') return 'Acesso removido';
    return i.decisao === 'MANTER' ? 'Mantido' : 'Pendente';
  }

  private decidir(i: ItemRevisao, v: DecisaoInput): void {
    const id = this.detalhe()!.revisao.id;
    this.executar(this.api.decidir(id, i.id, v), (d) => this.mostrar(d), id);
  }

  private mostrar(d: DetalheRevisao): void {
    this.mudando.set(null);
    this.detalhe.set(d);
  }

  /** `recarregar`: revisao a buscar de novo se o servidor recusar (o acesso pode ter mudado por fora). */
  private executar<T>(acao: Observable<T>, depois: (r: T) => void, recarregar?: number): void {
    this.erro.set('');
    this.ocupado.set(true);
    acao.subscribe({
      next: (r) => {
        this.ocupado.set(false);
        depois(r);
      },
      error: (e) => {
        this.ocupado.set(false);
        this.erro.set(mensagemDeErro(e));
        if (recarregar) this.api.revisao(recarregar).subscribe({ next: (d) => this.detalhe.set(d), error: () => undefined });
      },
    });
  }

  private carregar(): void {
    this.api.situacao().subscribe({
      next: (s) => {
        this.situacao.set(s);
        if (s.abertaId) this.ver(s.abertaId);
      },
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
    this.carregarHistorico();
  }

  private carregarSituacao(): void {
    this.api.situacao().subscribe({ next: (s) => this.situacao.set(s), error: (e) => this.erro.set(mensagemDeErro(e)) });
  }

  private carregarHistorico(): void {
    this.carregando.set(true);
    this.api.historico(this.pagina(), this.tamanho()).subscribe({
      next: (p) => {
        this.historico.set(p.content);
        this.total.set(p.totalElements);
        this.carregando.set(false);
      },
      error: (e) => {
        this.carregando.set(false);
        this.erro.set(mensagemDeErro(e));
      },
    });
  }
}
