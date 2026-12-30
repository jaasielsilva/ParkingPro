import { Injectable, signal } from '@angular/core';

/** Evento do Chrome/Edge quando o site pode virar aplicativo (nao existe no Safari nem no Firefox). */
interface PedidoDeInstalacao extends Event {
  prompt(): Promise<unknown>;
}

@Injectable({ providedIn: 'root' })
export class InstalarAppService {
  private pedido: PedidoDeInstalacao | null = null;
  readonly disponivel = signal(false);

  constructor() {
    window.addEventListener('beforeinstallprompt', (e) => {
      e.preventDefault();
      this.guardar(e as PedidoDeInstalacao);
    });
    window.addEventListener('appinstalled', () => this.guardar(null));
  }

  instalar(): void {
    // O navegador so aceita usar cada pedido uma vez.
    void this.pedido?.prompt();
    this.guardar(null);
  }

  private guardar(pedido: PedidoDeInstalacao | null): void {
    this.pedido = pedido;
    this.disponivel.set(pedido !== null);
  }
}
