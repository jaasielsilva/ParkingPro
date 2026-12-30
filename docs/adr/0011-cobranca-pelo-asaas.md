# ADR 0011 — Cobrança pelo Asaas

**Status:** aceita (só ambiente de testes) · **Data:** 2026-12-30 · Complementa os ADRs [0005](0005-conciliacao-por-planilha.md) e [0008](0008-papeis-e-seguranca-dos-pagamentos.md)

## Contexto
O gestor confere pagamento um a um. Com Pix, boleto e cartão emitidos por um provedor, a baixa passa a ser automática. Cada conta do ParkingPro usa a **própria** conta do Asaas: o dinheiro nunca passa por nós.

## Decisão
**Conta e chave** (`conta_recebimento`, script `021`)
- O administrador cola a chave em Configurações › Recebimento. Exige as duas etapas ligadas e um código na hora, porque a chave movimenta dinheiro.
- A chave é cifrada com AES-256-GCM (`ASAAS_ENCRYPTION_KEY`), com o tenant como dado autenticado: um valor copiado para outra conta não abre. Ela nunca volta pela API; a tela mostra só os 4 últimos caracteres.
- O prefixo da chave diz o ambiente. Chave de produção é recusada enquanto `ASAAS_PRODUCAO_LIBERADA=false` (padrão).
- **No ambiente de testes não sai dado real:** vão nome e CPF fictícios. O Asaas também não notifica o cliente (`notificationDisabled`).
- Trocar a chave só vale depois que o Asaas aceita a nova. Trocar de conta ou desconectar exige não ter cobrança em andamento.

**Emissão**
- Uma cobrança por mensalidade enquanto ela for devida (índice único filtrado). A página do Asaas deixa o cliente escolher Pix, boleto ou cartão.
- Pedido vai para uma fila no banco; o `CobrancaWorker` fala com o Asaas. Antes de criar, procura pela referência: resposta perdida não vira cobrança em dobro.

**Dinheiro**
- **A verdade é sempre a consulta à API.** O aviso (webhook) só diz que algo mudou. Aviso repetido, fora de ordem ou forjado não dá baixa.
- O webhook é público, identificado por um código aleatório e por um token do qual guardamos só o hash. Do corpo ficam apenas os identificadores.
- Sem aviso, a conferência periódica cobre: a cada 5 minutos, ou a cada 6 horas quando os avisos funcionam.
- A baixa entra pelo `PagamentoService`, com `chave_externa = asaas:<número>`. Valor diferente ou mensalidade já paga vai para conferência. Multa e juros viram `ajuste`.
- Cartão aprovado quita a mensalidade, mas o valor fica `A_LIBERAR` e só entra em "recebido" quando o dinheiro chega.
- Baixa manual ou cancelamento da mensalidade encerra a cobrança no Asaas. Se o cliente pagar nesse meio-tempo, o segundo pagamento vai para conferência.
- Estorno total, só `ADMIN`, com motivo e código das duas etapas. A mensalidade volta a ficar em aberto. No boleto, o Asaas gera um link em que o pagador informa a conta e anexa documento e comprovante de pagamento.
- **O Asaas só estorna boleto de cliente com celular e e-mail** (não está na documentação deles; visto no teste real). Os dois saem do cadastro só nesse momento, para compartilhar o mínimo; faltando um, a tela avisa antes de pedir o estorno. A auditoria registra que foram enviados, sem os valores. No ambiente de testes não vão: quem testa preenche o cliente de teste no painel do Asaas.

## Consequências
- Perder `ASAAS_ENCRYPTION_KEY` obriga cada conta a colar a chave de novo. Para trocar sem parar, use `ASAAS_ENCRYPTION_KEY_ANTERIOR`.
- Estorno parcial feito no painel do Asaas só gera um aviso no sino; não é refletido no valor.
- Pagamento que veio do Asaas não pode ser "rejeitado" na conferência: o dinheiro entrou. Aceita-se ou estorna-se.
- O ambiente de testes não aplica multa e juros: isso só será conferido com uma cobrança real.
- Antes de liberar produção: rever a política de privacidade (nome e CPF do cliente vão para o Asaas; no estorno de boleto, também celular e e-mail), a multa e os juros do contrato e a cópia da chave de cifra fora do servidor. A eliminação de contatos (LGPD) precisa alcançar também o celular e o e-mail enviados ao Asaas.
