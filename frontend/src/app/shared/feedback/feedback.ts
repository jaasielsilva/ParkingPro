import { ChangeDetectionStrategy, Component, effect, inject, input, untracked } from '@angular/core';
import { FeedbackService } from '../../core/feedback/feedback.service';

/** Liga um sinal de erro/sucesso da tela ao FeedbackService: mostra o aviso quando a mensagem aparece. */
@Component({
  selector: 'app-feedback',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: '',
})
export class Feedback {
  private readonly feedback = inject(FeedbackService);

  readonly tipo = input<'erro' | 'sucesso'>('erro');
  readonly mensagem = input<string | null | undefined>(null);

  constructor() {
    effect(() => {
      const texto = this.mensagem();
      if (!texto) return;
      untracked(() => void (this.tipo() === 'erro' ? this.feedback.erro(texto) : this.feedback.sucesso(texto)));
    });
  }
}
