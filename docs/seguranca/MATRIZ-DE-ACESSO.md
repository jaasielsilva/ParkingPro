# Matriz de acesso

Quem pode fazer o quê no ParkingPro. O mesmo conteúdo aparece no sistema em **Configurações → Perfis e acessos** (`/configuracoes/acessos`, só para administradores).

A matriz e a revisão de acesso **apoiam** controles da ISO/IEC 27001:2022: A.5.15 (controle de acesso), A.5.18 (direitos de acesso), A.8.2 (acesso privilegiado) e A.8.3 (restrição de acesso à informação). Isso não torna o produto nem a empresa certificados: a certificação depende também de políticas, processos e auditoria externa.

- Os três papéis são fixos. Não há perfil personalizado nem permissão por estacionamento (ver [ADR 0010](../adr/0010-matriz-e-revisao-de-acesso.md)).
- Cada pessoa vê só os dados da própria conta.
- Quem autoriza é o servidor. O menu e as telas só escondem o que a pessoa não pode usar.

<!-- matriz:inicio (gerado de MatrizDeAcesso.java; nao edite aqui) -->
## O que cada perfil faz e não faz

### Administrador (`ADMIN`)

Responde pela conta: faz tudo, inclusive decidir quem entra.

**Faz:**

- tudo o que o Financeiro e o Operador fazem
- cadastra estacionamentos e cria vagas
- emite e cancela cobranças
- conecta a conta do Asaas e estorna pagamentos
- convida pessoas, muda papéis, desativa e revisa acessos
- configura o WhatsApp e consulta a auditoria
- atende pedidos de privacidade (exportar dados do titular e eliminar contatos)

**Não faz:**

- alterar o próprio acesso: outro administrador precisa fazer isso
- deixar a conta sem nenhum administrador ativo
- ver dados de outra conta

### Financeiro (`FINANCEIRO`)

Cuida do dinheiro e do cadastro de clientes.

**Faz:**

- tudo o que o Operador faz
- vê cobranças, recebimentos e os valores do painel
- dá baixa, importa a planilha e confere pagamentos
- cadastra e altera clientes, com a ficha completa
- exporta os relatórios do mês

**Não faz:**

- emitir ou cancelar cobranças, nem estornar pagamentos
- conectar a conta do Asaas
- cadastrar estacionamentos ou criar vagas
- convidar pessoas, mudar papéis ou ver a auditoria
- configurar o WhatsApp
- exportar os dados do titular ou eliminar contatos

### Operador (`USER`)

Trabalha no pátio e no atendimento.

**Faz:**

- vê o mapa e muda a situação das vagas
- atende as conversas e os pedidos do WhatsApp
- consulta a lista de clientes com documento e telefone mascarados

**Não faz:**

- ver cobranças, recebimentos, relatórios ou os valores do painel
- abrir a ficha completa, cadastrar ou alterar clientes
- buscar clientes por CPF ou CNPJ
- administrar estacionamentos, equipe, WhatsApp ou auditoria

## Matriz completa

