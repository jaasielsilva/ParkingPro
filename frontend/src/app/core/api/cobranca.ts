import { Mensalidade, Pagamento } from './parking.models';

/** Rotulo e cor da situacao de uma cobranca, iguais em todas as telas. */
export function situacaoCobranca(m: Pick<Mensalidade, 'status' | 'vencida'>): { rotulo: string; classe: string } {
  if (m.status === 'PAGA') return { rotulo: 'Recebida', classe: 'pp-badge pp-badge--ok' };
  if (m.status === 'CANCELADA') return { rotulo: 'Cancelada', classe: 'pp-badge pp-badge--muted' };
  return m.vencida
    ? { rotulo: 'Vencida', classe: 'pp-badge pp-badge--bad' }
    : { rotulo: 'A vencer', classe: 'pp-badge pp-badge--warn' };
}

export function situacaoPagamento(p: Pick<Pagamento, 'status'>): { rotulo: string; classe: string } {
  if (p.status === 'CONFIRMADO') return { rotulo: 'Confirmado', classe: 'pp-badge pp-badge--ok' };
  return p.status === 'EM_CONFERENCIA'
    ? { rotulo: 'Em conferência', classe: 'pp-badge pp-badge--warn' }
    : { rotulo: 'Rejeitado', classe: 'pp-badge pp-badge--muted' };
}

export function origemPagamento(p: Pick<Pagamento, 'origem'>): string {
  return p.origem === 'PLANILHA' ? 'Planilha' : 'Registro manual';
}
