import { CurrencyPipe, DatePipe } from '@angular/common';
import { Component, DestroyRef, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { Observable } from 'rxjs';
import { formaPagamento, situacaoAsaas } from '../../../core/api/cobranca';
import { mensagemDeErro } from '../../../core/api/format';
import { AcaoCobranca, CobrancaAsaas, PainelCobranca, RecebimentoApi } from '../../../core/api/recebimento.api';
import { AuthService } from '../../../core/auth/auth.service';
import { FeedbackService } from '../../../core/feedback/feedback.service';
import { Feedback } from '../../../shared/feedback/feedback';

/** Quantas vezes a tela confere sozinha uma cobranca que esta na fila (o servidor fala com o Asaas em segundo plano). */
const CONFERENCIAS = 10;

/** Cartao do Asaas dentro de uma mensalidade: emitir, enviar o link, Pix, situacao, cancelar e estornar. */
@Component({
  selector: 'app-cobranca-asaas',
  imports: [CurrencyPipe, DatePipe, Feedback, MatIconModule],
  templateUrl: './cobranca-asaas.html',
  styleUrl: './cobranca-asaas.scss',
})
export class CobrancaAsaasCartao implements OnInit {
  private readonly api = inject(RecebimentoApi);
  private readonly feedback = inject(FeedbackService);
  protected readonly isAdmin = inject(AuthService).isAdmin;

  readonly mensalidadeId = input.required<number>();
  /** A situacao no Asaas mudou: a mensalidade e os recebimentos podem ter mudado junto. */
  readonly mudou = output<void>();

  protected readonly painel = signal<PainelCobranca | null>(null);
  protected readonly pix = signal<{ imagem: string; codigo: string } | null>(null);
  protected readonly estornando = signal(false);
  protected readonly motivo = signal('');
  protected readonly codigo = signal('');
  protected readonly ocupado = signal(false);
  protected readonly erro = signal('');
  protected readonly situacao = situacaoAsaas;
  protected readonly forma = formaPagamento;
  protected readonly cobranca = computed(() => this.painel()?.cobranca ?? null);
  protected readonly podeCancelar = computed(() => ['PENDENTE', 'ABERTA', 'ERRO'].includes(this.cobranca()?.status ?? ''));
  protected readonly podeEstornar = computed(() => ['RECEBIDA', 'A_LIBERAR'].includes(this.cobranca()?.status ?? ''));
  private timer?: ReturnType<typeof setTimeout>;
  private restam = CONFERENCIAS;

  constructor() {
    inject(DestroyRef).onDestroy(() => clearTimeout(this.timer));
  }

  ngOnInit(): void {
    this.recarregar();
  }

  recarregar(): void {
    this.restam = CONFERENCIAS;
    this.carregar();
  }

  protected emitir(): void {
    this.executar(this.api.emitir(this.mensalidadeId()), 'Cobrança a caminho do Asaas');
  }

  protected acao(c: CobrancaAsaas, acao: AcaoCobranca, aviso: string): void {
    this.executar(this.api.acao(c.id, acao), aviso);
  }

  protected async cancelar(c: CobrancaAsaas): Promise<void> {
    const ok = await this.feedback.confirmar({
      titulo: 'Cancelar a cobrança no Asaas?',
      mensagem: 'O link, o Pix e o boleto deixam de valer. A mensalidade continua em aberto.',
      confirmar: 'Cancelar no Asaas',
    });
    if (ok) this.acao(c, 'cancelar', 'Cobrança encerrada no Asaas');
  }

  protected estornar(c: CobrancaAsaas): void {
    this.executar(this.api.estornar(c.id, this.motivo().trim(), this.codigo().trim()), 'Estorno pedido ao Asaas');
  }

  protected fecharEstorno(): void {
    this.estornando.set(false);
    this.motivo.set('');
    this.codigo.set('');
  }

  protected verPix(c: CobrancaAsaas): void {
    this.erro.set('');
    this.ocupado.set(true);
    this.api.pix(c.id).subscribe({
      next: (p) => {
        this.ocupado.set(false);
        this.pix.set(p);
      },
      error: (e) => this.falhou(e),
    });
  }

  protected async copiar(texto: string, oQue: string): Promise<void> {
    this.erro.set('');
    try {
      await navigator.clipboard.writeText(texto);
      void this.feedback.sucesso(`${oQue} copiado`);
    } catch {
      this.erro.set('Não foi possível copiar. Selecione o texto e copie manualmente.');
    }
  }

  private executar(chamada: Observable<unknown>, aviso: string): void {
    this.erro.set('');
    this.ocupado.set(true);
    chamada.subscribe({
      next: () => {
        this.ocupado.set(false);
        this.pix.set(null);
        this.fecharEstorno();
        void this.feedback.sucesso(aviso);
        this.recarregar();
        this.mudou.emit();
      },
      error: (e) => {
        this.codigo.set(''); // cada codigo vale uma vez
        this.falhou(e);
        this.recarregar();
      },
    });
  }

  private carregar(): void {
    clearTimeout(this.timer);
    this.api.painel(this.mensalidadeId()).subscribe({
      next: (p) => {
        const antes = this.cobranca()?.status;
        this.painel.set(p);
        const agora = p.cobranca?.status;
        if (agora !== 'ABERTA') this.pix.set(null);
        if (antes && antes !== agora) this.mudou.emit();
        if ((agora === 'PENDENTE' || agora === 'ENCERRANDO') && this.restam-- > 0) {
          this.timer = setTimeout(() => this.carregar(), 3000);
        }
      },
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  private falhou(e: unknown): void {
    this.ocupado.set(false);
    this.erro.set(mensagemDeErro(e));
  }
}
