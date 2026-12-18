import { CurrencyPipe } from '@angular/common';
import { Component, OnInit, inject, signal } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { EMPTY, Observable, expand, reduce } from 'rxjs';
import { baixarArquivo, mensagemDeErro, mesAtual, toCsv } from '../../core/api/format';
import { ParkingApi } from '../../core/api/parking.api';
import { Dashboard, Page } from '../../core/api/parking.models';
import { PageHeader } from '../../shared/page-header/page-header';
import { Feedback } from '../../shared/feedback/feedback';

/** A exportacao precisa de tudo, nao so de uma pagina: percorre as paginas ate a ultima. */
function todas<T>(pagina: (n: number) => Observable<Page<T>>): Observable<T[]> {
  return pagina(0).pipe(
    expand((p) => (p.page + 1 < p.totalPages ? pagina(p.page + 1) : EMPTY)),
    reduce((itens, p) => itens.concat(p.content), [] as T[]),
  );
}

/** Fechamento do mes: entrada por empresa e exportacao em CSV (so entradas; as saidas ficam fora do escopo). */
@Component({
  selector: 'app-relatorios',
  imports: [Feedback, CurrencyPipe, MatIconModule, PageHeader],
  templateUrl: './relatorios.html',
})
export class Relatorios implements OnInit {
  private readonly api = inject(ParkingApi);

  protected readonly mes = signal(mesAtual());
  protected readonly dados = signal<Dashboard | null>(null);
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

  protected exportarMensalidades(): void {
    this.erro.set('');
    const mes = this.mes();
    todas((n) => this.api.mensalidades(mes, 'TODAS', n, 200)).subscribe({
      next: (l) =>
        baixarArquivo(
          `mensalidades-${this.mes()}.csv`,
          toCsv([
            ['Cliente', 'Documento', 'Competência', 'Vencimento', 'Valor', 'Situação'],
            ...l.map((m) => [
              m.clienteNome,
              m.documento,
              m.competencia,
              m.vencimento,
              m.valor.toFixed(2).replace('.', ','),
              m.status,
            ]),
          ]),
        ),
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  protected exportarPagamentos(): void {
    this.erro.set('');
    todas((n) => this.api.pagamentos(n, 200)).subscribe({
      next: (l) =>
        baixarArquivo(
          `pagamentos-${this.mes()}.csv`,
          toCsv([
            ['Data', 'Cliente', 'Documento', 'Valor', 'Origem', 'Situação'],
            ...l
              .filter((p) => p.pagoEm.startsWith(this.mes()))
              .map((p) => [
                p.pagoEm,
                p.clienteNome,
                p.documentoInformado,
                p.valor.toFixed(2).replace('.', ','),
                p.origem,
                p.status,
              ]),
          ]),
        ),
      error: (e) => this.erro.set(mensagemDeErro(e)),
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
