import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { Papel } from '../auth/auth.models';
import { APP_CONFIG } from '../config/app-config';
import { Page } from './parking.models';

/** `restricao` nula: pode sem ressalva (ou nao pode). */
export interface Acesso {
  permitido: boolean;
  restricao: string | null;
}

export interface LinhaMatriz {
  modulo: string;
  acao: string;
  administrador: Acesso;
  financeiro: Acesso;
  operador: Acesso;
}

export interface PerfilMatriz {
  papel: Papel;
  rotulo: string;
  resumo: string;
  faz: string[];
  naoFaz: string[];
}

export interface Matriz {
  perfis: PerfilMatriz[];
  linhas: LinhaMatriz[];
}

export type Decisao = 'MANTER' | 'ALTERAR_PAPEL' | 'REMOVER_ACESSO';

export interface SituacaoRevisao {
  abertaId: number | null;
  ultimaConclusaoEm: string | null;
  proximaEm: string;
  vencida: boolean;
}

export interface ResumoRevisao {
  id: number;
  status: 'ABERTA' | 'CONCLUIDA';
  abertaEm: string;
  abertaPor: string;
  concluidaEm: string | null;
  concluidaPor: string | null;
  proximaEm: string | null;
  pessoas: number;
  pendentes: number;
  papeisAlterados: number;
  acessosRemovidos: number;
  semSegundoRevisor: number;
}

export interface ItemRevisao {
  id: number;
  usuarioId: number;
  nome: string;
  email: string;
  papel: Papel;
  ativo: boolean;
  convitePendente: boolean;
  mfaAtivo: boolean;
  ultimoAcesso: string | null;
  decisao: Decisao | null;
  novoPapel: Papel | null;
  justificativa: string | null;
  decididoPor: string | null;
  decididoEm: string | null;
  semSegundoRevisor: boolean;
  proprio: boolean;
  /** E o proprio acesso e ha outro administrador: a decisao e dele. */
  exigeOutroAdministrador: boolean;
}

export interface DetalheRevisao {
  revisao: ResumoRevisao;
  itens: ItemRevisao[];
}

export interface DecisaoInput {
  decisao: Decisao;
  novoPapel: Papel | null;
  justificativa: string | null;
}

/** Matriz e revisao de acesso (so ADMIN no servidor). */
@Injectable({ providedIn: 'root' })
export class AcessosApi {
  private readonly http = inject(HttpClient);
  private readonly base = `${APP_CONFIG.apiBase}/admin`;

  matriz(): Observable<Matriz> {
    return this.http.get<Matriz>(`${this.base}/matriz-acesso`);
  }

  situacao(): Observable<SituacaoRevisao> {
    return this.http.get<SituacaoRevisao>(`${this.base}/revisoes-acesso/situacao`);
  }
  historico(page: number, size: number): Observable<Page<ResumoRevisao>> {
    return this.http.get<Page<ResumoRevisao>>(`${this.base}/revisoes-acesso`, {
      params: new HttpParams().set('page', page).set('size', size),
    });
  }
  abrir(): Observable<DetalheRevisao> {
    return this.http.post<DetalheRevisao>(`${this.base}/revisoes-acesso`, null);
  }
  revisao(id: number): Observable<DetalheRevisao> {
    return this.http.get<DetalheRevisao>(`${this.base}/revisoes-acesso/${id}`);
  }
  decidir(id: number, itemId: number, v: DecisaoInput): Observable<DetalheRevisao> {
    return this.http.put<DetalheRevisao>(`${this.base}/revisoes-acesso/${id}/itens/${itemId}`, v);
  }
  concluir(id: number): Observable<DetalheRevisao> {
    return this.http.post<DetalheRevisao>(`${this.base}/revisoes-acesso/${id}/concluir`, null);
  }
  evidencia(id: number): Observable<Blob> {
    return this.http.get(`${this.base}/revisoes-acesso/${id}/evidencia.csv`, { responseType: 'blob' });
  }
}
