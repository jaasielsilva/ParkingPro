import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { FeedbackService } from '../../core/feedback/feedback.service';
import { Feedback } from './feedback';

describe('Feedback', () => {
  it('mostra erro e sucesso quando a mensagem aparece, e nada sem mensagem', () => {
    const erro = vi.fn();
    const sucesso = vi.fn();
    TestBed.configureTestingModule({ providers: [{ provide: FeedbackService, useValue: { erro, sucesso } }] });
    const f = TestBed.createComponent(Feedback);
    f.detectChanges();
    expect(erro).not.toHaveBeenCalled();

    f.componentRef.setInput('mensagem', 'falhou');
    f.detectChanges();
    expect(erro).toHaveBeenCalledWith('falhou');

    f.componentRef.setInput('tipo', 'sucesso');
    f.componentRef.setInput('mensagem', 'salvo');
    f.detectChanges();
    expect(sucesso).toHaveBeenCalledWith('salvo');
  });
});
