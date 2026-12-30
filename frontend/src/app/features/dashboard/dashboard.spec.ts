import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { comPapel } from '../../core/auth/auth.testing';
import { FeedbackService } from '../../core/feedback/feedback.service';
import { Dashboard } from './dashboard';

const DADOS = {
  mes: '2026-12',
  vagas: { total: 200, ocupadas: 156, livres: 44, reservadas: 0, ocupacaoPercentual: 78 },
  cobrancas: { recebido: 177000, aLiberar: 0, aReceber: 900, aVencer: 600, vencido: 300, quantidade: 9, vencidas: 2 },
  recebido: { valor: 177000, mesAnterior: 163000, variacaoPercentual: 8.6 },
  reconciliacao: { baixadosHoje: 12, valorBaixadoHoje: 24600, aguardandoConferencia: 2 },
  ultimosPagamentos: [{ id: 1, pagoEm: '2026-12-13T10:45:00Z', clienteNome: 'Maria Silva', valor: 150, status: 'CONFIRMADO' }],
  recebimentoDiario: [{ dia: '2026-12-13', recebido: 177000, pendente: 0 }],
  porEmpresa: [{ empresaId: 1, nome: 'Estacionamento Centro', recebido: 62500, percentual: 35 }],
};

describe('Dashboard', () => {
  it('gestao: mostra o dinheiro do mes, o que conferir e as vencidas de qualquer mes', () => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), comPapel('FINANCEIRO')],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(Dashboard);
    fixture.detectChanges();

    http.expectOne((r) => r.url === '/api/v1/dashboard' && r.params.get('mes') !== null).flush(DADOS);
    const vencidas = http.expectOne((r) => r.url === '/api/v1/mensalidades');
    expect(vencidas.request.params.get('mes')).toBe('todos');
    expect(vencidas.request.params.get('situacao')).toBe('VENCIDAS');
    vencidas.flush({
      content: [{ id: 4, clienteNome: 'Joao Lima', valor: 150, vencimento: '2026-10-05', status: 'ABERTA', vencida: true }],
      totalElements: 7,
    });
    fixture.detectChanges();

    const texto = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(texto).toContain('2 pagamentos para conferir');
    expect(texto).toContain('Vencido (2)');
    expect(texto).toContain('Precisam de atenção (7)');
    expect(texto).toContain('Joao Lima');
    expect(texto).toContain('78%');
    http.verify();
  });

  it('operador: sem valores, desenha so o primeiro patio em setores de 36 vagas', () => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), comPapel('USER')],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(Dashboard);
    fixture.detectChanges();
    const vaga = (id: number, empresaId: number, status: string) => ({ id, empresaId, codigo: 'V' + id, status });
    const centro = Array.from({ length: 40 }, (_, i) => vaga(i + 1, 1, i < 30 ? 'OCUPADA' : 'LIVRE'));

    http.expectOne((r) => r.url === '/api/v1/dashboard').flush({ ...DADOS, cobrancas: null, recebido: null, reconciliacao: null, ultimosPagamentos: [], porEmpresa: [] });
    http.expectOne('/api/v1/vagas').flush({ resumo: {}, vagas: centro });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).not.toContain('R$');
    expect(el.querySelector('app-patio-mapa select')).toBeNull();
    expect(el.querySelectorAll('app-patio-mapa .vaga').length).toBe(36);
    expect(el.textContent).toContain('Setor 1 de 2');

    el.querySelector<HTMLButtonElement>('[aria-label="Próximo setor"]')!.click();
    fixture.detectChanges();
    expect(el.querySelectorAll('app-patio-mapa .vaga').length).toBe(4);
  });

  it('mostra erro amigavel quando a API falha', () => {
    const feedback = { erro: vi.fn(), sucesso: vi.fn() };
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), comPapel('USER'), { provide: FeedbackService, useValue: feedback }],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(Dashboard);
    fixture.detectChanges();

    http.expectOne((r) => r.url === '/api/v1/dashboard').flush({ message: 'x' }, { status: 500, statusText: 'err' });
    http.expectOne('/api/v1/vagas').flush({}, { status: 500, statusText: 'err' });
    fixture.detectChanges();

    expect(feedback.erro).toHaveBeenCalledWith('x');
  });
});
