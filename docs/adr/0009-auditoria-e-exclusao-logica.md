# ADR 0009 — Auditoria de todos os módulos e exclusão lógica

**Status:** aceita · **Data:** 2026-12-30 · Complementa o [ADR 0008](0008-papeis-e-seguranca-dos-pagamentos.md) · Guia: [AUDITORIA-E-EXCLUSAO](../seguranca/AUDITORIA-E-EXCLUSAO.md)

## Contexto
Estacionamentos, vagas e atendimento mudavam sem deixar rastro, e a trilha só era lida pela API, sem nome de pessoa nem filtro. Não havia como tirar de uso um cadastro errado: só inativar. O pedido foi auditar todo o sistema e ter o equivalente ao `D_E_L_E_T_` do Protheus.

## Decisão

**Auditoria**
- Um evento por ação que altera dados, mais as leituras sensíveis: ficha completa, exportações e a própria auditoria. Abertura de página comum não é registrada.
- O detalhe tem ids, situações e nomes de campos. Nunca valores pessoais, segredos ou texto de mensagem.
- O evento de sucesso é gravado depois do commit; o de falha, na hora. Antes, um rollback deixava registrado um sucesso que não aconteceu.
- Todo 403 por papel gera um `ACESSO_NEGADO`. A regra por URL passa pelo `accessDeniedHandler` e a de `@PreAuthorize` pelo `GlobalExceptionHandler`; nunca pelos dois.
- Módulo e rótulo ficam no código (`CatalogoEventos`), não no banco: mudar um texto não exige migração.
- Um teste percorre os endpoints e exige que cada um que altera dados esteja classificado.

**Exclusão lógica**
- Colunas `excluido_em`, `excluido_por` e `exclusao_motivo` em `cliente`, `empresa` e `vaga` (script `019`).
- **Sem `@SoftDelete` nem `@SQLRestriction`:** eles esconderiam o registro também das cobranças e dos relatórios antigos, que precisam mostrar o nome. O filtro é explícito nas consultas.
- As regras de unicidade viraram índices filtrados (`WHERE excluido_em IS NULL`).
- As três entidades usam `@DynamicUpdate`: uma edição que já estava aberta não desfaz a exclusão feita por outra pessoa.
- O usuário de runtime recebeu `DENY DELETE` em `cliente`, `empresa`, `vaga` e `usuario`.
- A eliminação da LGPD e a limpeza de dados temporários continuam físicas.

## Alternativas descartadas
- **Gravar o valor antigo e o novo de cada campo:** a auditoria, que não pode ser apagada, viraria uma cópia permanente de dados pessoais e impediria atender à eliminação.
- **Registrar toda página aberta:** volume alto, pouco valor e monitoramento desnecessário da equipe.
- **Coluna `ativo`:** já existe com outro sentido. Inativo é um cliente que parou; excluído é um cadastro que não deveria estar em uso.

## Consequências
- Consulta nova em cliente, estacionamento ou vaga precisa decidir se inclui excluídos. O padrão é `findVigente` e os métodos com `ExcluidoEmIsNull`; `findById` traz também os excluídos e serve ao histórico.
- Script futuro que grave em `cliente`, `empresa` ou `vaga` pelo `sqlcmd` precisa de `SET QUOTED_IDENTIFIER ON`, por causa dos índices filtrados.
- Tipo de evento novo precisa entrar no `CatalogoEventos`, e endpoint novo na lista do teste. Os testes falham até isso ser feito.
- A auditoria cresce sem prazo de expurgo. O prazo é decisão do responsável pela conta.
- Se a gravação do evento falhar, a operação não é desfeita: o erro vai para o log.
- Voltar para uma versão anterior da aplicação faz os excluídos reaparecerem como registros comuns, porque ela não conhece as colunas.
