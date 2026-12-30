import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Provider } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { comPapel } from '../../core/auth/auth.testing';
import { FeedbackService } from '../../core/feedback/feedback.service';
import { MapaVagas } from './mapa-vagas';

// 25 vagas, fora de ordem: a primeira livre, as demais ocupadas.
const VAGAS = Array.from({ length: 25 }, (_, i) => ({
  id: i + 1,
  empresaId: 1,
  codigo: `V${String(i + 1).padStart(3, '0')}`,
  status: i === 0 ? 'LIVRE' : 'OCUPADA',
  clienteId: i === 1 ? 5 : null,
  clienteNome: i === 1 ? 'Maria Silva' : null,
})).reverse();

describe('MapaVagas', () => {
  function montar(extra: Provider[] = []) {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), ...extra],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(MapaVagas);
    fixture.componentRef.setInput('id', '1');
    fixture.detectChanges();
    http.expectOne('/api/v1/empresas').flush([{ id: 1, nome: 'Centro', cnpj: null, ativa: true }]);
    http
      .expectOne((r) => r.url === '/api/v1/vagas')
      .flush({ resumo: { total: 25, livres: 1, ocupadas: 24, reservadas: 0 }, vagas: VAGAS });
    fixture.detectChanges();
    return { fixture, http, el: fixture.nativeElement as HTMLElement };
  }

  it('organiza as vagas em blocos de 20, em ordem de codigo', () => {
    const { el } = montar();
    const blocos = el.querySelectorAll('.bloco');

    expect(blocos.length).toBe(2);
    expect(blocos[0].textContent).toContain('V001 a V020');
    expect(blocos[0].textContent).toContain('1 livre');
    expect(blocos[1].querySelectorAll('.vaga').length).toBe(5);
    expect(el.textContent).toContain('Ocupação 96%');
  });

  it('esmaece o que nao corresponde ao filtro, sem remover vagas', () => {
    const { fixture, el } = montar();

    const livres = Array.from(el.querySelectorAll<HTMLButtonElement>('.pp-chip'))[1];
    livres.click();
    fixture.detectChanges();

    expect(el.querySelectorAll('.vaga').length).toBe(25);
    expect(el.querySelectorAll('.vaga--apagada').length).toBe(24);
  });

  it('nao altera a vaga apenas com o clique: abre as opcoes', () => {
    const { fixture, http, el } = montar();

    el.querySelector<HTMLButtonElement>('.vaga')!.click();
    fixture.detectChanges();

    http.expectNone((r) => r.method === 'PATCH');
    const opcoes = document.querySelectorAll<HTMLButtonElement>('.mat-mdc-menu-item');
    expect(opcoes.length).toBe(4);

    opcoes[2].click();
    const req = http.expectOne('/api/v1/vagas/1/status');
    expect(req.request.body).toEqual({ status: 'RESERVADA', clienteId: null });
  });

  it('mostra o mensalista e o mantem ao mudar o status; liberar desfaz o vinculo', () => {
    const { fixture, http, el } = montar();
    const vaga = el.querySelectorAll<HTMLButtonElement>('.vaga')[1];
    expect(vaga.getAttribute('aria-label')).toBe('Vaga V002: ocupada · Maria Silva');

    vaga.click();
    fixture.detectChanges();
    const opcoes = document.querySelectorAll<HTMLButtonElement>('.mat-mdc-menu-item');
    opcoes[2].click();
    expect(http.expectOne('/api/v1/vagas/2/status').request.body).toEqual({ status: 'RESERVADA', clienteId: 5 });
    opcoes[0].click();
    expect(http.expectOne('/api/v1/vagas/2/status').request.body).toEqual({ status: 'LIVRE', clienteId: null });
  });

  it('administrador exclui vaga livre com motivo e restaura uma excluida', async () => {
    const { fixture, http, el } = montar([
      comPapel('ADMIN'),
      { provide: FeedbackService, useValue: { perguntar: vi.fn().mockResolvedValue('obra'), sucesso: vi.fn() } },
    ]);
    el.querySelector<HTMLButtonElement>('.vaga')!.click();
    fixture.detectChanges();
    const opcoes = document.querySelectorAll<HTMLButtonElement>('.mat-mdc-menu-item');
    expect(opcoes[4].textContent).toContain('Excluir vaga');
    opcoes[4].click();
    await fixture.whenStable();
    const req = http.expectOne((r) => r.method === 'DELETE' && r.url === '/api/v1/vagas/1');
    expect(req.request.body).toEqual({ motivo: 'obra' });

    const botao = (t: string) => [...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === t)!;
    botao('Mostrar').click();
    http
      .expectOne((r) => r.params.get('situacao') === 'EXCLUIDOS')
      .flush({ resumo: {}, vagas: [{ id: 7, empresaId: 1, codigo: 'V099', status: 'LIVRE', excluidoEm: '2026-12-01T12:00:00Z' }] });
    req.flush(null);
    fixture.detectChanges();
    botao('Restaurar').click();
    http.expectOne('/api/v1/vagas/7/restaurar');
  });
});
