# ADR 0005 — Reconciliação de pagamentos por planilha (CSV)

**Status:** aceita · **Data:** 2026-12-14 · Complementada pelo [ADR 0008](0008-papeis-e-seguranca-dos-pagamentos.md) (papéis, motivo para diferenças, repetição de baixa manual)

## Contexto
O cliente controla os mensalistas em planilha e quer que o sistema reconheça o pagamento e dê baixa sem digitação. Não há integração bancária no escopo, e só as entradas interessam (as saídas pagam contas diversas).

## Decisão
- O operador exporta a planilha para CSV (`documento;valor;data`, separador `;` ou `,`, cabeçalho opcional) e a envia em `POST /api/v1/pagamentos/conciliacao`. O parser roda no servidor (`PlanilhaParser`), limitado a 5.000 linhas / ~1 MB.
- **Reconhecimento:** cliente pelo documento (CPF/CNPJ, só dígitos) **e** valor igual ao de uma mensalidade em aberto (a mais antiga primeiro). Bateu → pagamento `CONFIRMADO` + mensalidade `PAGA`. Não bateu (documento desconhecido, cliente inativo, valor diferente, sem mensalidade em aberto) → pagamento `EM_CONFERENCIA` com o motivo; o operador confirma (escolhendo a mensalidade) ou rejeita.
- **Idempotência por contagem:** a N-ésima linha igual (documento + valor + data) só é ignorada se já houver N pagamentos iguais não rejeitados. Reenviar o arquivo não duplica, e dois Pix iguais no mesmo dia entram os dois. O segundo igual, e a linha que volta depois de rejeitada, vão para conferência: nunca dão baixa sozinhos, porque podem ser engano da planilha.
- Linhas inválidas são reportadas com o número da linha e não interrompem o processamento.
- Baixa concorrente da mesma mensalidade é barrada por `@Version` (409).
- Baixas e conferências são auditadas (`PAGAMENTO_BAIXA`, `PAGAMENTO_CONFERIDO`, `CONCILIACAO_IMPORTADA`) sem dados pessoais no detalhe.

## Consequências
- Sem dependência de banco/PSP; o ganho depende de a planilha trazer o documento do pagador.
- Pagamento parcial ou a maior nunca é baixado sozinho: vai para conferência humana (decisão deliberada para não quitar dívida errada).
- Futuro: importar XLSX/OFX e integrar Pix/boleto reaproveitando `PagamentoService.conciliar`.
