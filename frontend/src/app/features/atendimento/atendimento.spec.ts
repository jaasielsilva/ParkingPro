import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { Atendimento } from './atendimento';

const PEDIDO = {
  id: 7,
  nome: 'Maria Silva',
  telefone: '5511988887777',
  motivo: 'Preciso da segunda via do boleto',
  status: 'NOVO',
  observacao: null,
  clienteId: 3,
  criadoEm: '2026-12-18T12:00:00Z',
};
const PAGINA = { itens: [PEDIDO], total: 1, pagina: 0, paginas: 1 };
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

function montar(admin: boolean) {
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: AuthService, useValue: { isAdmin: signal(admin) } },
    ],
  });
  const http = TestBed.inject(HttpTestingController);
  const fixture = TestBed.createComponent(Atendimento);
  fixture.detectChanges();
  const el = fixture.nativeElement as HTMLElement;
  return { http, fixture, el };
}

describe('Atendimento', () => {
  it('lista os pedidos com contato formatado e link do WhatsApp', () => {
    const { http, fixture, el } = montar(false);
    http.expectOne((r) => r.url === '/api/v1/atendimento/pedidos').flush(PAGINA);
    fixture.detectChanges();

    expect(el.textContent).toContain('Maria Silva');
    expect(el.textContent).toContain('Preciso da segunda via do boleto');
    expect(el.textContent).toContain('(11) 98888-7777');
    expect(el.querySelector<HTMLAnchorElement>('a[href^="https://wa.me/"]')?.href).toBe(
      'https://wa.me/5511988887777',
    );
    http.verify();
  });

  it('quem nao e administrador nao ve nem busca a configuracao do canal', () => {
    const { http, fixture, el } = montar(false);
    http.expectOne((r) => r.url === '/api/v1/atendimento/pedidos').flush(PAGINA);
    fixture.detectChanges();

    expect(el.textContent).not.toContain('Canal do WhatsApp');
    http.expectNone('/api/v1/atendimento/config');
    http.verify();
  });

  it('o filtro de situacao refaz a busca com o status escolhido', () => {
    const { http, fixture, el } = montar(false);
    http.expectOne((r) => r.url === '/api/v1/atendimento/pedidos').flush(PAGINA);
    fixture.detectChanges();

    const select = el.querySelector<HTMLSelectElement>('select[aria-label="Filtrar por situação"]')!;
    select.value = 'RESOLVIDO';
    select.dispatchEvent(new Event('change'));

    const req = http.expectOne((r) => r.url === '/api/v1/atendimento/pedidos');
    expect(req.request.params.get('status')).toBe('RESOLVIDO');
    req.flush({ itens: [], total: 0, pagina: 0, paginas: 0 });
    fixture.detectChanges();
    expect(el.textContent).toContain('Nenhum pedido encontrado.');
    http.verify();
  });

  it('assumir um pedido envia o novo status mantendo a observacao e recarrega a lista', () => {
    const { http, fixture, el } = montar(false);
    http.expectOne((r) => r.url === '/api/v1/atendimento/pedidos').flush({
      ...PAGINA,
      itens: [{ ...PEDIDO, observacao: 'cliente pediu retorno' }],
    });
    fixture.detectChanges();

    const assumir = [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Assumir'))!;
    assumir.click();

    const patch = http.expectOne('/api/v1/atendimento/pedidos/7');
    expect(patch.request.method).toBe('PATCH');
    expect(patch.request.body).toEqual({ status: 'EM_ATENDIMENTO', observacao: 'cliente pediu retorno' });
    patch.flush({});
    http.expectOne((r) => r.url === '/api/v1/atendimento/pedidos').flush(PAGINA);
    http.verify();
  });

  it('o administrador carrega, salva a configuracao e ve o token uma unica vez', () => {
    const { http, fixture, el } = montar(true);
    http.expectOne((r) => r.url === '/api/v1/atendimento/pedidos').flush(PAGINA);
    http.expectOne('/api/v1/atendimento/config').flush(CONFIG);
    fixture.detectChanges();

    expect(el.textContent).toContain('Canal do WhatsApp');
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
    fixture.detectChanges();
    expect(el.textContent).toContain('Configuração salva.');

    const gerar = [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Gerar token'))!;
    gerar.click();
    http
      .expectOne('/api/v1/atendimento/config/token')
      .flush({ token: 'segredo-abc', cabecalho: 'X-Webhook-Token', webhookPath: CONFIG.webhookPath });
    http.expectOne('/api/v1/atendimento/config').flush({ ...CONFIG, tokenConfigurado: true });
    fixture.detectChanges();
    expect(el.textContent).toContain('X-Webhook-Token: segredo-abc');
    http.verify();
  });

  it('mostra o erro do servidor ao salvar uma configuracao invalida', () => {
    const { http, fixture, el } = montar(true);
    http.expectOne((r) => r.url === '/api/v1/atendimento/pedidos').flush(PAGINA);
    http.expectOne('/api/v1/atendimento/config').flush(CONFIG);
    fixture.detectChanges();

    el.querySelector<HTMLFormElement>('form')!.dispatchEvent(new Event('submit'));
    http
      .expectOne('/api/v1/atendimento/config')
      .flush({ message: 'Este numero ja esta em uso por outra conta' }, { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(el.querySelector('[role="alert"]')?.textContent).toContain('ja esta em uso');
    http.verify();
  });
});
