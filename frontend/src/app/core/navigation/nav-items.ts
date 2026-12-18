import { Papel } from '../auth/auth.models';

export interface NavItem {
  label: string;
  /** Nome do icone Material Symbols. */
  icon: string;
  route: string;
  /** Se informado, o item so aparece para estes papeis (a protecao real e no backend). */
  roles?: Papel[];
}

/** Menu lateral do ParkingPro (mesma ordem do layout aprovado). */
export const NAV_ITEMS: NavItem[] = [
  { label: 'Dashboard', icon: 'home', route: '/inicio' },
  { label: 'Empresas', icon: 'apartment', route: '/empresas' },
  { label: 'Clientes', icon: 'groups', route: '/clientes' },
  { label: 'Mensalidades', icon: 'calendar_month', route: '/mensalidades' },
  { label: 'Pagamentos', icon: 'credit_card', route: '/pagamentos' },
  { label: 'Atendimento', icon: 'support_agent', route: '/atendimento' },
  { label: 'Mapa de Vagas', icon: 'location_on', route: '/mapa-vagas' },
  { label: 'Relatórios', icon: 'bar_chart', route: '/relatorios' },
  { label: 'Configurações', icon: 'settings', route: '/seguranca' },
];
