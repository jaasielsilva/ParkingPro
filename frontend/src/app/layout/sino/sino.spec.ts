import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { comPapel } from '../../core/auth/auth.testing';
import { NotificacoesService } from '../../core/notificacoes/notificacoes.service';
import { Sino } from './sino';

const aviso = (id: number, link: string | null = '/cobrancas/pagamentos') => ({
  id,
  titulo: 'Aviso ' + id,
  mensagem: 'm',
  link,
  criadoEm: new Date(Date.now() - 5 * 60_000).toISOString(),
});

describe('Sino', () => {
  let parar: () => void;

  function montar(avisos: object[]) {
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), comPapel('ADMIN')],
    });
    const http = TestBed.inject(HttpTestingController);
    parar = TestBed.inject(NotificacoesService).iniciar();
    http.expectOne('/api/v1/notificacoes').flush(avisos);
    const fixture = TestBed.createComponent(Sino);
    fixture.detectChanges();
    const sino = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('.sino')!;
    const abrir = () => {
      sino.click();
      fixture.detectChanges();
      return document.querySelector<HTMLElement>('.painel')!;
    };
    return { http, fixture, sino, abrir };
  }

  afterEach(() => {
    parar();
    vi.useRealTimers();
  });

  it('mostra quantas ha e abre a lista com o tempo de cada uma', () => {
    const { sino, abrir } = montar([aviso(1), aviso(2)]);
    expect(sino.getAttribute('aria-label')).toBe('Notificações: 2 não lidas');
    const painel = abrir();
    expect(painel.querySelectorAll('li').length).toBe(2);
    expect(painel.textContent).toContain('há 5 min');
  });

  it('abrir um aviso marca como lido e leva para a tela', () => {
    const { http, abrir } = montar([aviso(1), aviso(2)]);
    const ir = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    abrir().querySelector<HTMLButtonElement>('.corpo')!.click();
    expect(http.expectOne('/api/v1/notificacoes/lidas').request.body).toEqual({ ids: [1] });
    expect(ir).toHaveBeenCalledWith('/cobrancas/pagamentos');
  });

  it('nao navega para fora do app', () => {
    const { http, abrir } = montar([aviso(1, '//outro.site')]);
    const ir = vi.spyOn(TestBed.inject(Router), 'navigateByUrl');
    abrir().querySelector<HTMLButtonElement>('.corpo')!.click();
    http.expectOne('/api/v1/notificacoes/lidas');
    expect(ir).not.toHaveBeenCalled();
  });

  it('balanca so quando chega algo novo com a tela aberta', () => {
    const { http, fixture } = montar([aviso(1)]);
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.balanca')).toBeNull();
    vi.advanceTimersByTime(30_000);
    http.expectOne('/api/v1/notificacoes').flush([aviso(2), aviso(1)]);
    fixture.detectChanges();
    expect(el.querySelector('.balanca')).not.toBeNull();
    expect(el.textContent).toContain('Uma notificação nova');
  });

  it('marcar todas limpa a lista', () => {
    const { http, fixture, abrir } = montar([aviso(1), aviso(2)]);
    abrir().querySelector<HTMLButtonElement>('.todas')!.click();
    fixture.detectChanges();
    expect(http.expectOne('/api/v1/notificacoes/lidas').request.body).toEqual({ ids: [1, 2] });
    expect(document.querySelector('.painel')!.textContent).toContain('Nenhuma notificação nova.');
  });
});
