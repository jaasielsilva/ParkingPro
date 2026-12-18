import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { PROVIDE_PAGINACAO } from '../../core/i18n/paginator-pt';
import { Clientes } from './clientes';

describe('Clientes', () => {
  it('pede 20 por pagina, avanca no servidor e volta para a primeira ao buscar', async () => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), PROVIDE_PAGINACAO],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(Clientes);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const pedido = () => http.expectOne((r) => r.url === '/api/v1/clientes');
    const resposta = { content: [], page: 0, size: 20, totalElements: 45, totalPages: 3 };

    http.expectOne('/api/v1/empresas').flush([]);
    const primeiro = pedido();
    expect(primeiro.request.params.get('page')).toBe('0');
    expect(primeiro.request.params.get('size')).toBe('20');
    primeiro.flush(resposta);
    fixture.detectChanges();
    expect(el.textContent).toContain('1 – 20 de 45');

    el.querySelector<HTMLButtonElement>('[aria-label="Próxima página"]')!.click();
    const segundo = pedido();
    expect(segundo.request.params.get('page')).toBe('1');
    segundo.flush(resposta);

    const busca = el.querySelector<HTMLInputElement>('input[type=search]')!;
    busca.value = 'maria';
    busca.dispatchEvent(new Event('input'));
    await vi.advanceTimersByTimeAsync(300);
    const filtrado = pedido();
    expect(filtrado.request.params.get('page')).toBe('0');
    expect(filtrado.request.params.get('busca')).toBe('maria');
    filtrado.flush(resposta);
    vi.useRealTimers();
  });
});
