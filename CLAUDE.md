# CLAUDE.md

Contexto para o Claude Code. Mantenha curto e atualizado. Preencha a seção "Produto" ao iniciar um projeto novo.
Estado completo da aplicação: `docs/ESTADO-ATUAL.md`.

## Produto
- **Nome:** ParkingPro — Gestão Inteligente de Estacionamentos (pacote `com.jaasielsilva.parkingpro`)
- **O que é / para quem:** gestores com vários estacionamentos que recebem mensalidades. Importa a planilha de pagamentos (CSV), reconhece o cliente pelo CPF/CNPJ e dá baixa automática; o que não bate fica em conferência. Só entradas (saídas fora do escopo). Detalhes em `docs/product/PRD.md`.

## Stack
- Backend: Java 21 · Spring Boot 4.2 (Framework 7, Security 7, Hibernate 7, Jackson 3) · Maven · SQL Server · Spring Data JPA/Hibernate · Spring Security + JWT
- Frontend: Angular 22 (standalone, signals, TS estrito) · Angular Material 3 · Vitest
- Infra: Docker Compose · nginx · GitHub Actions · Trivy

## Estrutura
```
backend/                 API (pacote base com.jaasielsilva.parkingpro)
  auth/ (session, mfa, throttle, token)  user/  security/  tenant/  audit/  mail/  shared/
  empresa/ cliente/ vaga/ mensalidade/ pagamento/ (baixa + conciliação por CSV)  dashboard/  demo/ (dados de demonstração, off por padrão)
  cobranca/ (Asaas: conta, fila de emissão, webhook, estorno; só sandbox; ADR 0011)
  acesso/ (matriz de acesso como código e revisão periódica; ADR 0010)  equipe/ (convite, papel, desativar)  relatorio/ (CSV e dados do titular)  notificacao/ (sino: um aviso por usuário, sem dado pessoal)
  atendimento/ (bot de WhatsApp: webhook público, canais meta/waha, outbox; ADR 0006)
frontend/                SPA: core/ (api, auth, config, navegação, tema), layout/ (shell com sidebar escura),
                         features/ (telas), shared/
database/scripts/        scripts SQL numerados (NNN_descricao.sql) - fonte da verdade do schema
database/post/grants.sql permissões do usuário de runtime (roda a cada apply.sh)
database/apply.sh        aplica scripts uma vez cada, valida checksum, cria o usuário de runtime
docs/                    ESTADO-ATUAL.md, product/ (PRD, checklist), adr/ (decisões)
scripts/init-project.ps1 renomeia a casca para um produto novo
```

## Comandos
```bash
cp .env.example .env && docker compose up --build   # tudo: banco, API :8080, frontend :3000, Mailpit :8025
cd backend  && mvn verify                           # build + testes (integração exige Docker)
cd frontend && npm start                            # dev em :4200 com proxy /api -> :8080
cd frontend && npx ng test --watch=false && npx ng build
```

## Produção
`push` na `main` publica em https://parkingpro.erpcorporativo.cloud depois de a esteira passar (ver `deploy/vps/README.md`).

## Regras do projeto
1. **Não use Flyway/Liquibase.** O schema muda por script SQL novo em `database/scripts/`, revisado em PR.
2. **Nunca edite um script já publicado.** `apply.sh` detecta mudança de checksum e falha. Crie o próximo número.
3. Scripts sem `GO` e sem blocos `BEGIN...END` (o teste de integração os aplica via JDBC), com `-- Rollback:` no cabeçalho. Coluna criada e usada no mesmo script exige `EXEC(N'...')` no uso (veja o `016`): o `sqlcmd` roda o arquivo em um lote só, e o teste via JDBC não pega esse erro. Script que grava em `cliente`, `empresa` ou `vaga` começa com `SET QUOTED_IDENTIFIER ON` (índices filtrados). Datas em UTC (`DATETIME2` + `SYSUTCDATETIME()`). Os testes aplicam automaticamente todos os `NNN_*.sql`.
4. Hibernate roda com `ddl-auto=validate`: entidade e script precisam bater (o teste de integração valida isso).
5. Entidades JPA **nunca** saem pela API; use DTOs (`record`). Controller só recebe/responde; regra fica no Service; `@Transactional` no Service.
6. Autorização no servidor (`SecurityConfig` + `@PreAuthorize`). Nunca confie em papel/ID/tenant vindo do cliente: a identidade vem de `@AuthenticationPrincipal AuthPrincipal`. Papéis: `USER` (operador: vagas, atendimento, clientes mascarados), `FINANCEIRO` (cobranças, recebimentos, clientes, relatórios), `ADMIN` (tudo); ver ADR 0008.
7. **Multi-tenancy:** toda entidade de negócio estende `TenantScopedEntity` e todo repositório estende `TenantScopedRepository` (veja `empresa/`). Nunca use `EntityManager.find`/`getReferenceById` direto nelas: o Hibernate **não** filtra tenant nesses caminhos. Toda tabela de negócio tem `tenant_id NOT NULL` + FK + índice com `tenant_id` na frente. Todo módulo novo precisa de teste de isolamento entre dois tenants. Cliente, empresa e vaga têm exclusão lógica (`RegistroExcluivel`, ADR 0009): use `findVigente` e os métodos `...ExcluidoEmIsNull`; `findById` traz também os excluídos e serve só ao histórico.
8. Sem segredos no código, no `application.yml`, em logs ou commits. Configuração só por variável de ambiente.
9. Erros saem como `ApiError` via `GlobalExceptionHandler`; nunca devolva stack trace, SQL ou mensagem de exceção interna.
10. Toda ação que altera dados chama o `AuditService` (só ids, situações e nomes de campos; nunca valor pessoal, senha, token ou texto de mensagem). Tipo novo entra no `CatalogoEventos`; endpoint novo entra em `AUDITADOS` ou `ISENTOS` no `AuditoriaIntegrationTest` e em `acesso/MatrizDeAcesso` (depois regenere o documento: `mvn test -Dtest=MatrizDeAcessoTest -Dmatriz.atualizar=true`).
11. Todo código novo de regra de negócio vem com teste. Teste negativo (sem permissão, entrada inválida, outro tenant) vale tanto quanto o caminho feliz.
12. Decisão arquitetural relevante vira ADR em `docs/adr/`. Atualize `docs/ESTADO-ATUAL.md` quando o estado mudar.
13. O app roda no banco com o usuário `app_runtime` (sem DDL; sem UPDATE/DELETE na auditoria; sem DELETE em cadastros, usuários, pagamentos e mensalidades). Mudou permissão? Edite `database/post/grants.sql`.
14. **Asaas:** aviso (webhook) nunca dá baixa; a situação vem sempre da consulta à API, e o dinheiro entra só por `PagamentoService`. Chamada ao Asaas fica fora de transação. A chave da conta nunca sai pela API, por log ou pela auditoria. `ASAAS_PRODUCAO_LIBERADA` só muda com autorização do dono.

