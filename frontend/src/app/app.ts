import { Component, inject } from '@angular/core';
import { RouterOutlet } from '@angular/router';
import { InstalarAppService } from './core/pwa/instalar-app.service';
import { ThemeService } from './core/theme/theme.service';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet],
  template: '<router-outlet />',
})
export class App {
  // Instancia o servico cedo para aplicar o tema salvo antes da primeira tela.
  private readonly theme = inject(ThemeService);
  // Idem: o navegador oferece a instalacao logo na abertura, antes de o menu existir.
  private readonly instalar = inject(InstalarAppService);
}
