import { CurrencyPipe, DatePipe } from '@angular/common';
import { Component, OnInit, computed, inject, input, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatIconModule } from '@angular/material/icon';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../../../core/auth/auth.service';
import { situacaoCobranca } from '../../../core/api/cobranca';
import { baixarArquivo, formatarDocumento, mensagemDeErro, nomeDoMes } from '../../../core/api/format';
import { ParkingApi } from '../../../core/api/parking.api';
import { ClienteFicha, Empresa, Mensalidade } from '../../../core/api/parking.models';
import { FeedbackService } from '../../../core/feedback/feedback.service';
import { Feedback } from '../../../shared/feedback/feedback';
import { PageHeader } from '../../../shared/page-header/page-header';

/** Ficha do cliente (ou cadastro novo): dados, historico de cobrancas e pedidos de privacidade (LGPD). */
@Component({
  selector: 'app-cliente-ficha',
  imports: [Feedback, ReactiveFormsModule, CurrencyPipe, DatePipe, MatIconModule, PageHeader, RouterLink],
  templateUrl: './cliente-ficha.html',
})
export class ClienteFichaPage implements OnInit {
  private readonly api = inject(ParkingApi);
  private readonly feedback = inject(FeedbackService);
  private readonly router = inject(Router);
  protected readonly isAdmin = inject(AuthService).isAdmin;

  /** Vem da rota /clientes/:id; ausente em /clientes/novo. */
  readonly id = input<string>();

  protected readonly cliente = signal<ClienteFicha | null>(null);
  protected readonly empresas = signal<Empresa[]>([]);
  protected readonly historico = signal<Mensalidade[]>([]);
  protected readonly ocupado = signal(false);
  protected readonly erro = signal('');
  protected readonly situacao = situacaoCobranca;
  protected readonly nomeDoMes = nomeDoMes;
  protected readonly titulo = computed(() => (this.id() ? (this.cliente()?.nome ?? 'Cliente') : 'Novo cliente'));
  protected readonly pronto = computed(() => !this.id() || !!this.cliente());

  protected readonly form = inject(FormBuilder).nonNullable.group({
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
    this.api.empresas().subscribe({
      next: (e) => {
        this.empresas.set(e);
        if (!this.id()) this.form.controls.empresaId.setValue(e[0]?.id ?? 0);
      },
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
    const id = Number(this.id());
    if (!id) return;
    this.api.cliente(id).subscribe({ next: (c) => this.mostrar(c), error: (e) => this.erro.set(mensagemDeErro(e)) });
    this.api.mensalidadesDoCliente(id).subscribe({ next: (l) => this.historico.set(l), error: () => undefined });
  }

  protected salvar(): void {
    this.erro.set('');
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      this.erro.set(
        this.form.controls.email.invalid
          ? 'E-mail inválido'
          : 'Confira os campos: nome, CPF/CNPJ, valor da mensalidade e dia do vencimento (1 a 28).',
      );
      return;
    }
    const atual = this.cliente();
    const valor = this.form.getRawValue();
    this.ocupado.set(true);
    (atual ? this.api.atualizarCliente(atual.id, valor) : this.api.criarCliente(valor)).subscribe({
      next: (c) => {
        this.ocupado.set(false);
        void this.feedback.sucesso(atual ? 'Cliente atualizado' : 'Cliente cadastrado');
        if (atual) this.mostrar(c);
        else void this.router.navigate(['/clientes', c.id]);
      },
      error: (e) => this.falhou(e),
    });
  }

  protected exportar(c: ClienteFicha): void {
    this.erro.set('');
    this.ocupado.set(true);
    this.api.dadosDoTitular(c.id).subscribe({
      next: (dados) => {
        this.ocupado.set(false);
        baixarArquivo(`dados-cliente-${c.id}.json`, dados);
      },
      error: (e) => this.falhou(e),
    });
  }

  protected async eliminar(c: ClienteFicha): Promise<void> {
    const sim = await this.feedback.confirmar({
      titulo: 'Eliminar os contatos deste cliente?',
      mensagem:
        'Placa, telefone, e-mail e as conversas do WhatsApp são apagados, a vaga é liberada e o cadastro fica inativo. Não dá para desfazer. Nome, CPF/CNPJ e cobranças continuam guardados pelo prazo fiscal.',
      confirmar: 'Eliminar contatos',
    });
    if (!sim) return;
    this.erro.set('');
    this.ocupado.set(true);
    this.api.eliminarContatos(c.id).subscribe({
      next: (novo) => {
        this.ocupado.set(false);
        this.mostrar(novo);
        void this.feedback.sucesso('Contatos eliminados');
      },
      error: (e) => this.falhou(e),
    });
  }

  protected async excluir(c: ClienteFicha): Promise<void> {
    const motivo = await this.feedback.perguntar({
      titulo: 'Excluir este cliente?',
      campo: 'Motivo',
      detalhe: 'Ele sai das listas e a vaga é liberada. O histórico fica guardado e dá para restaurar depois.',
      obrigatorio: 'Informe o motivo da exclusão',
      confirmar: 'Excluir cliente',
    });
    if (motivo === null) return;
    this.erro.set('');
    this.ocupado.set(true);
    this.api.excluirCliente(c.id, motivo.trim()).subscribe({
      next: () => {
        this.ocupado.set(false);
        void this.feedback.sucesso('Cliente excluído');
        void this.router.navigate(['/clientes']);
      },
      error: (e) => this.falhou(e),
    });
  }

  protected restaurar(c: ClienteFicha): void {
    this.erro.set('');
    this.ocupado.set(true);
    this.api.restaurarCliente(c.id).subscribe({
      next: (novo) => {
        this.ocupado.set(false);
        this.mostrar(novo);
        void this.feedback.sucesso('Cliente restaurado');
      },
      error: (e) => this.falhou(e),
    });
  }

  private mostrar(c: ClienteFicha): void {
    this.cliente.set(c);
    this.form.reset({
      ...c,
      documento: formatarDocumento(c.documento),
      placa: c.placa ?? '',
      telefone: c.telefone ?? '',
      email: c.email ?? '',
    });
  }

  private falhou(e: unknown): void {
    this.ocupado.set(false);
    this.erro.set(mensagemDeErro(e));
  }
}
