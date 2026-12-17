# ADR 0005 — Reconciliação de pagamentos por planilha (CSV)

**Status:** aceita · **Data:** 2026-12-14

## Contexto
O cliente controla os mensalistas em planilha e quer que o sistema reconheça o pagamento e dê baixa sem digitação. Não há integração bancária no escopo, e só as entradas interessam (as saídas pagam contas diversas).

## Decisão
- O operador exporta a planilha para CSV (`documento;valor;data`, separador `;` ou `,`, cabeçalho opcional) e a envia em `POST /api/v1/pagamentos/conciliacao`. O parser roda no servidor (`PlanilhaParser`), limitado a 5.000 linhas / ~1 MB.
- **Reconhecimento:** cliente pelo documento (CPF/CNPJ, só dígitos) **e** valor igual ao de uma mensalidade em aberto (a mais antiga primeiro). Bateu → pagamento `CONFIRMADO` + mensalidade `PAGA`. Não bateu (documento desconhecido, cliente inativo, valor diferente, sem mensalidade em aberto) → pagamento `EM_CONFERENCIA` com o motivo; o operador confirma (escolhendo a mensalidade) ou rejeita.
- **Idempotência por contagem:** a N-ésima linha com mesmo documento + valor + data só é duplicada se já existirem N pagamentos iguais (rejeitados não contam). Reenviar o arquivo não gera baixa dupla, dois pagamentos iguais no mesmo dia entram os dois, e uma linha rejeitada pode ser reimportada depois de corrigido o cadastro.
- **Conferência:** o operador escolhe entre as mensalidades em aberto de qualquer mês (`GET /api/v1/mensalidades/em-aberto`). O servidor só aceita mensalidade do mesmo cliente do pagamento (quando o documento foi reconhecido) e com valor até o pago; pagamento de documento não cadastrado pode quitar a mensalidade de qualquer cliente e passa a ficar vinculado a ele.
- Linhas inválidas são reportadas com o número da linha e não interrompem o processamento.
- Baixa concorrente da mesma mensalidade é barrada por `@Version` (409).
- Baixas e conferências são auditadas (`PAGAMENTO_BAIXA`, `PAGAMENTO_CONFERIDO`, `CONCILIACAO_IMPORTADA`) sem dados pessoais no detalhe.

## Consequências
- Sem dependência de banco/PSP; o ganho depende de a planilha trazer o documento do pagador.
- Pagamento parcial ou a maior nunca é baixado sozinho: vai para conferência humana (decisão deliberada para não quitar dívida errada).
- Futuro: importar XLSX/OFX e integrar Pix/boleto reaproveitando `PagamentoService.conciliar`.
