import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { FeedbackService } from '../../core/feedback/feedback.service';
import { PROVIDE_PAGINACAO } from '../../core/i18n/paginator-pt';
import { Pagamentos } from './pagamentos';

describe('Pagamentos', () => {
  const pendente = {
    id: 7,
    clienteId: null,
    valor: 250,
    pagoEm: '2026-12-14T03:00:00Z',
    status: 'EM_CONFERENCIA',
  };
  const pagina = (content: unknown[]) => ({
    content,
    page: 0,
    size: 20,
    totalElements: content.length,
    totalPages: 1,
  });

  async function clicarRejeitar(resposta: string | null) {
    const feedback = { perguntar: vi.fn().mockResolvedValue(resposta), sucesso: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        PROVIDE_PAGINACAO,
        { provide: FeedbackService, useValue: feedback },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(Pagamentos);
    fixture.detectChanges();
    for (const r of http.match((q) => q.url === '/api/v1/pagamentos')) {
      r.flush(pagina(r.request.params.has('status') ? [pendente] : []));
    }
    http.expectOne((q) => q.url === '/api/v1/mensalidades/em-aberto').flush([]);
    fixture.detectChanges();

    const botoes = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')];
    botoes.find((b) => b.textContent?.includes('Rejeitar'))!.click();
    await fixture.whenStable();
    return http;
  }

  it('rejeita com o motivo digitado no alerta padrao', async () => {
    const http = await clicarRejeitar('pago em duplicidade');
    const req = http.expectOne('/api/v1/pagamentos/7/rejeitar');
    expect(req.request.body).toEqual({ motivo: 'pago em duplicidade' });
  });

  it('oferece mensalidades de qualquer mes com valor ate o pago, inclusive de documento nao cadastrado', () => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        PROVIDE_PAGINACAO,
        { provide: FeedbackService, useValue: { sucesso: vi.fn() } },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(Pagamentos);
    fixture.detectChanges();
    for (const r of http.match((q) => q.url === '/api/v1/pagamentos')) {
      r.flush(pagina(r.request.params.has('status') ? [pendente] : []));
    }
    const m = (id: number, competencia: string, valor: number) => ({
      id,
      clienteId: id,
      clienteNome: 'Cliente ' + id,
      competencia,
      valor,
      status: 'ABERTA',
    });
    http
      .expectOne((q) => q.url === '/api/v1/mensalidades/em-aberto')
      .flush([m(1, '2026-10', 250), m(2, '2026-12', 300)]);
    fixture.detectChanges();

    const opcoes = [...(fixture.nativeElement as HTMLElement).querySelectorAll('option')]
      .map((o) => o.textContent?.trim())
      .filter((t) => t && !t.startsWith('Quitar'));
    expect(opcoes).toHaveLength(1);
    expect(opcoes[0]).toContain('2026-10');
    expect(opcoes[0]).toContain('Cliente 1');
  });

  it('nao rejeita quando o alerta e cancelado', async () => {
    const http = await clicarRejeitar(null);
    http.expectNone('/api/v1/pagamentos/7/rejeitar');
  });
});
