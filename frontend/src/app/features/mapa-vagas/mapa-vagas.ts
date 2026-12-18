import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { MatMenuModule } from '@angular/material/menu';
import { AuthService } from '../../core/auth/auth.service';
import { mensagemDeErro } from '../../core/api/format';
import { ParkingApi } from '../../core/api/parking.api';
import { Empresa, ResumoVagas, StatusVaga, Vaga } from '../../core/api/parking.models';
import { PageHeader } from '../../shared/page-header/page-header';
import { FeedbackService } from '../../core/feedback/feedback.service';
import { Feedback } from '../../shared/feedback/feedback';

const VAGAS_POR_FILEIRA = 10;
const VAGAS_POR_BLOCO = VAGAS_POR_FILEIRA * 2;

interface Bloco {
  numero: number;
  intervalo: string;
  livres: number;
  fileiras: Vaga[][];
}

/**
 * Mapa de vagas por empresa, em blocos de 20 (duas fileiras e um corredor).
 * Filtro e busca apenas esmaecem as demais vagas, para cada uma continuar no mesmo lugar.
 */
@Component({
  selector: 'app-mapa-vagas',
  imports: [Feedback, MatIconModule, MatMenuModule, PageHeader],
  templateUrl: './mapa-vagas.html',
  styleUrl: './mapa-vagas.scss',
})
export class MapaVagas implements OnInit {
  private readonly api = inject(ParkingApi);
  private readonly feedback = inject(FeedbackService);
  private readonly auth = inject(AuthService);

  protected readonly opcoes: { status: StatusVaga; rotulo: string; icone: string }[] = [
    { status: 'LIVRE', rotulo: 'Livre', icone: 'check_circle' },
    { status: 'OCUPADA', rotulo: 'Ocupada', icone: 'directions_car' },
    { status: 'RESERVADA', rotulo: 'Reservada', icone: 'lock' },
  ];

  protected readonly isAdmin = computed(() => this.auth.user()?.papel === 'ADMIN');
  protected readonly empresas = signal<Empresa[]>([]);
  protected readonly empresaId = signal<number | undefined>(undefined);
  protected readonly vagas = signal<Vaga[]>([]);
  protected readonly resumo = signal<ResumoVagas>({
    total: 0,
    livres: 0,
    ocupadas: 0,
    reservadas: 0,
  });
  protected readonly quantidade = signal(10);
  protected readonly filtro = signal<StatusVaga | null>(null);
  protected readonly busca = signal('');
  protected readonly erro = signal('');

  protected readonly ocupacao = computed(() => {
    const { total, ocupadas } = this.resumo();
    return total ? Math.round((ocupadas / total) * 100) : 0;
  });

  protected readonly filtros = computed(() => {
    const r = this.resumo();
    return [
      { status: null, rotulo: 'Todas', total: r.total },
      { status: 'LIVRE' as const, rotulo: 'Livres', total: r.livres },
      { status: 'OCUPADA' as const, rotulo: 'Ocupadas', total: r.ocupadas },
      { status: 'RESERVADA' as const, rotulo: 'Reservadas', total: r.reservadas },
    ];
  });

  protected readonly blocos = computed<Bloco[]>(() => {
    // Ordenacao numerica: V1000 vem depois de V999, nao depois de V100.
    const ordenadas = [...this.vagas()].sort((a, b) =>
      a.codigo.localeCompare(b.codigo, 'pt-BR', { numeric: true }),
    );
    const blocos: Bloco[] = [];
    for (let i = 0; i < ordenadas.length; i += VAGAS_POR_BLOCO) {
      const vagas = ordenadas.slice(i, i + VAGAS_POR_BLOCO);
      blocos.push({
        numero: blocos.length + 1,
        intervalo: `${vagas[0].codigo} a ${vagas[vagas.length - 1].codigo}`,
        livres: vagas.filter((v) => v.status === 'LIVRE').length,
        fileiras: [vagas.slice(0, VAGAS_POR_FILEIRA), vagas.slice(VAGAS_POR_FILEIRA)],
      });
    }
    return blocos;
  });

  ngOnInit(): void {
    this.api.empresas().subscribe((e) => {
      this.empresas.set(e);
      this.empresaId.set(e[0]?.id);
      this.carregar();
    });
  }

  protected escolher(valor: string): void {
    this.empresaId.set(valor ? Number(valor) : undefined);
    this.busca.set('');
    this.carregar();
  }

  protected destacada(v: Vaga): boolean {
    const filtro = this.filtro();
    const termo = this.busca().trim().toUpperCase();
    return (!filtro || v.status === filtro) && (!termo || v.codigo.toUpperCase().includes(termo));
  }

  protected icone(status: StatusVaga): string {
    return this.opcoes.find((o) => o.status === status)!.icone;
  }

  protected definir(v: Vaga, status: StatusVaga): void {
    if (v.status === status) return;
    this.erro.set('');
    this.api.alterarVaga(v.id, status).subscribe({
      next: () => {
        void this.feedback.sucesso(`Vaga ${v.codigo} atualizada`);
        this.carregar();
      },
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  protected gerar(): void {
    const id = this.empresaId();
    if (!id) return;
    this.erro.set('');
    this.api.gerarVagas(id, this.quantidade()).subscribe({
      next: () => {
        void this.feedback.sucesso('Vagas criadas');
        this.carregar();
      },
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  private carregar(): void {
    this.erro.set('');
    this.api.vagas(this.empresaId()).subscribe({
      next: (m) => {
        this.vagas.set(m.vagas);
        this.resumo.set(m.resumo);
      },
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }
}
