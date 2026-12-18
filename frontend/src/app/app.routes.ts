import { Routes } from '@angular/router';
import { authGuard, guestGuard } from './core/auth/auth.guards';
import { Shell } from './layout/shell/shell';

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
        title: 'Dashboard',
        loadComponent: () => import('./features/dashboard/dashboard').then((m) => m.Dashboard),
      },
      {
        path: 'empresas',
        title: 'Empresas',
        loadComponent: () => import('./features/empresas/empresas').then((m) => m.Empresas),
      },
      {
        path: 'clientes',
        title: 'Clientes',
        loadComponent: () => import('./features/clientes/clientes').then((m) => m.Clientes),
      },
      {
        path: 'mensalidades',
        title: 'Mensalidades',
        loadComponent: () =>
          import('./features/mensalidades/mensalidades').then((m) => m.Mensalidades),
      },
      {
        path: 'pagamentos',
        title: 'Pagamentos',
        loadComponent: () => import('./features/pagamentos/pagamentos').then((m) => m.Pagamentos),
      },
      {
        path: 'atendimento',
        title: 'Atendimento',
        loadComponent: () => import('./features/atendimento/atendimento').then((m) => m.Atendimento),
      },
      {
        path: 'atendimento/configuracao',
        title: 'Canal do WhatsApp',
        loadComponent: () =>
          import('./features/atendimento/configuracao/atendimento-config').then((m) => m.AtendimentoConfigPage),
      },
      {
        path: 'mapa-vagas',
        title: 'Mapa de Vagas',
        loadComponent: () => import('./features/mapa-vagas/mapa-vagas').then((m) => m.MapaVagas),
      },
      {
        path: 'relatorios',
        title: 'Relatórios',
        loadComponent: () => import('./features/relatorios/relatorios').then((m) => m.Relatorios),
      },
      {
        path: 'seguranca',
        title: 'Configurações',
        loadComponent: () => import('./features/account/security/security').then((m) => m.Security),
      },
      {
        path: '**',
        title: 'Página não encontrada',
        loadComponent: () => import('./features/not-found/not-found').then((m) => m.NotFound),
      },
    ],
  },
];
