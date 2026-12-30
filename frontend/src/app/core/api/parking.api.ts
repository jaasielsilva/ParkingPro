import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { Papel } from '../auth/auth.models';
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
  ClienteFicha,
  ClienteResumo,
  Conciliacao,
  Dashboard,
  Empresa,
  EventoAuditoria,
  MapaVagas,
  Mensalidade,
  ModuloAuditoria,
  Page,
  Pagamento,
  Pessoa,
  PreviaEmissao,
  ResumoCobrancas,
  ResumoVagas,
  SituacaoMensalidade,
  SituacaoRegistro,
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
export type FiltroCobrancas = { mes: string; situacao: SituacaoMensalidade; empresaId?: number; busca?: string };
/** Datas yyyy-MM-dd, inclusive; campo vazio = sem o filtro. */
export type FiltroAuditoria = {
  de?: string;
  ate?: string;
  modulo?: ModuloAuditoria | '';
  pessoa?: number;
  resultado?: 'SUCESSO' | 'FALHA' | '';
  /** Id do evento mais novo ja visto: mantem as paginas estaveis enquanto a trilha cresce. */
  ateId?: number;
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

function semVazios(v: Record<string, string | number | undefined>): Record<string, string | number> {
  return Object.fromEntries(Object.entries(v).filter(([, x]) => x !== undefined && x !== '')) as Record<string, string | number>;
}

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

  empresas(situacao?: SituacaoRegistro): Observable<Empresa[]> {
    return this.http.get<Empresa[]>(`${this.base}/empresas`, { params: semVazios({ situacao }) });
  }
  criarEmpresa(v: EmpresaInput): Observable<Empresa> {
    return this.http.post<Empresa>(`${this.base}/empresas`, v);
  }
  atualizarEmpresa(id: number, v: EmpresaInput): Observable<Empresa> {
    return this.http.put<Empresa>(`${this.base}/empresas/${id}`, v);
  }
  /** Exclusao logica: o motivo vai no corpo, para nao aparecer em log de acesso. */
  excluirEmpresa(id: number, motivo: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/empresas/${id}`, { body: { motivo } });
  }
  restaurarEmpresa(id: number): Observable<Empresa> {
    return this.http.post<Empresa>(`${this.base}/empresas/${id}/restaurar`, null);
  }

  clientes(busca: string, page: number, size: number, empresaId?: number, situacao?: SituacaoRegistro): Observable<Page<ClienteResumo>> {
    let params = new HttpParams().set('page', page).set('size', size);
    if (busca.trim()) params = params.set('busca', busca.trim());
    if (empresaId) params = params.set('empresaId', empresaId);
    if (situacao) params = params.set('situacao', situacao);
    return this.http.get<Page<ClienteResumo>>(`${this.base}/clientes`, { params });
  }
  cliente(id: number): Observable<ClienteFicha> {
    return this.http.get<ClienteFicha>(`${this.base}/clientes/${id}`);
  }
  criarCliente(v: ClienteInput): Observable<ClienteFicha> {
    return this.http.post<ClienteFicha>(`${this.base}/clientes`, v);
  }
  atualizarCliente(id: number, v: ClienteInput): Observable<ClienteFicha> {
    return this.http.put<ClienteFicha>(`${this.base}/clientes/${id}`, v);
  }
  excluirCliente(id: number, motivo: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/clientes/${id}`, { body: { motivo } });
  }
  restaurarCliente(id: number): Observable<ClienteFicha> {
    return this.http.post<ClienteFicha>(`${this.base}/clientes/${id}/restaurar`, null);
  }
  eliminarContatos(id: number): Observable<ClienteFicha> {
    return this.http.post<ClienteFicha>(`${this.base}/clientes/${id}/eliminar-contatos`, null);
  }
  dadosDoTitular(id: number): Observable<Blob> {
    return this.http.get(`${this.base}/relatorios/titular/${id}`, { responseType: 'blob' });
  }

  /** `mes` no formato yyyy-MM, ou "todos". */
  mensalidades(f: FiltroCobrancas, page: number, size: number): Observable<Page<Mensalidade>> {
    let params = new HttpParams().set('mes', f.mes).set('situacao', f.situacao).set('page', page).set('size', size);
    if (f.empresaId) params = params.set('empresaId', f.empresaId);
    if (f.busca?.trim()) params = params.set('busca', f.busca.trim());
    return this.http.get<Page<Mensalidade>>(`${this.base}/mensalidades`, { params });
  }
  mensalidade(id: number): Observable<Mensalidade> {
    return this.http.get<Mensalidade>(`${this.base}/mensalidades/${id}`);
  }
  /** Tudo o que o cliente tem em aberto, de qualquer mes. */
  mensalidadesAbertas(clienteId: number): Observable<Mensalidade[]> {
    return this.http.get<Mensalidade[]>(`${this.base}/mensalidades/abertas`, {
      params: new HttpParams().set('clienteId', clienteId),
    });
  }
  mensalidadesDoCliente(clienteId: number): Observable<Mensalidade[]> {
    return this.http.get<Mensalidade[]>(`${this.base}/mensalidades/cliente/${clienteId}`);
  }
  resumoMensalidades(mes: string): Observable<ResumoCobrancas> {
    return this.http.get<ResumoCobrancas>(`${this.base}/mensalidades/resumo`, { params: new HttpParams().set('mes', mes) });
  }
  previaEmissao(mes: string): Observable<PreviaEmissao> {
    return this.http.get<PreviaEmissao>(`${this.base}/mensalidades/previa`, { params: new HttpParams().set('mes', mes) });
  }
  gerarMensalidades(mes: string): Observable<{ geradas: number; jaExistentes: number }> {
    return this.http.post<{ geradas: number; jaExistentes: number }>(`${this.base}/mensalidades/gerar`, null, {
      params: new HttpParams().set('mes', mes),
    });
  }
  cancelarMensalidade(id: number, motivo: string): Observable<Mensalidade> {
    return this.http.post<Mensalidade>(`${this.base}/mensalidades/${id}/cancelar`, { motivo });
  }

  pagamentos(page: number, size: number, status?: StatusPagamento): Observable<Page<Pagamento>> {
    let params = new HttpParams().set('page', page).set('size', size);
    if (status) params = params.set('status', status);
    return this.http.get<Page<Pagamento>>(`${this.base}/pagamentos`, { params });
  }
  pagamentosDaMensalidade(id: number): Observable<Pagamento[]> {
    return this.http.get<Pagamento[]>(`${this.base}/pagamentos/mensalidade/${id}`);
  }
  /** `data` (yyyy-MM-dd) e o dia em que o dinheiro entrou. */
  baixaManual(mensalidadeId: number, data: string): Observable<Pagamento> {
    return this.http.post<Pagamento>(`${this.base}/pagamentos/baixa`, { mensalidadeId, data });
  }
  reenviarComprovante(mensalidadeId: number): Observable<void> {
    return this.http.post<void>(`${this.base}/pagamentos/comprovante`, { mensalidadeId });
  }
  conciliar(csv: string): Observable<Conciliacao> {
    return this.http.post<Conciliacao>(`${this.base}/pagamentos/conciliacao`, { csv });
  }
  /** Sem motivo, o servidor so aceita quando valor e pagador batem com a cobranca. */
  confirmarPagamento(id: number, mensalidadeId: number, motivo: string | null): Observable<Pagamento> {
    return this.http.post<Pagamento>(`${this.base}/pagamentos/${id}/confirmar`, { mensalidadeId, motivo });
  }
  rejeitarPagamento(id: number, motivo: string): Observable<Pagamento> {
    return this.http.post<Pagamento>(`${this.base}/pagamentos/${id}/rejeitar`, { motivo });
  }

  relatorio(tipo: 'cobrancas' | 'pagamentos', mes: string): Observable<Blob> {
    return this.http.get(`${this.base}/relatorios/${tipo}.csv`, {
      params: new HttpParams().set('mes', mes),
      responseType: 'blob',
    });
  }

  auditoria(f: FiltroAuditoria, page: number, size: number): Observable<Page<EventoAuditoria>> {
    return this.http.get<Page<EventoAuditoria>>(`${this.base}/admin/auditoria`, { params: semVazios({ ...f, page, size }) });
  }
  auditoriaCsv(f: FiltroAuditoria): Observable<Blob> {
    return this.http.get(`${this.base}/admin/auditoria.csv`, { params: semVazios(f), responseType: 'blob' });
  }

  equipe(): Observable<Pessoa[]> {
    return this.http.get<Pessoa[]>(`${this.base}/admin/equipe`);
  }
  convidar(v: { nome: string; email: string; papel: Papel }): Observable<Pessoa> {
    return this.http.post<Pessoa>(`${this.base}/admin/equipe`, v);
  }
  alterarAcesso(id: number, v: { papel: Papel; ativo: boolean }): Observable<Pessoa> {
    return this.http.put<Pessoa>(`${this.base}/admin/equipe/${id}`, v);
  }
  reenviarConvite(id: number): Observable<void> {
    return this.http.post<void>(`${this.base}/admin/equipe/${id}/convite`, null);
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

  vagas(empresaId?: number, situacao?: SituacaoRegistro): Observable<MapaVagas> {
    return this.http.get<MapaVagas>(`${this.base}/vagas`, { params: semVazios({ empresaId, situacao }) });
  }
  gerarVagas(empresaId: number, quantidade: number): Observable<ResumoVagas> {
    return this.http.post<ResumoVagas>(`${this.base}/vagas/gerar`, { empresaId, quantidade });
  }
  alterarVaga(id: number, status: StatusVaga, clienteId: number | null = null): Observable<Vaga> {
    return this.http.patch<Vaga>(`${this.base}/vagas/${id}/status`, { status, clienteId });
  }
  excluirVaga(id: number, motivo: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/vagas/${id}`, { body: { motivo } });
  }
  restaurarVaga(id: number): Observable<Vaga> {
    return this.http.post<Vaga>(`${this.base}/vagas/${id}/restaurar`, null);
  }
}
