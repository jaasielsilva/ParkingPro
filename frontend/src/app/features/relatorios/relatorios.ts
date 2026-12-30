import { CurrencyPipe } from '@angular/common';
import { Component, OnInit, inject, signal } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { baixarArquivo, mensagemDeErro, mesAtual } from '../../core/api/format';
import { ParkingApi } from '../../core/api/parking.api';
import { Dashboard } from '../../core/api/parking.models';
import { PageHeader } from '../../shared/page-header/page-header';
import { Feedback } from '../../shared/feedback/feedback';

/** Fechamento do mes: entrada por estacionamento e exportacao em CSV (so entradas; as saidas ficam fora do escopo). */
@Component({
  selector: 'app-relatorios',
  imports: [Feedback, CurrencyPipe, MatIconModule, PageHeader],
  templateUrl: './relatorios.html',
})
export class Relatorios implements OnInit {
  private readonly api = inject(ParkingApi);

  protected readonly mes = signal(mesAtual());
  protected readonly dados = signal<Dashboard | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly erro = signal('');

  ngOnInit(): void {
    this.carregar();
  }

  protected mudarMes(v: string): void {
    if (/^\d{4}-\d{2}$/.test(v)) {
      this.mes.set(v);
      this.carregar();
    }
  }

  /** O arquivo e montado no servidor, que registra quem exportou. */
  protected exportar(tipo: 'cobrancas' | 'pagamentos'): void {
    const mes = this.mes();
    this.erro.set('');
    this.ocupado.set(true);
    this.api.relatorio(tipo, mes).subscribe({
      next: (arquivo) => {
        this.ocupado.set(false);
        baixarArquivo(`${tipo}-${mes}.csv`, arquivo);
      },
      error: (e) => {
        this.ocupado.set(false);
        this.erro.set(mensagemDeErro(e));
      },
    });
  }

  private carregar(): void {
    this.erro.set('');
    this.api.dashboard(this.mes()).subscribe({
      next: (d) => this.dados.set(d),
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }
}
