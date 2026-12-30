import { CurrencyPipe, DatePipe } from '@angular/common';
import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { mensagemDeErro, mesAtual } from '../../core/api/format';
import { ParkingApi } from '../../core/api/parking.api';
import { Dashboard as DashboardData, Empresa, Mensalidade, StatusVaga, Vaga } from '../../core/api/parking.models';
import { PageHeader } from '../../shared/page-header/page-header';
import { PatioMapa } from './patio-mapa/patio-mapa';
import { Feedback } from '../../shared/feedback/feedback';

/** Inicio: para a gestao, o dinheiro do mes e o que precisa de acao; para o operador, a ocupacao e o patio. */
@Component({
  selector: 'app-dashboard',
  imports: [Feedback, CurrencyPipe, DatePipe, MatIconModule, RouterLink, PageHeader, PatioMapa],
  templateUrl: './dashboard.html',
  styleUrl: './dashboard.scss',
})
export class Dashboard implements OnInit {
  private readonly api = inject(ParkingApi);

  protected readonly isGestao = inject(AuthService).isGestao;

  protected readonly mes = signal(mesAtual());
  protected readonly dados = signal<DashboardData | null>(null);
  protected readonly vagas = signal<Vaga[]>([]);
  protected readonly empresas = signal<Empresa[]>([]);
  /** As cobrancas vencidas ha mais tempo, de qualquer mes. */
  protected readonly atrasadas = signal<Mensalidade[]>([]);
  protected readonly totalAtrasadas = signal(0);
  protected readonly erro = signal('');

  /** Um patio por estacionamento, para o desenho nao misturar empresas. */
  protected readonly patios = computed(() => {
    const nomes = new Map(this.empresas().map((e) => [e.id, e.nome]));
    const grupos = new Map<number, Vaga[]>();
    for (const v of this.vagas()) {
      const grupo = grupos.get(v.empresaId);
      if (grupo) grupo.push(v);
      else grupos.set(v.empresaId, [v]);
    }
    return [...grupos]
      .map(([empresaId, vagas]) => {
        const contar = (status: StatusVaga) => vagas.filter((v) => v.status === status).length;
        const ocupadas = contar('OCUPADA');
        return {
          empresaId,
          nome: nomes.get(empresaId) ?? 'Estacionamento',
          vagas,
          livres: contar('LIVRE'),
          reservadas: contar('RESERVADA'),
          ocupadas,
          percentual: Math.round((ocupadas / vagas.length) * 100),
        };
      })
      .sort((a, b) => a.nome.localeCompare(b.nome, 'pt-BR'));
  });

  ngOnInit(): void {
    this.carregar();
    if (this.isGestao()) {
      this.api.mensalidades({ mes: 'todos', situacao: 'VENCIDAS' }, 0, 5).subscribe({
        next: (p) => {
          this.atrasadas.set(p.content);
          this.totalAtrasadas.set(p.totalElements);
        },
        error: () => undefined,
      });
    } else {
      this.api.empresas().subscribe({ next: (e) => this.empresas.set(e), error: () => undefined });
      this.api.vagas().subscribe({ next: (m) => this.vagas.set(m.vagas), error: () => undefined });
    }
  }

  protected mudarMes(valor: string): void {
    if (/^\d{4}-\d{2}$/.test(valor)) {
      this.mes.set(valor);
      this.carregar();
    }
  }

  private carregar(): void {
    this.erro.set('');
    this.api.dashboard(this.mes()).subscribe({
      next: (d) => this.dados.set(d),
      error: (e) => this.erro.set(mensagemDeErro(e, 'Não foi possível carregar o painel.')),
    });
  }
}
