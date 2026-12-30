import { HttpErrorResponse } from '@angular/common/http';

/** yyyy-MM do mes atual (fuso do navegador). */
export function mesAtual(): string {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}`;
}

/** Mensagem amigavel a partir do ApiError do backend. */
export function mensagemDeErro(
  e: unknown,
  padrao = 'Não foi possível concluir a operação.',
): string {
  if (e instanceof HttpErrorResponse) {
    const body = e.error as { message?: string; violations?: { message: string }[] } | null;
    if (body?.violations?.length) return body.violations.map((v) => v.message).join(' · ');
    if (body?.message) return body.message;
  }
  return padrao;
}

/** Pedido de arquivo (responseType blob): o ApiError chega dentro de um Blob e precisa ser lido antes. */
export async function mensagemDeErroDeArquivo(e: unknown): Promise<string> {
  if (e instanceof HttpErrorResponse && e.error instanceof Blob) {
    try {
      const corpo = JSON.parse(await e.error.text()) as { message?: string };
      if (corpo.message) return corpo.message;
    } catch {
      // Nao era JSON: cai na mensagem padrao.
    }
  }
  return mensagemDeErro(e);
}

/** 12345678909 -> 123.456.789-09 ; 14 posicoes -> CNPJ (com ou sem letras). O resto, inclusive ja mascarado, volta como veio. */
export function formatarDocumento(doc: string | null | undefined): string {
  if (doc?.includes('*')) return doc;
  const d = (doc ?? '').replace(/[^0-9A-Za-z]/g, '').toUpperCase();
  if (/^\d{11}$/.test(d)) return d.replace(/(\d{3})(\d{3})(\d{3})(\d{2})/, '$1.$2.$3-$4');
  if (/^[0-9A-Z]{12}\d{2}$/.test(d)) return d.replace(/^(.{2})(.{3})(.{3})(.{4})(.{2})$/, '$1.$2.$3/$4-$5');
  return doc ?? '';
}

/** 5511988887777 -> (11) 98888-7777 (tira o DDI 55). Outros formatos voltam so com os digitos. */
export function formatarTelefone(tel: string | null | undefined): string {
  let d = (tel ?? '').replace(/\D/g, '');
  if (d.startsWith('55') && d.length >= 12) d = d.slice(2);
  if (d.length === 11) return d.replace(/(\d{2})(\d{5})(\d{4})/, '($1) $2-$3');
  if (d.length === 10) return d.replace(/(\d{2})(\d{4})(\d{4})/, '($1) $2-$3');
  return d;
}

/** 2026-12 -> dezembro de 2026. */
export function nomeDoMes(mes: string): string {
  const [ano, m] = mes.split('-').map(Number);
  return new Date(ano, m - 1, 1).toLocaleDateString('pt-BR', { month: 'long', year: 'numeric' });
}

/** yyyy-MM-dd de hoje (fuso do navegador). */
export function hoje(): string {
  return `${mesAtual()}-${String(new Date().getDate()).padStart(2, '0')}`;
}

export function baixarArquivo(nome: string, conteudo: Blob): void {
  const url = URL.createObjectURL(conteudo);
  const a = document.createElement('a');
  a.href = url;
  a.download = nome;
  a.click();
  URL.revokeObjectURL(url);
}
