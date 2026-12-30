import { Component, computed, input } from '@angular/core';
import { IsActiveMatchOptions, RouterLink, RouterLinkActive } from '@angular/router';

interface Aba {
  rota: string;
  rotulo: string;
}

const GRUPOS: Record<'cobrancas', Aba[]> = {
  cobrancas: [
    { rota: '/cobrancas', rotulo: 'Mensalidades' },
    { rota: '/cobrancas/pagamentos', rotulo: 'Pagamentos e conferência' },
  ],
};

/** Subnavegacao de um item do menu. */
@Component({
  selector: 'app-abas',
  imports: [RouterLink, RouterLinkActive],
  template: `
    <nav class="pp-abas" aria-label="Seções">
      @for (a of abas(); track a.rota) {
        <a [routerLink]="a.rota" routerLinkActive="ativa" ariaCurrentWhenActive="page" [routerLinkActiveOptions]="ativa">{{
          a.rotulo
        }}</a>
      }
    </nav>
  `,
})
export class Abas {
  readonly grupo = input.required<keyof typeof GRUPOS>();
  /** O endereco pode trazer filtro (?situacao=...): a aba continua sendo a mesma. */
  protected readonly ativa: IsActiveMatchOptions = {
    paths: 'exact',
    queryParams: 'ignored',
    fragment: 'ignored',
    matrixParams: 'ignored',
  };
  protected readonly abas = computed(() => GRUPOS[this.grupo()]);
}
