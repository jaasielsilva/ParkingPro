import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { AuthService } from '../auth/auth.service';
import { APP_CONFIG } from '../config/app-config';

export interface Notificacao {
  id: number;
  titulo: string;
  mensagem: string;
  /** Endereco dentro do app (ex.: /cobrancas/pagamentos). */
  link: string | null;
  criadoEm: string;
}

const INTERVALO_MS = 30_000;
const URL_API = `${APP_CONFIG.apiBase}/notificacoes`;

/** Avisos nao lidos do usuario. O Shell liga a consulta; o sino de cada tela so mostra o que esta aqui. */
@Injectable({ providedIn: 'root' })
export class NotificacoesService {
  private readonly http = inject(HttpClient);
  private readonly auth = inject(AuthService);
  /** Ids da ultima consulta: so o que chega com a tela aberta balanca o sino. */
  private conhecidos: Set<number> | null = null;

  readonly avisos = signal<Notificacao[]>([]);
  readonly total = computed(() => this.avisos().length);
  /** Quantas chegaram na ultima consulta. */
  readonly novas = signal(0);

  /** Comeca a consultar e devolve a funcao que para. */
  iniciar(): () => void {
    this.avisos.set([]);
    this.novas.set(0);
    this.conhecidos = null;
    this.verificar();
    const timer = setInterval(() => {
      // Aba escondida nao consulta: poupa o servidor e a bateria.
      if (!document.hidden) this.verificar();
    }, INTERVALO_MS);
    const aoVoltar = () => {
      if (!document.hidden) this.verificar();
    };
    document.addEventListener('visibilitychange', aoVoltar);
    return () => {
      clearInterval(timer);
      document.removeEventListener('visibilitychange', aoVoltar);
    };
  }

  marcarLidas(ids: number[]): void {
    if (!ids.length) return;
    this.avisos.update((l) => l.filter((a) => !ids.includes(a.id)));
    // Se falhar, a proxima consulta traz os avisos de volta.
    this.http.post(`${URL_API}/lidas`, { ids }).subscribe({ error: () => undefined });
  }

  private verificar(): void {
    if (!this.auth.hasSession()) return;
    this.http.get<Notificacao[]>(URL_API).subscribe({
      next: (lista) => {
        const antes = this.conhecidos;
        this.conhecidos = new Set(lista.map((a) => a.id));
        this.avisos.set(lista);
        this.novas.set(antes ? lista.filter((a) => !antes.has(a.id)).length : 0);
      },
      error: () => undefined, // sem aviso na tela: a consulta se repete sozinha
    });
  }
}
