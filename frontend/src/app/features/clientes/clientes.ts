import { CurrencyPipe } from '@angular/common';
import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatIconModule } from '@angular/material/icon';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { Subject, catchError, debounceTime, of, startWith, switchMap } from 'rxjs';
import { formatarDocumento, mensagemDeErro } from '../../core/api/format';
import { ParkingApi } from '../../core/api/parking.api';
import { Cliente, Empresa } from '../../core/api/parking.models';
import { TAMANHO_PAGINA } from '../../core/i18n/paginator-pt';
import { PageHeader } from '../../shared/page-header/page-header';
import { FeedbackService } from '../../core/feedback/feedback.service';
import { Feedback } from '../../shared/feedback/feedback';

@Component({
  selector: 'app-clientes',
  imports: [Feedback, ReactiveFormsModule, CurrencyPipe, MatIconModule, MatPaginatorModule, PageHeader],
  templateUrl: './clientes.html',
})
export class Clientes implements OnInit {
  private readonly api = inject(ParkingApi);
  private readonly feedback = inject(FeedbackService);
  private readonly fb = inject(FormBuilder);
  private readonly destroyRef = inject(DestroyRef);
  /** Cada disparo cancela o anterior (switchMap): digitar rapido nunca mostra resposta velha. */
  private readonly recarregar$ = new Subject<void>();
  private readonly digitou$ = new Subject<string>();

  protected readonly lista = signal<Cliente[]>([]);
  protected readonly empresas = signal<Empresa[]>([]);
  protected readonly busca = signal('');
  protected readonly total = signal(0);
  protected readonly pagina = signal(0);
  protected readonly tamanho = signal(TAMANHO_PAGINA);
  protected readonly editando = signal<Cliente | 'novo' | null>(null);
  protected readonly erro = signal('');
  protected readonly formatar = formatarDocumento;

  protected readonly form = this.fb.nonNullable.group({
    empresaId: [0, [Validators.required, Validators.min(1)]],
    nome: ['', [Validators.required, Validators.maxLength(150)]],
    documento: ['', Validators.required],
    placa: [''],
    telefone: [''],
    email: ['', [Validators.email, Validators.maxLength(254)]],
    valorMensalidade: [0, [Validators.required, Validators.min(0.01)]],
    diaVencimento: [5, [Validators.required, Validators.min(1), Validators.max(28)]],
    ativo: [true],
  });

  ngOnInit(): void {
    this.api.empresas().subscribe((e) => this.empresas.set(e));

    this.recarregar$
      .pipe(
        startWith(undefined),
        switchMap(() =>
          this.api.clientes(this.busca(), this.pagina(), this.tamanho()).pipe(
            catchError((e) => {
              this.erro.set(mensagemDeErro(e));
              return of(null);
            }),
          ),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe((p) => {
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

  protected mudarPagina(e: PageEvent): void {
    this.pagina.set(e.pageIndex);
    this.tamanho.set(e.pageSize);
    this.recarregar$.next();
  }

  protected nomeEmpresa(id: number): string {
    return this.empresas().find((e) => e.id === id)?.nome ?? '—';
  }

  protected abrir(c: Cliente | 'novo'): void {
    this.erro.set('');
    this.editando.set(c);
    if (c === 'novo') {
      this.form.reset({
        empresaId: this.empresas()[0]?.id ?? 0,
        nome: '',
        documento: '',
        placa: '',
        telefone: '',
        email: '',
        valorMensalidade: 0,
        diaVencimento: 5,
        ativo: true,
      });
      this.form.controls.documento.enable();
    } else {
      this.form.reset({ ...c, placa: c.placa ?? '', telefone: c.telefone ?? '', email: c.email ?? '' });
      this.form.controls.documento.disable(); // o documento identifica o cliente nas planilhas: nao muda
    }
  }

  protected salvar(): void {
    if (this.form.invalid) {
      if (this.form.controls.email.invalid) this.erro.set('E-mail inválido');
      return this.form.markAllAsTouched();
    }
    this.erro.set('');
    const alvo = this.editando();
    const valor = this.form.getRawValue();
    const req =
      alvo && alvo !== 'novo'
        ? this.api.atualizarCliente(alvo.id, valor)
        : this.api.criarCliente(valor);
    req.subscribe({
      next: () => {
        this.editando.set(null);
        void this.feedback.sucesso(alvo === 'novo' ? 'Cliente cadastrado' : 'Cliente atualizado');
        this.recarregar$.next();
      },
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }
}
