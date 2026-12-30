import { DatePipe } from '@angular/common';
import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatIconModule } from '@angular/material/icon';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { RouterLink } from '@angular/router';
import { Subject, catchError, of, startWith, switchMap } from 'rxjs';
import { baixarArquivo, hoje, mensagemDeErro, mensagemDeErroDeArquivo } from '../../../core/api/format';
import { FiltroAuditoria, ParkingApi } from '../../../core/api/parking.api';
import { EventoAuditoria, ModuloAuditoria, Pessoa } from '../../../core/api/parking.models';
import { TAMANHO_PAGINA } from '../../../core/i18n/paginator-pt';
import { Feedback } from '../../../shared/feedback/feedback';
import { PageHeader } from '../../../shared/page-header/page-header';

/** Trilha de auditoria da conta (so ADMIN). Consultar e exportar tambem ficam registrados, pelo servidor. */
@Component({
  selector: 'app-auditoria',
  imports: [DatePipe, Feedback, MatIconModule, MatPaginatorModule, PageHeader, RouterLink],
  templateUrl: './auditoria.html',
  host: { class: 'pp-tela-lista' },
})
export class Auditoria implements OnInit {
  private readonly api = inject(ParkingApi);
  private readonly destroyRef = inject(DestroyRef);
  private readonly recarregar$ = new Subject<void>();

  protected readonly hoje = hoje();
  protected readonly modulos: { id: ModuloAuditoria; rotulo: string }[] = [
    { id: 'ACESSO', rotulo: 'Acesso e senha' },
    { id: 'EQUIPE', rotulo: 'Equipe e perfis' },
    { id: 'CLIENTES', rotulo: 'Clientes' },
    { id: 'ESTACIONAMENTOS', rotulo: 'Estacionamentos e vagas' },
    { id: 'COBRANCAS', rotulo: 'Cobranças' },
    { id: 'PAGAMENTOS', rotulo: 'Pagamentos' },
    { id: 'ATENDIMENTO', rotulo: 'Atendimento' },
    { id: 'RELATORIOS', rotulo: 'Relatórios' },
    { id: 'AUDITORIA', rotulo: 'Auditoria' },
    { id: 'SISTEMA', rotulo: 'Sistema' },
  ];

  protected readonly filtro = signal<FiltroAuditoria>({ de: '', ate: '', modulo: '', resultado: '' });
  protected readonly pessoas = signal<Pessoa[]>([]);
  protected readonly lista = signal<EventoAuditoria[]>([]);
  protected readonly total = signal(0);
  protected readonly pagina = signal(0);
  protected readonly tamanho = signal(TAMANHO_PAGINA);
  protected readonly carregando = signal(true);
  protected readonly exportando = signal(false);
  protected readonly erro = signal('');
  /** Evento mais novo da primeira pagina: as seguintes partem dele, senao as linhas escorregam (cada consulta gera uma). */
  private topo: number | undefined;

  ngOnInit(): void {
    this.api.equipe().subscribe({ next: (l) => this.pessoas.set(l), error: () => undefined });
    this.recarregar$
      .pipe(
        startWith(undefined),
        switchMap(() => {
          this.erro.set('');
          this.carregando.set(true);
          return this.api.auditoria({ ...this.filtro(), ateId: this.topo }, this.pagina(), this.tamanho()).pipe(
            catchError((e) => {
              this.erro.set(mensagemDeErro(e));
              return of(null);
            }),
          );
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe((p) => {
        this.carregando.set(false);
        if (!p) return;
        this.lista.set(p.content);
        this.total.set(p.totalElements);
        this.topo ??= p.content[0]?.id;
      });
  }

  protected filtrar(mudanca: FiltroAuditoria): void {
    this.filtro.update((f) => ({ ...f, ...mudanca }));
    this.topo = undefined;
    this.pagina.set(0);
    this.recarregar$.next();
  }

  protected mudarPagina(e: PageEvent): void {
    this.pagina.set(e.pageIndex);
    this.tamanho.set(e.pageSize);
    this.recarregar$.next();
  }

  protected exportar(): void {
    this.erro.set('');
    this.exportando.set(true);
    this.api.auditoriaCsv(this.filtro()).subscribe({
      next: (arquivo) => {
        this.exportando.set(false);
        baixarArquivo(`auditoria-${this.hoje}.csv`, arquivo);
      },
      error: async (e) => {
        this.exportando.set(false);
        this.erro.set(await mensagemDeErroDeArquivo(e));
      },
    });
  }
}
