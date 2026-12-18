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

/** 12345678909 -> 123.456.789-09 ; 14 digitos -> CNPJ. Outros formatos voltam como vieram. */
export function formatarDocumento(doc: string | null | undefined): string {
  const d = (doc ?? '').replace(/\D/g, '');
  if (d.length === 11) return d.replace(/(\d{3})(\d{3})(\d{3})(\d{2})/, '$1.$2.$3-$4');
  if (d.length === 14) return d.replace(/(\d{2})(\d{3})(\d{3})(\d{4})(\d{2})/, '$1.$2.$3/$4-$5');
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

/** Gera CSV (separador ";", UTF-8 com BOM para o Excel). Neutraliza celulas que o Excel interpretaria como formula. */
export function toCsv(linhas: (string | number | null | undefined)[][]): string {
  const cel = (v: string | number | null | undefined): string => {
    let t = v === null || v === undefined ? '' : String(v);
    if (/^[=+\-@\t\r]/.test(t) && typeof v !== 'number') t = `'${t}`;
    return /[;"\n\r]/.test(t) ? `"${t.replace(/"/g, '""')}"` : t;
  };
  return '﻿' + linhas.map((l) => l.map(cel).join(';')).join('\r\n');
}

export function baixarArquivo(nome: string, conteudo: string): void {
  const url = URL.createObjectURL(new Blob([conteudo], { type: 'text/csv;charset=utf-8' }));
  const a = document.createElement('a');
  a.href = url;
  a.download = nome;
  a.click();
  URL.revokeObjectURL(url);
}
