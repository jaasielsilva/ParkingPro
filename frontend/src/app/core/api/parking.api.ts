import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { APP_CONFIG } from '../config/app-config';
import {
  AtendimentoConfig,
  ConexaoWhatsapp,
  QrWhatsapp,
  DetalheConversa,
  FiltroConversas,
  ListaConversas,
  MensagemConversa,
  ConversaResumo,
  Cliente,
  Conciliacao,
  Dashboard,
  Empresa,
  MapaVagas,
  Mensalidade,
  Page,
  Pagamento,
  ResumoVagas,
  SituacaoMensalidade,
  StatusPagamento,
  StatusVaga,
  TokenWebhook,
  Vaga,
} from './parking.models';

export type EmpresaInput = { nome: string; cnpj: string; ativa: boolean };
export type AtendimentoConfigInput = {
  canal: string;
  instancia: string;
  ativo: boolean;
  numerosTeste: string;
};
export type ClienteInput = {
  empresaId: number;
  nome: string;
  documento: string;
  placa: string;
  telefone: string;
  email: string;
  valorMensalidade: number;
  diaVencimento: number;
  ativo: boolean;
};

/** Cliente HTTP dos modulos do ParkingPro. O tenant e o papel vem do token, nunca de parametros. */
@Injectable({ providedIn: 'root' })
export class ParkingApi {
  private readonly http = inject(HttpClient);
  private readonly base = APP_CONFIG.apiBase;

  dashboard(mes: string): Observable<Dashboard> {
    return this.http.get<Dashboard>(`${this.base}/dashboard`, {
      params: new HttpParams().set('mes', mes),
    });
  }

  empresas(): Observable<Empresa[]> {
    return this.http.get<Empresa[]>(`${this.base}/empresas`);
  }
  criarEmpresa(v: EmpresaInput): Observable<Empresa> {
    return this.http.post<Empresa>(`${this.base}/empresas`, v);
  }
  atualizarEmpresa(id: number, v: EmpresaInput): Observable<Empresa> {
    return this.http.put<Empresa>(`${this.base}/empresas/${id}`, v);
  }

  clientes(busca: string, page: number, size: number): Observable<Page<Cliente>> {
    let params = new HttpParams().set('page', page).set('size', size);
    if (busca.trim()) params = params.set('busca', busca.trim());
    return this.http.get<Page<Cliente>>(`${this.base}/clientes`, { params });
  }
  criarCliente(v: ClienteInput): Observable<Cliente> {
    return this.http.post<Cliente>(`${this.base}/clientes`, v);
  }
  atualizarCliente(id: number, v: ClienteInput): Observable<Cliente> {
    return this.http.put<Cliente>(`${this.base}/clientes/${id}`, v);
  }

  mensalidades(
    mes: string,
    situacao: SituacaoMensalidade,
    page: number,
    size: number,
  ): Observable<Page<Mensalidade>> {
    return this.http.get<Page<Mensalidade>>(`${this.base}/mensalidades`, {
      params: new HttpParams()
        .set('mes', mes)
        .set('situacao', situacao)
        .set('page', page)
        .set('size', size),
    });
  }
  mensalidadesAbertas(mes: string): Observable<Mensalidade[]> {
    return this.http.get<Mensalidade[]>(`${this.base}/mensalidades/abertas`, {
      params: new HttpParams().set('mes', mes),
    });
  }
  resumoMensalidades(mes: string): Observable<{ recebido: number; aReceber: number }> {
    return this.http.get<{ recebido: number; aReceber: number }>(
      `${this.base}/mensalidades/resumo`,
      { params: new HttpParams().set('mes', mes) },
    );
  }
  gerarMensalidades(mes: string): Observable<{ geradas: number; jaExistentes: number }> {
    return this.http.post<{ geradas: number; jaExistentes: number }>(
      `${this.base}/mensalidades/gerar`,
      null,
      {
        params: new HttpParams().set('mes', mes),
      },
    );
  }

