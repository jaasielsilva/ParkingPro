import { Injectable, Provider } from '@angular/core';
import { MAT_PAGINATOR_DEFAULT_OPTIONS, MatPaginatorIntl } from '@angular/material/paginator';

/** Textos do paginador do Material em portugues. */
@Injectable()
export class PaginatorPt extends MatPaginatorIntl {
  override itemsPerPageLabel = 'Itens por página:';
  override nextPageLabel = 'Próxima página';
  override previousPageLabel = 'Página anterior';
  override firstPageLabel = 'Primeira página';
  override lastPageLabel = 'Última página';

  override getRangeLabel = (page: number, pageSize: number, length: number): string => {
    if (length === 0) return '0 de 0';
    const inicio = page * pageSize;
    const fim = Math.min(inicio + pageSize, length);
    const fmt = (n: number) => n.toLocaleString('pt-BR');
    return `${fmt(inicio + 1)} – ${fmt(fim)} de ${fmt(length)}`;
  };
}

export const TAMANHO_PAGINA = 20;

/** Padrao unico de paginacao do sistema: textos, 20 por pagina e as opcoes de tamanho. */
export const PROVIDE_PAGINACAO: Provider[] = [
  { provide: MatPaginatorIntl, useClass: PaginatorPt },
  {
    provide: MAT_PAGINATOR_DEFAULT_OPTIONS,
    useValue: { pageSize: TAMANHO_PAGINA, pageSizeOptions: [10, 20, 50] },
  },
];
