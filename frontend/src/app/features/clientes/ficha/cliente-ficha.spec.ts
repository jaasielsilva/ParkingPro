import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Papel } from '../../../core/auth/auth.models';
import { comPapel } from '../../../core/auth/auth.testing';
import { FeedbackService } from '../../../core/feedback/feedback.service';
import { ClienteFichaPage } from './cliente-ficha';

const FICHA = {
  id: 9,
  empresaId: 1,
  nome: 'Maria Silva',
  documento: '12345678909',
  placa: null,
  telefone: '11988887777',
  email: null,
  valorMensalidade: 150,
  diaVencimento: 5,
  ativo: true,
};

describe('ClienteFicha', () => {
  function montar(papel: Papel, confirma = true, ficha: object = FICHA, motivo: string | null = null) {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        comPapel(papel),
        { provide: FeedbackService, useValue: { confirmar: vi.fn().mockResolvedValue(confirma), perguntar: vi.fn().mockResolvedValue(motivo), sucesso: vi.fn() } },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(ClienteFichaPage);
    fixture.componentRef.setInput('id', '9');
    fixture.detectChanges();
    http.expectOne('/api/v1/empresas').flush([{ id: 1, nome: 'Centro' }]);
    http.expectOne('/api/v1/clientes/9').flush(ficha);
    http.expectOne('/api/v1/mensalidades/cliente/9').flush([]);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const botao = (t: string) => [...el.querySelectorAll('button')].find((b) => b.textContent?.includes(t));
    return { http, fixture, el, botao };
  }

  it('mostra os dados e salva pelo formulario, travando o botao enquanto envia', () => {
    const { http, fixture, el, botao } = montar('FINANCEIRO');
    expect(el.querySelector<HTMLInputElement>('[formControlName=documento]')!.value).toBe('123.456.789-09');
    botao('Salvar')!.click();
    fixture.detectChanges();
    expect(botao('Salvar')!.disabled).toBe(true);
    const req = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/v1/clientes/9');
    expect(req.request.body.telefone).toBe('11988887777');
  });

  it('privacidade aparece so para o administrador', () => {
    expect(montar('FINANCEIRO').botao('Eliminar contatos')).toBeUndefined();
    TestBed.resetTestingModule();
    expect(montar('ADMIN').botao('Eliminar contatos')).toBeDefined();
  });

  it('eliminar contatos pede confirmacao: cancelar nao chama a API', async () => {
    const { http, fixture, botao } = montar('ADMIN', false);
    botao('Eliminar contatos')!.click();
    await fixture.whenStable();
    http.expectNone('/api/v1/clientes/9/eliminar-contatos');
  });

  it('excluir: so o administrador, com motivo no corpo; cancelar nao chama a API', async () => {
    expect(montar('FINANCEIRO').botao('Excluir cliente')).toBeUndefined();
    TestBed.resetTestingModule();
    const cancelou = montar('ADMIN');
    cancelou.botao('Excluir cliente')!.click();
    await cancelou.fixture.whenStable();
    cancelou.http.expectNone((r) => r.method === 'DELETE');
    TestBed.resetTestingModule();
    const { http, fixture, botao } = montar('ADMIN', true, FICHA, ' duplicado ');
    botao('Excluir cliente')!.click();
    await fixture.whenStable();
    const req = http.expectOne((r) => r.method === 'DELETE' && r.url === '/api/v1/clientes/9');
    expect(req.request.body).toEqual({ motivo: 'duplicado' });
  });

  it('cliente excluido: mostra o motivo, esconde o formulario e permite restaurar', () => {
    const { http, fixture, el, botao } = montar('ADMIN', true, { ...FICHA, excluidoEm: '2026-12-01T12:00:00Z', exclusaoMotivo: 'duplicado' });
    expect(el.textContent).toContain('duplicado');
    expect(el.querySelector('form')).toBeNull();
    expect(botao('Excluir cliente')).toBeUndefined();
    botao('Restaurar')!.click();
    http.expectOne('/api/v1/clientes/9/restaurar').flush(FICHA);
    fixture.detectChanges();
    expect(el.querySelector('form')).toBeTruthy();
  });
});
