import { routes } from './app.routes';
import { NAV_ITEMS } from './core/navigation/nav-items';

describe('rotas', () => {
  const filhas = routes.find((r) => r.children)!.children!;
  const existe = (p: string) => filhas.some((r) => r.path === p && r.loadComponent);

  it('todo item do menu e todo endereco antigo leva a uma tela que existe', () => {
    expect(NAV_ITEMS.length).toBe(7);
    for (const i of NAV_ITEMS) expect(existe(i.route.slice(1)), i.route).toBe(true);
    for (const antigo of ['mensalidades', 'pagamentos', 'empresas', 'mapa-vagas', 'seguranca', 'atendimento/configuracao']) {
      const destino = filhas.find((r) => r.path === antigo)?.redirectTo;
      expect(existe(String(destino)), antigo).toBe(true);
    }
  });

  it('telas de dinheiro e de administracao tem guarda de papel', () => {
    for (const p of ['cobrancas', 'cobrancas/pagamentos', 'cobrancas/:id', 'clientes/:id', 'relatorios', 'configuracoes/equipe']) {
      expect(filhas.find((r) => r.path === p)?.canActivate?.length, p).toBe(1);
    }
  });
});
