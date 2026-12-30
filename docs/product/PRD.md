# PRD — ParkingPro: Gestão Inteligente de Estacionamentos

## 1. Problema
O gestor tem várias empresas (estacionamentos) e controla mensalistas em planilha. Hoje confere pagamento um a um e dá baixa à mão. As saídas são pagas por outros meios e não interessam ao sistema.

## 2. Público e usuários
| Perfil | O que precisa fazer | Papel |
|---|---|---|
| Administrador | Tudo o que os outros fazem, mais: cadastrar estacionamentos e vagas, emitir e cancelar cobranças, cuidar da equipe, conectar o WhatsApp, atender pedidos de privacidade | `ADMIN` |
| Financeiro | Cadastrar clientes, importar a planilha, conferir pendências, registrar recebimentos, exportar relatórios | `FINANCEIRO` |
| Operador | Atualizar vagas, atender pelo WhatsApp, consultar a lista de clientes (dados mascarados) | `USER` |

O operador não vê cobranças, recebimentos nem relatórios. Detalhes no ADR 0008.

## 3. Objetivo e métrica de sucesso
- Reconhecer e dar baixa automática nos pagamentos da planilha.
- Métrica: % de linhas da planilha baixadas sem intervenção (meta inicial: > 80%) e tempo de fechamento do mês.

## 4. Escopo
**Entra:** estacionamentos e mapa de vagas; clientes (mensalistas); cobranças do mês com prévia, filtros e cancelamento; **importação de planilha CSV com baixa automática** e fila de conferência; comprovante por e-mail; painel; relatórios em CSV; equipe com convite e três papéis; atendimento por WhatsApp (bot simples e caixa de conversas); sino de notificações; exportação e eliminação de dados do titular (LGPD); auditoria.

**Fica de fora (de propósito):** saídas e contas a pagar, pagamento parcial, estorno, importação de XLSX (usar CSV), cobrança ativa por e-mail ou WhatsApp.

**Próxima etapa (ainda não existe):** cobrança pelo Asaas, descrita na seção 9.

## 5. Fluxos principais
1. O administrador cadastra estacionamentos e vagas e convida a equipe.
2. O administrador ou o financeiro cadastra os clientes (documento, valor, dia de vencimento).
3. O administrador confere a prévia (quantas cobranças, total, cadastros com problema) e emite o mês.
4. O financeiro importa a planilha. O sistema baixa o que reconhece e lista o resto; ele confirma (escolhendo cliente e cobrança, com motivo se houver diferença) ou rejeita.
5. O gestor acompanha o painel e exporta os relatórios.

O sino avisa cada pessoa do que lhe cabe: pagamentos para conferir e cobranças vencidas ontem (administrador e financeiro) e novo pedido no atendimento (todos).

## 6. Regras de negócio
**Reconhecimento e baixa** (ADR 0005 e 0008)
- O pagamento é reconhecido por **documento + valor igual** a uma mensalidade em aberto (mais antiga primeiro). Qualquer divergência vai para conferência humana.
- Reenviar a mesma planilha não duplica baixas.
- Cliente inativo não recebe baixa automática.
- Cada mensalidade tem no máximo um pagamento confirmado.
- Aceitar valor diferente ou documento de outro pagador exige motivo.
- Linha de planilha parecida com uma baixa manual recente (mesmo cliente e valor, até 5 dias) vai para conferência.

**Cobranças**
- Vencimento: dia 1–28 do mês de competência.
- Emitir de novo não duplica: só gera para cliente ativo que ainda não tem cobrança no mês.
- Só cobrança em aberto pode ser cancelada, e com motivo.

**Clientes e equipe**
- CPF e CNPJ (inclusive alfanumérico) precisam ter dígito verificador correto. Documento não se repete na mesma conta.
- A vaga só aceita mensalista ativo do mesmo estacionamento.
- A pessoa convidada cria a própria senha por um link de 48 horas. Mudar o papel ou desativar encerra as sessões dela.

## 7. Dados principais
`empresa` 1—N `cliente` 1—N `mensalidade` 1—N `pagamento` (no máximo um confirmado); `vaga` por empresa; `notificacao` por usuário.

Dados pessoais (LGPD): nome, CPF/CNPJ, placa, telefone e e-mail do cliente, além das conversas do WhatsApp. O acesso fica dentro da conta, as listas saem mascaradas e a auditoria não grava esses dados. A pedido do titular, o administrador exporta os dados ou elimina os contatos (placa, telefone, e-mail e conversas do WhatsApp). Nome, documento e histórico financeiro permanecem pela guarda fiscal.

## 8. Requisitos não funcionais
- Volume: centenas de clientes e milhares de pagamentos/ano por tenant; planilha até 5.000 linhas.
- Multi-tenant: sim (ADR 0001/0003) — cada conta é isolada.
- Auditoria: baixas, conferências, emissão, cancelamento, cadastro, consulta de ficha, exportações e equipe em `evento_auditoria`.
- Registro financeiro não é apagado pela aplicação (negado no banco).

## 9. Integrações externas
Hoje: e-mail via SMTP e WhatsApp (Meta ou WAHA, desligados por padrão; ADR 0006).

**Próxima etapa: Asaas (planejada, nada implementado)**
- Começa no sandbox, com a conta própria do Asaas em uma unidade.
- O administrador cola a chave na tela de Configurações; ela é guardada cifrada.
- Pix em destaque; boleto e cartão na página do Asaas.
- Multa de 2% e juros de 1% ao mês só se estiverem no contrato com o mensalista.

## 10. Riscos e perguntas em aberto
- A planilha do cliente traz o CPF/CNPJ do pagador? Se vier só o nome, é preciso um critério adicional.
- Definir por quanto tempo guardar os dados de clientes inativos e as conversas do WhatsApp (LGPD).
- O contrato com os mensalistas prevê multa e juros? É condição para cobrá-los.
