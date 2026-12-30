import { Component, computed, inject, input } from '@angular/core';
import { IsActiveMatchOptions, RouterLink, RouterLinkActive } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';

interface Aba {
  rota: string;
  rotulo: string;
  soAdmin?: boolean;
}

const GRUPOS: Record<'cobrancas' | 'configuracoes', Aba[]> = {
  cobrancas: [
    { rota: '/cobrancas', rotulo: 'Mensalidades' },
    { rota: '/cobrancas/pagamentos', rotulo: 'Pagamentos e conferência' },
  ],
  configuracoes: [
    { rota: '/configuracoes', rotulo: 'Minha conta' },
    { rota: '/configuracoes/equipe', rotulo: 'Equipe', soAdmin: true },
    { rota: '/configuracoes/whatsapp', rotulo: 'WhatsApp', soAdmin: true },
  ],
};

/** Subnavegacao de um item do menu. Some quando sobra uma aba so. */
@Component({
  selector: 'app-abas',
  imports: [RouterLink, RouterLinkActive],
  template: `
    @if (abas().length > 1) {
      <nav class="pp-abas" aria-label="Seções">
        @for (a of abas(); track a.rota) {
          <a [routerLink]="a.rota" routerLinkActive="ativa" ariaCurrentWhenActive="page" [routerLinkActiveOptions]="ativa">{{
            a.rotulo
          }}</a>
        }
      </nav>
    }
  `,
})
export class Abas {
  private readonly auth = inject(AuthService);
  readonly grupo = input.required<keyof typeof GRUPOS>();
  /** O endereco pode trazer filtro (?situacao=...): a aba continua sendo a mesma. */
  protected readonly ativa: IsActiveMatchOptions = {
    paths: 'exact',
    queryParams: 'ignored',
    fragment: 'ignored',
    matrixParams: 'ignored',
  };
  protected readonly abas = computed(() => GRUPOS[this.grupo()].filter((a) => !a.soAdmin || this.auth.isAdmin()));
}
