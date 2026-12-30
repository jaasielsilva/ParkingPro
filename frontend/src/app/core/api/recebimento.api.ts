import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { APP_CONFIG } from '../config/app-config';
import { StatusCobranca } from './parking.models';

export type Ambiente = 'SANDBOX' | 'PRODUCAO';

/** A chave nunca volta do servidor: so os 4 ultimos caracteres. */
export interface ContaRecebimento {
  ambiente: Ambiente;
  situacao: 'CONECTADA' | 'CHAVE_RECUSADA' | 'DESCONECTADA';
  nome: string | null;
  chaveFinal: string;
  /** Nulo: a conta recebe por todos os estacionamentos. */
  empresaId: number | null;
  multa: number;
  juros: number;
  avisos: 'LIGADOS' | 'PAUSADOS' | 'SEM_ENDERECO_PUBLICO' | 'NAO_CONFIGURADOS';
  ultimoAvisoEm: string | null;
  verificadaEm: string | null;
}

export interface Recebimento {
  /** false: falta configurar a cobranca no servidor. */
  disponivel: boolean;
  producaoLiberada: boolean;
  conta: ContaRecebimento | null;
}

export interface OpcoesRecebimento {
  empresaId: number | null;
  multa: number;
  juros: number;
}

export interface CobrancaAsaas {
  id: number;
  mensalidadeId: number;
  status: StatusCobranca;
  numeroNoAsaas: string | null;
  forma: string | null;
  valor: number;
  valorPago: number | null;
  valorLiquido: number | null;
  vencimento: string;
  link: string | null;
  linkEstorno: string | null;
  estornoMotivo: string | null;
  erro: string | null;
  atualizadaEm: string | null;
}

export interface PainelCobranca {
  podeEmitir: boolean;
  ambiente: Ambiente | null;
  cobranca: CobrancaAsaas | null;
}

/** `ambiente` nulo: nenhuma conta do Asaas conectada. */
export interface PreviaAsaas {
  competencia: string;
  ambiente: Ambiente | null;
  novas: number;
  total: number;
  jaEmitidas: number;
}

export type AcaoCobranca = 'atualizar' | 'tentar-de-novo' | 'cancelar';

/** Conta do Asaas (so ADMIN no servidor) e cobrancas emitidas por ela. */
@Injectable({ providedIn: 'root' })
export class RecebimentoApi {
  private readonly http = inject(HttpClient);
  private readonly conta = `${APP_CONFIG.apiBase}/recebimento/conta`;
  private readonly cobrancas = `${APP_CONFIG.apiBase}/cobrancas`;

  ver(): Observable<Recebimento> {
    return this.http.get<Recebimento>(this.conta);
  }
  conectar(chave: string, codigo: string): Observable<Recebimento> {
    return this.http.put<Recebimento>(this.conta, { chave, codigo });
  }
  salvarOpcoes(v: OpcoesRecebimento): Observable<Recebimento> {
    return this.http.put<Recebimento>(`${this.conta}/opcoes`, v);
  }
  verificar(): Observable<Recebimento> {
    return this.http.post<Recebimento>(`${this.conta}/verificar`, null);
  }
  desconectar(): Observable<void> {
    return this.http.post<void>(`${this.conta}/desconectar`, null);
  }

  painel(mensalidadeId: number): Observable<PainelCobranca> {
    return this.http.get<PainelCobranca>(`${this.cobrancas}/mensalidade/${mensalidadeId}`);
  }
  emitir(mensalidadeId: number): Observable<CobrancaAsaas> {
    return this.http.post<CobrancaAsaas>(`${this.cobrancas}/mensalidade/${mensalidadeId}`, null);
  }
  previa(mes: string): Observable<PreviaAsaas> {
    return this.http.get<PreviaAsaas>(`${this.cobrancas}/previa`, { params: new HttpParams().set('mes', mes) });
  }
  emitirMes(mes: string): Observable<{ competencia: string; emitidas: number }> {
    return this.http.post<{ competencia: string; emitidas: number }>(`${this.cobrancas}/emitir`, null, {
      params: new HttpParams().set('mes', mes),
    });
  }
  pix(id: number): Observable<{ imagem: string; codigo: string }> {
    return this.http.get<{ imagem: string; codigo: string }>(`${this.cobrancas}/${id}/pix`);
  }
  acao(id: number, acao: AcaoCobranca): Observable<CobrancaAsaas> {
    return this.http.post<CobrancaAsaas>(`${this.cobrancas}/${id}/${acao}`, null);
  }
  estornar(id: number, motivo: string, codigo: string): Observable<CobrancaAsaas> {
    return this.http.post<CobrancaAsaas>(`${this.cobrancas}/${id}/estornar`, { motivo, codigo });
  }
}
