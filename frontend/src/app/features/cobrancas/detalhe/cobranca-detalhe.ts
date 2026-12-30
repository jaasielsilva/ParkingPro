import { CurrencyPipe, DatePipe } from '@angular/common';
import { Component, OnInit, inject, input, numberAttribute, signal } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { AuthService } from '../../../core/auth/auth.service';
import { origemPagamento, situacaoCobranca, situacaoPagamento } from '../../../core/api/cobranca';
import { formatarDocumento, hoje, mensagemDeErro, nomeDoMes } from '../../../core/api/format';
import { ParkingApi } from '../../../core/api/parking.api';
import { Empresa, Mensalidade, Pagamento } from '../../../core/api/parking.models';
import { FeedbackService } from '../../../core/feedback/feedback.service';
import { Feedback } from '../../../shared/feedback/feedback';
import { PageHeader } from '../../../shared/page-header/page-header';

/** Uma cobranca: situacao, recebimentos e o que se pode fazer com ela. */
@Component({
  selector: 'app-cobranca-detalhe',
  imports: [Feedback, CurrencyPipe, DatePipe, MatIconModule, PageHeader, RouterLink],
  templateUrl: './cobranca-detalhe.html',
})
export class CobrancaDetalhe implements OnInit {
  private readonly api = inject(ParkingApi);
  private readonly feedback = inject(FeedbackService);
  protected readonly isAdmin = inject(AuthService).isAdmin;

  /** Vem da rota /cobrancas/:id. */
  readonly id = input.required({ transform: numberAttribute });

  protected readonly cobranca = signal<Mensalidade | null>(null);
  protected readonly pagamentos = signal<Pagamento[]>([]);
  protected readonly empresas = signal<Empresa[]>([]);
  protected readonly ocupado = signal(false);
  protected readonly erro = signal('');
  protected readonly situacao = situacaoCobranca;
  protected readonly situacaoPagamento = situacaoPagamento;
  protected readonly origem = origemPagamento;
  protected readonly formatar = formatarDocumento;
  protected readonly nomeDoMes = nomeDoMes;

  ngOnInit(): void {
    this.api.empresas().subscribe({ next: (e) => this.empresas.set(e), error: () => undefined });
    this.carregar();
  }

  protected nomeEmpresa(id: number): string {
    return this.empresas().find((e) => e.id === id)?.nome ?? '—';
  }

  protected async receber(m: Mensalidade): Promise<void> {
    const data = await this.feedback.perguntar({
      titulo: 'Registrar recebimento',
      detalhe: `${m.clienteNome}: use quando o dinheiro já entrou (dinheiro, Pix direto, transferência).`,
      campo: 'Dia em que o dinheiro entrou',
      confirmar: 'Registrar',
      tipo: 'date',
      valor: hoje(),
      max: hoje(),
      obrigatorio: 'Informe o dia do recebimento',
    });
    if (data) this.executar(this.api.baixaManual(m.id, data), 'Recebimento registrado');
  }

  protected async cancelar(m: Mensalidade): Promise<void> {
    const motivo = await this.feedback.perguntar({
      titulo: 'Cancelar esta cobrança?',
      detalhe: 'Ela deixa de ser cobrada e não volta a ficar em aberto. O motivo fica registrado.',
      campo: 'Motivo',
      confirmar: 'Cancelar cobrança',
      obrigatorio: 'Informe o motivo',
    });
    if (motivo) this.executar(this.api.cancelarMensalidade(m.id, motivo), 'Cobrança cancelada');
  }

  protected reenviar(m: Mensalidade): void {
    this.executar(this.api.reenviarComprovante(m.id), 'Comprovante na fila de envio');
  }

  private executar(acao: Observable<unknown>, aviso: string): void {
    this.erro.set('');
    this.ocupado.set(true);
    acao.subscribe({
      next: () => {
        this.ocupado.set(false);
        void this.feedback.sucesso(aviso);
        this.carregar();
      },
      error: (e) => {
        this.ocupado.set(false);
        this.erro.set(mensagemDeErro(e));
      },
    });
  }

  private carregar(): void {
    this.api.mensalidade(this.id()).subscribe({
      next: (m) => this.cobranca.set(m),
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
    this.api.pagamentosDaMensalidade(this.id()).subscribe({ next: (p) => this.pagamentos.set(p), error: () => undefined });
  }
}
