import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { MatIconModule } from '@angular/material/icon';
import { mensagemDeErro } from '../../../core/api/format';
import { ParkingApi } from '../../../core/api/parking.api';
import { AtendimentoConfig, TokenWebhook } from '../../../core/api/parking.models';
import { FeedbackService } from '../../../core/feedback/feedback.service';
import { Feedback } from '../../../shared/feedback/feedback';
import { PageHeader } from '../../../shared/page-header/page-header';

/** Configuracao do canal de WhatsApp do atendimento: canal, numero/sessao, ligar/desligar, modo de teste e token do webhook. */
@Component({
  selector: 'app-atendimento-config',
  imports: [ReactiveFormsModule, RouterLink, MatIconModule, PageHeader, Feedback],
  templateUrl: './atendimento-config.html',
})
export class AtendimentoConfigPage implements OnInit {
  private readonly api = inject(ParkingApi);
  private readonly fb = inject(FormBuilder);
  private readonly feedback = inject(FeedbackService);

  protected readonly config = signal<AtendimentoConfig | null>(null);
  protected readonly erro = signal('');
  protected readonly token = signal<TokenWebhook | null>(null);

  protected readonly form = this.fb.nonNullable.group({
    canal: ['waha', [Validators.required, Validators.maxLength(20)]],
    instancia: ['', [Validators.required, Validators.maxLength(60)]],
    ativo: [false],
    numerosTeste: ['', [Validators.maxLength(500)]],
  });
  private readonly canalEscolhido = toSignal(this.form.controls.canal.valueChanges, {
    initialValue: this.form.controls.canal.value,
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

  ngOnInit(): void {
    this.carregar();
  }

  protected salvar(): void {
    if (this.form.invalid) return this.form.markAllAsTouched();
    this.erro.set('');
    this.api.salvarAtendimentoConfig(this.form.getRawValue()).subscribe({
      next: (c) => {
        this.aplicar(c);
        void this.feedback.sucesso('Configuração salva');
      },
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  protected async gerarToken(): Promise<void> {
    if (
      this.config()?.tokenConfigurado &&
      !(await this.feedback.confirmar({
        titulo: 'Gerar um novo token?',
        mensagem: 'O token anterior deixa de valer e o WAHA precisa ser atualizado.',
        confirmar: 'Gerar novo token',
      }))
    ) {
      return;
    }
    this.erro.set('');
    this.api.gerarTokenWebhook().subscribe({
      next: (t) => {
        this.token.set(t);
        this.carregar();
      },
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  private carregar(): void {
    this.api.atendimentoConfig().subscribe({
      next: (c) => this.aplicar(c),
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  private aplicar(c: AtendimentoConfig): void {
    this.config.set(c);
    this.form.reset({
      canal: c.canal,
      instancia: c.instancia,
      ativo: c.ativo,
      numerosTeste: c.numerosTeste ?? '',
    });
  }
}
