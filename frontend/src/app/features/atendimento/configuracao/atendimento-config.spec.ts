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
    expect(el.textContent).toContain('Não gerado');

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
    expect(el.textContent).toContain('segredo-abc');
    expect(el.textContent).toContain('Este token não será mostrado de novo');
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

  it('o checklist mostra o que falta e muda quando tudo esta pronto', () => {
    const { http, fixture, el } = montar();
    http.expectOne('/api/v1/atendimento/config').flush({ ...CONFIG, canalDisponivel: false });
    fixture.detectChanges();
    expect(el.textContent).toContain('Falta pouco para o assistente atender');
    expect(el.textContent).toContain('3 etapas pendentes de 3');
    expect(el.textContent).toContain('WAHA_API_KEY');

    fixture.componentInstance['aplicar']({ ...CONFIG, ativo: true, tokenConfigurado: true });
    fixture.detectChanges();
    expect(el.textContent).toContain('Tudo pronto: o assistente está atendendo');
    expect(el.querySelectorAll('.etapa--ok').length).toBe(3);
    http.verify();
  });

  it('a Meta nao usa token: some o bloco do token e a etapa correspondente', () => {
    const { http, fixture, el } = montar();
    http.expectOne('/api/v1/atendimento/config').flush({ ...CONFIG, canal: 'meta', instancia: '123456789012345' });
    fixture.detectChanges();
    expect(el.textContent).not.toContain('Token do webhook gerado');
    expect(el.textContent).toContain('A Meta não usa token');
    http.verify();
  });

  it('copiar envia o texto para a area de transferencia e avisa', async () => {
    const escrever = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', { value: { writeText: escrever }, configurable: true });
    try {
      const { http, fixture, el, feedback } = montar();
      http.expectOne('/api/v1/atendimento/config').flush(CONFIG);
      fixture.detectChanges();
      [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Copiar'))!.click();
      await fixture.whenStable();
      expect(escrever).toHaveBeenCalledWith(expect.stringContaining('/api/v1/atendimento/webhook/waha'));
      expect(feedback.sucesso).toHaveBeenCalledWith('Endereço copiado');
      http.verify();
    } finally {
      Reflect.deleteProperty(navigator, 'clipboard');
    }
  });

  it('salvar so habilita com alteracao e descartar volta ao valor salvo', () => {
    const { http, fixture, el } = montar();
    http.expectOne('/api/v1/atendimento/config').flush(CONFIG);
    fixture.detectChanges();
    const salvar = [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Salvar alterações'))!;
    expect(salvar.disabled).toBe(true);

    const instancia = el.querySelector<HTMLInputElement>('input[formcontrolname="instancia"]')!;
    instancia.value = 'outra';
    instancia.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(salvar.disabled).toBe(false);
    expect(el.textContent).toContain('Você tem alterações não salvas.');

    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Descartar'))!.click();
    fixture.detectChanges();
    expect(instancia.value).toBe('default');
    expect(salvar.disabled).toBe(true);
    http.verify();
  });

  it('gerar token nao apaga alteracoes ainda nao salvas', () => {
    const { http, fixture, el } = montar();
    http.expectOne('/api/v1/atendimento/config').flush(CONFIG);
    fixture.detectChanges();
    const ativo = el.querySelector<HTMLInputElement>('input[formcontrolname="ativo"]')!;
    ativo.click();
    fixture.detectChanges();
    expect(ativo.checked).toBe(true);

    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Gerar token'))!.click();
    http.expectOne('/api/v1/atendimento/config/token').flush({ token: 'abc', cabecalho: 'X-Webhook-Token', webhookPath: CONFIG.webhookPath });
    http.expectOne('/api/v1/atendimento/config').flush({ ...CONFIG, tokenConfigurado: true });
    fixture.detectChanges();
    expect(ativo.checked).toBe(true);
    expect(el.textContent).toContain('Você tem alterações não salvas.');
    expect(el.textContent).toContain('O WAHA já consegue se identificar.');
    http.verify();
  });
});
