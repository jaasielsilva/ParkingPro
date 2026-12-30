import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { Papel } from './auth.models';
import { AuthService } from './auth.service';

/**
 * Protege a navegacao (UX). A seguranca real e do backend: todo endpoint valida o token e a sessao.
 * A sessao ja foi restaurada pelo cookie de refresh na inicializacao do app (restoreSession).
 */
export const authGuard: CanActivateFn = (_route, state) => {
  const auth = inject(AuthService);
  if (auth.hasSession()) return true;
  return inject(Router).createUrlTree(['/login'], { queryParams: { returnUrl: state.url } });
};

/** Impede usuario ja logado de ver as telas de login/cadastro. */
export const guestGuard: CanActivateFn = () => {
  return inject(AuthService).hasSession() ? inject(Router).createUrlTree(['/']) : true;
};

/** Esconde telas que o papel nao usa (so UX: o servidor recusa as chamadas de qualquer forma). */
export const papelGuard =
  (...papeis: Papel[]): CanActivateFn =>
  () => {
    const papel = inject(AuthService).user()?.papel;
    return (papel !== undefined && papeis.includes(papel)) || inject(Router).createUrlTree(['/inicio']);
  };
