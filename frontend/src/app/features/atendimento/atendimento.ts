import { DatePipe } from '@angular/common';
import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatIconModule } from '@angular/material/icon';
import { formatarTelefone, mensagemDeErro } from '../../core/api/format';
import { ParkingApi } from '../../core/api/parking.api';
import {
  AtendimentoConfig,
  Pedido,
  PedidosPagina,
  StatusPedido,
  TokenWebhook,
} from '../../core/api/parking.models';
import { AuthService } from '../../core/auth/auth.service';
import { PageHeader } from '../../shared/page-header/page-header';

const ROTULOS: Record<StatusPedido, string> = {
  NOVO: 'Novo',
  EM_ATENDIMENTO: 'Em atendimento',
  RESOLVIDO: 'Resolvido',
};

const CLASSES: Record<StatusPedido, string> = {
  NOVO: 'pp-badge--warn',
  EM_ATENDIMENTO: '',
  RESOLVIDO: 'pp-badge--ok',
};

/** Atendimento por WhatsApp: pedidos abertos pelo assistente (toda a equipe) e configuracao do canal (so ADMIN). */
@Component({
  selector: 'app-atendimento',
  imports: [ReactiveFormsModule, DatePipe, MatIconModule, PageHeader],
  templateUrl: './atendimento.html',
})
export class Atendimento implements OnInit {
  private readonly api = inject(ParkingApi);
  private readonly fb = inject(FormBuilder);
  private readonly auth = inject(AuthService);

  /** So conveniencia de tela: a autorizacao real e do backend. */
  protected readonly isAdmin = this.auth.isAdmin;

  protected readonly filtro = signal<StatusPedido | ''>('');
  protected readonly pagina = signal<PedidosPagina | null>(null);
  protected readonly erro = signal('');

  protected readonly config = signal<AtendimentoConfig | null>(null);
  protected readonly erroConfig = signal('');
  protected readonly salvo = signal(false);
  protected readonly token = signal<TokenWebhook | null>(null);

  protected readonly formConfig = this.fb.nonNullable.group({
    canal: ['waha', [Validators.required, Validators.maxLength(20)]],
    instancia: ['', [Validators.required, Validators.maxLength(60)]],
    ativo: [false],
    numerosTeste: ['', [Validators.maxLength(500)]],
  });
  private readonly canalEscolhido = toSignal(this.formConfig.controls.canal.valueChanges, {
    initialValue: this.formConfig.controls.canal.value,
  });
  protected readonly usaToken = computed(() => this.canalEscolhido() !== 'meta');
  protected readonly dicaInstancia = computed(() =>
    this.canalEscolhido() === 'meta'
      ? 'ID do número de telefone (Phone number ID) no painel da Meta: somente dígitos.'
      : 'Nome da sessão no WAHA (letras, números, - e _). Padrão: default.',
  );
  protected readonly enderecoWebhook = computed(() => {
    const caminho = this.config()?.webhookPath;
    return caminho ? `${window.location.origin}${caminho}` : '';
  });

  protected readonly formatarTelefone = formatarTelefone;

  ngOnInit(): void {
    this.carregarPedidos(0);
    if (this.isAdmin()) this.carregarConfig();
  }

  // ---------- pedidos ----------

  protected filtrar(valor: string): void {
    this.filtro.set(valor as StatusPedido | '');
    this.carregarPedidos(0);
  }

  protected irPara(pagina: number): void {
    this.carregarPedidos(pagina);
  }

  protected rotulo(p: Pedido): string {
    return ROTULOS[p.status];
  }

  protected classe(p: Pedido): string {
    return CLASSES[p.status];
  }

  /** Link para abrir a conversa no WhatsApp do atendente (so digitos: nada vindo do contato entra na URL). */
  protected linkWhatsapp(p: Pedido): string {
    return `https://wa.me/${p.telefone.replace(/\D/g, '')}`;
  }

  protected mudar(p: Pedido, status: StatusPedido): void {
    let observacao = p.observacao;
    if (status === 'RESOLVIDO') {
      const resposta = prompt('Observação (opcional):', p.observacao ?? '');
      if (resposta === null) return;
      observacao = resposta.trim() || null;
    }
    this.api.atualizarPedido(p.id, status, observacao).subscribe({
      next: () => this.carregarPedidos(this.pagina()?.pagina ?? 0),
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  // ---------- configuracao do canal (ADMIN) ----------

  protected salvarConfig(): void {
    if (this.formConfig.invalid) return this.formConfig.markAllAsTouched();
    this.erroConfig.set('');
    this.salvo.set(false);
    this.api.salvarAtendimentoConfig(this.formConfig.getRawValue()).subscribe({
      next: (c) => {
        this.aplicarConfig(c);
        this.salvo.set(true);
      },
      error: (e) => this.erroConfig.set(mensagemDeErro(e)),
    });
  }

  protected gerarToken(): void {
    if (
      this.config()?.tokenConfigurado &&
      !confirm('Gerar um novo token invalida o anterior. O WAHA precisa ser atualizado. Continuar?')
    ) {
      return;
    }
    this.erroConfig.set('');
    this.api.gerarTokenWebhook().subscribe({
      next: (t) => {
        this.token.set(t);
        this.carregarConfig();
      },
      error: (e) => this.erroConfig.set(mensagemDeErro(e)),
    });
  }

  private carregarPedidos(pagina: number): void {
    this.api.pedidos(this.filtro(), pagina).subscribe({
      next: (p) => {
        this.pagina.set(p);
        this.erro.set('');
      },
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  private carregarConfig(): void {
    this.api.atendimentoConfig().subscribe({
      next: (c) => this.aplicarConfig(c),
      error: (e) => this.erroConfig.set(mensagemDeErro(e)),
    });
  }

  private aplicarConfig(c: AtendimentoConfig): void {
    this.config.set(c);
    this.formConfig.reset({
      canal: c.canal,
      instancia: c.instancia,
      ativo: c.ativo,
      numerosTeste: c.numerosTeste ?? '',
    });
  }
}
