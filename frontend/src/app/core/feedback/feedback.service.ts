import { Injectable } from '@angular/core';

export interface Confirmacao {
  titulo: string;
  mensagem: string;
  confirmar: string;
}

export interface Pergunta {
  titulo: string;
  campo: string;
  confirmar: string;
  /** Mensagem exibida se o campo ficar vazio; sem ela o campo e opcional. */
  obrigatorio?: string;
  /** "date" abre um seletor de data (yyyy-MM-dd). */
  tipo?: 'text' | 'date';
  valor?: string;
  max?: string;
  detalhe?: string;
}

/**
 * Porta unica de avisos do app (SweetAlert2, mesmo padrao do jus-modular): sucesso, confirmacao e pergunta. Telas nao
 * chamam o Swal direto nem usam alert/confirm/prompt do navegador. A biblioteca e carregada no primeiro uso.
 * Os textos vao em `titleText`/`text` (nunca `html`): podem conter nomes digitados por usuarios.
 */
@Injectable({ providedIn: 'root' })
export class FeedbackService {
  // heightAuto/scrollbarPadding mexem no body e quebrariam o layout de altura fixa do app.
  private readonly swal = () =>
    import('sweetalert2/dist/sweetalert2.esm.js').then((m) =>
      m.default.mixin({ heightAuto: false, scrollbarPadding: false }),
    );

  async sucesso(texto: string): Promise<void> {
    const Swal = await this.swal();
    await Swal.fire({
      toast: true,
      position: 'top-end',
      icon: 'success',
      titleText: texto,
      showConfirmButton: false,
      timer: 3_500,
      timerProgressBar: true,
    });
  }

  async erro(texto: string): Promise<void> {
    const Swal = await this.swal();
    await Swal.fire({
      icon: 'error',
      titleText: 'Não foi possível concluir',
      text: texto,
      confirmButtonText: 'Entendi',
    });
  }

  /** true so no botao de confirmar (Esc, clique fora e Cancelar contam como nao). */
  async confirmar(c: Confirmacao): Promise<boolean> {
    const Swal = await this.swal();
    const r = await Swal.fire({
      icon: 'question',
      titleText: c.titulo,
      text: c.mensagem,
      showCancelButton: true,
      confirmButtonText: c.confirmar,
      cancelButtonText: 'Cancelar',
      reverseButtons: true,
      focusCancel: true,
    });
    return r.isConfirmed;
  }

  /** Devolve null se a pessoa cancelar. */
  async perguntar(p: Pergunta): Promise<string | null> {
    const Swal = await this.swal();
    const r = await Swal.fire({
      titleText: p.titulo,
      text: p.detalhe,
      input: p.tipo ?? 'text',
      inputLabel: p.campo,
      inputValue: p.valor ?? '',
      inputAttributes: p.max ? { max: p.max } : { maxlength: '200' },
      inputValidator: (v: unknown) => (p.obrigatorio && !String(v ?? '').trim() ? p.obrigatorio : undefined),
      showCancelButton: true,
      confirmButtonText: p.confirmar,
      cancelButtonText: 'Cancelar',
      reverseButtons: true,
    });
    return r.isConfirmed ? String(r.value ?? '') : null;
  }
}
