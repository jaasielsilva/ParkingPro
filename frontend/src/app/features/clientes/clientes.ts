import { CurrencyPipe, DatePipe } from '@angular/common';
import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatIconModule } from '@angular/material/icon';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { RouterLink } from '@angular/router';
import { Subject, catchError, debounceTime, of, startWith, switchMap } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { mensagemDeErro } from '../../core/api/format';
import { ParkingApi } from '../../core/api/parking.api';
import { ClienteResumo, Empresa, SituacaoRegistro } from '../../core/api/parking.models';
import { TAMANHO_PAGINA } from '../../core/i18n/paginator-pt';
import { FeedbackService } from '../../core/feedback/feedback.service';
import { PageHeader } from '../../shared/page-header/page-header';
import { Feedback } from '../../shared/feedback/feedback';

@Component({
  selector: 'app-clientes',
  imports: [Feedback, RouterLink, CurrencyPipe, DatePipe, MatIconModule, MatPaginatorModule, PageHeader],
  templateUrl: './clientes.html',
  host: { class: 'pp-tela-lista' },
})
export class Clientes implements OnInit {
  private readonly api = inject(ParkingApi);
  private readonly feedback = inject(FeedbackService);
  protected readonly isAdmin = inject(AuthService).isAdmin;
  /** So a gestao abre a ficha completa; o operador fica com a lista mascarada. */
  protected readonly isGestao = inject(AuthService).isGestao;
  private readonly destroyRef = inject(DestroyRef);
  /** Cada disparo cancela o anterior (switchMap): digitar rapido nunca mostra resposta velha. */
  private readonly recarregar$ = new Subject<void>();
  private readonly digitou$ = new Subject<string>();

  protected readonly lista = signal<ClienteResumo[]>([]);
  protected readonly empresas = signal<Empresa[]>([]);
  protected readonly busca = signal('');
  protected readonly total = signal(0);
  protected readonly pagina = signal(0);
  protected readonly tamanho = signal(TAMANHO_PAGINA);
  protected readonly empresaId = signal<number | undefined>(undefined);
  protected readonly situacao = signal<SituacaoRegistro | undefined>(undefined);
  protected readonly ocupado = signal(false);
  protected readonly carregando = signal(true);
  protected readonly erro = signal('');

  ngOnInit(): void {
    this.api.empresas().subscribe({ next: (e) => this.empresas.set(e), error: () => undefined });

    this.recarregar$
      .pipe(
        startWith(undefined),
        switchMap(() =>
          this.api.clientes(this.busca(), this.pagina(), this.tamanho(), this.empresaId(), this.situacao()).pipe(
            catchError((e) => {
              this.erro.set(mensagemDeErro(e));
              return of(null);
            }),
          ),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe((p) => {
        this.carregando.set(false);
        if (!p) return;
        this.lista.set(p.content);
        this.total.set(p.totalElements);
      });

    this.digitou$
      .pipe(debounceTime(300), takeUntilDestroyed(this.destroyRef))
      .subscribe((texto) => {
        this.busca.set(texto);
        this.pagina.set(0);
        this.recarregar$.next();
      });
  }

  protected buscar(texto: string): void {
    this.digitou$.next(texto);
  }

  protected escolherEmpresa(id: string): void {
    this.empresaId.set(id ? Number(id) : undefined);
    this.pagina.set(0);
    this.recarregar$.next();
  }

  protected escolherSituacao(s: SituacaoRegistro): void {
    this.situacao.set(s === 'EXCLUIDOS' ? s : undefined);
    this.pagina.set(0);
    this.recarregar$.next();
  }

  protected restaurar(c: ClienteResumo): void {
    this.erro.set('');
    this.ocupado.set(true);
    this.api.restaurarCliente(c.id).subscribe({
      next: () => {
        this.ocupado.set(false);
        void this.feedback.sucesso('Cliente restaurado');
        this.pagina.set(0);
        this.recarregar$.next();
      },
      error: (e) => {
        this.ocupado.set(false);
        this.erro.set(mensagemDeErro(e));
      },
    });
  }

  protected mudarPagina(e: PageEvent): void {
    this.pagina.set(e.pageIndex);
    this.tamanho.set(e.pageSize);
    this.recarregar$.next();
  }

  protected nomeEmpresa(id: number): string {
    return this.empresas().find((e) => e.id === id)?.nome ?? '—';
  }
}
