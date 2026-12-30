import { Component, computed, inject, output } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { MatMenuModule } from '@angular/material/menu';
import { RouterLink, RouterLinkActive } from '@angular/router';
import { PAPEL_ROTULO } from '../../core/auth/auth.models';
import { AuthService } from '../../core/auth/auth.service';
import { APP_CONFIG } from '../../core/config/app-config';
import { InstalarAppService } from '../../core/pwa/instalar-app.service';
import { NAV_ITEMS } from '../../core/navigation/nav-items';

@Component({
  selector: 'app-sidebar',
  imports: [MatIconModule, MatMenuModule, RouterLink, RouterLinkActive],
  templateUrl: './sidebar.html',
  styleUrl: './sidebar.scss',
})
export class Sidebar {
  protected readonly auth = inject(AuthService);
  protected readonly instalar = inject(InstalarAppService);
  protected readonly nome = APP_CONFIG.name;
  protected readonly tagline = APP_CONFIG.tagline;

  /** Itens visiveis para o papel do usuario atual (apenas conveniencia de UX). */
  protected readonly items = computed(() => {
    const papel = this.auth.user()?.papel;
    return NAV_ITEMS.filter((i) => !i.roles || (papel !== undefined && i.roles.includes(papel)));
  });

  protected readonly papelRotulo = computed(() => PAPEL_ROTULO[this.auth.user()?.papel ?? 'USER']);

  protected readonly inicial = computed(() => this.auth.user()?.nome.trim().charAt(0).toUpperCase() || '?');

  readonly navigated = output<void>();
}
