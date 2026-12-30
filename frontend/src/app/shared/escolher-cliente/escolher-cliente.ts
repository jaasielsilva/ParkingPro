import { Component, inject, input, output, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, catchError, debounceTime, of, switchMap } from 'rxjs';
import { ParkingApi } from '../../core/api/parking.api';
import { ClienteResumo } from '../../core/api/parking.models';

/** Busca um cliente (nome, documento ou placa) e devolve o escolhido. */
@Component({
  selector: 'app-escolher-cliente',
  template: `
    <input
      class="pp-input"
      type="search"
      placeholder="Buscar nome, CPF/CNPJ ou placa"
      aria-label="Buscar cliente"
      (input)="digitou$.next($any($event.target).value)"
    />
    <ul>
      @for (c of achados(); track c.id) {
        <li>
          <button type="button" class="pp-btn pp-btn--ghost pp-btn--small" (click)="escolhido.emit(c)">
            {{ c.nome }} · {{ c.documento }}{{ c.placa ? ' · ' + c.placa : '' }}
          </button>
        </li>
      } @empty {
        @if (buscou()) {
          <li class="hint">Nenhum cliente encontrado.</li>
        }
      }
    </ul>
  `,
  styles: `
    ul {
      display: flex;
      flex-wrap: wrap;
      gap: 8px;
      margin: 8px 0 0;
      padding: 0;
      list-style: none;
    }
    input {
      width: min(100%, 340px);
    }
    button {
      height: auto;
      min-height: 30px;
      text-align: left;
    }
  `,
})
export class EscolherCliente {
  private readonly api = inject(ParkingApi);

  /** Restringe a busca a um estacionamento. */
  readonly empresaId = input<number>();
  readonly escolhido = output<ClienteResumo>();

  protected readonly achados = signal<ClienteResumo[]>([]);
  protected readonly buscou = signal(false);
  protected readonly digitou$ = new Subject<string>();

  constructor() {
    this.digitou$
      .pipe(
        debounceTime(300),
        switchMap((texto) =>
          texto.trim().length < 2
            ? of(null)
            : this.api.clientes(texto, 0, 6, this.empresaId()).pipe(catchError(() => of(null))),
        ),
        takeUntilDestroyed(),
      )
      .subscribe((p) => {
        this.achados.set(p?.content.filter((c) => c.ativo) ?? []);
        this.buscou.set(p !== null);
      });
  }
}
