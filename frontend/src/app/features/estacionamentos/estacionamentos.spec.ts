import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Papel } from '../../core/auth/auth.models';
import { comPapel } from '../../core/auth/auth.testing';
import { FeedbackService } from '../../core/feedback/feedback.service';
import { PROVIDE_PAGINACAO } from '../../core/i18n/paginator-pt';
import { Estacionamentos } from './estacionamentos';

const CENTRO = { id: 1, nome: 'Centro', cnpj: null, ativa: true, vagas: 10, ocupadas: 5, mensalistas: 3 };

describe('Estacionamentos', () => {
  function montar(papel: Papel, motivo: string | null = null) {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        PROVIDE_PAGINACAO,
        comPapel(papel),
        { provide: FeedbackService, useValue: { perguntar: vi.fn().mockResolvedValue(motivo), sucesso: vi.fn() } },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(Estacionamentos);
    fixture.detectChanges();
    http.expectOne('/api/v1/empresas').flush([CENTRO]);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const botao = (t: string) => [...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === t);
    return { http, fixture, el, botao };
  }

  it('operador nao ve excluir nem os excluidos', () => {
    const { el, botao } = montar('USER');
    expect(el.textContent).toContain('5 (50%)');
    expect(botao('Excluir')).toBeUndefined();
    expect(el.querySelector('[aria-label="Cadastros"]')).toBeNull();
  });

  it('excluir envia o motivo; cancelar nao chama a API', async () => {
    const cancelou = montar('ADMIN');
    cancelou.botao('Excluir')!.click();
    await cancelou.fixture.whenStable();
    cancelou.http.expectNone((r) => r.method === 'DELETE');
    TestBed.resetTestingModule();
    const { http, fixture, botao } = montar('ADMIN', 'fechou');
    botao('Excluir')!.click();
    await fixture.whenStable();
    const req = http.expectOne((r) => r.method === 'DELETE' && r.url === '/api/v1/empresas/1');
    expect(req.request.body).toEqual({ motivo: 'fechou' });
  });

  it('lista os excluidos e restaura', () => {
    const { http, fixture, el, botao } = montar('ADMIN');
    const cadastros = el.querySelector<HTMLSelectElement>('[aria-label="Cadastros"]')!;
    cadastros.value = 'EXCLUIDOS';
    cadastros.dispatchEvent(new Event('change'));
    http
      .expectOne('/api/v1/empresas?situacao=EXCLUIDOS')
      .flush([{ ...CENTRO, excluidoEm: '2026-12-01T12:00:00Z', exclusaoMotivo: 'fechou' }]);
    fixture.detectChanges();
    expect(el.textContent).toContain('fechou');
    expect(el.querySelector('a[href="/estacionamentos/1"]')).toBeNull();
    botao('Restaurar')!.click();
    expect(http.expectOne('/api/v1/empresas/1/restaurar').request.method).toBe('POST');
  });
});
