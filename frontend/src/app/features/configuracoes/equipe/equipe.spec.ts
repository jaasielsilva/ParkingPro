import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { comPapel } from '../../../core/auth/auth.testing';
import { FeedbackService } from '../../../core/feedback/feedback.service';
import { Equipe } from './equipe';

describe('Equipe', () => {
  const pessoa = (id: number, extra = {}) => ({
    id,
    nome: 'P' + id,
    email: `p${id}@teste.com`,
    papel: 'USER',
    ativo: true,
    convitePendente: false,
    mfaAtivo: false,
    ...extra,
  });

  async function mudarPapel(confirma: boolean) {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        comPapel('ADMIN'),
        { provide: FeedbackService, useValue: { confirmar: vi.fn().mockResolvedValue(confirma), sucesso: vi.fn() } },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(Equipe);
    fixture.detectChanges();
    http.expectOne('/api/v1/admin/equipe').flush([pessoa(1, { papel: 'ADMIN' }), pessoa(2, { convitePendente: true })]);
    fixture.detectChanges();
    const campos = (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLSelectElement>('tbody select');
    campos[1].value = 'FINANCEIRO';
    campos[1].dispatchEvent(new Event('change'));
    await fixture.whenStable();
    return { http, campos, el: fixture.nativeElement as HTMLElement };
  }

  it('muda o papel so depois de confirmar e nao deixa mexer no proprio acesso', async () => {
    const { http, campos, el } = await mudarPapel(true);
    expect(campos[0].disabled).toBe(true);
    expect(el.textContent).toContain('Convite pendente');
    const req = http.expectOne('/api/v1/admin/equipe/2');
    expect(req.request.body).toEqual({ papel: 'FINANCEIRO', ativo: true });
  });

  it('cancelar a confirmacao volta o campo ao papel atual', async () => {
    const { http, campos } = await mudarPapel(false);
    http.expectNone('/api/v1/admin/equipe/2');
    expect(campos[1].value).toBe('USER');
  });
});
