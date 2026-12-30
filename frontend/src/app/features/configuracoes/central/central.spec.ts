import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Type, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Papel } from '../../../core/auth/auth.models';
import { AuthService } from '../../../core/auth/auth.service';
import { Security } from '../../account/security/security';
import { AtendimentoConfigPage } from '../../atendimento/configuracao/atendimento-config';
import { Equipe } from '../equipe/equipe';
import { ConfiguracoesCentral } from './central';

describe('Central de configuracoes', () => {
  function montar(tela: Type<unknown>, papel: Papel, mfaAtivo = false) {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: AuthService,
          useValue: {
            user: signal({ id: 1, nome: 'Ana', papel, mfaAtivo }),
            isAdmin: signal(papel === 'ADMIN'),
            isGestao: signal(papel !== 'USER'),
            hasSession: () => true,
          },
        },
      ],
    });
    const fixture = TestBed.createComponent(tela);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }
  const links = (el: HTMLElement) => [...el.querySelectorAll('a.cartao')].map((a) => a.getAttribute('href'));

  it('administrador ve todos os cartoes, cada um levando ao seu endereco', () => {
    const el = montar(ConfiguracoesCentral, 'ADMIN');
    expect(links(el)).toEqual([
      '/configuracoes/seguranca',
      '/configuracoes/equipe',
      '/configuracoes/acessos',
      '/configuracoes/revisao-acessos',
      '/configuracoes/recebimento',
      '/configuracoes/auditoria',
      '/configuracoes/whatsapp',
    ]);
    expect([...el.querySelectorAll('h2')].map((h) => h.textContent)).toEqual([
      'Minha conta',
      'Pessoas e acesso',
      'Cobrança',
      'Segurança e registros',
      'Canais',
    ]);
  });

  it.each<Papel>(['USER', 'FINANCEIRO'])('%s ve so a propria conta, sem titulo de grupo vazio', (papel) => {
    const el = montar(ConfiguracoesCentral, papel);
    expect(links(el)).toEqual(['/configuracoes/seguranca']);
    expect(el.querySelectorAll('h2').length).toBe(1);
  });

  it('mostra se a verificacao em duas etapas esta ligada', () => {
    expect(montar(ConfiguracoesCentral, 'USER', true).querySelector('.pp-badge--ok')?.textContent).toContain('ligada');
    TestBed.resetTestingModule();
    expect(montar(ConfiguracoesCentral, 'USER').querySelector('.pp-badge--warn')?.textContent).toContain('desligada');
  });

  it.each<[string, Type<unknown>]>([
    ['Senha e segurança', Security],
    ['Equipe', Equipe],
    ['WhatsApp', AtendimentoConfigPage],
  ])('a tela %s tem titulo proprio e o caminho de volta para a central', (titulo, tela) => {
    const el = montar(tela, 'ADMIN');
    expect(el.querySelector('h1')?.textContent).toBe(titulo);
    expect(el.querySelector('a.pp-voltar')?.getAttribute('href')).toBe('/configuracoes');
  });
});
