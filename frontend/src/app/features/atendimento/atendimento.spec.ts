import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { FeedbackService } from '../../core/feedback/feedback.service';
import { Atendimento } from './atendimento';

const BASE = '/api/v1/atendimento/conversas';

const RESUMO = {
  id: 7,
  nome: 'Joyce Soares',
  telefone: '5511954940420',
  clienteId: 3,
  situacao: 'ASSISTENTE',
  naoLidas: 2,
  previa: 'Olá! Sou o assistente virtual',
  atendenteId: null,
  atendenteNome: null,
  ultimaInteracao: new Date().toISOString(),
};
const LISTA = {
  itens: [RESUMO],
  total: 1,
  pagina: 0,
  paginas: 1,
  contagens: { todas: 1, naoLidas: 1, emAtendimento: 0, finalizadas: 0 },
};
const DETALHE = {
  conversa: RESUMO,
  cliente: {
    id: 3,
    nome: 'Joyce Soares',
    documento: '12345678909',
    placa: 'ABC1D23',
    valorMensalidade: 150,
    mensalidadesAbertas: 1,
    totalAberto: 150,
  },
  pedidos: [{ id: 1, motivo: 'Segunda via do boleto', status: 'NOVO', observacao: null, criadoEm: RESUMO.ultimaInteracao }],
};
const MSGS = [
  { id: 1, direcao: 'ENTRADA', origem: 'CONTATO', conteudo: 'Oii', criadoEm: RESUMO.ultimaInteracao },
  { id: 2, direcao: 'SAIDA', origem: 'BOT', conteudo: 'Olá! *Como* posso ajudar?', criadoEm: RESUMO.ultimaInteracao },
];

function montar(opcoes: { admin?: boolean; userId?: number; confirmar?: boolean } = {}) {
  const feedback = {
    sucesso: vi.fn(),
    erro: vi.fn(),
    confirmar: vi.fn().mockResolvedValue(opcoes.confirmar ?? true),
  };
  TestBed.configureTestingModule({
    providers: [
      provideRouter([]),
      provideHttpClient(),
      provideHttpClientTesting(),
      { provide: FeedbackService, useValue: feedback },
      { provide: AuthService, useValue: { isAdmin: signal(opcoes.admin ?? false), isGestao: signal(opcoes.admin ?? false), user: signal({ id: opcoes.userId ?? 10 }) } },
    ],
  });
  const http = TestBed.inject(HttpTestingController);
  const fixture = TestBed.createComponent(Atendimento);
  fixture.detectChanges();
  http.expectOne((r) => r.url === BASE).flush(LISTA);
  fixture.detectChanges();
  return { http, fixture, el: fixture.nativeElement as HTMLElement, feedback };
}

/** Abre a conversa da lista e responde as tres chamadas que ela dispara. */
function abrir(h: ReturnType<typeof montar>, detalhe: object = DETALHE, msgs: object = MSGS) {
  h.el.querySelector<HTMLButtonElement>('button.item')!.click();
  h.http.expectOne(`${BASE}/7`).flush(detalhe);
  h.http.expectOne((r) => r.url === `${BASE}/7/mensagens`).flush(msgs);
  h.http.expectOne(`${BASE}/7/lida`).flush(null, { status: 204, statusText: 'No Content' });
  h.http.expectOne((r) => r.url === BASE).flush(LISTA);
  h.fixture.detectChanges();
}

const botao = (el: HTMLElement, texto: string) =>
  [...el.querySelectorAll('button')].find((b) => b.textContent?.trim().includes(texto))!;

