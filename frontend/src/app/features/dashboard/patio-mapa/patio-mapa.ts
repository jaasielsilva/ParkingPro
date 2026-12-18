import { Component, computed, input, signal } from '@angular/core';
import { StatusVaga, Vaga } from '../../../core/api/parking.models';

/** Tres fileiras de doze: o desenho nao encolhe quando o estacionamento cresce, ele ganha setores. */
const POR_FILEIRA = 12;
const FILEIRAS_Y = [62, 187, 312];
const POR_SETOR = POR_FILEIRA * FILEIRAS_Y.length;

export interface Patio {
  empresaId: number;
  nome: string;
  vagas: Vaga[];
  livres: number;
  ocupadas: number;
  reservadas: number;
  percentual: number;
}

interface Posicao {
  vaga: Vaga;
  x: number;
  y: number;
}

const ROTULOS: Record<StatusVaga, string> = {
  LIVRE: 'livre',
  OCUPADA: 'ocupada',
  RESERVADA: 'reservada',
};

/** Vista de cima de um estacionamento, com um carro por vaga na cor do status. */
@Component({
  selector: 'app-patio-mapa',
  templateUrl: './patio-mapa.html',
  styleUrl: './patio-mapa.scss',
})
export class PatioMapa {
  readonly patios = input.required<Patio[]>();

  protected readonly rotulos = ROTULOS;
  private readonly setorEscolhido = signal(0);

  /** O painel mostra so o primeiro patio; os demais ficam na tela Mapa de Vagas. */
  protected readonly patio = computed(() => this.patios()[0]);

  protected readonly totalSetores = computed(() =>
    Math.max(1, Math.ceil((this.patio()?.vagas.length ?? 0) / POR_SETOR)),
  );

  protected readonly setor = computed(() =>
    Math.min(this.setorEscolhido(), this.totalSetores() - 1),
  );

  protected readonly posicoes = computed<Posicao[]>(() => {
    const ordenadas = [...(this.patio()?.vagas ?? [])].sort((a, b) =>
      a.codigo.localeCompare(b.codigo, 'pt-BR', { numeric: true }),
    );
    const inicio = this.setor() * POR_SETOR;
    return ordenadas.slice(inicio, inicio + POR_SETOR).map((vaga, i) => ({
      vaga,
      x: 164 + (i % POR_FILEIRA) * 38,
      y: FILEIRAS_Y[Math.floor(i / POR_FILEIRA)],
    }));
  });

  /** Copas das arvores que contornam o terreno: [x, y, raio]. */
  protected readonly arvores: [number, number, number][] = [
    ...Array.from({ length: 24 }, (_, i): [number, number, number] => [
      12 + i * 35,
      i % 2 ? 9 : 14,
      i % 3 ? 17 : 21,
    ]),
    ...Array.from({ length: 22 }, (_, i): [number, number, number] => [
      112 + i * 33,
      i % 2 ? 430 : 424,
      i % 3 ? 18 : 22,
    ]),
    [16, 52, 18],
    [14, 180, 17],
    [15, 365, 20],
    [56, 388, 24],
    [52, 430, 20],
    [14, 420, 19],
    [668, 70, 22],
    [668, 160, 19],
    [668, 260, 22],
    [668, 355, 19],
  ];

  protected irPara(setor: number): void {
    this.setorEscolhido.set(setor);
  }
}
