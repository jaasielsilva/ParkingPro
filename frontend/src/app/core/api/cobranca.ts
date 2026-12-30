import { Mensalidade, Pagamento, StatusCobranca, StatusPagamento } from './parking.models';

export interface Etiqueta {
  rotulo: string;
  classe: string;
}

const etiqueta = (rotulo: string, cor: 'ok' | 'warn' | 'bad' | 'muted'): Etiqueta => ({
  rotulo,
  classe: `pp-badge pp-badge--${cor}`,
});

const PAGAMENTO: Record<StatusPagamento, Etiqueta> = {
  CONFIRMADO: etiqueta('Confirmado', 'ok'),
  A_LIBERAR: etiqueta('A liberar', 'warn'),
  EM_CONFERENCIA: etiqueta('Em conferência', 'warn'),
  REJEITADO: etiqueta('Rejeitado', 'muted'),
  ESTORNADO: etiqueta('Estornado', 'muted'),
};

const ASAAS: Record<StatusCobranca, Etiqueta> = {
  PENDENTE: etiqueta('Sendo criada', 'warn'),
  ABERTA: etiqueta('Aguardando pagamento', 'warn'),
  A_LIBERAR: etiqueta('Paga, a liberar', 'ok'),
  RECEBIDA: etiqueta('Recebida', 'ok'),
  RECEBIDA_FORA: etiqueta('Paga por fora', 'ok'),
  ENCERRANDO: etiqueta('Encerrando', 'warn'),
  CANCELADA: etiqueta('Cancelada', 'muted'),
  ESTORNANDO: etiqueta('Estorno em andamento', 'warn'),
  ESTORNADA: etiqueta('Estornada', 'muted'),
  CONTESTADA: etiqueta('Contestada no cartão', 'bad'),
  ERRO: etiqueta('Recusada pelo Asaas', 'bad'),
};

/** Rotulo e cor da situacao de uma cobranca, iguais em todas as telas. */
export function situacaoCobranca(m: Pick<Mensalidade, 'status' | 'vencida'>): Etiqueta {
  if (m.status === 'PAGA') return etiqueta('Recebida', 'ok');
  if (m.status === 'CANCELADA') return etiqueta('Cancelada', 'muted');
  return m.vencida ? etiqueta('Vencida', 'bad') : etiqueta('A vencer', 'warn');
}

export function situacaoPagamento(p: Pick<Pagamento, 'status'>): Etiqueta {
  return PAGAMENTO[p.status];
}

/** Situacao da cobranca dentro do Asaas. */
export function situacaoAsaas(s: StatusCobranca): Etiqueta {
  return ASAAS[s];
}

export function origemPagamento(p: Pick<Pagamento, 'origem'>): string {
  return { PLANILHA: 'Planilha', MANUAL: 'Registro manual', ASAAS: 'Asaas' }[p.origem];
}

export function formaPagamento(forma: string | null): string {
  if (forma === 'PIX') return 'Pix';
  if (forma === 'BOLETO') return 'Boleto';
  if (forma === 'CREDIT_CARD') return 'Cartão de crédito';
  return forma === 'DEBIT_CARD' ? 'Cartão de débito' : 'O cliente escolhe (Pix, boleto ou cartão)';
}