describe('Atendimento (caixa de conversas)', () => {
  it('lista os clientes com previa, nao lidas e as abas com contagem', () => {
    const { http, el } = montar();
    expect(el.textContent).toContain('Joyce Soares');
    expect(el.textContent).toContain('Olá! Sou o assistente virtual');
    expect(el.querySelector('.item__nao-lidas')?.textContent?.trim()).toBe('2');
    expect(el.textContent).toContain('Não lidas 1');
    expect(el.textContent).toContain('Mostrando 1 de 1 conversas');
    http.verify();
  });

  it('abrir uma conversa mostra o historico, o cliente e marca como lida', () => {
    const h = montar();
    abrir(h);
    const { el, http } = h;
    expect(el.querySelector('.fio')?.textContent).toContain('Oii');
    expect(el.querySelector('.msg--saida strong')?.textContent).toBe('Como'); // *negrito* sem innerHTML
    expect(el.querySelector('.dia')?.textContent).toContain('Hoje,');
    expect(el.querySelector('.inbox__detalhes')?.textContent).toContain('123.456.789-09');
    expect(el.querySelector('.inbox__detalhes')?.textContent).toContain('ABC1D23');
    expect(el.querySelector('.inbox__detalhes')?.textContent).toContain('Segunda via do boleto');
    expect(el.querySelector('.conversa__topo')?.textContent).toContain('com o assistente');
    http.verify();
  });

  it('com o assistente so ha "Assumir": o campo de resposta fica travado', () => {
    const h = montar();
    abrir(h);
    expect(botao(h.el, 'Assumir')).toBeTruthy();
    expect(h.el.querySelector<HTMLTextAreaElement>('textarea')!.disabled).toBe(true);
    expect(h.el.querySelector('textarea')!.placeholder).toContain('Assuma a conversa');
    h.http.verify();
  });

  it('assumir chama a API e libera responder; enviar mostra a mensagem sem duplicar', () => {
    const h = montar({ userId: 10 });
    abrir(h);
    botao(h.el, 'Assumir').click();
    h.http.expectOne(`${BASE}/7/assumir`).flush({ ...RESUMO, situacao: 'EM_ATENDIMENTO', atendenteId: 10 });
    const meu = { ...DETALHE, conversa: { ...RESUMO, situacao: 'EM_ATENDIMENTO', atendenteId: 10, atendenteNome: 'Eu' } };
    h.http.expectOne(`${BASE}/7`).flush(meu);
    h.http.expectOne((r) => r.url === BASE).flush(LISTA);
    h.fixture.detectChanges();
    expect(h.el.querySelector('.conversa__topo')?.textContent).toContain('com você');

    const campo = h.el.querySelector<HTMLTextAreaElement>('textarea')!;
    expect(campo.disabled).toBe(false);
    campo.value = '  Temos vaga!  ';
    campo.dispatchEvent(new Event('input'));
    h.fixture.detectChanges();
    h.el.querySelector<HTMLFormElement>('form.compor')!.dispatchEvent(new Event('submit'));
    const post = h.http.expectOne(`${BASE}/7/mensagens`);
    expect(post.request.method).toBe('POST');
    expect(post.request.body).toEqual({ texto: 'Temos vaga!' });
    post.flush({ id: 3, direcao: 'SAIDA', origem: 'ATENDENTE', conteudo: 'Temos vaga!', criadoEm: RESUMO.ultimaInteracao });
    h.http.expectOne((r) => r.url === BASE).flush(LISTA);
    h.fixture.detectChanges();
    expect(h.el.querySelectorAll('.msg').length).toBe(3);
    expect(campo.value).toBe('');
    h.http.verify();
  });

  it('conversa assumida por outro atendente: sem responder, a menos que seja admin', () => {
    const deOutro = { ...DETALHE, conversa: { ...RESUMO, situacao: 'EM_ATENDIMENTO', atendenteId: 99, atendenteNome: 'Beto' } };
    const h = montar({ userId: 10, admin: false });
    abrir(h, deOutro);
    expect(h.el.querySelector<HTMLTextAreaElement>('textarea')!.disabled).toBe(true);
    expect(h.el.querySelector('textarea')!.placeholder).toContain('Beto');
    expect(h.el.querySelector('.conversa__topo')?.textContent).toContain('com Beto');
    expect([...h.el.querySelectorAll('button')].some((b) => b.textContent?.includes('Finalizar'))).toBe(false);
    h.http.verify();

    TestBed.resetTestingModule();
    const adm = montar({ userId: 10, admin: true });
    abrir(adm, deOutro);
    expect(adm.el.querySelector<HTMLTextAreaElement>('textarea')!.disabled).toBe(false);
    expect(botao(adm.el, 'Finalizar')).toBeTruthy();
    adm.http.verify();
  });

  it('finalizar pede confirmacao: cancelar nao chama a API', async () => {
    const meu = { ...DETALHE, conversa: { ...RESUMO, situacao: 'EM_ATENDIMENTO', atendenteId: 10, atendenteNome: 'Eu' } };
    const h = montar({ userId: 10, confirmar: false });
    abrir(h, meu);
    botao(h.el, 'Finalizar').click();
    await h.fixture.whenStable();
    expect(h.feedback.confirmar).toHaveBeenCalled();
    h.http.expectNone(`${BASE}/7/finalizar`);
    h.http.verify();
  });

  it('finalizar confirmado chama a API e recarrega', async () => {
    const meu = { ...DETALHE, conversa: { ...RESUMO, situacao: 'EM_ATENDIMENTO', atendenteId: 10, atendenteNome: 'Eu' } };
    const h = montar({ userId: 10 });
    abrir(h, meu);
    botao(h.el, 'Finalizar').click();
    await h.fixture.whenStable();
    h.http.expectOne(`${BASE}/7/finalizar`).flush({ ...RESUMO, situacao: 'FINALIZADA' });
    h.http.expectOne(`${BASE}/7`).flush({ ...DETALHE, conversa: { ...RESUMO, situacao: 'FINALIZADA' } });
    h.http.expectOne((r) => r.url === `${BASE}/7/mensagens`).flush([]);
    h.http.expectOne((r) => r.url === BASE).flush(LISTA);
    expect(h.feedback.sucesso).toHaveBeenCalledWith('Atendimento finalizado');
    h.http.verify();
  });

  it('as abas refazem a busca com o filtro escolhido', () => {
    const { http, el, fixture } = montar();
    botao(el, 'Em atendimento').click();
    const req = http.expectOne((r) => r.url === BASE);
    expect(req.request.params.get('filtro')).toBe('EM_ATENDIMENTO');
    req.flush({ ...LISTA, itens: [], total: 0, paginas: 0 });
    fixture.detectChanges();
    expect(el.textContent).toContain('Nenhuma conversa ainda.');
    http.verify();
  });

  it('a busca espera a pessoa parar de digitar', () => {
    vi.useFakeTimers();
    try {
      const { http, el } = montar();
      const campo = el.querySelector<HTMLInputElement>('input[type="search"]')!;
      campo.value = 'joyce';
      campo.dispatchEvent(new Event('input'));
      http.expectNone((r) => r.url === BASE);
      vi.advanceTimersByTime(350);
      const req = http.expectOne((r) => r.url === BASE);
      expect(req.request.params.get('busca')).toBe('joyce');
      req.flush(LISTA);
      http.verify();
    } finally {
      vi.useRealTimers();
    }
  });

  it('so o administrador ve o atalho para configurar o canal', () => {
    const comum = montar({ admin: false });
    expect(comum.el.textContent).not.toContain('Canal do WhatsApp');
    comum.http.verify();
    TestBed.resetTestingModule();
    const adm = montar({ admin: true });
    expect(adm.el.querySelector('a[href="/configuracoes/whatsapp"]')).toBeTruthy();
    adm.http.verify();
  });

  it('mostra o erro do servidor sem quebrar a tela', () => {
    const erro = vi.fn();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: FeedbackService, useValue: { sucesso: vi.fn(), erro, confirmar: vi.fn() } },
        { provide: AuthService, useValue: { isAdmin: signal(false), isGestao: signal(false), user: signal({ id: 1 }) } },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(Atendimento);
    fixture.detectChanges();
    http.expectOne((r) => r.url === BASE).flush({ message: 'Sem permissão' }, { status: 403, statusText: 'Forbidden' });
    fixture.detectChanges();
    expect(erro).toHaveBeenCalledWith('Sem permissão');
    http.verify();
  });
});
