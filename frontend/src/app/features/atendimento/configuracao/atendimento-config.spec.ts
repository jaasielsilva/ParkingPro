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

const CONEXAO_URL = '/api/v1/atendimento/config/conexao';
const SEM_SESSAO = { estado: 'SEM_SESSAO', numero: null };

/** Responde a consulta de configuracao e, se a pagina pediu, a do estado da conexao. */
function servir(http: HttpTestingController, config: object, conexao: object = SEM_SESSAO) {
  http.expectOne('/api/v1/atendimento/config').flush(config);
  http.match(CONEXAO_URL).forEach((r) => r.flush(conexao));
}

/** Fecha o teste: responde consultas de conexao pendentes e garante que nao sobrou nada. */
function verificar(http: HttpTestingController, conexao: object = SEM_SESSAO) {
  http.match(CONEXAO_URL).forEach((r) => r.flush(conexao));
  http.verify();
}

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
    servir(http, CONFIG);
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
    servir(http, { ...CONFIG, tokenConfigurado: true });
    fixture.detectChanges();
    expect(el.textContent).toContain('segredo-abc');
    expect(el.textContent).toContain('Este token não será mostrado de novo');
    verificar(http);
  });

  it('gerar novo token pede confirmacao e nao gera se a pessoa cancelar', async () => {
    const { http, fixture, el, feedback } = montar(false);
    servir(http, { ...CONFIG, tokenConfigurado: true });
    fixture.detectChanges();

    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Gerar novo token'))!.click();
    await fixture.whenStable();
    expect(feedback.confirmar).toHaveBeenCalled();
    http.expectNone('/api/v1/atendimento/config/token');
    verificar(http);
  });

  it('mostra o erro do servidor ao salvar uma configuracao invalida', () => {
    const { http, fixture, el, feedback } = montar();
    servir(http, CONFIG);
    fixture.detectChanges();

    el.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    http
      .expectOne('/api/v1/atendimento/config')
      .flush({ message: 'Este numero ja esta em uso por outra conta' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(feedback.erro).toHaveBeenCalledWith(expect.stringContaining('ja esta em uso'));
    verificar(http);
  });

  it('o checklist mostra o que falta e muda quando tudo esta pronto', () => {
    const { http, fixture, el } = montar();
    servir(http, { ...CONFIG, canalDisponivel: false });
    fixture.detectChanges();
    expect(el.textContent).toContain('Falta pouco para o assistente atender');
    expect(el.textContent).toContain('4 etapas pendentes de 4');
    expect(el.textContent).toContain('WAHA_API_KEY');

    fixture.componentInstance['aplicar']({ ...CONFIG, ativo: true, tokenConfigurado: true });
    fixture.componentInstance['conexao'].set({ estado: 'CONECTADO', numero: '5511912345678' });
    fixture.detectChanges();
    expect(el.textContent).toContain('Tudo pronto: o assistente está atendendo');
    expect(el.querySelectorAll('.etapa--ok').length).toBe(4);
    verificar(http);
  });

  it('a Meta nao usa token: some o bloco do token e a etapa correspondente', () => {
    const { http, fixture, el } = montar();
    servir(http, { ...CONFIG, canal: 'meta', instancia: '123456789012345' });
    fixture.detectChanges();
    expect(el.textContent).not.toContain('Token do webhook gerado');
    expect(el.textContent).toContain('A Meta não usa token');
    verificar(http);
  });

  it('copiar envia o texto para a area de transferencia e avisa', async () => {
    const escrever = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', { value: { writeText: escrever }, configurable: true });
    try {
      const { http, fixture, el, feedback } = montar();
      servir(http, CONFIG);
      fixture.detectChanges();
      [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Copiar'))!.click();
      await fixture.whenStable();
      expect(escrever).toHaveBeenCalledWith(expect.stringContaining('/api/v1/atendimento/webhook/waha'));
      expect(feedback.sucesso).toHaveBeenCalledWith('Endereço copiado');
      verificar(http);
    } finally {
      Reflect.deleteProperty(navigator, 'clipboard');
    }
  });

  it('salvar so habilita com alteracao e descartar volta ao valor salvo', () => {
    const { http, fixture, el } = montar();
    servir(http, CONFIG);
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
    verificar(http);
  });

  it('gerar token nao apaga alteracoes ainda nao salvas', () => {
    const { http, fixture, el } = montar();
    servir(http, CONFIG);
    fixture.detectChanges();
    const ativo = el.querySelector<HTMLInputElement>('input[formcontrolname="ativo"]')!;
    ativo.click();
    fixture.detectChanges();
    expect(ativo.checked).toBe(true);

    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Gerar token'))!.click();
    http.expectOne('/api/v1/atendimento/config/token').flush({ token: 'abc', cabecalho: 'X-Webhook-Token', webhookPath: CONFIG.webhookPath });
    servir(http, { ...CONFIG, tokenConfigurado: true });
    fixture.detectChanges();
    expect(ativo.checked).toBe(true);
    expect(el.textContent).toContain('Você tem alterações não salvas.');
    expect(el.textContent).toContain('O WAHA já consegue se identificar.');
    verificar(http);
  });

  it('mostra o QR code enquanto aguarda a leitura e some o botao de conectar', () => {
    const { http, fixture, el } = montar();
    servir(http, CONFIG, { estado: 'AGUARDANDO_QR', numero: null });
    http.expectOne(CONEXAO_URL + '/qr').flush({ imagem: 'data:image/png;base64,QUJD' });
    fixture.detectChanges();
    const img = el.querySelector<HTMLImageElement>('img.qr__img')!;
    expect(img.getAttribute('src')).toBe('data:image/png;base64,QUJD');
    expect(el.textContent).toContain('Aparelhos conectados');
    expect(el.textContent).not.toContain('Conectar número');
    verificar(http, { estado: 'AGUARDANDO_QR', numero: null });
  });

  it('conectar cria a sessao pelo servidor e passa a acompanhar o QR', () => {
    const { http, fixture, el } = montar();
    servir(http, CONFIG);
    fixture.detectChanges();
    expect(el.textContent).toContain('Nenhum número conectado');

    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Conectar número'))!.click();
    http.expectOne(CONEXAO_URL + '/conectar').flush({ estado: 'INICIANDO', numero: null });
    servir(http, { ...CONFIG, tokenConfigurado: true }, { estado: 'INICIANDO', numero: null });
    fixture.detectChanges();
    expect(el.textContent).toContain('Iniciando a sessão do WhatsApp');
    expect(el.textContent).toContain('O WAHA já consegue se identificar.');
    verificar(http, { estado: 'INICIANDO', numero: null });
  });

  it('conectado mostra o numero formatado e desconectar pede confirmacao', async () => {
    const { http, fixture, el, feedback } = montar(false);
    servir(http, CONFIG, { estado: 'CONECTADO', numero: '5511912345678' });
    fixture.detectChanges();
    expect(el.textContent).toContain('WhatsApp conectado');
    expect(el.textContent).toContain('(11) 91234-5678');

    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Desconectar'))!.click();
    await fixture.whenStable();
    expect(feedback.confirmar).toHaveBeenCalled();
    http.expectNone(CONEXAO_URL + '/desconectar');
    verificar(http, { estado: 'CONECTADO', numero: '5511912345678' });
  });

  it('desconectar confirmado chama o servidor e volta ao estado sem sessao', async () => {
    const { http, fixture, el, feedback } = montar(true);
    servir(http, CONFIG, { estado: 'CONECTADO', numero: '5511912345678' });
    fixture.detectChanges();
    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Desconectar'))!.click();
    await fixture.whenStable();
    http.expectOne(CONEXAO_URL + '/desconectar').flush(SEM_SESSAO);
    fixture.detectChanges();
    expect(feedback.sucesso).toHaveBeenCalledWith('WhatsApp desconectado');
    expect(el.textContent).toContain('Nenhum número conectado');
    verificar(http);
  });

  it('nao deixa conectar com alteracoes nao salvas e o cartao some fora do WAHA', () => {
    const { http, fixture, el } = montar();
    servir(http, CONFIG);
    fixture.detectChanges();
    const conectar = [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Conectar número'))!;
    expect(conectar.disabled).toBe(false);
    const instancia = el.querySelector<HTMLInputElement>('input[formcontrolname="instancia"]')!;
    instancia.value = 'outra';
    instancia.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(conectar.disabled).toBe(true);
    expect(el.textContent).toContain('Salve as alterações antes de conectar.');

    fixture.componentInstance['aplicar']({ ...CONFIG, canal: 'meta', instancia: '123456789012345' });
    fixture.detectChanges();
    expect(el.textContent).not.toContain('Número do WhatsApp conectado');
    expect(el.querySelector('img.qr__img')).toBeNull();
    verificar(http);
  });

  it('WAHA fora do ar mostra aviso com opcao de tentar de novo', () => {
    const { http, fixture, el } = montar();
    servir(http, CONFIG, { estado: 'INDISPONIVEL', numero: null });
    fixture.detectChanges();
    expect(el.textContent).toContain('Não foi possível falar com o WAHA agora.');
    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Tentar de novo'))!.click();
    http.expectOne(CONEXAO_URL).flush(SEM_SESSAO);
    fixture.detectChanges();
    expect(el.textContent).toContain('Nenhum número conectado');
    verificar(http);
  });

  it('enquanto consulta a conexao nao diz que esta desconectado', () => {
    const { http, fixture, el } = montar();
    http.expectOne('/api/v1/atendimento/config').flush(CONFIG);
    fixture.detectChanges();
    expect(el.textContent).toContain('Verificando a conexão do WhatsApp');
    expect(el.textContent).not.toContain('Nenhum número conectado');
    expect(el.textContent).not.toContain('Conectar número');

    http.expectOne(CONEXAO_URL).flush({ estado: 'CONECTADO', numero: '5511912345678' });
    fixture.detectChanges();
    expect(el.textContent).toContain('WhatsApp conectado');
    expect(el.textContent).not.toContain('Verificando a conexão');
    verificar(http, { estado: 'CONECTADO', numero: '5511912345678' });
  });
});
