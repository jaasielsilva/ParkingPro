import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { mesAtual } from '../../core/api/format';
import { Papel } from '../../core/auth/auth.models';
import { comPapel } from '../../core/auth/auth.testing';
import { FeedbackService } from '../../core/feedback/feedback.service';
import { PROVIDE_PAGINACAO } from '../../core/i18n/paginator-pt';
import { Cobrancas } from './cobrancas';

describe('Cobrancas: emissao no Asaas', () => {
  function montar(papel: Papel, confirma: boolean, previa?: object) {
    const feedback = { confirmar: vi.fn().mockResolvedValue(confirma), sucesso: vi.fn(), erro: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        PROVIDE_PAGINACAO,
        comPapel(papel),
        { provide: FeedbackService, useValue: feedback },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(Cobrancas);
    fixture.detectChanges();
    if (previa) http.expectOne((r) => r.url === '/api/v1/cobrancas/previa').flush({ competencia: mesAtual(), ...previa });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const botao = () => [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Emitir no Asaas'));
    return { http, fixture, botao, feedback };
  }
  const PREVIA = { ambiente: 'SANDBOX', novas: 3, total: 450, jaEmitidas: 0 };
  const emissao = (r: { url: string }) => r.url === '/api/v1/cobrancas/emitir';

  it('so emite depois de confirmar, e avisa que e ambiente de testes', async () => {
    const { http, fixture, botao, feedback } = montar('ADMIN', true, PREVIA);
    botao()!.click();
    await fixture.whenStable();
    expect(feedback.confirmar.mock.calls[0][0].mensagem).toContain('ambiente de testes');
    expect(http.expectOne(emissao).request.params.get('mes')).toBe(mesAtual());
  });

  it('desistir na confirmacao nao emite nada', async () => {
    const { http, fixture, botao } = montar('ADMIN', false, PREVIA);
    botao()!.click();
    await fixture.whenStable();
    http.expectNone(emissao);
  });

  it('nao oferece sem conta conectada nem para o financeiro', () => {
    expect(montar('ADMIN', true, { ...PREVIA, ambiente: null }).botao()).toBeUndefined();
    TestBed.resetTestingModule();
    const f = montar('FINANCEIRO', true);
    f.http.expectNone((r) => r.url === '/api/v1/cobrancas/previa');
    expect(f.botao()).toBeUndefined();
  });
});