  pagamentos(page: number, size: number, status?: StatusPagamento): Observable<Page<Pagamento>> {
    let params = new HttpParams().set('page', page).set('size', size);
    if (status) params = params.set('status', status);
    return this.http.get<Page<Pagamento>>(`${this.base}/pagamentos`, { params });
  }
  baixaManual(mensalidadeId: number): Observable<Pagamento> {
    return this.http.post<Pagamento>(`${this.base}/pagamentos/baixa`, { mensalidadeId });
  }
  reenviarComprovante(mensalidadeId: number): Observable<void> {
    return this.http.post<void>(`${this.base}/pagamentos/comprovante`, { mensalidadeId });
  }
  conciliar(csv: string): Observable<Conciliacao> {
    return this.http.post<Conciliacao>(`${this.base}/pagamentos/conciliacao`, { csv });
  }
  confirmarPagamento(id: number, mensalidadeId: number): Observable<Pagamento> {
    return this.http.post<Pagamento>(`${this.base}/pagamentos/${id}/confirmar`, { mensalidadeId });
  }
  rejeitarPagamento(id: number, motivo: string): Observable<Pagamento> {
    return this.http.post<Pagamento>(`${this.base}/pagamentos/${id}/rejeitar`, { motivo });
  }

  atendimentoConfig(): Observable<AtendimentoConfig> {
    return this.http.get<AtendimentoConfig>(`${this.base}/atendimento/config`);
  }
  salvarAtendimentoConfig(v: AtendimentoConfigInput): Observable<AtendimentoConfig> {
    return this.http.put<AtendimentoConfig>(`${this.base}/atendimento/config`, v);
  }
  gerarTokenWebhook(): Observable<TokenWebhook> {
    return this.http.post<TokenWebhook>(`${this.base}/atendimento/config/token`, null);
  }
  conexaoWhatsapp(): Observable<ConexaoWhatsapp> {
    return this.http.get<ConexaoWhatsapp>(`${this.base}/atendimento/config/conexao`);
  }
  qrWhatsapp(): Observable<QrWhatsapp> {
    return this.http.get<QrWhatsapp>(`${this.base}/atendimento/config/conexao/qr`);
  }
  conectarWhatsapp(): Observable<ConexaoWhatsapp> {
    return this.http.post<ConexaoWhatsapp>(`${this.base}/atendimento/config/conexao/conectar`, null);
  }
  desconectarWhatsapp(): Observable<ConexaoWhatsapp> {
    return this.http.post<ConexaoWhatsapp>(`${this.base}/atendimento/config/conexao/desconectar`, null);
  }
  conversas(filtro: FiltroConversas, busca: string, pagina = 0): Observable<ListaConversas> {
    let params = new HttpParams().set('filtro', filtro).set('pagina', pagina).set('tamanho', 30);
    if (busca) params = params.set('busca', busca);
    return this.http.get<ListaConversas>(`${this.base}/atendimento/conversas`, { params });
  }
  conversa(id: number): Observable<DetalheConversa> {
    return this.http.get<DetalheConversa>(`${this.base}/atendimento/conversas/${id}`);
  }
  /** Sem `depois`: as ultimas mensagens; com ele, so as mais novas que esse id. */
  mensagensConversa(id: number, depois?: number): Observable<MensagemConversa[]> {
    const params = depois ? new HttpParams().set('depois', depois) : undefined;
    return this.http.get<MensagemConversa[]>(`${this.base}/atendimento/conversas/${id}/mensagens`, { params });
  }
  marcarConversaLida(id: number): Observable<unknown> {
    return this.http.post(`${this.base}/atendimento/conversas/${id}/lida`, null);
  }
  assumirConversa(id: number): Observable<ConversaResumo> {
    return this.http.post<ConversaResumo>(`${this.base}/atendimento/conversas/${id}/assumir`, null);
  }
  responderConversa(id: number, texto: string): Observable<MensagemConversa> {
    return this.http.post<MensagemConversa>(`${this.base}/atendimento/conversas/${id}/mensagens`, { texto });
  }
  finalizarConversa(id: number): Observable<ConversaResumo> {
    return this.http.post<ConversaResumo>(`${this.base}/atendimento/conversas/${id}/finalizar`, null);
  }

  vagas(empresaId?: number): Observable<MapaVagas> {
    const params = empresaId ? new HttpParams().set('empresaId', empresaId) : new HttpParams();
    return this.http.get<MapaVagas>(`${this.base}/vagas`, { params });
  }
  gerarVagas(empresaId: number, quantidade: number): Observable<ResumoVagas> {
    return this.http.post<ResumoVagas>(`${this.base}/vagas/gerar`, { empresaId, quantidade });
  }
  alterarVaga(id: number, status: StatusVaga): Observable<Vaga> {
    return this.http.patch<Vaga>(`${this.base}/vagas/${id}/status`, { status });
  }
}
