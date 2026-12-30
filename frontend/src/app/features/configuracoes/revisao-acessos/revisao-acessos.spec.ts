import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { comPapel } from '../../../core/auth/auth.testing';
import { FeedbackService } from '../../../core/feedback/feedback.service';
import { RevisaoAcessos } from './revisao-acessos';

const BASE = '/api/v1/admin/revisoes-acesso';

describe('Revisao de acessos', () => {
  const item = (id: number, extra = {}) => ({
    id,
    usuarioId: id,
    nome: 'P' + id,
    email: `p${id}@teste.com`,
    papel: 'USER',
    ativo: true,
    convitePendente: false,
    mfaAtivo: false,
    ultimoAcesso: null,
    decisao: null,
    novoPapel: null,
    justificativa: null,
    decididoPor: null,
    decididoEm: null,
    semSegundoRevisor: false,
    proprio: false,
    exigeOutroAdministrador: false,
    ...extra,
  });
  const revisao = (extra = {}) => ({
    id: 7,
    status: 'ABERTA',
    abertaEm: '2026-12-29T12:00:00Z',
    abertaPor: 'Ana',
    concluidaEm: null,
    concluidaPor: null,
    proximaEm: null,
    pessoas: 2,
    pendentes: 2,
    papeisAlterados: 0,
    acessosRemovidos: 0,
    semSegundoRevisor: 0,
    ...extra,
  });
  const erro = vi.fn().mockResolvedValue(undefined);

  function montar(abertaId: number | null, vencida = false) {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        comPapel('ADMIN'),
        {
          provide: FeedbackService,
          useValue: { confirmar: vi.fn().mockResolvedValue(true), sucesso: vi.fn().mockResolvedValue(undefined), erro },
        },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(RevisaoAcessos);
    const el = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    http.expectOne(`${BASE}/situacao`).flush({ abertaId, ultimaConclusaoEm: null, proximaEm: '2027-03-29T12:00:00Z', vencida });
    http.expectOne((r) => r.url === BASE).flush({ content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 });
    fixture.detectChanges();
    const botao = (texto: string) =>
      [...el.querySelectorAll('button')].find((b) => (b.getAttribute('aria-label') ?? b.textContent)!.trim().includes(texto));
    const clicar = (texto: string) => {
      botao(texto)!.click();
      fixture.detectChanges();
    };
    return { http, fixture, el, botao, clicar };
  }

  it('sem revisao aberta, avisa que venceu e abre uma nova', () => {
    const { http, el, clicar } = montar(null, true);
    expect(el.textContent).toContain('Hora de revisar');
    clicar('Abrir revisão');
    expect(http.expectOne(BASE).request.method).toBe('POST');
  });

  it('remover exige justificativa, o proprio acesso fica para outro administrador e so conclui sem pendentes', async () => {
    const { http, fixture, el, botao, clicar } = montar(7);
    const eu = item(1, { papel: 'ADMIN', proprio: true, exigeOutroAdministrador: true });
    http.expectOne(`${BASE}/7`).flush({ revisao: revisao(), itens: [eu, item(2)] });
    fixture.detectChanges();
    expect(botao('Manter P1')).toBeUndefined();
    expect(el.textContent).toContain('Outro administrador decide');
    expect(botao('Concluir')!.disabled).toBe(true);

    clicar('Remover o acesso de P2');
    const form = el.querySelector('form')!;
    form.dispatchEvent(new Event('submit'));
    http.expectNone(`${BASE}/7/itens/2`);
    const campo = form.querySelector('input')!;
    campo.value = ' Saiu ';
    campo.dispatchEvent(new Event('input'));
    form.dispatchEvent(new Event('submit'));
    const req = http.expectOne(`${BASE}/7/itens/2`);
    expect(req.request.body).toEqual({ decisao: 'REMOVER_ACESSO', novoPapel: null, justificativa: 'Saiu' });
    req.flush({
      revisao: revisao({ pendentes: 0 }),
      itens: [{ ...eu, decisao: 'MANTER' }, item(2, { decisao: 'REMOVER_ACESSO', justificativa: 'Saiu' })],
    });
    fixture.detectChanges();
    expect(el.querySelector('form')).toBeNull();
    expect(el.textContent).toContain('Acesso removido');

    clicar('Concluir');
    await fixture.whenStable();
    http.expectOne(`${BASE}/7/concluir`).flush({ revisao: revisao({ status: 'CONCLUIDA', pendentes: 0, concluidaPor: 'Ana' }), itens: [eu] });
    fixture.detectChanges();
    expect(el.textContent).toContain('Não pode mais ser alterada');
    expect(botao('Concluir')).toBeUndefined();
  });

  it('se o acesso mudou por fora, mostra o motivo e recarrega os dados', () => {
    const { http, fixture, el, clicar } = montar(7);
    http.expectOne(`${BASE}/7`).flush({ revisao: revisao(), itens: [item(2)] });
    fixture.detectChanges();
    clicar('Manter P2');
    http.expectOne(`${BASE}/7/itens/2`).flush({ message: 'O acesso mudou' }, { status: 409, statusText: 'Conflict' });
    http.expectOne(`${BASE}/7`).flush({ revisao: revisao(), itens: [item(2, { papel: 'FINANCEIRO' })] });
    fixture.detectChanges();
    expect(erro).toHaveBeenCalledWith('O acesso mudou');
    expect(el.querySelector('[data-label="Papel"]')?.textContent).toContain('Financeiro');
  });
});
