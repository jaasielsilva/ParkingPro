import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatIconModule } from '@angular/material/icon';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { PAPEL_ROTULO, Papel } from '../../../core/auth/auth.models';
import { AuthService } from '../../../core/auth/auth.service';
import { mensagemDeErro } from '../../../core/api/format';
import { ParkingApi } from '../../../core/api/parking.api';
import { Pessoa } from '../../../core/api/parking.models';
import { FeedbackService } from '../../../core/feedback/feedback.service';
import { Feedback } from '../../../shared/feedback/feedback';
import { PageHeader } from '../../../shared/page-header/page-header';

/** Pessoas da conta e o que cada uma pode fazer. Mudar o papel ou desativar encerra as sessoes da pessoa. */
@Component({
  selector: 'app-equipe',
  imports: [Feedback, MatIconModule, PageHeader, ReactiveFormsModule, RouterLink],
  templateUrl: './equipe.html',
})
export class Equipe implements OnInit {
  private readonly api = inject(ParkingApi);
  private readonly feedback = inject(FeedbackService);
  private readonly auth = inject(AuthService);

  protected readonly papeis: { id: Papel; rotulo: string; pode: string }[] = [
    { id: 'USER', rotulo: PAPEL_ROTULO.USER, pode: 'vagas, atendimento e lista de clientes com dados mascarados' },
    { id: 'FINANCEIRO', rotulo: PAPEL_ROTULO.FINANCEIRO, pode: 'também cobranças, recebimentos, clientes e relatórios' },
    { id: 'ADMIN', rotulo: PAPEL_ROTULO.ADMIN, pode: 'tudo, inclusive emitir, cancelar e cuidar da equipe' },
  ];
  protected readonly eu = computed(() => this.auth.user()?.id);
  protected readonly pessoas = signal<Pessoa[]>([]);
  protected readonly convidando = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly carregando = signal(true);
  protected readonly erro = signal('');

  protected readonly form = inject(FormBuilder).nonNullable.group({
    nome: ['', [Validators.required, Validators.maxLength(150)]],
    email: ['', [Validators.required, Validators.email, Validators.maxLength(254)]],
    papel: ['USER' as Papel, Validators.required],
  });

  ngOnInit(): void {
    this.carregar();
  }

  protected convidar(): void {
    this.erro.set('');
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      this.erro.set('Informe o nome e um e-mail válido.');
      return;
    }
    this.executar(this.api.convidar(this.form.getRawValue()), 'Convite enviado por e-mail', () => {
      this.convidando.set(false);
      this.form.reset();
    });
  }

  protected async mudarPapel(p: Pessoa, campo: HTMLSelectElement): Promise<void> {
    const papel = campo.value as Papel;
    const sim = await this.feedback.confirmar({
      titulo: `Mudar o acesso de ${p.nome}?`,
      mensagem: `Passa a ser ${PAPEL_ROTULO[papel]}. A pessoa precisará entrar de novo.`,
      confirmar: 'Mudar acesso',
    });
    if (sim) this.executar(this.api.alterarAcesso(p.id, { papel, ativo: p.ativo }), 'Acesso atualizado');
    campo.value = p.papel;
  }

  protected async alternar(p: Pessoa): Promise<void> {
    const sim = await this.feedback.confirmar({
      titulo: p.ativo ? `Desativar ${p.nome}?` : `Reativar ${p.nome}?`,
      mensagem: p.ativo ? 'O acesso é cortado na hora em todos os aparelhos.' : 'A pessoa volta a entrar com a senha dela.',
      confirmar: p.ativo ? 'Desativar' : 'Reativar',
    });
    if (sim) {
      this.executar(
        this.api.alterarAcesso(p.id, { papel: p.papel, ativo: !p.ativo }),
        p.ativo ? 'Acesso desativado' : 'Acesso reativado',
      );
    }
  }

  protected reenviar(p: Pessoa): void {
    this.executar(this.api.reenviarConvite(p.id), 'Convite enviado de novo');
  }

  private executar(acao: Observable<unknown>, aviso: string, depois?: () => void): void {
    this.erro.set('');
    this.ocupado.set(true);
    acao.subscribe({
      next: () => {
        this.ocupado.set(false);
        depois?.();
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
    this.api.equipe().subscribe({
      next: (l) => {
        this.pessoas.set(l);
        this.carregando.set(false);
      },
      error: (e) => {
        this.carregando.set(false);
        this.erro.set(mensagemDeErro(e));
      },
    });
  }
}
