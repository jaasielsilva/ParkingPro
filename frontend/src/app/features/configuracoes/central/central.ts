import { Component, computed, inject } from '@angular/core';
import { MatIconModule } from '@angular/material/icon';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../../core/auth/auth.service';
import { PageHeader } from '../../../shared/page-header/page-header';

interface Cartao {
  rota: string;
  icone: string;
  titulo: string;
  frase: string;
  /** Mostra no cartao se a verificacao em duas etapas da pessoa esta ligada. */
  mostraMfa?: boolean;
}

interface Grupo {
  id: string;
  titulo: string;
  soAdmin?: boolean;
  cartoes: Cartao[];
}

/** Tela nova de configuracao: rota em app.routes.ts, um cartao aqui e o link de volta (.pp-voltar) na tela. */
const GRUPOS: Grupo[] = [
  {
    id: 'conta',
    titulo: 'Minha conta',
    cartoes: [
      {
        rota: '/configuracoes/seguranca',
        icone: 'key',
        titulo: 'Senha e segurança',
        frase: 'Troque a senha, proteja o acesso e saia de outros dispositivos.',
        mostraMfa: true,
      },
    ],
  },
  {
    id: 'pessoas',
    titulo: 'Pessoas e acesso',
    soAdmin: true,
    cartoes: [
      {
        rota: '/configuracoes/equipe',
        icone: 'group',
        titulo: 'Equipe',
        frase: 'Convide pessoas, defina o papel e desative quem saiu.',
      },
      {
        rota: '/configuracoes/acessos',
        icone: 'admin_panel_settings',
        titulo: 'Perfis e acessos',
        frase: 'Veja o que cada perfil pode ver e fazer no sistema.',
      },
      {
        rota: '/configuracoes/revisao-acessos',
        icone: 'fact_check',
        titulo: 'Revisão de acessos',
        frase: 'Confirme de tempos em tempos quem ainda precisa de acesso.',
      },
    ],
  },
  {
    id: 'recebimento',
    titulo: 'Cobrança',
    soAdmin: true,
    cartoes: [
      {
        rota: '/configuracoes/recebimento',
        icone: 'account_balance',
        titulo: 'Recebimento',
        frase: 'Conecte o Asaas para cobrar por Pix, boleto e cartão.',
      },
    ],
  },
  {
    id: 'registros',
    titulo: 'Segurança e registros',
    soAdmin: true,
    cartoes: [
      {
        rota: '/configuracoes/auditoria',
        icone: 'history',
        titulo: 'Auditoria',
        frase: 'Consulte quem fez o quê e quando.',
      },
    ],
  },
  {
    id: 'canais',
    titulo: 'Canais',
    soAdmin: true,
    cartoes: [
      {
        rota: '/configuracoes/whatsapp',
        icone: 'chat',
        titulo: 'WhatsApp',
        frase: 'Conecte o número que atende seus clientes.',
      },
    ],
  },
];

/** Central de configuracoes: um cartao por assunto, so com o que o papel pode abrir. */
@Component({
  selector: 'app-configuracoes-central',
  imports: [MatIconModule, PageHeader, RouterLink],
  templateUrl: './central.html',
  styleUrl: './central.scss',
})
export class ConfiguracoesCentral {
  protected readonly auth = inject(AuthService);
  protected readonly grupos = computed(() => GRUPOS.filter((g) => !g.soAdmin || this.auth.isAdmin()));
}
