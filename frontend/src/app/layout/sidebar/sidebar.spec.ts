import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Papel } from '../../core/auth/auth.models';
import { comPapel } from '../../core/auth/auth.testing';
import { Sidebar } from './sidebar';

describe('Sidebar', () => {
  function montar(papel: Papel) {
    TestBed.configureTestingModule({ providers: [provideRouter([]), comPapel(papel)] });
    const fixture = TestBed.createComponent(Sidebar);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    el.querySelector<HTMLButtonElement>('.conta')!.click();
    fixture.detectChanges();
    const menu = [...document.querySelectorAll('.mat-mdc-menu-item')].map((i) => i.textContent ?? '');
    return { el, menu };
  }

  it('administrador ve os sete itens e o menu da conta com Equipe e Sair', () => {
    const { el, menu } = montar('ADMIN');
    expect(el.querySelectorAll('.side__item').length).toBe(7);
    expect(el.querySelector('.conta__inicial')!.textContent).toBe('A');
    expect(menu.some((t) => t.includes('Equipe'))).toBe(true);
    expect(menu.some((t) => t.includes('Sair'))).toBe(true);
    expect(document.querySelector('a.mat-mdc-menu-item[href="/configuracoes/seguranca"]')?.textContent).toContain('Senha e segurança');
  });

  it('operador nao ve dinheiro nem equipe', () => {
    const { el, menu } = montar('USER');
    expect(el.textContent).not.toContain('Cobranças');
    expect(el.textContent).not.toContain('Relatórios');
    expect(menu.some((t) => t.includes('Equipe'))).toBe(false);
  });
});
