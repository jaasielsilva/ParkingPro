import { DatePipe } from '@angular/common';
import { Component, OnInit, computed, inject, input, numberAttribute, signal } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { MatMenuModule } from '@angular/material/menu';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { mensagemDeErro } from '../../core/api/format';
import { ParkingApi } from '../../core/api/parking.api';
import { ClienteResumo, Empresa, ResumoVagas, StatusVaga, Vaga } from '../../core/api/parking.models';
import { EscolherCliente } from '../../shared/escolher-cliente/escolher-cliente';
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
 * Mapa de vagas de um estacionamento, em blocos de 20 (duas fileiras e um corredor).
 * Filtro e busca apenas esmaecem as demais vagas, para cada uma continuar no mesmo lugar.
 */
@Component({
  selector: 'app-mapa-vagas',
  imports: [DatePipe, EscolherCliente, Feedback, RouterLink, MatIconModule, MatMenuModule, PageHeader],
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

  /** Vem da rota /estacionamentos/:id. */
  readonly id = input.required({ transform: numberAttribute });

  protected readonly isAdmin = this.auth.isAdmin;
  protected readonly empresa = signal<Empresa | null>(null);
  /** Vaga esperando a escolha do mensalista. */
  protected readonly vinculando = signal<Vaga | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly vagas = signal<Vaga[]>([]);
  protected readonly resumo = signal<ResumoVagas>({
    total: 0,
    livres: 0,
    ocupadas: 0,
    reservadas: 0,
  });
  /** Nulo = lista fechada. */
  protected readonly excluidas = signal<Vaga[] | null>(null);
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
    this.api.empresas().subscribe({
      next: (l) => this.empresa.set(l.find((e) => e.id === this.id()) ?? null),
      error: () => undefined,
    });
    this.carregar();
  }

  protected descricao(v: Vaga): string {
    return `Vaga ${v.codigo}: ${v.status.toLowerCase()}${v.clienteNome ? ' · ' + v.clienteNome : ''}`;
  }

  protected destacada(v: Vaga): boolean {
    const filtro = this.filtro();
    const termo = this.busca().trim().toUpperCase();
    return (!filtro || v.status === filtro) && (!termo || v.codigo.toUpperCase().includes(termo) || !!v.clienteNome?.toUpperCase().includes(termo));
  }

  protected icone(status: StatusVaga): string {
    return this.opcoes.find((o) => o.status === status)!.icone;
  }

  /** Muda o status mantendo o mensalista; liberar a vaga desfaz o vinculo. */
  protected definir(v: Vaga, status: StatusVaga): void {
    if (v.status !== status) this.gravar(v, status, status === 'LIVRE' ? null : v.clienteId);
  }

  protected vincular(v: Vaga, c: ClienteResumo): void {
    this.gravar(v, v.status === 'LIVRE' ? 'OCUPADA' : v.status, c.id);
  }

  private gravar(v: Vaga, status: StatusVaga, clienteId: number | null): void {
    this.erro.set('');
    this.api.alterarVaga(v.id, status, clienteId).subscribe({
      next: () => {
        this.vinculando.set(null);
        void this.feedback.sucesso(`Vaga ${v.codigo} atualizada`);
        this.carregar();
      },
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  protected gerar(): void {
    this.erro.set('');
    this.ocupado.set(true);
    this.api.gerarVagas(this.id(), this.quantidade()).subscribe({
      next: () => {
        this.ocupado.set(false);
        void this.feedback.sucesso('Vagas criadas');
        this.carregar();
      },
      error: (e) => {
        this.ocupado.set(false);
        this.erro.set(mensagemDeErro(e));
      },
    });
  }

  protected alternarExcluidas(): void {
    this.erro.set('');
    if (this.excluidas()) this.excluidas.set(null);
    else this.carregarExcluidas();
  }

  protected async excluir(v: Vaga): Promise<void> {
    const motivo = await this.feedback.perguntar({
      titulo: `Excluir a vaga ${v.codigo}?`,
      campo: 'Motivo',
      detalhe: 'Ela sai do mapa e da ocupação. Dá para restaurar depois.',
      obrigatorio: 'Informe o motivo da exclusão',
      confirmar: 'Excluir vaga',
    });
    if (motivo !== null) this.mudarCadastro(this.api.excluirVaga(v.id, motivo.trim()), `Vaga ${v.codigo} excluída`);
  }

  protected restaurar(v: Vaga): void {
    this.mudarCadastro(this.api.restaurarVaga(v.id), `Vaga ${v.codigo} restaurada`);
  }

  private mudarCadastro(req: Observable<unknown>, aviso: string): void {
    this.erro.set('');
    this.ocupado.set(true);
    req.subscribe({
      next: () => {
        this.ocupado.set(false);
        void this.feedback.sucesso(aviso);
        this.carregar();
        if (this.excluidas()) this.carregarExcluidas();
      },
      error: (e) => {
        this.ocupado.set(false);
        this.erro.set(mensagemDeErro(e));
      },
    });
  }

  private carregarExcluidas(): void {
    this.api.vagas(this.id(), 'EXCLUIDOS').subscribe({
      next: (m) => this.excluidas.set(m.vagas),
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }

  private carregar(): void {
    this.erro.set('');
    this.api.vagas(this.id()).subscribe({
      next: (m) => {
        this.vagas.set(m.vagas);
        this.resumo.set(m.resumo);
      },
      error: (e) => this.erro.set(mensagemDeErro(e)),
    });
  }
}
