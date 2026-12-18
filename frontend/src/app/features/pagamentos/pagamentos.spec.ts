import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { FeedbackService } from '../../core/feedback/feedback.service';
import { PROVIDE_PAGINACAO } from '../../core/i18n/paginator-pt';
import { Pagamentos } from './pagamentos';

describe('Pagamentos', () => {
  const pendente = { id: 7, clienteId: null, valor: 250, pagoEm: '2026-12-14T03:00:00Z', status: 'EM_CONFERENCIA' };
  const pagina = (content: unknown[]) => ({ content, page: 0, size: 20, totalElements: content.length, totalPages: 1 });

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
    http.expectOne((q) => q.url === '/api/v1/mensalidades/abertas').flush([]);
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

  it('nao rejeita quando o alerta e cancelado', async () => {
    const http = await clicarRejeitar(null);
    http.expectNone('/api/v1/pagamentos/7/rejeitar');
  });
});
