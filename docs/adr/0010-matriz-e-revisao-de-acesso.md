# ADR 0010 — Matriz e revisão de acesso

**Status:** aceita · **Data:** 2026-12-29 · Complementa o [ADR 0008](0008-papeis-e-seguranca-dos-pagamentos.md)

## Contexto
Não havia um lugar que dissesse o que cada papel pode fazer: a resposta estava espalhada entre `SecurityConfig`, `@PreAuthorize` e os services. Também não havia como confirmar, de tempos em tempos, se cada pessoa ainda precisa do acesso que tem. São pontos cobertos pela ISO/IEC 27001:2022, controles A.5.15, A.5.18, A.8.2 e A.8.3. O produto **apoia** esses controles; ele não é certificado.

## Decisão
**Matriz como código.** `acesso/MatrizDeAcesso` descreve cada módulo e ação, quem pode e com que restrição. Ela alimenta a tela, a API e `docs/seguranca/MATRIZ-DE-ACESSO.md`. Ela não autoriza nada. Para não mentir, um teste percorre todos os endpoints, exige que cada um esteja na matriz ou na lista de exceções, e chama cada um com cada papel para comparar com a regra real.

**Papéis continuam fixos.** Perfil personalizado exigiria permissões no banco, tela de edição e uma matriz por conta. Fica como opção futura, se algum cliente precisar.

**Revisão de acesso** (`revisao_acesso` e `revisao_acesso_item`, script `020`)
- Abrir fotografa todas as pessoas da conta. Cada uma recebe uma decisão: manter, alterar papel ou remover acesso. As duas últimas exigem justificativa.
- A mudança vale na hora, pelo `EquipeService`, com as mesmas travas da tela Equipe. Esperar a conclusão deixaria ativo um acesso já reprovado.
- Ninguém aprova o próprio acesso se houver outro administrador ativo que já entrou. Se não houver, a pessoa confirma o próprio acesso e o item fica marcado como "sem segundo revisor". Bloquear travaria contas com uma só pessoa.
- Se o acesso mudar por fora durante a revisão, o item volta para pendente com os dados atuais: ninguém atesta um acesso que não viu.
- Uma revisão aberta por conta, garantida por índice único filtrado. Concluída, não muda mais.
- A próxima vence 90 dias depois. Sem nenhuma, o prazo conta da criação da conta. O sino lembra os administradores uma vez por semana enquanto estiver vencida.
- Nome e e-mail são copiados para o item: a evidência precisa continuar legível depois. O CSV só sai de revisão concluída.

## Consequências
- Endpoint novo sem linha na matriz quebra o teste. É proposital.
- O teste confere quem entra em cada endpoint, não o texto da restrição ("documento mascarado"). Esse texto é revisado à mão.
- A imutabilidade é garantida pela aplicação. No banco, o usuário de runtime precisa de `UPDATE` enquanto a revisão está aberta; só o `DELETE` pode ser negado.
- O prazo de 90 dias é fixo, igual para todas as contas.
- Quem entra depois da abertura só aparece na próxima revisão.
- Não há como cancelar uma revisão aberta: ela precisa ser concluída.
- Desfazer uma mudança feita na revisão é pela tela Equipe.
- O último acesso é aproximado: vem do último login ou da última renovação de sessão.
