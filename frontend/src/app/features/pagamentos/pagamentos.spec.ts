import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { comPapel } from '../../core/auth/auth.testing';
import { FeedbackService } from '../../core/feedback/feedback.service';
import { PROVIDE_PAGINACAO } from '../../core/i18n/paginator-pt';
import { Pagamentos } from './pagamentos';

const PENDENTE = {
  id: 7,
  clienteId: 3,
  clienteNome: 'Maria',
  valor: 145.5,
  pagoEm: '2026-12-14T03:00:00Z',
  origem: 'PLANILHA',
  status: 'EM_CONFERENCIA',
};

describe('Pagamentos', () => {
  const pagina = (content: unknown[]) => ({
    content,
    page: 0,
    size: 20,
    totalElements: content.length,
    totalPages: 1,
  });

  function montar(pendente: object, resposta: string | null = null) {
    const feedback = { perguntar: vi.fn().mockResolvedValue(resposta), sucesso: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        PROVIDE_PAGINACAO,
        comPapel('FINANCEIRO'),
        { provide: FeedbackService, useValue: feedback },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(Pagamentos);
    fixture.detectChanges();
    for (const r of http.match((q) => q.url === '/api/v1/pagamentos')) {
      r.flush(pagina(r.request.params.has('status') ? [pendente] : []));
    }
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const botao = (texto: string) =>
      [...el.querySelectorAll('button')].find((b) => b.textContent?.includes(texto))!;
    botao('Conferir').click();
    fixture.detectChanges();
    return { http, fixture, el, botao };
  }

  it('so aceita uma diferenca de valor com o motivo, e busca cobrancas de qualquer mes', () => {
    const { http, fixture, el, botao } = montar(PENDENTE);
    const abertas = http.expectOne((q) => q.url === '/api/v1/mensalidades/abertas');
    expect(abertas.request.params.get('clienteId')).toBe('3');
    expect(abertas.request.params.has('mes')).toBe(false);
    abertas.flush([{ id: 40, clienteId: 3, competencia: '2026-10', valor: 150, vencida: true }]);
    fixture.detectChanges();
    expect(botao('Aceitar diferença').disabled).toBe(true);

    const motivo = el.querySelector<HTMLInputElement>('.painel input')!;
    motivo.value = 'Desconto combinado';
    motivo.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    botao('Aceitar diferença').click();

    const req = http.expectOne('/api/v1/pagamentos/7/confirmar');
    expect(req.request.body).toEqual({ mensalidadeId: 40, motivo: 'Desconto combinado' });
  });

  it('pagador nao identificado: pede o cliente antes de tudo', () => {
    const { http, el } = montar({ ...PENDENTE, clienteId: null, clienteNome: null });
    http.expectNone((q) => q.url === '/api/v1/mensalidades/abertas');
    expect(el.querySelector('app-escolher-cliente')).not.toBeNull();
  });

  it('rejeita com o motivo digitado no alerta padrao', async () => {
    const { http, fixture, botao } = montar(PENDENTE, 'pago em duplicidade');
    botao('Rejeitar').click();
    await fixture.whenStable();
    expect(http.expectOne('/api/v1/pagamentos/7/rejeitar').request.body).toEqual({
      motivo: 'pago em duplicidade',
    });
  });

  it('nao rejeita quando o alerta e cancelado', async () => {
    const { http, fixture, botao } = montar(PENDENTE, null);
    botao('Rejeitar').click();
    await fixture.whenStable();
    http.expectNone('/api/v1/pagamentos/7/rejeitar');
  });

  it('devolve um rejeitado do historico para a conferencia', async () => {
    const feedback = { confirmar: vi.fn().mockResolvedValue(true), sucesso: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        PROVIDE_PAGINACAO,
        comPapel('FINANCEIRO'),
        { provide: FeedbackService, useValue: feedback },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(Pagamentos);
    fixture.detectChanges();
    const rejeitado = { ...PENDENTE, id: 9, status: 'REJEITADO' };
    for (const r of http.match((q) => q.url === '/api/v1/pagamentos')) {
      r.flush(
        pagina(
          r.request.params.has('status')
            ? []
            : [rejeitado, { ...PENDENTE, id: 8, status: 'CONFIRMADO' }],
        ),
      );
    }
    fixture.detectChanges();
    const botoes = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].filter(
      (b) => b.textContent?.includes('Devolver à conferência'),
    );
    expect(botoes).toHaveLength(1);
    botoes[0].click();
    await fixture.whenStable();
    expect(feedback.confirmar).toHaveBeenCalled();
    http
      .expectOne('/api/v1/pagamentos/9/reabrir')
      .flush({ ...rejeitado, status: 'EM_CONFERENCIA' });
  });
});
