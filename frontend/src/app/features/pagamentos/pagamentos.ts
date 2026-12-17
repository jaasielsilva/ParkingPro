import { CurrencyPipe, DatePipe } from '@angular/common';
import { Component, OnInit, inject, signal } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { formatarDocumento, mensagemDeErro } from '../../core/api/format';
import { ParkingApi } from '../../core/api/parking.api';
import { Conciliacao, Mensalidade, Pagamento } from '../../core/api/parking.models';
import { TAMANHO_PAGINA } from '../../core/i18n/paginator-pt';
import { FeedbackService } from '../../core/feedback/feedback.service';
import { PageHeader } from '../../shared/page-header/page-header';
import { Feedback } from '../../shared/feedback/feedback';

const MAX_BYTES = 900_000;

/** Reconciliacao: importa a planilha (CSV), da baixa no que reconhece e deixa o resto para conferencia. */
@Component({
  selector: 'app-pagamentos',
  imports: [Feedback, CurrencyPipe, DatePipe, MatIconModule, MatPaginatorModule, PageHeader],
  templateUrl: './pagamentos.html',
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
  protected readonly abertas = signal<Mensalidade[]>([]);
  protected readonly resultado = signal<Conciliacao | null>(null);
  protected readonly erro = signal('');
  protected readonly enviando = signal(false);
  protected readonly formatar = formatarDocumento;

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

  /**
   * Mensalidades que o pagamento pode quitar, de qualquer mes: as do proprio cliente (ou de qualquer cliente, se o
   * documento nao foi reconhecido) com valor ate o pago. O backend aplica a mesma regra.
   */
  protected opcoes(p: Pagamento): Mensalidade[] {
    return this.abertas().filter(
      (m) => (p.clienteId == null || m.clienteId === p.clienteId) && m.valor <= p.valor,
    );
  }

  protected confirmar(p: Pagamento, select: HTMLSelectElement): void {
    const id = Number(select.value);
    if (!id) return;
    this.erro.set('');
    this.api.confirmarPagamento(p.id, id).subscribe({
      next: () => this.concluir('Pagamento confirmado'),
      error: (e) => this.erro.set(mensagemDeErro(e)),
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
    this.api.rejeitarPagamento(p.id, motivo).subscribe({
      next: () => this.concluir('Pagamento rejeitado'),
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  private concluir(aviso: string): void {
    void this.feedback.sucesso(aviso);
    this.carregar();
  }

  protected rotulo(p: Pagamento): string {
    return p.status === 'CONFIRMADO'
      ? 'Pago'
      : p.status === 'EM_CONFERENCIA'
        ? 'Em conferência'
        : 'Rejeitado';
  }

  protected classe(p: Pagamento): string {
    return p.status === 'CONFIRMADO'
      ? 'pp-badge--ok'
      : p.status === 'EM_CONFERENCIA'
        ? 'pp-badge--warn'
        : 'pp-badge--muted';
  }

  private carregar(): void {
    this.carregarHistorico();
    // Fila de trabalho: vem de uma vez (ate o limite da API) e o contador mostra o total real.
    this.api.pagamentos(0, 200, 'EM_CONFERENCIA').subscribe((p) => {
      this.pendentes.set(p.content);
      this.totalPendentes.set(p.totalElements);
      if (p.content.length) {
        // Todos os meses: pagamento atrasado tambem precisa achar a mensalidade que quita.
        this.api.mensalidadesEmAberto().subscribe((m) => this.abertas.set(m));
      }
    });
  }

  private carregarHistorico(): void {
    this.api.pagamentos(this.pagina(), this.tamanho()).subscribe({
      next: (p) => {
        this.todos.set(p.content);
        this.total.set(p.totalElements);
      },
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }
}
