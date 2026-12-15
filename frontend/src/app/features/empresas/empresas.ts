import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatIconModule } from '@angular/material/icon';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { AuthService } from '../../core/auth/auth.service';
import { formatarDocumento, mensagemDeErro } from '../../core/api/format';
import { ParkingApi } from '../../core/api/parking.api';
import { Empresa } from '../../core/api/parking.models';
import { TAMANHO_PAGINA } from '../../core/i18n/paginator-pt';
import { PageHeader } from '../../shared/page-header/page-header';
import { FeedbackService } from '../../core/feedback/feedback.service';
import { Feedback } from '../../shared/feedback/feedback';

@Component({
  selector: 'app-empresas',
  imports: [Feedback, ReactiveFormsModule, MatIconModule, MatPaginatorModule, PageHeader],
  templateUrl: './empresas.html',
})
export class Empresas implements OnInit {
  private readonly api = inject(ParkingApi);
  private readonly feedback = inject(FeedbackService);
  private readonly fb = inject(FormBuilder);
  private readonly auth = inject(AuthService);
  protected readonly isAdmin = computed(() => this.auth.user()?.papel === 'ADMIN');

  protected readonly lista = signal<Empresa[]>([]);
  protected readonly total = computed(() => this.lista().length);
  protected readonly pagina = signal(0);
  protected readonly tamanho = signal(TAMANHO_PAGINA);
  protected readonly visiveis = computed(() =>
    this.lista().slice(this.pagina() * this.tamanho(), (this.pagina() + 1) * this.tamanho()),
  );
  protected readonly editando = signal<Empresa | 'nova' | null>(null);
  protected readonly erro = signal('');
  protected readonly formatar = formatarDocumento;

  protected readonly form = this.fb.nonNullable.group({
    nome: ['', [Validators.required, Validators.maxLength(150)]],
    cnpj: [''],
    ativa: [true],
  });

  ngOnInit(): void {
    this.carregar();
  }

  protected abrir(e: Empresa | 'nova'): void {
    this.erro.set('');
    this.editando.set(e);
    this.form.reset(
      e === 'nova'
        ? { nome: '', cnpj: '', ativa: true }
        : { nome: e.nome, cnpj: e.cnpj ?? '', ativa: e.ativa },
    );
  }

  protected mudarPagina(e: PageEvent): void {
    this.pagina.set(e.pageIndex);
    this.tamanho.set(e.pageSize);
  }

  protected salvar(): void {
    if (this.form.invalid) return this.form.markAllAsTouched();
    this.erro.set('');
    const alvo = this.editando();
    const valor = this.form.getRawValue();
    const req =
      alvo && alvo !== 'nova'
        ? this.api.atualizarEmpresa(alvo.id, valor)
        : this.api.criarEmpresa(valor);
    req.subscribe({
      next: () => {
        this.editando.set(null);
        void this.feedback.sucesso(alvo === 'nova' ? 'Empresa cadastrada' : 'Empresa atualizada');
        this.carregar();
      },
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  private carregar(): void {
    this.api
      .empresas()
      .subscribe({
        next: (l) => this.lista.set(l),
        error: (e) => this.erro.set(mensagemDeErro(e)),
      });
  }
}
