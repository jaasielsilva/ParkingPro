# ADR 0006 — Comprovante de pagamento por WhatsApp (módulo Atendimento)

**Status:** proposta · **Data:** 2026-12-18

## Contexto
Hoje a baixa vem da planilha do banco ([ADR 0005](0005-conciliacao-por-planilha.md)). Os mensalistas costumam mandar o comprovante (Pix) por WhatsApp, e o operador digita a baixa. Queremos receber essa imagem/PDF, extrair os dados e registrar o pagamento.

Há uma referência pronta: o módulo `atendimento` do repositório `jaasielsilva/jus-modular` (webhook por tenant, canal intercambiável, outbox de envio, trava por contato). Ele trata **só texto**; mídia ficou fora ([ADR 0007 de lá](https://github.com/jaasielsilva/jus-modular/blob/main/docs/adr/0007-canal-whatsapp-intercambiavel.md)).

## Decisão
1. **Comprovante é aviso de pagamento, não prova.** Imagem é fácil de forjar. O comprovante cria um `Pagamento` com `OrigemPagamento.WHATSAPP` e status `EM_CONFERENCIA`, nunca `CONFIRMADO`.
2. **A baixa acontece no cruzamento com a planilha.** Ao importar a planilha, `PagamentoService.conciliar` primeiro procura um pagamento `EM_CONFERENCIA` de origem WHATSAPP que case por ID da transação (E2E do Pix) ou, na falta dele, documento/cliente + valor + data. Casou → `CONFIRMADO` + mensalidade `PAGA`. A planilha segue sendo a fonte da verdade.
3. **Baixa imediata é opção por empresa, desligada por padrão**, com teto de valor e amostragem de conferência. Fora do primeiro corte.
4. **Cliente identificado pela placa digitada na conversa, não pelo telefone** (decisão do produto, 2026-12-18). O cliente pode escrever de qualquer número e o comprovante pode estar no nome de outra pessoa; nenhum dos dois entra na validação. O bot pede a placa (estado `AGUARDANDO_PLACA`, antes de `AGUARDANDO_COMPROVANTE`) e a compara com `Cliente.placa` de cliente ativo. O telefone fica só como informação de apoio.
5. **A baixa exige duas checagens:** (a) a placa pertence a um cliente ativo; (b) o comprovante mostra o **recebedor correto**, comparado com os dados da conta da empresa (chave Pix, CNPJ/CPF e nome do recebedor, cadastrados por empresa; os bancos mascaram dígitos, então a comparação aceita correspondência parcial). Além disso o valor deve bater com uma mensalidade em aberto (ADR 0005). Qualquer falha → `EM_CONFERENCIA` com o motivo.
6. **Placa não encontrada não revela nada:** o bot não diz se a placa existe nem mostra dados do cliente ("recebemos, a equipe vai conferir"). Tentativas por conversa são limitadas, para impedir varredura de placas.
7. **Extração por modelo de visão (Claude), saída JSON estruturada** (valor, data/hora, pagador, E2E). Layouts variam por banco; regex/OCR clássico não escala. Resultado com campo ausente ou confiança baixa → conferência. O envio a API externa de dados financeiros é aceito e deve constar na política de privacidade; a chamada fica atrás de uma interface (`ExtratorComprovante`) para trocar por extração local.
8. **Canal de WhatsApp intercambiável**, portado do jus-modular (`CanalWhatsApp`, `MensagemRecebida` com mídia). Produção usa a **Meta Cloud API** (oficial); WAHA só em piloto, pelo risco de banimento do número.
9. **Segurança da mídia:** baixar só do host do provedor configurado (anti-SSRF); aceitar `image/jpeg`, `image/png`, `application/pdf`; limite de 5 MB; arquivo guardado fora do banco ou criptografado, com retenção definida; E2E único por tenant barra comprovante duplicado.
10. **Regras do projeto valem integralmente:** entidades `TenantScopedEntity`, webhook com token por tenant (hash SHA-256) ou HMAC+número (Meta), webhook sem JWT, resposta ao cliente por outbox (nunca HTTP externo dentro da transação), eventos em `AuditService` sem dados pessoais, teste de isolamento entre dois tenants.

## Alternativas descartadas
- **Baixa automática direto da imagem:** abre fraude (comprovante falso, valor editado).
- **OCR local (Tesseract) como padrão:** exige regras por banco e erra em foto de tela; fica como alternativa atrás da interface.
- **Identificar por CPF/CNPJ do comprovante:** mascarado na maioria dos bancos.
- **Copiar o pacote do jus-modular:** convenções diferentes; portar adaptando.

## Consequências
- O operador ganha uma fila de comprovantes já lidos, com a imagem ao lado; a baixa final depende da planilha chegar.
- Custo por comprovante na API de visão; precisa de limite diário por tenant.
- Cliente sem placa cadastrada (ou com a mesma placa em dois cadastros ativos) não é reconhecido: cai em conferência. Convém exigir placa única entre clientes ativos do tenant.
- Pagamento parcial ou a maior continua indo para conferência humana (mesma regra do ADR 0005).

## Risco que a regra aceita
"Caiu na conta correta" é o que o **comprovante diz**: uma imagem editada pode mostrar o recebedor certo sem o dinheiro ter entrado. Por isso o E2E único é obrigatório e a decisão abaixo continua aberta.

## Pendências
- **Decisão aberta:** baixa imediata (pagamento marcado "a confirmar no extrato", confirmado ou apontado pela importação da planilha) **ou** baixa só depois da planilha. Recomendação: imediata com confirmação no extrato.
- **Dado aberto:** como o recebedor aparece nos comprovantes reais (chave Pix, CNPJ ou conta) define os campos comparados.
- Definir retenção da imagem (sugestão: 12 meses) e onde guardá-la.
- Rate limit no webhook.
- Confirmar com a Meta o fluxo de cadastro do número por empresa.
