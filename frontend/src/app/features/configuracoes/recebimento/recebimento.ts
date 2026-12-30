import { DatePipe } from '@angular/common';
import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatIconModule } from '@angular/material/icon';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { Etiqueta } from '../../../core/api/cobranca';
import { mensagemDeErro } from '../../../core/api/format';
import { ParkingApi } from '../../../core/api/parking.api';
import { Empresa } from '../../../core/api/parking.models';
import { ContaRecebimento, Recebimento, RecebimentoApi } from '../../../core/api/recebimento.api';
import { AuthService } from '../../../core/auth/auth.service';
import { FeedbackService } from '../../../core/feedback/feedback.service';
import { Feedback } from '../../../shared/feedback/feedback';
import { PageHeader } from '../../../shared/page-header/page-header';

const AVISOS: Record<ContaRecebimento['avisos'], string> = {
  LIGADOS: 'Ligados: o pagamento aparece aqui em segundos.',
  PAUSADOS: 'Pausados pelo Asaas. Clique em Verificar conexão para religar; até lá, conferimos a cada poucos minutos.',
  SEM_ENDERECO_PUBLICO: 'Este endereço não é público, então o Asaas não consegue avisar. Conferimos a cada 5 minutos.',
  NAO_CONFIGURADOS: 'Não configurados. Clique em Verificar conexão; até lá, conferimos a cada 5 minutos.',
};

/** Conta do Asaas que recebe as mensalidades. A chave de API entra aqui e nunca volta para a tela. */
@Component({
  selector: 'app-recebimento',
  imports: [DatePipe, Feedback, MatIconModule, PageHeader, ReactiveFormsModule, RouterLink],
  templateUrl: './recebimento.html',
})
export class RecebimentoPage implements OnInit {
  private readonly api = inject(RecebimentoApi);
  private readonly parking = inject(ParkingApi);
  private readonly feedback = inject(FeedbackService);
  private readonly fb = inject(FormBuilder);
  private readonly auth = inject(AuthService);

  protected readonly dados = signal<Recebimento | null>(null);
  protected readonly empresas = signal<Empresa[]>([]);
  protected readonly ocupado = signal(false);
  protected readonly erro = signal('');
  protected readonly trocando = signal(false);
  protected readonly conta = computed(() => this.dados()?.conta ?? null);
  protected readonly mostraChave = computed(
    () => !this.conta() || this.trocando() || this.conta()!.situacao === 'CHAVE_RECUSADA',
  );
  protected readonly temMfa = computed(() => !!this.auth.user()?.mfaAtivo);

  protected readonly chave = this.fb.nonNullable.group({
    chave: ['', [Validators.required, Validators.maxLength(500)]],
    codigo: ['', [Validators.required, Validators.maxLength(20)]],
  });
  protected readonly opcoes = this.fb.nonNullable.group({
    empresaId: [''],
    multa: [0, [Validators.required, Validators.min(0), Validators.max(2)]],
    juros: [0, [Validators.required, Validators.min(0), Validators.max(1)]],
  });

  ngOnInit(): void {
    this.api.ver().subscribe({ next: (r) => this.aplicar(r), error: (e) => this.erro.set(mensagemDeErro(e)) });
    this.parking.empresas().subscribe({ next: (e) => this.empresas.set(e), error: () => undefined });
  }

  protected situacao(c: ContaRecebimento): Etiqueta {
    return c.situacao === 'CONECTADA'
      ? { rotulo: 'Conectada', classe: 'pp-badge pp-badge--ok' }
      : { rotulo: 'Chave recusada', classe: 'pp-badge pp-badge--bad' };
  }

  protected avisos(c: ContaRecebimento): string {
    return AVISOS[c.avisos];
  }

  protected conectar(): void {
    if (this.chave.invalid) return this.chave.markAllAsTouched();
    const { chave, codigo } = this.chave.getRawValue();
    this.executar(this.api.conectar(chave.trim(), codigo.trim()), 'Asaas conectado', () => this.fecharChave());
  }

  protected fecharChave(): void {
    this.chave.reset();
    this.trocando.set(false);
  }

  protected salvarOpcoes(): void {
    if (this.opcoes.invalid) return this.opcoes.markAllAsTouched();
    const v = this.opcoes.getRawValue();
    this.executar(
      this.api.salvarOpcoes({ empresaId: v.empresaId ? Number(v.empresaId) : null, multa: v.multa, juros: v.juros }),
      'Opções salvas',
    );
  }

  protected verificar(): void {
    this.executar(this.api.verificar(), 'Conexão verificada');
  }

  protected async desconectar(): Promise<void> {
    const ok = await this.feedback.confirmar({
      titulo: 'Desconectar o Asaas?',
      mensagem: 'A chave é apagada daqui e não dá mais para emitir por esta conta. O histórico continua.',
      confirmar: 'Desconectar',
    });
    if (!ok) return;
    this.erro.set('');
    this.ocupado.set(true);
    this.api.desconectar().subscribe({
      next: () => {
        this.ocupado.set(false);
        this.fecharChave();
        this.dados.update((d) => d && { ...d, conta: null });
        void this.feedback.sucesso('Asaas desconectado');
      },
      error: (e) => this.falhou(e),
    });
  }

  private executar(chamada: Observable<Recebimento>, aviso: string, depois?: () => void): void {
    this.erro.set('');
    this.ocupado.set(true);
    chamada.subscribe({
      next: (r) => {
        this.ocupado.set(false);
        depois?.();
        this.aplicar(r);
        void this.feedback.sucesso(aviso);
      },
      error: (e) => {
        this.chave.controls.codigo.reset(); // cada codigo vale uma vez
        this.falhou(e);
      },
    });
  }

  private aplicar(r: Recebimento): void {
    this.dados.set(r);
    if (r.conta) {
      this.opcoes.reset({ empresaId: String(r.conta.empresaId ?? ''), multa: r.conta.multa, juros: r.conta.juros });
    }
  }

  private falhou(e: unknown): void {
    this.ocupado.set(false);
    this.erro.set(mensagemDeErro(e));
  }
}
