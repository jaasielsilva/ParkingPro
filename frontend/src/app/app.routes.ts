import { Routes } from '@angular/router';
import { authGuard, guestGuard, papelGuard } from './core/auth/auth.guards';
import { Shell } from './layout/shell/shell';

const gestao = [papelGuard('ADMIN', 'FINANCEIRO')];
const admin = [papelGuard('ADMIN')];

export const routes: Routes = [
  // ---- Telas publicas de autenticacao ----
  {
    path: 'login',
    title: 'Entrar',
    canActivate: [guestGuard],
    loadComponent: () => import('./features/auth/login/login').then((m) => m.Login),
  },
  {
    path: 'cadastro',
    title: 'Criar conta',
    canActivate: [guestGuard],
    loadComponent: () => import('./features/auth/register/register').then((m) => m.Register),
  },
  {
    path: 'esqueci-senha',
    title: 'Esqueci minha senha',
    loadComponent: () =>
      import('./features/auth/forgot-password/forgot-password').then((m) => m.ForgotPassword),
  },
  {
    path: 'redefinir-senha',
    title: 'Redefinir senha',
    loadComponent: () =>
      import('./features/auth/reset-password/reset-password').then((m) => m.ResetPassword),
  },
  {
    path: 'verificar-email',
    title: 'Confirmar e-mail',
    loadComponent: () =>
      import('./features/auth/verify-email/verify-email').then((m) => m.VerifyEmail),
  },

  // ---- Area logada: layout com cabecalho, menu lateral e rodape. Novas telas entram como children. ----
  {
    path: '',
    component: Shell,
    canActivate: [authGuard],
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'inicio' },
      {
        path: 'inicio',
        title: 'Início',
        loadComponent: () => import('./features/dashboard/dashboard').then((m) => m.Dashboard),
      },
      {
        path: 'cobrancas',
        title: 'Cobranças',
        canActivate: gestao,
        loadComponent: () => import('./features/cobrancas/cobrancas').then((m) => m.Cobrancas),
      },
      {
        path: 'cobrancas/pagamentos',
        title: 'Pagamentos',
        canActivate: gestao,
        loadComponent: () => import('./features/pagamentos/pagamentos').then((m) => m.Pagamentos),
      },
      {
        path: 'cobrancas/:id',
        title: 'Cobrança',
        canActivate: gestao,
        loadComponent: () => import('./features/cobrancas/detalhe/cobranca-detalhe').then((m) => m.CobrancaDetalhe),
      },
      {
        path: 'clientes',
        title: 'Clientes',
        loadComponent: () => import('./features/clientes/clientes').then((m) => m.Clientes),
      },
      {
        path: 'clientes/novo',
        title: 'Novo cliente',
        canActivate: gestao,
        loadComponent: () => import('./features/clientes/ficha/cliente-ficha').then((m) => m.ClienteFichaPage),
      },
      {
        path: 'clientes/:id',
        title: 'Cliente',
        canActivate: gestao,
        loadComponent: () => import('./features/clientes/ficha/cliente-ficha').then((m) => m.ClienteFichaPage),
      },
      {
        path: 'estacionamentos',
        title: 'Estacionamentos',
        loadComponent: () => import('./features/estacionamentos/estacionamentos').then((m) => m.Estacionamentos),
      },
      {
        path: 'estacionamentos/:id',
        title: 'Mapa de vagas',
        loadComponent: () => import('./features/mapa-vagas/mapa-vagas').then((m) => m.MapaVagas),
      },
      {
        path: 'atendimento',
        title: 'Atendimento',
        loadComponent: () => import('./features/atendimento/atendimento').then((m) => m.Atendimento),
      },
      {
        path: 'relatorios',
        title: 'Relatórios',
        canActivate: gestao,
        loadComponent: () => import('./features/relatorios/relatorios').then((m) => m.Relatorios),
      },
      {
        path: 'configuracoes',
        title: 'Configurações',
        loadComponent: () => import('./features/configuracoes/central/central').then((m) => m.ConfiguracoesCentral),
      },
      {
        path: 'configuracoes/seguranca',
        title: 'Senha e segurança',
        loadComponent: () => import('./features/account/security/security').then((m) => m.Security),
      },
      {
        path: 'configuracoes/equipe',
        title: 'Equipe',
        canActivate: admin,
        loadComponent: () => import('./features/configuracoes/equipe/equipe').then((m) => m.Equipe),
      },
      {
        path: 'configuracoes/acessos',
        title: 'Perfis e acessos',
        canActivate: admin,
        loadComponent: () => import('./features/configuracoes/acessos/acessos').then((m) => m.Acessos),
      },
      {
        path: 'configuracoes/revisao-acessos',
        title: 'Revisão de acessos',
        canActivate: admin,
        loadComponent: () => import('./features/configuracoes/revisao-acessos/revisao-acessos').then((m) => m.RevisaoAcessos),
      },
      {
        path: 'configuracoes/auditoria',
        title: 'Auditoria',
        canActivate: admin,
        loadComponent: () => import('./features/configuracoes/auditoria/auditoria').then((m) => m.Auditoria),
      },
      {
        path: 'configuracoes/recebimento',
        title: 'Recebimento',
        canActivate: admin,
        loadComponent: () => import('./features/configuracoes/recebimento/recebimento').then((m) => m.RecebimentoPage),
      },
      {
        path: 'configuracoes/whatsapp',
        title: 'WhatsApp',
        canActivate: admin,
        loadComponent: () => import('./features/atendimento/configuracao/atendimento-config').then((m) => m.AtendimentoConfigPage),
      },

      // Enderecos antigos (favoritos, e-mails ja enviados e o app instalado no celular).
      { path: 'mensalidades', redirectTo: 'cobrancas' },
      { path: 'pagamentos', redirectTo: 'cobrancas/pagamentos' },
      { path: 'empresas', redirectTo: 'estacionamentos' },
      { path: 'mapa-vagas', redirectTo: 'estacionamentos' },
      { path: 'seguranca', redirectTo: 'configuracoes/seguranca' },
      { path: 'atendimento/configuracao', redirectTo: 'configuracoes/whatsapp' },
      {
        path: '**',
        title: 'Página não encontrada',
        loadComponent: () => import('./features/not-found/not-found').then((m) => m.NotFound),
      },
    ],
  },
];