| Módulo | Ação | Administrador | Financeiro | Operador |
|---|---|---|---|---|
| Início | Ver o painel do mês | Sim | Sim | Sim: só a ocupação das vagas, sem valores |
| Cobranças | Ver cobranças, histórico do cliente e totais do mês | Sim: documento mascarado | Sim: documento mascarado | Não |
| Cobranças | Emitir as cobranças do mês | Sim | Não | Não |
| Cobranças | Cancelar cobrança | Sim: só em aberto e com motivo | Não | Não |
| Cobranças | Ver a cobrança do Asaas, copiar o Pix e atualizar a situação | Sim | Sim | Não |
| Cobranças | Emitir pelo Asaas, tentar de novo e cancelar a cobrança de lá | Sim | Não | Não |
| Cobranças | Estornar pagamento do Asaas | Sim: com motivo e código das duas etapas | Não | Não |
| Cobranças | Conectar a conta do Asaas e definir multa e juros | Sim: a chave exige o código das duas etapas e nunca volta a aparecer | Não | Não |
| Pagamentos | Ver recebimentos e a fila de conferência | Sim: documento completo só na conferência de pagador sem cadastro | Sim: documento completo só na conferência de pagador sem cadastro | Não |
| Pagamentos | Dar baixa manual | Sim | Sim | Não |
| Pagamentos | Importar a planilha de pagamentos | Sim | Sim | Não |
| Pagamentos | Confirmar ou rejeitar pagamento em conferência | Sim: diferença de valor ou de pagador só com motivo | Sim: diferença de valor ou de pagador só com motivo | Não |
| Pagamentos | Reenviar o comprovante por e-mail | Sim | Sim | Não |
| Clientes | Ver a lista de clientes | Sim: documento e telefone mascarados | Sim: documento e telefone mascarados | Sim: documento e telefone mascarados; vê o valor da mensalidade e quantas estão vencidas; não busca por CPF/CNPJ |
| Clientes | Abrir a ficha completa | Sim: cada abertura fica na auditoria | Sim: cada abertura fica na auditoria | Não |
| Clientes | Cadastrar e alterar cliente | Sim | Sim | Não |
| Clientes | Exportar os dados do titular (LGPD) | Sim: fica na auditoria | Não | Não |
| Clientes | Eliminar contatos a pedido do titular (LGPD) | Sim: só sem cobrança em aberto | Não | Não |
| Clientes | Excluir, ver excluídos e restaurar cliente | Sim: exclui só com motivo e sem cobrança em aberto; fica na auditoria | Não | Não |
| Estacionamentos | Ver os estacionamentos | Sim | Sim | Sim |
| Estacionamentos | Cadastrar e alterar estacionamento | Sim | Não | Não |
| Estacionamentos | Excluir, ver excluídos e restaurar estacionamento | Sim: exclui só com motivo, sem cliente ativo nem vaga ocupada; fica na auditoria | Não | Não |
| Vagas | Ver o mapa de vagas | Sim: mostra o nome do mensalista | Sim: mostra o nome do mensalista | Sim: mostra o nome do mensalista |
| Vagas | Mudar a situação da vaga e vincular mensalista | Sim | Sim | Sim |
| Vagas | Criar vagas em lote | Sim | Não | Não |
| Vagas | Excluir, ver excluídas e restaurar vaga | Sim: exclui só com motivo e sem estar ocupada; fica na auditoria | Não | Não |
| Atendimento | Ver as conversas do WhatsApp | Sim: telefone completo, documento mascarado | Sim: telefone completo, documento mascarado | Sim: telefone completo, documento mascarado; não vê o total em aberto |
| Atendimento | Assumir, responder e finalizar conversa | Sim: responde também a conversa assumida por outra pessoa | Sim: só responde a conversa que assumiu | Sim: só responde a conversa que assumiu |
| Atendimento | Ver e atualizar os pedidos à equipe | Sim | Sim | Sim |
| Atendimento | Configurar e conectar o WhatsApp | Sim | Não | Não |
| Relatórios | Exportar cobranças e pagamentos do mês (CSV) | Sim: documento completo; fica na auditoria | Sim: documento completo; fica na auditoria | Não |
| Equipe e acessos | Ver a equipe e convidar pessoas | Sim | Não | Não |
| Equipe e acessos | Mudar o papel ou desativar uma pessoa | Sim: nunca o próprio acesso; sempre fica um administrador | Não | Não |
| Equipe e acessos | Ver a matriz de acesso | Sim | Não | Não |
| Equipe e acessos | Revisar os acessos e exportar a evidência | Sim: o próprio acesso é revisto por outro administrador, se houver | Não | Não |
| Auditoria | Consultar e exportar a trilha de auditoria (CSV) | Sim: só da própria conta; ninguém altera nem apaga; a exportação fica na auditoria | Não | Não |
| Demonstração | Criar dados de demonstração | Sim: só se ligado no servidor e com a conta vazia | Não | Não |

## Fora da matriz

Endpoints que não dependem do papel.

