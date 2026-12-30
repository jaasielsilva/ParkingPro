import { DatePipe } from '@angular/common';
import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatIconModule } from '@angular/material/icon';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { formatarDocumento, mensagemDeErro } from '../../core/api/format';
import { ParkingApi } from '../../core/api/parking.api';
import { Empresa, SituacaoRegistro } from '../../core/api/parking.models';
import { TAMANHO_PAGINA } from '../../core/i18n/paginator-pt';
import { PageHeader } from '../../shared/page-header/page-header';
import { FeedbackService } from '../../core/feedback/feedback.service';
import { Feedback } from '../../shared/feedback/feedback';

@Component({
  selector: 'app-estacionamentos',
  imports: [DatePipe, Feedback, ReactiveFormsModule, RouterLink, MatIconModule, MatPaginatorModule, PageHeader],
  templateUrl: './estacionamentos.html',
  host: { class: 'pp-tela-lista' },
})
export class Estacionamentos implements OnInit {
  private readonly api = inject(ParkingApi);
  private readonly feedback = inject(FeedbackService);
  private readonly fb = inject(FormBuilder);
  private readonly auth = inject(AuthService);
  protected readonly isAdmin = computed(() => this.auth.user()?.papel === 'ADMIN');

  protected readonly lista = signal<Empresa[]>([]);
  protected readonly total = computed(() => this.lista().length);
  protected readonly pagina = signal(0);
  protected readonly tamanho = signal(TAMANHO_PAGINA);
  protected readonly visiveis = computed(() =>
    this.lista().slice(this.pagina() * this.tamanho(), (this.pagina() + 1) * this.tamanho()),
  );
  protected readonly editando = signal<Empresa | 'nova' | null>(null);
  protected readonly situacao = signal<SituacaoRegistro>('VIGENTES');
  protected readonly carregando = signal(true);
  protected readonly salvando = signal(false);
  protected readonly erro = signal('');
  protected readonly formatar = formatarDocumento;

  protected readonly form = this.fb.nonNullable.group({
    nome: ['', [Validators.required, Validators.maxLength(150)]],
    cnpj: [''],
    ativa: [true],
  });

  ngOnInit(): void {
    this.carregar();
  }

  protected abrir(e: Empresa | 'nova'): void {
    this.erro.set('');
    this.editando.set(e);
    this.form.reset(
      e === 'nova'
        ? { nome: '', cnpj: '', ativa: true }
        : { nome: e.nome, cnpj: e.cnpj ?? '', ativa: e.ativa },
    );
  }

  protected mudarPagina(e: PageEvent): void {
    this.pagina.set(e.pageIndex);
    this.tamanho.set(e.pageSize);
  }

  protected ocupacao(e: Empresa): number {
    return e.vagas ? Math.round((e.ocupadas / e.vagas) * 100) : 0;
  }

  protected salvar(): void {
    if (this.form.invalid) return this.form.markAllAsTouched();
    this.erro.set('');
    const alvo = this.editando();
    const valor = this.form.getRawValue();
    const req =
      alvo && alvo !== 'nova'
        ? this.api.atualizarEmpresa(alvo.id, valor)
        : this.api.criarEmpresa(valor);
    this.salvando.set(true);
    req.subscribe({
      next: () => {
        this.salvando.set(false);
        this.editando.set(null);
        void this.feedback.sucesso(alvo === 'nova' ? 'Estacionamento cadastrado' : 'Estacionamento atualizado');
        this.carregar();
      },
      error: (e) => {
        this.salvando.set(false);
        this.erro.set(mensagemDeErro(e));
      },
    });
  }

  protected escolherSituacao(s: SituacaoRegistro): void {
    this.situacao.set(s);
    this.editando.set(null);
    this.pagina.set(0);
    this.lista.set([]);
    this.erro.set('');
    this.carregar();
  }

  protected async excluir(e: Empresa): Promise<void> {
    const motivo = await this.feedback.perguntar({
      titulo: `Excluir ${e.nome}?`,
      campo: 'Motivo',
      detalhe: 'O estacionamento e as vagas saem das telas. O histórico fica guardado e dá para restaurar depois.',
      obrigatorio: 'Informe o motivo da exclusão',
      confirmar: 'Excluir estacionamento',
    });
    if (motivo !== null) this.gravar(this.api.excluirEmpresa(e.id, motivo.trim()), 'Estacionamento excluído');
  }

  protected restaurar(e: Empresa): void {
    this.gravar(this.api.restaurarEmpresa(e.id), 'Estacionamento restaurado');
  }

  private gravar(req: Observable<unknown>, aviso: string): void {
    this.erro.set('');
    this.salvando.set(true);
    req.subscribe({
      next: () => {
        this.salvando.set(false);
        this.editando.set(null);
        this.pagina.set(0);
        void this.feedback.sucesso(aviso);
        this.carregar();
      },
      error: (e) => {
        this.salvando.set(false);
        this.erro.set(mensagemDeErro(e));
      },
    });
  }

  private carregar(): void {
    const situacao = this.situacao();
    this.carregando.set(true);
    this.api
      .empresas(situacao === 'EXCLUIDOS' ? situacao : undefined)
      .subscribe({
        next: (l) => {
          // Trocou o filtro enquanto carregava: a resposta antiga nao vale mais.
          if (situacao !== this.situacao()) return;
          this.lista.set(l);
          this.carregando.set(false);
        },
        error: (e) => {
          this.carregando.set(false);
          this.erro.set(mensagemDeErro(e));
        },
      });
  }
}
