import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../../core/auth/auth.service';
import { FeedbackService } from '../../../core/feedback/feedback.service';
import { RecebimentoPage } from './recebimento';

const CONTA = {
  ambiente: 'SANDBOX', situacao: 'CONECTADA', nome: 'Empresa de Teste', chaveFinal: 'ab12', empresaId: null, multa: 2, juros: 1,
  avisos: 'LIGADOS', ultimoAvisoEm: null, verificadaEm: null,
};

describe('RecebimentoPage', () => {
  function montar(resposta: object, mfaAtivo = true) {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { user: () => ({ mfaAtivo }) } },
        { provide: FeedbackService, useValue: { confirmar: vi.fn().mockResolvedValue(true), sucesso: vi.fn() } },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(RecebimentoPage);
    fixture.detectChanges();
    http.expectOne('/api/v1/recebimento/conta').flush(resposta);
    http.expectOne('/api/v1/empresas').flush([]);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const botao = (texto: string) => [...el.querySelectorAll('button')].find((b) => b.textContent?.includes(texto));
    return { http, fixture, el, botao };
  }

  it('sem duas etapas, manda ligar antes e nao mostra o campo da chave', () => {
    const { el } = montar({ disponivel: true, producaoLiberada: false, conta: null }, false);
    expect(el.querySelector('input[formControlName=chave]')).toBeNull();
    expect(el.querySelector('a[href="/configuracoes/seguranca"]')).toBeTruthy();
  });

  it('conecta, limpa a chave da tela e mostra so o final dela', () => {
    const { http, fixture, el, botao } = montar({ disponivel: true, producaoLiberada: false, conta: null });
    const [chave, codigo] = el.querySelectorAll<HTMLInputElement>('form input');
    expect(chave.type).toBe('password');
    chave.value = ' $aact_hmlg_teste ';
    chave.dispatchEvent(new Event('input'));
    codigo.value = '123456';
    codigo.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    botao('Conectar')!.click();
    const req = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/v1/recebimento/conta');
    expect(req.request.body).toEqual({ chave: '$aact_hmlg_teste', codigo: '123456' });
    req.flush({ disponivel: true, producaoLiberada: false, conta: CONTA });
    fixture.detectChanges();
    expect(el.querySelector('input[formControlName=chave]')).toBeNull();
    expect(el.textContent).toContain('termina em ab12');
    expect(el.textContent).toContain('nenhum cliente é cobrado de verdade');
    botao('Trocar a chave')!.click();
    fixture.detectChanges();
    expect(el.querySelector<HTMLInputElement>('input[formControlName=chave]')!.value).toBe('');
  });

  it('servidor sem a chave de cifra: explica e nao oferece conexao', () => {
    const { el } = montar({ disponivel: false, producaoLiberada: false, conta: null });
    expect(el.textContent).toContain('ASAAS_ENCRYPTION_KEY');
    expect(el.querySelector('form')).toBeNull();
  });

  it('nao salva multa acima do teto', () => {
    const { fixture, el, botao } = montar({ disponivel: true, producaoLiberada: false, conta: CONTA });
    const multa = el.querySelector<HTMLInputElement>('input[formControlName=multa]')!;
    multa.value = '5';
    multa.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(botao('Salvar opções')!.disabled).toBe(true);
  });
});
