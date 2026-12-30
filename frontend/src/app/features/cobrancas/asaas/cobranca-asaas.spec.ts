import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Papel } from '../../../core/auth/auth.models';
import { comPapel } from '../../../core/auth/auth.testing';
import { FeedbackService } from '../../../core/feedback/feedback.service';
import { CobrancaAsaasCartao } from './cobranca-asaas';

describe('CobrancaAsaasCartao', () => {
  const cobranca = (extra = {}) => ({
    id: 5, mensalidadeId: 9, status: 'ABERTA', numeroNoAsaas: 'pay_1', forma: 'UNDEFINED', valor: 150, valorPago: null,
    valorLiquido: null, vencimento: '2027-01-05', link: 'https://sandbox.asaas.com/i/1', linkEstorno: null,
    estornoMotivo: null, erro: null, atualizadaEm: null, ...extra,
  });

  function montar(papel: Papel, painel: object) {
    const feedback = { confirmar: vi.fn().mockResolvedValue(true), sucesso: vi.fn(), erro: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        comPapel(papel),
        { provide: FeedbackService, useValue: feedback },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(CobrancaAsaasCartao);
    fixture.componentRef.setInput('mensalidadeId', 9);
    fixture.detectChanges();
    const responder = (p: object) => {
      http.expectOne('/api/v1/cobrancas/mensalidade/9').flush(p);
      fixture.detectChanges();
    };
    responder(painel);
    const el = fixture.nativeElement as HTMLElement;
    const botao = (texto: string) => [...el.querySelectorAll('button')].find((b) => b.textContent?.includes(texto));
    return { http, fixture, el, botao, responder, feedback };
  }

  it('some quando nao ha conta conectada nem cobranca', () => {
    const { el } = montar('ADMIN', { podeEmitir: false, ambiente: null, cobranca: null });
    expect(el.textContent?.trim()).toBe('');
  });

  it('financeiro ve e copia, mas nao emite, cancela nem estorna', () => {
    const { botao } = montar('FINANCEIRO', { podeEmitir: false, ambiente: 'SANDBOX', cobranca: cobranca() });
    expect(botao('Copiar link')).toBeTruthy();
    expect(botao('Ver Pix')).toBeTruthy();
    expect(botao('Cancelar no Asaas')).toBeUndefined();
    TestBed.resetTestingModule();
    const paga = montar('FINANCEIRO', { podeEmitir: false, ambiente: 'SANDBOX', cobranca: cobranca({ status: 'RECEBIDA', valorPago: 150 }) });
    expect(paga.botao('Estornar')).toBeUndefined();
  });

  it('emite e acompanha a fila ate a cobranca ficar pronta', () => {
    vi.useFakeTimers();
    try {
      const { http, botao, responder, el, fixture } = montar('ADMIN', { podeEmitir: true, ambiente: 'SANDBOX', cobranca: null });
      botao('Emitir no Asaas')!.click();
      http.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/cobrancas/mensalidade/9').flush(cobranca({ status: 'PENDENTE' }));
      responder({ podeEmitir: false, ambiente: 'SANDBOX', cobranca: cobranca({ status: 'PENDENTE', link: null, numeroNoAsaas: null }) });
      expect(el.textContent).toContain('Sendo criada');
      vi.advanceTimersByTime(3000);
      responder({ podeEmitir: false, ambiente: 'SANDBOX', cobranca: cobranca() });
      expect(el.textContent).toContain('Aguardando pagamento');
      vi.advanceTimersByTime(60_000);
      http.expectNone('/api/v1/cobrancas/mensalidade/9'); // pronta: para de perguntar
      fixture.destroy();
    } finally {
      vi.useRealTimers();
    }
  });

  it('so estorna com motivo e codigo, e apaga o codigo quando o servidor recusa', () => {
    const { http, fixture, el, botao, responder, feedback } = montar('ADMIN', {
      podeEmitir: false, ambiente: 'SANDBOX', cobranca: cobranca({ status: 'RECEBIDA', valorPago: 150 }),
    });
    botao('Estornar')!.click();
    fixture.detectChanges();
    expect(botao('Confirmar estorno')!.disabled).toBe(true);
    const [motivo, codigo] = el.querySelectorAll<HTMLInputElement>('.estorno input');
    motivo.value = ' pago em dobro ';
    motivo.dispatchEvent(new Event('input'));
    codigo.value = '123456';
    codigo.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    botao('Confirmar estorno')!.click();
    const req = http.expectOne('/api/v1/cobrancas/5/estornar');
    expect(req.request.body).toEqual({ motivo: 'pago em dobro', codigo: '123456' });
    req.flush({ message: 'Código inválido' }, { status: 400, statusText: 'x' });
    responder({ podeEmitir: false, ambiente: 'SANDBOX', cobranca: cobranca({ status: 'RECEBIDA', valorPago: 150 }) });
    expect(feedback.erro).toHaveBeenCalledWith('Código inválido');
    expect(codigo.value).toBe('');
    expect(motivo.value).toBe(' pago em dobro ');
  });

  it('no boleto, avisa sobre o contato exigido, conforme o ambiente', () => {
    const abrir = (ambiente: string, forma: string) => {
      TestBed.resetTestingModule();
      const { el, fixture, botao } = montar('ADMIN', {
        podeEmitir: false, ambiente, cobranca: cobranca({ status: 'RECEBIDA', valorPago: 150, forma }),
      });
      botao('Estornar')!.click();
      fixture.detectChanges();
      return el.querySelector('.estorno')!.textContent;
    };
    expect(abrir('SANDBOX', 'BOLETO')).toContain('abra o cliente de teste no painel do Asaas');
    expect(abrir('PRODUCAO', 'BOLETO')).toContain('vamos enviar o celular e o e-mail');
    expect(abrir('PRODUCAO', 'PIX')).not.toContain('celular');
  });

  it('mostra o link do estorno em texto e com botao para abrir', () => {
    const link = 'https://sandbox.asaas.com/estorno/1';
    const { el } = montar('ADMIN', {
      podeEmitir: false, ambiente: 'SANDBOX', cobranca: cobranca({ status: 'ESTORNANDO', forma: 'BOLETO', linkEstorno: link }),
    });
    expect(el.querySelector<HTMLInputElement>('#link-estorno')!.value).toBe(link);
    expect(el.querySelector(`.link-estorno a[href="${link}"]`)).not.toBeNull();
  });
});
