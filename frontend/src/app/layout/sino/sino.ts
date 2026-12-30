import { CdkTrapFocus } from '@angular/cdk/a11y';
import { CdkConnectedOverlay, CdkOverlayOrigin, ConnectedPosition } from '@angular/cdk/overlay';
import { Component, computed, inject, signal } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { Router } from '@angular/router';
import { Notificacao, NotificacoesService } from '../../core/notificacoes/notificacoes.service';

const ICONES: [string, string][] = [
  ['/cobrancas/pagamentos', 'rule'],
  ['/cobrancas', 'payments'],
  ['/atendimento', 'support_agent'],
];

/** Sino do topo: quantas notificacoes nao lidas existem e, ao clicar, a lista delas. */
@Component({
  selector: 'app-sino',
  imports: [CdkConnectedOverlay, CdkOverlayOrigin, CdkTrapFocus, MatIconModule],
  templateUrl: './sino.html',
  styleUrl: './sino.scss',
})
export class Sino {
  private readonly router = inject(Router);
  protected readonly notificacoes = inject(NotificacoesService);

  protected readonly aberto = signal(false);
  protected readonly posicoes: ConnectedPosition[] = [
    { originX: 'end', originY: 'bottom', overlayX: 'end', overlayY: 'top', offsetY: 8 },
    { originX: 'center', originY: 'bottom', overlayX: 'center', overlayY: 'top', offsetY: 8 },
  ];
  protected readonly numero = computed(() => (this.notificacoes.total() > 99 ? '99+' : this.notificacoes.total()));
  protected readonly resumo = computed(() => {
    const n = this.notificacoes.total();
    return n === 0 ? 'nenhuma nova' : `${n} ${n === 1 ? 'não lida' : 'não lidas'}`;
  });
  protected readonly status = computed(() => {
    const n = this.notificacoes.novas();
    return n === 0 ? '' : n === 1 ? 'Uma notificação nova' : `${n} notificações novas`;
  });

  protected icone(a: Notificacao): string {
    return ICONES.find(([rota]) => a.link?.startsWith(rota))?.[1] ?? 'notifications';
  }

  protected quando(data: string): string {
    const min = Math.floor((Date.now() - new Date(data).getTime()) / 60_000);
    if (Number.isNaN(min)) return '';
    if (min < 1) return 'agora';
    if (min < 60) return `há ${min} min`;
    const horas = Math.floor(min / 60);
    if (horas < 24) return `há ${horas} h`;
    const dias = Math.floor(horas / 24);
    return dias === 1 ? 'há 1 dia' : `há ${dias} dias`;
  }

  protected abrir(a: Notificacao): void {
    this.aberto.set(false);
    this.notificacoes.marcarLidas([a.id]);
    // So enderecos do proprio app.
    if (a.link?.startsWith('/') && !a.link.startsWith('//')) void this.router.navigateByUrl(a.link);
  }

  protected lerTodas(): void {
    this.notificacoes.marcarLidas(this.notificacoes.avisos().map((a) => a.id));
  }
}
