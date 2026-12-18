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

interface Etapa {
  ok: boolean;
  titulo: string;
  detalhe: string;
}

/**
 * Configuracao do canal de WhatsApp do atendimento. Organizada por assunto (conexao, funcionamento, webhook), com um
 * checklist do que falta para o assistente atender de verdade. A autorizacao real (so ADMIN) e do backend.
 */
@Component({
  selector: 'app-atendimento-config',
  imports: [ReactiveFormsModule, RouterLink, MatIconModule, PageHeader, Feedback],
  templateUrl: './atendimento-config.html',
  styleUrl: './atendimento-config.scss',
})
export class AtendimentoConfigPage implements OnInit {
  private readonly api = inject(ParkingApi);
  private readonly fb = inject(FormBuilder);
  private readonly feedback = inject(FeedbackService);

  protected readonly config = signal<AtendimentoConfig | null>(null);
  protected readonly erro = signal('');
  protected readonly token = signal<TokenWebhook | null>(null);
  protected readonly salvando = signal(false);

  protected readonly form = this.fb.nonNullable.group({
    canal: ['waha', [Validators.required, Validators.maxLength(20)]],
    instancia: ['', [Validators.required, Validators.maxLength(60)]],
    ativo: [false],
    numerosTeste: ['', [Validators.maxLength(500)]],
  });
  private readonly canalEscolhido = toSignal(this.form.controls.canal.valueChanges, {
    initialValue: this.form.controls.canal.value,
  });
  private readonly ativoEscolhido = toSignal(this.form.controls.ativo.valueChanges, {
    initialValue: this.form.controls.ativo.value,
  });

  protected readonly usaToken = computed(() => this.canalEscolhido() !== 'meta');
  protected readonly ligado = computed(() => this.ativoEscolhido());
  protected readonly rotuloInstancia = computed(() =>
    this.canalEscolhido() === 'meta' ? 'ID do número de telefone (Phone number ID)' : 'Nome da sessão no WAHA',
  );
  protected readonly dicaInstancia = computed(() =>
    this.canalEscolhido() === 'meta'
      ? 'Está no painel da Meta, em WhatsApp > Configuração da API. Somente dígitos.'
      : 'Letras, números, - e _. Use o mesmo nome da sessão criada no WAHA (padrão: default).',
  );
  protected readonly enderecoWebhook = computed(() => {
    const caminho = this.config()?.webhookPath;
    return caminho ? `${window.location.origin}${caminho}` : '';
  });

  /** O que falta para o assistente atender. Reflete o que esta salvo no servidor, nao o formulario em edicao. */
  protected readonly etapas = computed<Etapa[]>(() => {
    const c = this.config();
    if (!c) return [];
    const etapas: Etapa[] = [
      {
        ok: c.canalDisponivel,
        titulo: 'Canal ligado no servidor',
        detalhe: c.canalDisponivel
          ? 'O servidor está pronto para usar este canal.'
          : c.canal === 'meta'
            ? 'Defina META_ENABLED, META_ACCESS_TOKEN, META_APP_SECRET e META_VERIFY_TOKEN no servidor e reinicie a API.'
            : 'Defina WAHA_ENABLED, WAHA_BASE_URL e WAHA_API_KEY no servidor (deploy/vps/configurar-waha.sh) e reinicie a API.',
      },
    ];
    if (c.canal !== 'meta') {
      etapas.push({
        ok: c.tokenConfigurado,
        titulo: 'Token do webhook gerado',
        detalhe: c.tokenConfigurado
          ? 'O WAHA já consegue se identificar.'
          : 'Gere o token e informe-o no WAHA (deploy/vps/waha-sessao.sh).',
      });
    }
    etapas.push({
      ok: c.ativo,
      titulo: 'Assistente ligado',
      detalhe: c.ativo ? 'O assistente responde quem escrever.' : 'Ligue o assistente e salve.',
    });
    return etapas;
  });
  protected readonly pendentes = computed(() => this.etapas().filter((e) => !e.ok).length);

  ngOnInit(): void {
    this.carregar();
  }

  protected salvar(): void {
    if (this.form.invalid) return this.form.markAllAsTouched();
    this.erro.set('');
    this.salvando.set(true);
    this.api.salvarAtendimentoConfig(this.form.getRawValue()).subscribe({
      next: (c) => {
        this.salvando.set(false);
        this.aplicar(c);
        void this.feedback.sucesso('Configuração salva');
      },
      error: (e) => {
        this.salvando.set(false);
        this.erro.set(mensagemDeErro(e));
      },
    });
  }

  protected descartar(): void {
    const c = this.config();
    if (c) this.aplicar(c);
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
        this.carregar(true);
      },
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  protected async copiar(texto: string, o_que: string): Promise<void> {
    try {
      await navigator.clipboard.writeText(texto);
      void this.feedback.sucesso(`${o_que} copiado`);
    } catch {
      this.erro.set('Não foi possível copiar. Selecione o texto e copie manualmente.');
    }
  }

  /** `soStatus`: atualiza so o que esta salvo (checklist), sem apagar o que a pessoa editou e ainda nao salvou. */
  private carregar(soStatus = false): void {
    this.api.atendimentoConfig().subscribe({
      next: (c) => (soStatus ? this.config.set(c) : this.aplicar(c)),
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
