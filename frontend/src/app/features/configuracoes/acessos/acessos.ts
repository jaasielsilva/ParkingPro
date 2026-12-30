import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { RouterLink } from '@angular/router';
import { AcessosApi, LinhaMatriz, Matriz } from '../../../core/api/acessos.api';
import { mensagemDeErro } from '../../../core/api/format';
import { Feedback } from '../../../shared/feedback/feedback';
import { PageHeader } from '../../../shared/page-header/page-header';

/** Matriz de acesso: o que cada papel pode fazer. So consulta; os papeis sao fixos. */
@Component({
  selector: 'app-acessos',
  imports: [Feedback, MatIconModule, PageHeader, RouterLink],
  templateUrl: './acessos.html',
  styleUrl: './acessos.scss',
})
export class Acessos implements OnInit {
  private readonly api = inject(AcessosApi);

  protected readonly matriz = signal<Matriz | null>(null);
  protected readonly erro = signal('');
  protected readonly modulos = computed(() => {
    const grupos = new Map<string, LinhaMatriz[]>();
    for (const l of this.matriz()?.linhas ?? []) grupos.set(l.modulo, [...(grupos.get(l.modulo) ?? []), l]);
    return [...grupos].map(([nome, linhas]) => ({ nome, linhas }));
  });

  ngOnInit(): void {
    this.api.matriz().subscribe({
      next: (m) => this.matriz.set(m),
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  protected colunas(l: LinhaMatriz) {
    return [
      { papel: 'Administrador', acesso: l.administrador },
      { papel: 'Financeiro', acesso: l.financeiro },
      { papel: 'Operador', acesso: l.operador },
    ];
  }
}