## Frontend
- Tela de configuração nova: rota `configuracoes/<nome>`, cartão em `features/configuracoes/central/central.ts` e link `.pp-voltar` para `/configuracoes`.
- Tela com `mat-paginator`: `host: { class: 'pp-tela-lista' }` e `.pp-card.pp-lista > (.pp-table-wrap + mat-paginator)`; o paginador fica fora do `.pp-table-wrap`.
- Tela nova: pasta em `features/<nome>`, rota em `app.routes.ts` (filhos do `Shell`), item em `core/navigation/nav-items.ts`.
- Listagens são paginadas no servidor: a API devolve `PageResponse` (`shared/`), a tela usa `mat-paginator` com o padrão de `core/i18n/paginator-pt.ts` (20 por página); busca, filtros e totais valem para todos os registros, não só para a página.
- E-mail nunca é enviado direto: passa por `EmailOutbox` (ADR 0007).
- Avisos e confirmações só pelo `FeedbackService` (`core/feedback/`, SweetAlert2); nunca `alert`/`confirm`/`prompt` do navegador. Erro e sucesso de tela entram por `<app-feedback>` (limpe o sinal antes de cada ação, senão a mesma mensagem não reaparece); `.form-error`/`.form-success` só para conteúdo fixo da página.
- Chamadas HTTP sempre por `APP_CONFIG.apiBase` (`/api/v1`); o interceptor anexa o token, renova em 401 e marca `X-Requested-With`. **O access token fica só em memória**: não guarde token em `localStorage`/`sessionStorage`. O refresh token é cookie `HttpOnly` (o JS não o vê).
- Guard e `roles` do menu são só UX; a autorização real é do backend. Em teste de tela, use `comPapel(...)` de `core/auth/auth.testing.ts`.
- Tema/cores em `src/styles.scss`. Padrão visual: componentes Angular Material, tokens `--mat-sys-*`, sem cor hardcoded. Classes globais de formulário: `.form-stack`, `.form-error`, `.form-success`, `.form-submit`, `.form-links`.
- A CSP do nginx não permite estilo inline: não use `style="..."` em template (use classe CSS; `[style.x]` pode). Os `<style>` do Angular passam pelo nonce (`ngCspNonce` no `index.html` + `sub_filter` no `locations.conf`).
- Não reative a otimização `inlineCritical` do build: ela injeta script inline e quebra a CSP do nginx.

## Ambiente e armadilhas conhecidas
- Jackson 3: use `tools.jackson.*` (só as anotações continuam em `com.fasterxml.jackson.annotation`). Os erros são `JacksonException`, não `IOException`, e `asString()` lança exceção se o campo for objeto ou lista: em entrada externa use `asString("")`.
- Git Bash no Windows converte caminhos `/...` em argumentos: use `MSYS_NO_PATHCONV=1` ao chamar `docker run`/`docker exec` com caminhos Linux.
- Teste falha com `Unable to establish loopback connection` (Windows): o Java não abre socket local na pasta temporária. Rode com `JAVA_TOOL_OPTIONS=-Djdk.net.unixdomain.tmpdir=<pasta curta, ex.: backend/target>`.
- Com o Docker fora do ar, os testes de integração são pulados e o Maven dá sucesso: confira `Skipped: 0`.
- Dependências: após upgrade do Spring Boot, rode a varredura Trivy no JAR (`docs/ESTADO-ATUAL.md` §Vulnerabilidades) e revise `.trivyignore.yaml`.

## Convenções
- Código e pacotes em inglês; tabelas/colunas e mensagens de erro ao usuário em português (padrão já usado).
- API: `/api/v1/...`, JSON, status HTTP corretos, `X-Correlation-Id` em toda resposta.
- Commits pequenos e descritivos.
