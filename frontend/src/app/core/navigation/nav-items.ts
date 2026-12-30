import { Papel } from '../auth/auth.models';

export interface NavItem {
  label: string;
  /** Nome do icone Material Symbols. */
  icon: string;
  route: string;
  /** Se informado, o item so aparece para estes papeis (a protecao real e no backend). */
  roles?: Papel[];
}

/** Menu lateral do ParkingPro: sete itens, um por assunto. */
export const NAV_ITEMS: NavItem[] = [
  { label: 'Início', icon: 'home', route: '/inicio' },
  { label: 'Cobranças', icon: 'payments', route: '/cobrancas', roles: ['ADMIN', 'FINANCEIRO'] },
  { label: 'Clientes', icon: 'groups', route: '/clientes' },
  { label: 'Estacionamentos', icon: 'local_parking', route: '/estacionamentos' },
  { label: 'Atendimento', icon: 'support_agent', route: '/atendimento' },
  { label: 'Relatórios', icon: 'bar_chart', route: '/relatorios', roles: ['ADMIN', 'FINANCEIRO'] },
  { label: 'Configurações', icon: 'settings', route: '/configuracoes' },
];
