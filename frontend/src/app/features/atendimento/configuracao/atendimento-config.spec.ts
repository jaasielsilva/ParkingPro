import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { FeedbackService } from '../../../core/feedback/feedback.service';
import { AtendimentoConfigPage } from './atendimento-config';

const CONFIG = {
  ativo: false,
  canal: 'waha',
  instancia: 'default',
  numerosTeste: null,
  tokenConfigurado: false,
  canalDisponivel: true,
  webhookPath: '/api/v1/atendimento/webhook/waha',
  canaisInstalados: ['meta', 'waha'],
};

function montar(confirmar = true) {
  const feedback = { sucesso: vi.fn(), erro: vi.fn(), confirmar: vi.fn().mockResolvedValue(confirmar) };
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: FeedbackService, useValue: feedback },
    ],
  });
  const http = TestBed.inject(HttpTestingController);
  const fixture = TestBed.createComponent(AtendimentoConfigPage);
  fixture.detectChanges();
  return { http, fixture, el: fixture.nativeElement as HTMLElement, feedback };
}

describe('AtendimentoConfigPage', () => {
  it('carrega, salva a configuracao e mostra o token uma unica vez', async () => {
    const { http, fixture, el, feedback } = montar();
    http.expectOne('/api/v1/atendimento/config').flush(CONFIG);
    fixture.detectChanges();
    expect(el.textContent).toContain('/api/v1/atendimento/webhook/waha');
    expect(el.textContent).toContain('Ainda não há token.');

    const instancia = el.querySelector<HTMLInputElement>('input[formcontrolname="instancia"]')!;
    instancia.value = 'loja1';
    instancia.dispatchEvent(new Event('input'));
    el.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    const put = http.expectOne('/api/v1/atendimento/config');
    expect(put.request.method).toBe('PUT');
    expect(put.request.body).toEqual({ canal: 'waha', instancia: 'loja1', ativo: false, numerosTeste: '' });
    put.flush({ ...CONFIG, instancia: 'loja1' });
    expect(feedback.sucesso).toHaveBeenCalledWith('Configuração salva');

    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Gerar token'))!.click();
    await fixture.whenStable();
    http
      .expectOne('/api/v1/atendimento/config/token')
      .flush({ token: 'segredo-abc', cabecalho: 'X-Webhook-Token', webhookPath: CONFIG.webhookPath });
    http.expectOne('/api/v1/atendimento/config').flush({ ...CONFIG, tokenConfigurado: true });
    fixture.detectChanges();
    expect(el.textContent).toContain('X-Webhook-Token: segredo-abc');
    http.verify();
  });

  it('gerar novo token pede confirmacao e nao gera se a pessoa cancelar', async () => {
    const { http, fixture, el, feedback } = montar(false);
    http.expectOne('/api/v1/atendimento/config').flush({ ...CONFIG, tokenConfigurado: true });
    fixture.detectChanges();

    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Gerar novo token'))!.click();
    await fixture.whenStable();
    expect(feedback.confirmar).toHaveBeenCalled();
    http.expectNone('/api/v1/atendimento/config/token');
    http.verify();
  });

  it('mostra o erro do servidor ao salvar uma configuracao invalida', () => {
    const { http, fixture, el, feedback } = montar();
    http.expectOne('/api/v1/atendimento/config').flush(CONFIG);
    fixture.detectChanges();

    el.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    http
      .expectOne('/api/v1/atendimento/config')
      .flush({ message: 'Este numero ja esta em uso por outra conta' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(feedback.erro).toHaveBeenCalledWith(expect.stringContaining('ja esta em uso'));
    http.verify();
  });
});
