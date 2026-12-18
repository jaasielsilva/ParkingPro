import { CurrencyPipe, DatePipe } from '@angular/common';
import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { AuthService } from '../../core/auth/auth.service';
import { formatarDocumento, mensagemDeErro, mesAtual } from '../../core/api/format';
import { ParkingApi } from '../../core/api/parking.api';
import { Mensalidade, SituacaoMensalidade } from '../../core/api/parking.models';
import { TAMANHO_PAGINA } from '../../core/i18n/paginator-pt';
import { FeedbackService } from '../../core/feedback/feedback.service';
import { PageHeader } from '../../shared/page-header/page-header';
import { Feedback } from '../../shared/feedback/feedback';

@Component({
  selector: 'app-mensalidades',
  imports: [Feedback, CurrencyPipe, DatePipe, MatIconModule, MatPaginatorModule, PageHeader],
  templateUrl: './mensalidades.html',
})
export class Mensalidades implements OnInit {
  private readonly api = inject(ParkingApi);
  private readonly feedback = inject(FeedbackService);
  private readonly auth = inject(AuthService);

  protected readonly isAdmin = computed(() => this.auth.user()?.papel === 'ADMIN');
  protected readonly mes = signal(mesAtual());
  protected readonly lista = signal<Mensalidade[]>([]);
  protected readonly filtro = signal<SituacaoMensalidade>('TODAS');
  protected readonly total = signal(0);
  protected readonly pagina = signal(0);
  protected readonly tamanho = signal(TAMANHO_PAGINA);
  /** Totais do mes inteiro, calculados no servidor: nao dependem da pagina nem do filtro. */
  protected readonly totais = signal({ recebido: 0, aReceber: 0 });
  protected readonly erro = signal('');
  protected readonly info = signal('');
  protected readonly formatar = formatarDocumento;

  ngOnInit(): void {
    this.carregar();
  }

  protected mudarMes(v: string): void {
    if (/^\d{4}-\d{2}$/.test(v)) {
      this.mes.set(v);
      this.pagina.set(0);
      this.carregar();
    }
  }

  protected filtrar(situacao: SituacaoMensalidade): void {
    this.filtro.set(situacao);
    this.pagina.set(0);
    this.carregar();
  }

  protected mudarPagina(e: PageEvent): void {
    this.pagina.set(e.pageIndex);
    this.tamanho.set(e.pageSize);
    this.carregar();
  }

  protected gerar(): void {
    this.erro.set('');
    this.info.set('');
    this.api.gerarMensalidades(this.mes()).subscribe({
      next: (r) => {
        this.info.set(`${r.geradas} mensalidade(s) gerada(s); ${r.jaExistentes} já existiam.`);
        this.carregar();
      },
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  protected async baixar(m: Mensalidade): Promise<void> {
    const sim = await this.feedback.confirmar({
      titulo: 'Dar baixa?',
      mensagem: `Mensalidade de ${m.clienteNome}.`,
      confirmar: 'Dar baixa',
    });
    if (!sim) return;
    this.erro.set('');
    this.api.baixaManual(m.id).subscribe({
      next: () => {
        void this.feedback.sucesso('Baixa registrada');
        this.carregar();
      },
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  protected reenviar(m: Mensalidade): void {
    this.erro.set('');
    this.api.reenviarComprovante(m.id).subscribe({
      next: () => void this.feedback.sucesso('Comprovante na fila de envio'),
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  protected rotulo(m: Mensalidade): string {
    return m.status === 'PAGA'
      ? 'Paga'
      : m.status === 'CANCELADA'
        ? 'Cancelada'
        : m.vencida
          ? 'Vencida'
          : 'Em aberto';
  }

  protected classe(m: Mensalidade): string {
    return m.status === 'PAGA'
      ? 'pp-badge--ok'
      : m.status === 'CANCELADA'
        ? 'pp-badge--muted'
        : m.vencida
          ? 'pp-badge--bad'
          : 'pp-badge--warn';
  }

  private carregar(): void {
    this.erro.set('');
    const falhou = (e: unknown) => this.erro.set(mensagemDeErro(e));
    this.api.resumoMensalidades(this.mes()).subscribe({
      next: (r) => this.totais.set(r),
      error: falhou,
    });
    this.api.mensalidades(this.mes(), this.filtro(), this.pagina(), this.tamanho()).subscribe({
      next: (p) => {
        // Dar baixa no ultimo item de uma pagina filtrada a deixa vazia: volta uma.
        if (!p.content.length && this.pagina() > 0) {
          this.pagina.update((n) => n - 1);
          this.carregar();
          return;
        }
        this.lista.set(p.content);
        this.total.set(p.totalElements);
      },
      error: falhou,
    });
  }
}
