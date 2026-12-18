# ADR 0007 - E-mails saem por uma outbox

## Contexto
O comprovante não pode se perder se o servidor de e-mail estiver fora, nem sair se a baixa for desfeita.

## Decisão
Todo e-mail é gravado em `email_outbox` na transação de origem; o `OutboxDispatcher` envia em lotes, reservando as
linhas com `READPAST`, com até 5 tentativas e espera crescente. O corpo é cifrado com a chave de
`MFA_ENCRYPTION_KEY` (pode levar token de uso único) e apagado após o envio ou a falha definitiva. A tabela é lida
por JDBC, fora do filtro de tenant do Hibernate: o `tenant_id` é gravado a partir do usuário autenticado e é nulo só
nos e-mails de conta.

## Consequências
Entrega "pelo menos uma vez" (em queda do processo pode repetir) e atraso de alguns segundos. Trocar a chave invalida
os e-mails ainda pendentes. E-mails de conta continuam assíncronos: a gravação na fila não é atômica com o cadastro.
