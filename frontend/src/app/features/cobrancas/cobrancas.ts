import { CurrencyPipe, DatePipe } from '@angular/common';
import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatIconModule } from '@angular/material/icon';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { ActivatedRoute, ParamMap, RouterLink } from '@angular/router';
import { Subject, catchError, debounceTime, of, skip, startWith, switchMap, tap } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { situacaoCobranca } from '../../core/api/cobranca';
import { mensagemDeErro, mesAtual, nomeDoMes } from '../../core/api/format';
import { ParkingApi } from '../../core/api/parking.api';
import { Empresa, Mensalidade, PreviaEmissao, ResumoCobrancas, SituacaoMensalidade } from '../../core/api/parking.models';
import { FeedbackService } from '../../core/feedback/feedback.service';
import { TAMANHO_PAGINA } from '../../core/i18n/paginator-pt';
import { Abas } from '../../shared/abas/abas';
import { Feedback } from '../../shared/feedback/feedback';
import { PageHeader } from '../../shared/page-header/page-header';

const TODOS = 'todos';

/** Cobrancas de um mes (ou de todos): totais, busca, situacao e a emissao do mes com conferencia antes. */
@Component({
  selector: 'app-cobrancas',
  imports: [Abas, Feedback, CurrencyPipe, DatePipe, MatIconModule, MatPaginatorModule, PageHeader, RouterLink],
  templateUrl: './cobrancas.html',
  host: { class: 'pp-tela-lista' },
})
export class Cobrancas implements OnInit {
  private readonly api = inject(ParkingApi);
  private readonly feedback = inject(FeedbackService);
  private readonly rota = inject(ActivatedRoute);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly isAdmin = inject(AuthService).isAdmin;

  /** Cada disparo cancela o anterior (switchMap): trocar o filtro rapido nunca mostra resposta velha. */
  private readonly recarregar$ = new Subject<void>();
  private readonly digitou$ = new Subject<string>();

  protected readonly chips: { id: SituacaoMensalidade; rotulo: string }[] = [
    { id: 'TODAS', rotulo: 'Todas' },
    { id: 'VENCIDAS', rotulo: 'Vencidas' },
    { id: 'A_VENCER', rotulo: 'A vencer' },
    { id: 'PAGA', rotulo: 'Recebidas' },
    { id: 'CANCELADA', rotulo: 'Canceladas' },
  ];
  protected readonly mes = signal(mesAtual());
  protected readonly todosOsMeses = computed(() => this.mes() === TODOS);
  protected readonly nomeMes = computed(() => nomeDoMes(this.todosOsMeses() ? mesAtual() : this.mes()));
  protected readonly filtro = signal<SituacaoMensalidade>('TODAS');
  protected readonly busca = signal('');
  protected readonly empresaId = signal<number | undefined>(undefined);
  protected readonly empresas = signal<Empresa[]>([]);
  protected readonly lista = signal<Mensalidade[]>([]);
  protected readonly carregando = signal(true);
  protected readonly total = signal(0);
  protected readonly pagina = signal(0);
  protected readonly tamanho = signal(TAMANHO_PAGINA);
  /** Totais do mes inteiro, calculados no servidor: nao dependem da pagina nem do filtro. */
  protected readonly totais = signal<ResumoCobrancas | null>(null);
  protected readonly previa = signal<PreviaEmissao | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly erro = signal('');
  protected readonly situacao = situacaoCobranca;

  ngOnInit(): void {
    this.aplicarEndereco(this.rota.snapshot.queryParamMap);
    // O sino pode apontar para um filtro com esta tela ja aberta.
    this.rota.queryParamMap.pipe(skip(1), takeUntilDestroyed(this.destroyRef)).subscribe((q) => {
      this.aplicarEndereco(q);
      this.mudarMes(this.mes());
    });
    this.api.empresas().subscribe({ next: (e) => this.empresas.set(e), error: () => undefined });
    this.recarregar$
      .pipe(
        startWith(undefined),
        tap(() => this.carregando.set(true)),
        switchMap(() =>
          this.api
            .mensalidades(
              { mes: this.mes(), situacao: this.filtro(), empresaId: this.empresaId(), busca: this.busca() },
              this.pagina(),
              this.tamanho(),
            )
            .pipe(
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
    this.digitou$.pipe(debounceTime(300), takeUntilDestroyed(this.destroyRef)).subscribe((texto) => {
      this.busca.set(texto);
      this.filtrar();
    });
    this.carregarTotais();
  }

  private aplicarEndereco(q: ParamMap): void {
    const situacao = q.get('situacao') as SituacaoMensalidade | null;
    if (this.chips.some((c) => c.id === situacao)) this.filtro.set(situacao!);
    const mes = q.get('mes') ?? '';
    if (mes === TODOS || /^\d{4}-\d{2}$/.test(mes)) this.mes.set(mes);
  }

  protected buscar(texto: string): void {
    this.digitou$.next(texto);
  }

  protected mudarMes(v: string): void {
    if (v !== TODOS && !/^\d{4}-\d{2}$/.test(v)) return;
    this.mes.set(v);
    this.previa.set(null);
    this.carregarTotais();
    this.filtrar();
  }

  protected alternarTodos(): void {
    this.mudarMes(this.todosOsMeses() ? mesAtual() : TODOS);
  }

  protected escolherSituacao(s: SituacaoMensalidade): void {
    this.filtro.set(s);
    this.filtrar();
  }

  protected escolherEmpresa(id: string): void {
    this.empresaId.set(id ? Number(id) : undefined);
    this.filtrar();
  }

  protected mudarPagina(e: PageEvent): void {
    this.pagina.set(e.pageIndex);
    this.tamanho.set(e.pageSize);
    this.recarregar$.next();
  }

  /** Mostra o que vai ser emitido; nada e gravado aqui. */
  protected conferirEmissao(): void {
    this.erro.set('');
    this.ocupado.set(true);
    this.api.previaEmissao(this.todosOsMeses() ? mesAtual() : this.mes()).subscribe({
      next: (p) => {
        this.previa.set(p);
        this.ocupado.set(false);
      },
      error: (e) => this.falhou(e),
    });
  }

  protected emitir(p: PreviaEmissao): void {
    this.erro.set('');
    this.ocupado.set(true);
    this.api.gerarMensalidades(p.competencia).subscribe({
      next: (r) => {
        this.ocupado.set(false);
        void this.feedback.sucesso(`${r.geradas} cobrança(s) emitida(s)`);
        this.mudarMes(p.competencia);
      },
      error: (e) => this.falhou(e),
    });
  }

  protected nomeDaCompetencia(mes: string): string {
    return nomeDoMes(mes);
  }

  protected nomeEmpresa(id: number): string {
    return this.empresas().find((e) => e.id === id)?.nome ?? '—';
  }

  private filtrar(): void {
    this.erro.set('');
    this.pagina.set(0);
    this.recarregar$.next();
  }

  private carregarTotais(): void {
    this.totais.set(null);
    if (this.todosOsMeses()) return;
    const mes = this.mes();
    this.api.resumoMensalidades(mes).subscribe({
      next: (r) => this.mes() === mes && this.totais.set(r),
      error: () => undefined,
    });
  }

  private falhou(e: unknown): void {
    this.ocupado.set(false);
    this.erro.set(mensagemDeErro(e));
  }
}
