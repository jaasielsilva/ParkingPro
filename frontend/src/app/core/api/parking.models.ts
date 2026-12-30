import { Papel } from '../auth/auth.models';

export interface Page<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export type SituacaoMensalidade = 'TODAS' | 'ABERTA' | 'A_VENCER' | 'VENCIDAS' | 'PAGA' | 'CANCELADA';

/** EXCLUIDOS: exclusao logica, so o administrador ve. */
export type SituacaoRegistro = 'VIGENTES' | 'EXCLUIDOS';

export interface Empresa {
  id: number;
  nome: string;
  cnpj: string | null;
  ativa: boolean;
  vagas: number;
  ocupadas: number;
  mensalistas: number;
  excluidoEm?: string | null;
  exclusaoMotivo?: string | null;
}

/** Linha da lista: documento e telefone ja chegam mascarados do servidor. */
export interface ClienteResumo {
  id: number;
  empresaId: number;
  nome: string;
  documento: string;
  placa: string | null;
  telefone: string | null;
  temEmail: boolean;
  valorMensalidade: number;
  diaVencimento: number;
  ativo: boolean;
  vencidas: number;
  excluidoEm?: string | null;
  exclusaoMotivo?: string | null;
}

/** Dados completos: cada abertura fica registrada na auditoria. */
export interface ClienteFicha {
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
  excluidoEm?: string | null;
  exclusaoMotivo?: string | null;
}

export interface Pessoa {
  id: number;
  nome: string;
  email: string;
  papel: Papel;
  ativo: boolean;
  convitePendente: boolean;
  mfaAtivo: boolean;
}

export type StatusMensalidade = 'ABERTA' | 'PAGA' | 'CANCELADA';

export interface Mensalidade {
  id: number;
  empresaId: number;
  empresaNome: string | null;
  clienteId: number;
  clienteNome: string | null;
  documento: string | null;
  competencia: string;
  valor: number;
  vencimento: string;
  status: StatusMensalidade;
  vencida: boolean;
  podeReenviar: boolean;
  cancelamentoMotivo: string | null;
  /** Situacao da cobranca mais recente no Asaas; nula quando nunca foi emitida por la. */
  cobranca: StatusCobranca | null;
}

export type StatusCobranca =
  | 'PENDENTE'
  | 'ABERTA'
  | 'A_LIBERAR'
  | 'RECEBIDA'
  | 'RECEBIDA_FORA'
  | 'ENCERRANDO'
  | 'CANCELADA'
  | 'ESTORNANDO'
  | 'ESTORNADA'
  | 'CONTESTADA'
  | 'ERRO';

export interface ResumoCobrancas {
  recebido: number;
  /** Cartao aprovado cujo dinheiro ainda nao chegou. */
  aLiberar: number;
  aReceber: number;
  aVencer: number;
  vencido: number;
  quantidade: number;
  vencidas: number;
}

/** O que a emissao do mes vai fazer, para conferir antes de confirmar. */
export interface PreviaEmissao {
  competencia: string;
  novas: number;
  total: number;
  jaExistentes: number;
  problemas: { clienteId: number; nome: string; motivo: string }[];
}

export type StatusPagamento = 'CONFIRMADO' | 'EM_CONFERENCIA' | 'REJEITADO' | 'A_LIBERAR' | 'ESTORNADO';

export interface Pagamento {
  id: number;
  clienteId: number | null;
  clienteNome: string | null;
  mensalidadeId: number | null;
  valor: number;
  pagoEm: string;
  origem: 'MANUAL' | 'PLANILHA' | 'ASAAS';
  status: StatusPagamento;
  documentoInformado: string | null;
  observacao: string | null;
  /** Diferenca aceita na conferencia (valor pago menos valor cobrado). */
  ajuste: number | null;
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
  clienteNome: string | null;
  excluidoEm?: string | null;
  exclusaoMotivo?: string | null;
}

export type ModuloAuditoria =
  | 'ACESSO'
  | 'EQUIPE'
  | 'CLIENTES'
  | 'ESTACIONAMENTOS'
  | 'COBRANCAS'
  | 'PAGAMENTOS'
  | 'ATENDIMENTO'
  | 'RELATORIOS'
  | 'AUDITORIA'
  | 'SISTEMA';

export interface EventoAuditoria {
  id: number;
  ocorridoEm: string;
  tipo: string;
  rotulo: string;
  modulo: ModuloAuditoria;
  moduloRotulo: string;
  resultado: 'SUCESSO' | 'FALHA';
  usuarioId: number | null;
  usuarioNome: string | null;
  emailInformado: string | null;
  ip: string | null;
  correlationId: string | null;
  detalhe: string | null;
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
  /** Os campos financeiros vem nulos (ou vazios) para o operador. */
  cobrancas: ResumoCobrancas | null;
  recebido: { valor: number; mesAnterior: number; variacaoPercentual: number | null } | null;
  reconciliacao: { baixadosHoje: number; valorBaixadoHoje: number; aguardandoConferencia: number } | null;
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

export type SituacaoConversa = 'ASSISTENTE' | 'EM_ATENDIMENTO' | 'FINALIZADA';
export type FiltroConversas = 'TODAS' | 'NAO_LIDAS' | 'EM_ATENDIMENTO' | 'FINALIZADAS';

export interface ConversaResumo {
  id: number;
  /** Nome do cliente cadastrado, ou o do WhatsApp, ou o telefone. */
  nome: string;
  telefone: string;
  clienteId: number | null;
  situacao: SituacaoConversa;
  naoLidas: number;
  previa: string | null;
  atendenteId: number | null;
  atendenteNome: string | null;
  ultimaInteracao: string;
}

export interface ContagensConversas {
  todas: number;
  naoLidas: number;
  emAtendimento: number;
  finalizadas: number;
}

export interface ListaConversas {
  itens: ConversaResumo[];
  total: number;
  pagina: number;
  paginas: number;
  contagens: ContagensConversas;
}

export interface MensagemConversa {
  id: number;
  direcao: 'ENTRADA' | 'SAIDA';
  origem: 'CONTATO' | 'BOT' | 'ATENDENTE';
  conteudo: string;
  criadoEm: string;
}

export interface ClienteConversa {
  id: number;
  nome: string;
  documento: string;
  placa: string | null;
  valorMensalidade: number;
  /** Nulo para o operador. */
  mensalidadesAbertas: number | null;
  totalAberto: number | null;
}

export interface PedidoConversa {
  id: number;
  motivo: string;
  status: StatusPedido;
  observacao: string | null;
  criadoEm: string;
}

export interface DetalheConversa {
  conversa: ConversaResumo;
  cliente: ClienteConversa | null;
  pedidos: PedidoConversa[];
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

export type EstadoConexao =
  | 'NAO_APLICAVEL'
  | 'INDISPONIVEL'
  | 'SEM_SESSAO'
  | 'INICIANDO'
  | 'AGUARDANDO_QR'
  | 'CONECTADO'
  | 'PARADA'
  | 'FALHA';

/** Estado do numero de WhatsApp (canal WAHA) conectado por QR code. */
export interface ConexaoWhatsapp {
  estado: EstadoConexao;
  /** So com estado CONECTADO. */
  numero: string | null;
}

/** QR code como data URL (imagem), renovado pelo WhatsApp a cada poucos segundos. */
export interface QrWhatsapp {
  imagem: string;
}

/** O token so aparece nesta resposta; no servidor fica apenas o hash. */
export interface TokenWebhook {
  token: string;
  cabecalho: string;
  webhookPath: string;
}
