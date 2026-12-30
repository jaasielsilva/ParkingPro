# Auditoria e exclusão de registros

O que o sistema registra, onde consultar e o que acontece quando alguém "exclui" algo. A decisão está no [ADR 0009](../adr/0009-auditoria-e-exclusao-logica.md).

## Onde consultar

Tela **Configurações › Auditoria** (`/configuracoes/auditoria`), só para `ADMIN` e só da própria conta. Filtros: período, módulo, pessoa e resultado.

| API | O que faz |
|---|---|
| `GET /api/v1/admin/auditoria` | Página de eventos. Parâmetros: `page`, `size`, `de`, `ate` (yyyy-MM-dd, inclusive, horário de Brasília), `modulo`, `pessoa`, `resultado`, `ateId` |
| `GET /api/v1/admin/auditoria.csv` | Mesmos filtros, em arquivo. Acima de 10.000 linhas a API recusa e pede um período menor, em vez de cortar sem avisar |

- `ateId` fixa o evento mais novo da consulta. Sem ele, os eventos gerados pela própria consulta empurrariam linhas de uma página para a outra.
- O CSV neutraliza células que virariam fórmula no Excel.

## O que cada evento guarda

Data e hora (UTC), tipo, resultado (`SUCESSO` ou `FALHA`), usuário, conta, IP, protocolo da requisição (`X-Correlation-Id`) e um detalhe curto com **ids, situações e nomes de campos**. Exemplo: `cliente=12 campos=telefone,placa`.

**Nunca entram:** senha, token, código MFA, texto de mensagem, observação de pedido e valor de dado pessoal (nome, CPF, telefone, e-mail, placa). A exceção é o e-mail digitado em um login que falhou, necessário para investigar ataque.

O motivo de uma exclusão fica no próprio registro excluído, não na auditoria, porque é texto livre.

## Eventos por módulo

| Módulo | Eventos |
|---|---|
| Acesso e senha | Conta criada; entrada, falha e segunda etapa pendente; saída (deste ou de todos os aparelhos); reuso de sessão; e-mail confirmado e link reenviado; senha pedida, redefinida e alterada; duas etapas iniciadas, ativadas, desativadas, com falha e com código de recuperação; **acesso negado** |
| Equipe e perfis | Convite; mudança de papel ou de situação |
| Clientes | Cadastro, alteração, exclusão, restauração, abertura da ficha completa, eliminação de contatos (LGPD) |
| Estacionamentos e vagas | Cadastro, alteração, exclusão e restauração; vagas criadas; mudança de situação ou de mensalista da vaga |
| Cobranças | Emissão do mês; cancelamento |
| Pagamentos | Baixa manual, conferência, importação de planilha, comprovante reenviado |
| Atendimento | Conversa assumida e finalizada; mensagem enviada pela equipe; pedido alterado; configuração, token e conexão do WhatsApp; mensagem recusada por autenticação |
| Relatórios | Exportação de CSV e dos dados do titular |
| Auditoria | Consulta e exportação da própria auditoria |
| Sistema | Dados de demonstração criados |

A lista exata está em `audit/TipoEvento.java`, e o módulo e o rótulo em `audit/CatalogoEventos.java`.

### Acesso negado
Quem tenta usar algo que o papel não permite (403) gera **um** evento, com método e rota, sem a query string, que pode conter o que a pessoa buscou. Não geram esse evento: falta de login (401, não há a quem atribuir), registro de outra conta (a resposta é 404, igual à de um registro que não existe) e recusas por regra de negócio (400 e 409).

### O que não é registrado, e por quê

| O quê | Motivo |
|---|---|
| Abertura de página e consulta comum de lista | Ruído que esconde o que importa e perfil de comportamento da equipe sem necessidade (LGPD, art. 6º: necessidade). As listas já saem com documento e telefone mascarados |
| Renovação automática da sessão | Acontece a cada poucos minutos. O reuso suspeito é registrado |
| Marcar conversa ou aviso como lido | Efeito de abrir a tela |
| Mensagem recebida pelo WhatsApp | Entrada automática, sem usuário. A mensagem já fica na conversa, e a recusa por autenticação é registrada |
| Salvar sem mudar nada em estacionamento, vaga, conversa ou pedido | Nada aconteceu |

