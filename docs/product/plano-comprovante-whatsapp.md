# Plano — Atendimento por WhatsApp e leitura de comprovante

Decisões em [ADR 0006](../adr/0006-comprovante-por-whatsapp.md). Referência de código: `jaasielsilva/jus-modular`, pacote `atendimento` (e `docs/integracoes/`).

Cada fase é um PR pequeno, com testes (inclusive negativos e de isolamento entre tenants) e `docs/ESTADO-ATUAL.md` atualizado.

## Fase 1 — Atendimento com bot simples (só texto)
Portar do jus-modular, enxuto e adaptado ao pacote `com.jaasielsilva.parkingpro.atendimento` e às convenções daqui. **Fase 1 é só backend**; a tela Angular vem na Fase 1b, depois de validar a API.

**Bot (fluxo simples).** Estados `MENU`, `AGUARDANDO_MOTIVO`, `FINALIZADO` (`AGUARDANDO_COMPROVANTE` entra na Fase 3). O menu é montado a partir das opções ativas; na Fase 1 só existe **"Falar com a equipe"**. Quem escolhe informa o motivo em uma frase, o sistema abre um *pedido* (`NOVO`) e responde "Anotado, nossa equipe entra em contato". `menu`, `#` e `voltar` reiniciam. Sessão expira em 30 min. Fora do escopo da Fase 1: captação de lead, horário de atendimento, chat ao vivo do operador, WebSocket, lembretes.

**Entregas**
- Script `014_create_atendimento.sql`: `atendimento_config` (ativo, canal, instância, hash do token, números de teste), `atendimento_conversa`, `atendimento_mensagem` (`external_id` único por tenant), `atendimento_pedido`, `atendimento_envio` (outbox). Todas com `tenant_id` + FK + índice com `tenant_id` na frente; `-- Rollback:` no cabeçalho. `grants.sql` não muda (as tabelas novas entram pelo `db_datawriter`).
- Entidades `TenantScopedEntity` e repositórios `TenantScopedRepository`.
- `CanalWhatsApp`, `MensagemRecebida`, `CanaisWhatsApp`; canal `meta` (HMAC + `phone_number_id`) e `waha` (token por tenant).
- `WebhookController` público `/api/v1/atendimento/webhook/{canal}`, liberado sem JWT no `SecurityConfig`; rejeições auditadas (`ATENDIMENTO_WEBHOOK_REJEITADO`).
- Trava por contato (`sp_getapplock`) e idempotência por `external_id`.
- `FilaEnvio` (outbox, retentativas 5 s / 30 s / 2 min / 10 min / 30 min).
- API de administração (`ADMIN`): ler/alterar configuração, gerar token do webhook (mostrado uma vez). API de pedidos: listar e mudar status.
- Modo de teste (`numeros_teste`): o bot só atende os números listados, para o piloto no WAHA.
- Propriedades `app.meta.*` e `app.waha.*` por variável de ambiente, desligadas por padrão.
- **Testes:** webhook sem token/assinatura inválida → 401 auditado; mensagem duplicada ignorada; token de um tenant não escreve em outro; fluxo do bot; normalização de telefone; isolamento entre dois tenants.

## Fase 1b — Tela de atendimento (Angular) — feita
`features/atendimento`: configuração (canal, número, ativar, gerar token) e lista de pedidos com mudança de status. Rota em `app.routes.ts` e item em `nav-items.ts`.

## Fase 2 — Mídia no canal
- `MensagemRecebida` ganha `tipoMidia`, `midiaId`/`midiaUrl`, `mimetype`.
- `MetaCanal`: ler `image`/`document` do webhook; `MetaClient.baixarMidia` (`GET /{media-id}` → download com Bearer). `WahaCanal`: aceitar mensagem com mídia e baixar pela URL do payload.
- Validações: host do provedor, mimetype permitido, 5 MB; descartar o resto com auditoria.
- Armazenamento do arquivo (fora do banco ou criptografado) + referência na mensagem.
- **Testes:** mimetype proibido, arquivo grande, URL de host estranho (SSRF), mídia de outro tenant.

## Fase 3 — Extração do comprovante
- Interface `ExtratorComprovante` e implementação com Claude (visão), saída JSON: valor, data/hora, pagador, E2E, confiança. Chave só por variável de ambiente; limite diário por tenant.
- Script `013_comprovante.sql`: tabela `comprovante` (mensagem, arquivo, dados extraídos, status) e coluna `pagamento.e2e_id` com índice único por tenant (filtrado para não nulos).
- `OrigemPagamento.WHATSAPP`. `ComprovanteService`: identifica cliente por telefone, cria `Pagamento` `EM_CONFERENCIA` com motivo; E2E repetido → ignorado como duplicado.
- Estados `AGUARDANDO_PLACA` e `AGUARDANDO_COMPROVANTE` no assistente; resposta ao cliente pela outbox ("recebemos, vamos conferir"). A placa digitada identifica o cliente (ADR 0006, decisão 4); limite de tentativas por conversa; resposta sem revelar se a placa existe.
- Dados da conta de destino por empresa (chave Pix, CNPJ/CPF, nome do recebedor) e comparação com o recebedor lido do comprovante; só com os dois conferidos (placa + recebedor) e valor igual ao da mensalidade em aberto o pagamento pode ser baixado (política imediata × após planilha: ver pendência do ADR).
- **Testes:** extrator simulado (feliz, campo ausente, JSON inválido); placa inexistente, de cliente inativo e tentativas esgotadas; recebedor errado; comprovante em nome de terceiro e número desconhecido aceitos quando placa e recebedor conferem; duplicado por E2E; isolamento entre tenants.

## Fase 4 — Conferência e casamento com a planilha
- Tela de conferência mostra a imagem e os dados lidos ao lado; confirmar/rejeitar reaproveita `PagamentoService`.
- `conciliar`: antes de criar pagamento, procurar `EM_CONFERENCIA`/WHATSAPP por E2E ou por cliente + valor + data; casou → `confirmar` + baixa.
- Aviso ao cliente ao confirmar ou rejeitar (outbox).
- **Testes:** casa por E2E, casa por valor/data, não casa (continua em conferência), reenvio da planilha sem baixa dupla.

## Fase 5 — Endurecimento
- Rate limit no webhook; retenção e expurgo de imagens; painel de falhas do outbox.
- Opcional: baixa imediata por empresa, com teto e amostragem.
- Atualizar `launch-checklist.md` (número da Meta, segredos em cofre, política de privacidade).

## Riscos
| Risco | Mitigação |
|---|---|
| Comprovante falso ou editado | E2E único; confirmar no extrato/planilha (decisão aberta no ADR 0006) |
| Placa errada, de cliente inativo ou chute de placas | Conferência com motivo; limite de tentativas; resposta que não revela se a placa existe |
| Banimento do número (WAHA) | Meta Cloud API em produção |
| Dado financeiro em API externa | Interface trocável, política de privacidade, só o necessário no envio |
| Custo da visão | Limite diário por tenant, só imagens/PDF válidos |

## Caixa de conversas (entre as fases 1b e 2) — feita
Tela no estilo do jus-modular: lista por cliente, histórico, assumir/responder/finalizar e painel do cliente (script 015, `ConversaService`, `/atendimento`). A tabela de pedidos virou o painel "Pedidos para a equipe" da conversa; a configuração do canal foi para `/atendimento/configuracao`.
