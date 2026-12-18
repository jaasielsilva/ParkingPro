import { HttpErrorResponse } from '@angular/common/http';
import { formatarDocumento, formatarTelefone, mensagemDeErro, mesAtual, toCsv } from './format';

describe('format', () => {
  it('mesAtual devolve yyyy-MM', () => {
    expect(mesAtual()).toMatch(/^\d{4}-(0[1-9]|1[0-2])$/);
  });

  it('formata CPF e CNPJ e preserva o que nao reconhece', () => {
    expect(formatarDocumento('12345678909')).toBe('123.456.789-09');
    expect(formatarDocumento('12345678000199')).toBe('12.345.678/0001-99');
    expect(formatarDocumento('abc')).toBe('abc');
    expect(formatarDocumento(null)).toBe('');
  });

  it('formata telefone com e sem DDI e preserva o que nao reconhece', () => {
    expect(formatarTelefone('5511988887777')).toBe('(11) 98888-7777');
    expect(formatarTelefone('1188887777')).toBe('(11) 8888-7777');
    expect(formatarTelefone('123')).toBe('123');
    expect(formatarTelefone(null)).toBe('');
  });

  it('toCsv escapa separador/aspas e neutraliza formulas', () => {
    const csv = toCsv([['a;b', 'say "oi"', '=HYPERLINK("x")', 12.5, null]]);
    expect(csv).toBe('﻿"a;b";"say ""oi""";"\'=HYPERLINK(""x"")";12.5;');
  });

  it('mensagemDeErro usa a mensagem da API e cai no padrao', () => {
    expect(mensagemDeErro(new HttpErrorResponse({ status: 409, error: { message: 'Ja existe' } }))).toBe('Ja existe');
    expect(mensagemDeErro(new HttpErrorResponse({ status: 500 }), 'falhou')).toBe('falhou');
    expect(
      mensagemDeErro(new HttpErrorResponse({ status: 400, error: { violations: [{ message: 'a' }, { message: 'b' }] } })),
    ).toBe('a · b');
  });
});
