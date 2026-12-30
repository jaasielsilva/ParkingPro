import { signal } from '@angular/core';
import { Papel } from './auth.models';
import { AuthService } from './auth.service';

/** Para testes de tela: uma sessao com o papel dado, sem passar pelo login. */
export function comPapel(papel: Papel) {
  return {
    provide: AuthService,
    useValue: {
      user: signal({ id: 1, nome: 'Ana', papel }),
      isAdmin: signal(papel === 'ADMIN'),
      isGestao: signal(papel !== 'USER'),
      hasSession: () => true,
    },
  };
}
