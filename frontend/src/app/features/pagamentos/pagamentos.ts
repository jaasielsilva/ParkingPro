import { CurrencyPipe, DatePipe } from '@angular/common';
import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { origemPagamento, situacaoPagamento } from '../../core/api/cobranca';
import { formatarDocumento, mensagemDeErro } from '../../core/api/format';
import { ParkingApi } from '../../core/api/parking.api';
import { ClienteResumo, Conciliacao, Mensalidade, Pagamento } from '../../core/api/parking.models';
import { TAMANHO_PAGINA } from '../../core/i18n/paginator-pt';
import { FeedbackService } from '../../core/feedback/feedback.service';
import { Abas } from '../../shared/abas/abas';
import { EscolherCliente } from '../../shared/escolher-cliente/escolher-cliente';
import { PageHeader } from '../../shared/page-header/page-header';
import { Feedback } from '../../shared/feedback/feedback';

const MAX_BYTES = 900_000;

/** Reconciliacao: importa a planilha (CSV), da baixa no que reconhece e deixa o resto para conferencia. */
@Component({
  selector: 'app-pagamentos',
  imports: [
    Abas,
    EscolherCliente,
    Feedback,
    CurrencyPipe,
    DatePipe,
    MatIconModule,
    MatPaginatorModule,
    PageHeader,
  ],
  templateUrl: './pagamentos.html',
  styleUrl: './pagamentos.scss',
})
export class Pagamentos implements OnInit {
  private readonly api = inject(ParkingApi);
  private readonly feedback = inject(FeedbackService);

  protected readonly todos = signal<Pagamento[]>([]);
  protected readonly pendentes = signal<Pagamento[]>([]);
  protected readonly totalPendentes = signal(0);
  protected readonly total = signal(0);
  protected readonly pagina = signal(0);
  protected readonly tamanho = signal(TAMANHO_PAGINA);
  /** Pagamento aberto para conferir, o cliente escolhido e tudo o que ele tem em aberto (qualquer mes). */
  protected readonly conferindo = signal<Pagamento | null>(null);
  protected readonly cliente = signal<{ id: number; nome: string } | null>(null);
  protected readonly abertas = signal<Mensalidade[] | null>(null);
  protected readonly escolhida = signal<Mensalidade | null>(null);
  protected readonly motivo = signal('');
  protected readonly carregando = signal(true);
  protected readonly resultado = signal<Conciliacao | null>(null);
  protected readonly erro = signal('');
  protected readonly enviando = signal(false);
  protected readonly formatar = formatarDocumento;
  protected readonly situacao = situacaoPagamento;
  protected readonly origem = origemPagamento;

  /** Valor pago menos valor cobrado, em centavos inteiros. */
  protected readonly diferenca = computed(() => {
    const p = this.conferindo();
    const m = this.escolhida();
    return p && m ? Math.round((p.valor - m.valor) * 100) / 100 : 0;
  });
  /** O servidor exige o motivo quando o valor ou o pagador nao batem; aqui so pedimos antes. */
  protected readonly precisaMotivo = computed(
    () =>
      !!this.escolhida() &&
      (this.diferenca() !== 0 || this.conferindo()?.clienteId !== this.cliente()?.id),
  );

  ngOnInit(): void {
    this.carregar();
  }

  protected mudarPagina(e: PageEvent): void {
    this.pagina.set(e.pageIndex);
    this.tamanho.set(e.pageSize);
    this.carregarHistorico();
  }

  protected async importar(input: HTMLInputElement): Promise<void> {
    const arquivo = input.files?.[0];
    input.value = '';
    if (!arquivo) return;
    this.erro.set('');
    this.resultado.set(null);
    if (arquivo.size > MAX_BYTES) {
      this.erro.set('Arquivo muito grande (limite de cerca de 900 KB / 5.000 linhas).');
      return;
    }
    this.enviando.set(true);
    const texto = await arquivo.text();
    this.api.conciliar(texto).subscribe({
      next: (r) => {
        this.resultado.set(r);
        void this.feedback.sucesso('Planilha importada');
        this.enviando.set(false);
        this.pagina.set(0);
        this.carregar();
      },
      error: (e) => {
        this.erro.set(mensagemDeErro(e));
        this.enviando.set(false);
      },
    });
  }

  protected conferir(p: Pagamento): void {
    this.fechar();
    this.conferindo.set(p);
    if (p.clienteId) this.usarCliente({ id: p.clienteId, nome: p.clienteNome ?? 'Cliente' });
  }

  protected usarCliente(c: Pick<ClienteResumo, 'id' | 'nome'>): void {
    this.erro.set('');
    this.cliente.set({ id: c.id, nome: c.nome });
    this.abertas.set(null);
    this.escolhida.set(null);
    this.api.mensalidadesAbertas(c.id).subscribe({
      next: (l) => {
        if (this.cliente()?.id !== c.id) return;
        this.abertas.set(l);
        this.escolhida.set(l[0] ?? null);
      },
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  protected escolher(id: string): void {
    this.escolhida.set(this.abertas()?.find((m) => m.id === Number(id)) ?? null);
  }

  protected fechar(): void {
    this.conferindo.set(null);
    this.cliente.set(null);
    this.abertas.set(null);
    this.escolhida.set(null);
    this.motivo.set('');
  }

  protected confirmar(p: Pagamento): void {
    const m = this.escolhida();
    if (!m) return;
    this.erro.set('');
    this.enviando.set(true);
    this.api.confirmarPagamento(p.id, m.id, this.motivo().trim() || null).subscribe({
      next: () => this.concluir('Pagamento confirmado'),
      error: (e) => this.falhou(e),
    });
  }

  protected async rejeitar(p: Pagamento): Promise<void> {
    const motivo = await this.feedback.perguntar({
      titulo: 'Rejeitar pagamento?',
      campo: 'Motivo (opcional)',
      confirmar: 'Rejeitar',
    });
    if (motivo === null) return;
    this.erro.set('');
    this.enviando.set(true);
    this.api.rejeitarPagamento(p.id, motivo).subscribe({
      next: () => this.concluir('Pagamento rejeitado'),
      error: (e) => this.falhou(e),
    });
  }

  /** Rejeitado por engano ou pagador cadastrado depois: volta para a fila de conferencia. */
  protected async reabrir(p: Pagamento): Promise<void> {
    const sim = await this.feedback.confirmar({
      titulo: 'Devolver para a conferência?',
      mensagem:
        'O pagamento volta para a lista "Para conferir", onde você pode confirmar a cobrança que ele quita.',
      confirmar: 'Devolver',
    });
    if (!sim) return;
    this.erro.set('');
    this.enviando.set(true);
    this.api.reabrirPagamento(p.id).subscribe({
      next: () => this.concluir('Pagamento devolvido para a conferência'),
      error: (e) => this.falhou(e),
    });
  }

  private falhou(e: unknown): void {
    this.enviando.set(false);
    this.erro.set(mensagemDeErro(e));
  }

  private concluir(aviso: string): void {
    this.enviando.set(false);
    this.fechar();
    void this.feedback.sucesso(aviso);
    this.carregar();
  }

  private carregar(): void {
    this.carregarHistorico();
    // Fila de trabalho: vem de uma vez (ate o limite da API) e o contador mostra o total real.
    this.api.pagamentos(0, 200, 'EM_CONFERENCIA').subscribe({
      next: (p) => {
        this.pendentes.set(p.content);
        this.totalPendentes.set(p.totalElements);
      },
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  private carregarHistorico(): void {
    this.api.pagamentos(this.pagina(), this.tamanho()).subscribe({
      next: (p) => {
        this.todos.set(p.content);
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