| Endpoint | Quem acessa | Motivo |
|---|---|---|
| `GET /api/v1/auth/config` | Sem login | a tela de login precisa saber se o cadastro está aberto |
| `POST /api/v1/auth/register` | Sem login | criar conta; desligado por padrão |
| `POST /api/v1/auth/login` | Sem login | entrar; com limite de tentativas |
| `POST /api/v1/auth/mfa/verify` | Sem login | segunda etapa do login; exige o token da primeira |
| `POST /api/v1/auth/refresh` | Sem login | renovar a sessão; exige o cookie HttpOnly |
| `POST /api/v1/auth/logout` | Sem login | sair, mesmo com a sessão já expirada |
| `POST /api/v1/auth/verify-email` | Sem login | confirmar o e-mail; exige o link de uso único |
| `POST /api/v1/auth/resend-verification` | Sem login | pedir outro link; a resposta não revela se a conta existe |
| `POST /api/v1/auth/forgot-password` | Sem login | esqueci a senha; a resposta não revela se a conta existe |
| `POST /api/v1/auth/reset-password` | Sem login | criar senha nova; exige o link de uso único |
| `GET /api/v1/atendimento/webhook/{canal}` | Sem login | verificação do provedor de WhatsApp; exige o token de verificação |
| `POST /api/v1/atendimento/webhook/{canal}` | Sem login | mensagens do WhatsApp; exige token ou assinatura do provedor |
| `POST /api/v1/cobrancas/webhook/asaas/{conta}` | Sem login | avisos de pagamento do Asaas; exige o token secreto da conta |
| `GET /api/v1/auth/me` | Qualquer pessoa logada, só os próprios dados | os próprios dados |
| `POST /api/v1/auth/logout-all` | Qualquer pessoa logada, só os próprios dados | sair de todos os próprios aparelhos |
| `POST /api/v1/auth/change-password` | Qualquer pessoa logada, só os próprios dados | trocar a própria senha; exige a senha atual |
| `POST /api/v1/auth/mfa/setup` | Qualquer pessoa logada, só os próprios dados | ligar a própria verificação em duas etapas |
| `POST /api/v1/auth/mfa/enable` | Qualquer pessoa logada, só os próprios dados | ligar a própria verificação em duas etapas |
| `POST /api/v1/auth/mfa/disable` | Qualquer pessoa logada, só os próprios dados | desligar a própria verificação; exige senha e código |
| `GET /api/v1/notificacoes` | Qualquer pessoa logada, só os próprios dados | os próprios avisos do sino |
| `POST /api/v1/notificacoes/lidas` | Qualquer pessoa logada, só os próprios dados | marcar os próprios avisos como lidos |
<!-- matriz:fim -->

## Como dar acesso a uma pessoa

1. Entre como **Administrador** e abra **Configurações → Equipe → Convidar pessoa**.
2. Informe nome, e-mail e papel. Escolha o menor papel que resolve o trabalho dela.
3. A pessoa recebe um link por e-mail, válido por 48 horas, e cria a própria senha. O administrador nunca conhece a senha. Se o link vencer, use **Reenviar convite**.
4. Peça que ela ligue a verificação em duas etapas em **Configurações → Senha e segurança**.

Para tirar o acesso, use **Desativar** na mesma tela: a pessoa sai na hora de todos os aparelhos. Mudar o papel também encerra as sessões dela.

## Como revisar os acessos

A cada 90 dias, em **Configurações → Revisão de acessos** (`/configuracoes/revisao-acessos`):

1. Clique em **Abrir revisão**. O sistema fotografa todas as pessoas da conta: papel, situação, último acesso e verificação em duas etapas.
2. Decida sobre cada uma: **manter**, **mudar o papel** ou **remover o acesso**. As duas últimas pedem justificativa e valem na hora.
3. Clique em **Concluir**. Só é possível com todas decididas, e depois disso a revisão não muda mais.
4. Em **Histórico**, exporte o CSV se precisar da evidência fora do sistema. Ele tem nome e e-mail: guarde em local restrito.

Regras:

- Ninguém aprova o próprio acesso: outro administrador decide. Se a conta só tem uma pessoa administradora, ela confirma o próprio acesso e a linha fica marcada como **sem segundo revisor** na tela e no CSV.
- Se o acesso de alguém mudar pela tela Equipe durante a revisão, a pessoa volta para pendente com os dados atuais.
- Quem entrou depois da abertura fica para a próxima revisão.
- O **último acesso** é o mais recente entre o último login e a última renovação de sessão. Sem registro, aparece como "Nunca entrou".
- Quando a revisão vence (ou a conta passa de 90 dias sem nenhuma), o sino lembra os administradores uma vez por semana.
- Abertura, decisões, conclusão e exportação ficam na auditoria.

## Para quem desenvolve

A fonte é `backend/src/main/java/com/jaasielsilva/parkingpro/acesso/MatrizDeAcesso.java`. Ela descreve; quem autoriza é o `SecurityConfig`, o `@PreAuthorize` e os services.

- `MatrizDeAcessoIntegrationTest` falha se um endpoint ficar fora da matriz ou se o papel declarado não for o que o servidor aplica. O texto das restrições ("documento mascarado", por exemplo) não é verificado por esse teste: confira ao mudar o service.
- `MatrizDeAcessoTest` falha se este documento não bater com o código. Para regenerar: `mvn test -Dtest=MatrizDeAcessoTest -Dmatriz.atualizar=true`.
- `/actuator/health` responde sem login e só diz se o serviço está no ar. O Swagger fica desligado por padrão.