### Garantias
- **Cobertura:** `AuditoriaIntegrationTest` percorre todos os endpoints `POST`, `PUT`, `PATCH` e `DELETE` e falha se surgir um sem classificação (evento, ou isento com motivo). O teste garante a classificação. O conteúdo dos eventos é conferido em testes próprios, não endpoint por endpoint.
- **Sem sucesso falso:** o evento de sucesso só é gravado depois do commit. Se a operação for desfeita, ele não existe. O de falha é gravado na hora.
- **Imutável para a aplicação:** o usuário de runtime não tem `UPDATE` nem `DELETE` em `evento_auditoria`.

### Limites
- Se o banco falhar exatamente ao gravar o evento, a operação segue e o erro vai para o log da aplicação.
- O administrador do banco (`sa`) consegue alterar a tabela. Imutabilidade contra ele exige cópia externa (SIEM ou armazenamento WORM).

## Retenção
Hoje **a auditoria não é apagada**. A limpeza diária remove só sessões, tokens, tentativas de login e avisos antigos. O prazo de guarda ainda precisa ser definido pelo responsável pela conta. Quando existir, o expurgo deve rodar com um usuário próprio do banco, porque o da aplicação não pode apagar.

## Exclusão lógica

Equivale ao `D_E_L_E_T_ = '*'` do Protheus: a linha continua no banco, marcada. Vale para **cliente, estacionamento e vaga**.

| Coluna | Significado |
|---|---|
| `excluido_em` | Nulo = vigente. Preenchido = excluído naquele momento (UTC) |
| `excluido_por` | Id de quem excluiu |
| `exclusao_motivo` | Motivo, obrigatório. Não escreva dado pessoal nele |

Só `ADMIN` exclui, restaura e vê os excluídos: `DELETE /{id}` com `{"motivo": "..."}`, `POST /{id}/restaurar` e `GET ?situacao=EXCLUIDOS`, em `/clientes`, `/empresas` e `/vagas`.

| Registro | Não exclui se (409) | Ao excluir | Não restaura se (409) |
|---|---|---|---|
| Cliente | Tem cobrança em aberto | A vaga é liberada | Outro cliente vigente usa o CPF/CNPJ, ou o estacionamento está excluído |
| Estacionamento | Tem cliente ativo ou vaga ocupada | As vagas somem junto e voltam com ele | Outro estacionamento vigente usa o nome |
| Vaga | Está ocupada | A reserva é desfeita | O código já existe, ou o estacionamento está excluído |

**O excluído some de:** listas, buscas, contagens, painel, emissão de cobranças, reconhecimento na planilha e identificação pelo WhatsApp. Um pagamento em nome dele vai para conferência como documento não cadastrado.

**Continua aparecendo em:** cobranças, pagamentos, conversas e relatórios antigos, com o nome. O estacionamento excluído ainda aparece no fechamento de um mês em que recebeu dinheiro.

Um CPF, nome ou código de registro excluído fica livre para um cadastro novo. A numeração automática de vagas não reaproveita códigos.

**Pessoas da equipe** não são excluídas: são desativadas. **Pagamento e mensalidade** também não: corrige-se por rejeição ou cancelamento. O banco nega `DELETE` ao usuário da aplicação em `cliente`, `empresa`, `vaga`, `usuario`, `pagamento`, `mensalidade` e `evento_auditoria`.

## Exclusão lógica não é eliminação da LGPD

| | Excluir | Eliminar contatos (LGPD) |
|---|---|---|
| Para quê | Tirar de uso um cadastro errado ou encerrado | Atender ao pedido do titular |
| O que acontece com os dados | Continuam no banco | Placa, telefone, e-mail, conversas do WhatsApp e e-mails na fila são **apagados de verdade** |
| Dá para desfazer | Sim, restaurando | Não |
| O que fica | Tudo | Nome, CPF/CNPJ e cobranças, pela guarda fiscal |

Excluir um cliente **não atende** a um pedido de eliminação. Os dois podem ser usados juntos: exportar e eliminar funcionam também na ficha de um cliente excluído. O motivo da exclusão não é apagado pela eliminação.

Também são apagados de verdade, de propósito, os dados temporários: sessões, tokens, tentativas de login, códigos de recuperação e avisos antigos. Guardá-los só aumentaria o risco.
