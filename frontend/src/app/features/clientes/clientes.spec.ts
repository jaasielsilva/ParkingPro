import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { comPapel } from '../../core/auth/auth.testing';
import { PROVIDE_PAGINACAO } from '../../core/i18n/paginator-pt';
import { Clientes } from './clientes';

describe('Clientes', () => {
  it('pede 20 por pagina, avanca no servidor e volta para a primeira ao buscar', async () => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), PROVIDE_PAGINACAO, comPapel('USER')],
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
    // Paginacao no pe da tela (styles.scss): so funciona com esta estrutura.
    expect(el.classList).toContain('pp-tela-lista');
    expect(el.querySelector(':scope > .pp-lista > mat-paginator')).toBeTruthy();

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
    filtrado.flush({ ...resposta, content: [{ id: 9, empresaId: 1, nome: 'Maria', documento: '***.456.789-**', vencidas: 2 }] });
    fixture.detectChanges();
    expect(el.textContent).toContain('2 vencidas');
    // Operador ve a lista mascarada, sem link para a ficha completa.
    expect(el.querySelector('a[href="/clientes/9"]')).toBeNull();
    vi.useRealTimers();
  });
});
