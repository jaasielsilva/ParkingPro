import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { routes } from '../../../app.routes';
import { comPapel } from '../../../core/auth/auth.testing';
import { Acessos } from './acessos';

describe('Perfis e acessos', () => {
  it('mostra cada acao com icone e texto por perfil, agrupada por modulo', () => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), comPapel('ADMIN')],
    });
    const fixture = TestBed.createComponent(Acessos);
    fixture.detectChanges();
    const sim = { permitido: true, restricao: null };
    const nao = { permitido: false, restricao: null };
    TestBed.inject(HttpTestingController)
      .expectOne('/api/v1/admin/matriz-acesso')
      .flush({
        perfis: [{ papel: 'USER', rotulo: 'Operador', resumo: 'Trabalha no pátio.', faz: ['vagas'], naoFaz: ['cobranças'] }],
        linhas: [
          { modulo: 'Clientes', acao: 'Ver a lista', administrador: sim, financeiro: sim, operador: { permitido: true, restricao: 'documento mascarado' } },
          { modulo: 'Clientes', acao: 'Cadastrar', administrador: sim, financeiro: sim, operador: nao },
          { modulo: 'Auditoria', acao: 'Consultar', administrador: sim, financeiro: nao, operador: nao },
        ],
      });
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelectorAll('table').length).toBe(2);
    const linhas = el.querySelectorAll('tbody tr');
    const operador = linhas[0].querySelector('[data-label="Operador"]')!;
    expect(operador.querySelector('mat-icon')?.textContent).toBe('check_circle');
    expect(operador.textContent).toContain('Pode');
    expect(operador.textContent).toContain('documento mascarado');
    expect(linhas[1].querySelector('[data-label="Operador"]')?.textContent).toContain('Não pode');
  });

  it('as telas de acesso tem guarda de administrador', () => {
    const filhas = routes.find((r) => r.children)!.children!;
    for (const p of ['configuracoes/acessos', 'configuracoes/revisao-acessos']) {
      const rota = filhas.find((r) => r.path === p);
      expect(rota?.loadComponent, p).toBeDefined();
      expect(rota?.canActivate, p).toEqual(filhas.find((r) => r.path === 'configuracoes/equipe')?.canActivate);
    }
  });
});
