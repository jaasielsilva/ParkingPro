import { HttpErrorResponse } from '@angular/common/http';
import { formatarDocumento, formatarTelefone, mensagemDeErro, mesAtual } from './format';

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

  it('formata CNPJ com letras e nao mexe no documento mascarado', () => {
    expect(formatarDocumento('12ABC34501DE35')).toBe('12.ABC.345/01DE-35');
    expect(formatarDocumento('***.456.789-**')).toBe('***.456.789-**');
  });

  it('mensagemDeErro usa a mensagem da API e cai no padrao', () => {
    expect(mensagemDeErro(new HttpErrorResponse({ status: 409, error: { message: 'Ja existe' } }))).toBe('Ja existe');
    expect(mensagemDeErro(new HttpErrorResponse({ status: 500 }), 'falhou')).toBe('falhou');
    expect(
      mensagemDeErro(new HttpErrorResponse({ status: 400, error: { violations: [{ message: 'a' }, { message: 'b' }] } })),
    ).toBe('a · b');
  });
});
