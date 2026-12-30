import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { routes } from '../../../app.routes';
import { FeedbackService } from '../../../core/feedback/feedback.service';
import { PROVIDE_PAGINACAO } from '../../../core/i18n/paginator-pt';
import { Auditoria } from './auditoria';

const EVENTO = {
  id: 90,
  ocorridoEm: '2026-12-10T12:00:00Z',
  tipo: 'ACESSO_NEGADO',
  rotulo: 'Acesso negado',
  modulo: 'ACESSO',
  moduloRotulo: 'Acesso e senha',
  resultado: 'FALHA',
  usuarioId: 2,
  usuarioNome: 'Ana',
  detalhe: 'GET /api/v1/mensalidades',
};

describe('Auditoria', () => {
  function montar() {
    const erro = vi.fn();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        PROVIDE_PAGINACAO,
        { provide: FeedbackService, useValue: { erro } },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(Auditoria);
    fixture.detectChanges();
    http.expectOne('/api/v1/admin/equipe').flush([{ id: 2, nome: 'Ana' }]);
    const el = fixture.nativeElement as HTMLElement;
    const pedido = () => http.expectOne((r) => r.url === '/api/v1/admin/auditoria');
    return { http, fixture, el, pedido, erro };
  }
  const resposta = { content: [EVENTO], page: 0, size: 20, totalElements: 45, totalPages: 3 };

  it('a rota exige administrador', () => {
    const rota = routes.find((r) => r.children)!.children!.find((r) => r.path === 'configuracoes/auditoria');
    expect(rota?.canActivate?.length).toBe(1);
  });

  it('mostra o evento, pagina a partir do mesmo topo e volta ao comeco ao filtrar', () => {
    const { fixture, el, pedido } = montar();
    const primeiro = pedido();
    expect(primeiro.request.params.keys().sort()).toEqual(['page', 'size']);
    primeiro.flush(resposta);
    fixture.detectChanges();
    expect(el.textContent).toContain('Ana');
    expect(el.textContent).toContain('GET /api/v1/mensalidades');
    expect(el.textContent).toContain('Negado');
    expect(el.classList).toContain('pp-tela-lista');
    expect(el.querySelector(':scope > .pp-lista > mat-paginator')).toBeTruthy();

    el.querySelector<HTMLButtonElement>('[aria-label="Próxima página"]')!.click();
    const segundo = pedido();
    expect(segundo.request.params.get('page')).toBe('1');
    expect(segundo.request.params.get('ateId')).toBe('90');
    segundo.flush(resposta);

    const modulo = el.querySelector<HTMLSelectElement>('[aria-label="Módulo"]')!;
    modulo.value = 'CLIENTES';
    modulo.dispatchEvent(new Event('change'));
    const filtrado = pedido();
    expect(filtrado.request.params.get('modulo')).toBe('CLIENTES');
    expect(filtrado.request.params.get('page')).toBe('0');
    expect(filtrado.request.params.has('ateId')).toBe(false);
  });

  it('exportacao recusada mostra a explicacao do servidor', async () => {
    const { http, fixture, el, pedido, erro } = montar();
    pedido().flush(resposta);
    fixture.detectChanges();
    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Exportar CSV'))!.click();
    http
      .expectOne((r) => r.url === '/api/v1/admin/auditoria.csv')
      .flush(new Blob(['{"message":"Escolha um periodo menor"}']), { status: 400, statusText: 'Bad Request' });
    await vi.waitFor(() => {
      fixture.detectChanges();
      expect(erro).toHaveBeenCalledWith('Escolha um periodo menor');
    });
  });
});
