export interface Page<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export type SituacaoMensalidade = 'TODAS' | 'ABERTA' | 'VENCIDAS' | 'PAGA' | 'CANCELADA';

export interface Empresa {
  id: number;
  nome: string;
  cnpj: string | null;
  ativa: boolean;
}

export interface Cliente {
  id: number;
  empresaId: number;
  nome: string;
  documento: string;
  placa: string | null;
  telefone: string | null;
  email: string | null;
  valorMensalidade: number;
  diaVencimento: number;
  ativo: boolean;
}

export type StatusMensalidade = 'ABERTA' | 'PAGA' | 'CANCELADA';

export interface Mensalidade {
  id: number;
  empresaId: number;
  clienteId: number;
  clienteNome: string | null;
  documento: string | null;
  competencia: string;
  valor: number;
  vencimento: string;
  status: StatusMensalidade;
  vencida: boolean;
  podeReenviar: boolean;
}

export type StatusPagamento = 'CONFIRMADO' | 'EM_CONFERENCIA' | 'REJEITADO';

export interface Pagamento {
  id: number;
  clienteId: number | null;
  clienteNome: string | null;
  mensalidadeId: number | null;
  valor: number;
  pagoEm: string;
  origem: 'MANUAL' | 'PLANILHA';
  status: StatusPagamento;
  documentoInformado: string | null;
  observacao: string | null;
}

export interface Conciliacao {
  lidas: number;
  baixados: number;
  emConferencia: number;
  duplicados: number;
  valorBaixado: number;
  erros: { linha: number; motivo: string }[];
}

export type StatusVaga = 'LIVRE' | 'OCUPADA' | 'RESERVADA';

export interface Vaga {
  id: number;
  empresaId: number;
  codigo: string;
  status: StatusVaga;
  clienteId: number | null;
}

export interface ResumoVagas {
  total: number;
  livres: number;
  ocupadas: number;
  reservadas: number;
}

export interface MapaVagas {
  resumo: ResumoVagas;
  vagas: Vaga[];
}

export interface Dashboard {
  mes: string;
  vagas: {
    total: number;
    ocupadas: number;
    livres: number;
    reservadas: number;
    ocupacaoPercentual: number;
  };
  recebido: { valor: number; mesAnterior: number; variacaoPercentual: number | null };
  reconciliacao: { baixadosHoje: number; valorBaixadoHoje: number; aguardandoConferencia: number };
  ultimosPagamentos: {
    id: number;
    pagoEm: string;
    clienteNome: string;
    valor: number;
    status: StatusPagamento;
  }[];
  recebimentoDiario: { dia: string; recebido: number; pendente: number }[];
  porEmpresa: { empresaId: number; nome: string; recebido: number; percentual: number }[];
}

export type StatusPedido = 'NOVO' | 'EM_ATENDIMENTO' | 'RESOLVIDO';

/** Pedido "falar com a equipe" aberto pelo assistente do WhatsApp. */
export interface Pedido {
  id: number;
  nome: string;
  telefone: string;
  motivo: string;
  status: StatusPedido;
  observacao: string | null;
  clienteId: number | null;
  criadoEm: string;
}

export interface PedidosPagina {
  itens: Pedido[];
  total: number;
  pagina: number;
  paginas: number;
}

export interface AtendimentoConfig {
  ativo: boolean;
  canal: string;
  instancia: string;
  numerosTeste: string | null;
  tokenConfigurado: boolean;
  /** O canal escolhido esta ligado (variaveis de ambiente) neste servidor. */
  canalDisponivel: boolean;
  webhookPath: string | null;
  canaisInstalados: string[];
}

/** O token so aparece nesta resposta; no servidor fica apenas o hash. */
export interface TokenWebhook {
  token: string;
  cabecalho: string;
  webhookPath: string;
}
