# Estado atual da aplicação — documento oficial

| | |
|---|---|
| **Projeto** | ParkingPro — Gestão Inteligente de Estacionamentos (sobre a casca genérica) |
| **Data de referência** | 2026-12-30 |
| **Versão do documento** | 2.2 |
| **Referência no código** | branch `main` |
| **Escopo** | Backend (Spring Boot), frontend (Angular), banco (SQL Server), infraestrutura (Docker/CI) e segurança |

> Descreve o que está no código. Não registra se a versão já foi publicada: `push` na `main` publica depois de a esteira passar (`deploy/vps/README.md`). As verificações manuais e varreduras com data própria (§10.2 e §11) valem para aquela data.

---

## 1. Resumo executivo

O ParkingPro controla mensalistas de vários estacionamentos: emite as cobranças do mês, importa a planilha de pagamentos, dá baixa no que reconhece e deixa o resto para conferência. Foi construído sobre uma casca com autenticação, multi-tenancy, auditoria, banco com permissões mínimas, Docker e CI com varredura de vulnerabilidades.

Esta entrega acrescenta três papéis, equipe por convite, proteção contra baixa dupla no banco, cobranças com prévia e cancelamento, relatórios no servidor, recursos de LGPD, sino de notificações e telas reorganizadas em sete itens de menu (ADR 0008). Em seguida vieram a auditoria de todos os módulos com tela própria, a exclusão lógica de cadastros (ADR 0009), a matriz e a revisão de acesso (ADR 0010) e a central de Configurações. A entrega mais recente conecta o Asaas, só no ambiente de testes (ADR 0011).

| Indicador | Situação |
|---|---|
| Testes do backend | 258 testes (128 unitários e 130 de integração), todos passando |
| Testes do frontend | 116 testes, todos passando |
| Scripts SQL | `000` a `021`. `016` e `017` alteram dados existentes: leia o §7 antes de aplicar |
| Varredura de vulnerabilidades | Trivy e `npm audit` na esteira; 3 exceções aceitas até 2027-03-31 (§11) |
| Cobrança por provedor (Asaas) | **Só ambiente de testes** (§4.3d). Conferida em parte com uma conta sandbox real (§13) |
| O que depende do ambiente | HTTPS real, segredos em cofre, SMTP, cópia externa do backup: `docs/product/launch-checklist.md` |

---

## 2. Arquitetura

```
 Navegador ──HTTPS──▶ nginx (frontend, :3000 / :8443)
                        │  serve o SPA Angular
                        │  /api/*  ──proxy──▶ backend Spring Boot (:8080, só em 127.0.0.1)
                        │                         │
                        │                         ├─ SQL Server  (usuário de runtime: sem DDL)
                        │                         └─ SMTP  (Mailpit em dev)
                        └─ limite de 10 req/s por IP em /api/v1/auth/
```

- **Mesma origem**: o navegador só fala com o nginx; não há CORS em uso e o cookie de sessão é `SameSite=Strict`.
- **Monólito modular** (pacotes por módulo de negócio), sem microsserviços.
- **Schema por scripts SQL versionados** (sem Flyway/Liquibase), aplicados por `database/apply.sh` com controle de checksum.

---

## 3. Stack e versões (conforme o JAR/lockfile construídos)

| Camada | Tecnologia | Versão |
|---|---|---|
| Linguagem | Java (Temurin) | 21 |
| Framework | Spring Boot | 3.5.16 |
| Web / Segurança | Spring Framework / Spring Security | 6.2.19 / 6.5.11 |
| Persistência | Hibernate / Spring Data JPA | 6.6.53 |
| Banco | SQL Server | 2022 (driver `mssql-jdbc` 12.10.2.jre11) |
| JWT | jjwt | 0.12.6 |
| Servidor embutido / JSON | Tomcat / Jackson | 10.1.60 / 2.21.7 |
| API docs | springdoc-openapi | 2.8.9 |
| Frontend | Angular / Angular Material | 22.2.x / 22.2.2 (Material 3) |
| Linguagem frontend | TypeScript (modo estrito) | 6.0 |
| Testes | JUnit 5, Mockito, Testcontainers 1.21.3 / Vitest 5 | — |
| Infra | Docker Compose, nginx 1.31-alpine, Mailpit 1.21, GitHub Actions, Trivy | — |

---

## 4. Funcionalidades

### 4.1 Contas e autenticação
- **Cadastro** (desabilitado por padrão; controlado por `REGISTRATION_ENABLED`), com validação e senha de 10 a 72 caracteres. Cada cadastro habilitado cria um tenant; a primeira conta recebe `ADMIN` dentro dele. Papel e tenant são definidos no servidor.
- **Confirmação de e-mail obrigatória** antes do primeiro login (link de uso único, 24 h).
- **Login** com mensagem de erro única (não revela se o e-mail existe) e tempo de resposta igualado.
- **MFA (TOTP)**: configuração por QR code/chave manual, 8 códigos de recuperação (mostrados uma vez), login em duas etapas, desativação com senha + código.
- **Sessões**: access token de 15 min + refresh token rotativo (cookie `HttpOnly`); logout imediato; "sair de todos os dispositivos".
- **Recuperação de senha** por e-mail (link de uso único, 1 h) — derruba todas as sessões.
- **Troca de senha** autenticada — mantém só a sessão atual.

### 4.2 Autorização e equipe
| Papel | Pode |
|---|---|
| `USER` (Operador) | Vagas, atendimento e lista de clientes com dados mascarados; no painel, só a ocupação |
| `FINANCEIRO` | O mesmo, mais cobranças, recebimentos, conferência, clientes e relatórios |
| `ADMIN` (Administrador) | Tudo, inclusive estacionamentos, emitir e cancelar cobranças, equipe, canal do WhatsApp, auditoria e pedidos de privacidade |

- A autorização é do servidor: `/api/v1/admin/**` só para `ADMIN` (`SecurityConfig`) e `@PreAuthorize` nos demais. O cliente nunca escolhe papel ou tenant (ADR 0008).
- **Equipe** (`/configuracoes/equipe`, só `ADMIN`): o administrador convida por e-mail; a pessoa cria a própria senha por um link de uso único que vale 48 h (usar o link também confirma o e-mail). Mudar o papel ou desativar encerra as sessões dela na hora. Ninguém altera o próprio acesso.
- **Matriz de acesso** (`/configuracoes/acessos`, só `ADMIN`): o que cada papel vê e faz, a partir de `acesso/MatrizDeAcesso`. Um teste compara a matriz com a regra real de cada endpoint e falha se surgir endpoint fora dela. Documento: `docs/seguranca/MATRIZ-DE-ACESSO.md`.
- **Revisão de acessos** (`/configuracoes/revisao-acessos`, só `ADMIN`): a cada 90 dias o administrador decide, pessoa por pessoa, manter, mudar o papel ou remover o acesso. O próprio acesso é revisto por outro administrador, se houver. A revisão concluída não muda mais e gera evidência em CSV. Apoia os controles A.5.15, A.5.18, A.8.2 e A.8.3 da ISO 27001:2022; não é certificação (ADR 0010).
- O script `017` converteu quem era `USER` em `FINANCEIRO`, para não perder acesso.

### 4.3 Multi-tenancy
- Cada usuário pertence a um tenant; o tenant vai assinado no token e isola os dados de negócio (§5, ADR 0003).
- Todos os módulos de negócio são isolados por tenant, inclusive `relatorio/` e `notificacao/`. `Usuario` não tem filtro automático (o login o busca antes de conhecer o tenant): as consultas da equipe informam sempre o tenant do administrador.
- A migration `009` separa em tenants individuais as contas legadas que compartilhavam o tenant padrão e revoga as sessões existentes.
- O e-mail é único em todo o sistema: a mesma pessoa não pode usar um e-mail em mais de uma conta, nem ser convidada com um e-mail já usado.

### 4.3b Cobranças, recebimentos e clientes
- **Emissão** (`ADMIN`): a prévia mostra quantas cobranças novas, o total e os cadastros a revisar. Emitir de novo não duplica.
- **Cobranças:** filtros por mês (ou todos), situação, estacionamento e busca, com resumo do mês, tudo no servidor. Cancelar (`ADMIN`) exige motivo e só vale para cobrança em aberto.
- **Baixa** manual ou por planilha CSV (ADR 0005). O que não bate vai para conferência, em que se escolhe o cliente e a cobrança de qualquer mês. Valor diferente ou outro pagador só com motivo; a diferença aceita fica gravada.
- **Sem baixa dupla:** `@Version` no pagamento, no máximo um confirmado por mensalidade (índice único) e `chave_externa` única por conta. Linha de planilha parecida com uma baixa manual (mesmo cliente e valor, até 5 dias) vai para conferência.
- **Repetição na planilha:** reenviar o arquivo não duplica. O segundo pagamento igual (documento, valor e dia) e a linha que volta depois de rejeitada entram, mas sempre em conferência.
- **Exclusão lógica:** cliente, estacionamento e vaga são marcados (`excluido_em`), não apagados. Somem das telas, da emissão, da conciliação e do bot; cobranças e relatórios antigos mantêm o nome. Só `ADMIN` exclui, restaura e vê os excluídos. A eliminação da LGPD continua física.
- **Comprovante** por e-mail na baixa, com reenvio (ADR 0007).
- **Clientes:** CPF/CNPJ validado pelo dígito, inclusive CNPJ alfanumérico. A lista sai mascarada; a ficha completa é de `ADMIN` e `FINANCEIRO`, e cada abertura fica na auditoria.
- **LGPD** (`ADMIN`, na ficha do cliente): exportar os dados do titular (JSON) e eliminar contatos. A eliminação apaga placa, telefone, e-mail, as conversas do WhatsApp (mensagens, pedidos e envios) e os e-mails da fila para o cliente, inativa o cadastro e libera a vaga; nome, documento e histórico ficam pela guarda fiscal. É recusada se houver cobrança em aberto.
- **Relatórios:** CSV de cobranças e de pagamentos do mês, gerado no servidor com documento completo. Células que o Excel leria como fórmula são neutralizadas e cada exportação é auditada.

### 4.3d Cobrança pelo Asaas (só ambiente de testes)
- **Conexão** (`ADMIN`, Configurações › Recebimento): a chave é colada com um código das duas etapas, guardada cifrada (AES-256-GCM, presa ao tenant) e nunca devolvida. Chave de produção é recusada enquanto `ASAAS_PRODUCAO_LIBERADA=false`.
- **Emissão** (`ADMIN`): uma a uma, na tela da cobrança, ou do mês inteiro, em Cobranças. Vai para uma fila no banco; `CobrancaWorker` cria no Asaas, procurando antes pela referência. No ambiente de testes vão nome e CPF fictícios.
- **Situação:** webhook autenticado por token (só o hash fica no banco) mais conferência periódica. O aviso nunca dá baixa: a situação é sempre consultada na API.
- **Dinheiro:** baixa por `PagamentoService.receberDoAsaas`. Valor diferente ou mensalidade já paga vai para conferência. Cartão fica "a liberar" até o dinheiro chegar. Baixa manual ou cancelamento encerra a cobrança no Asaas.
- **Estorno** total (`ADMIN`, com motivo e código das duas etapas); a mensalidade volta a ficar em aberto. Boleto exige celular e e-mail do cliente, enviados ao Asaas só nessa hora (fora do ambiente de testes), e um link em que o pagador informa a conta.
- Detalhes no ADR 0011.

### 4.3c Sino de notificações
- Cada pessoa tem a sua cópia do aviso, que expira em 7 dias. O texto não leva dado pessoal.
- Avisos: pagamentos para conferir após importar a planilha (`ADMIN` e `FINANCEIRO`, menos quem importou), novo pedido no atendimento (todos) e cobranças vencidas ontem (`ADMIN` e `FINANCEIRO`, todo dia às 8h de Brasília). Administradores recebem lembrete quando a revisão de acessos vence (no máximo um por semana). O Asaas avisa chave recusada, avisos pausados, pagamento em dobro, contestação no cartão e estorno não concluído.
- A tela consulta a cada 30 s, só com a aba visível (sem websocket).

### 4.4 Auditoria
Toda ação que altera dados gera um evento em `evento_auditoria` (só INSERT pela aplicação), além da abertura da ficha completa, das exportações, da consulta à própria auditoria e do acesso negado (403). Cada evento guarda tipo, resultado, usuário, tenant, IP, `correlationId` e detalhe com ids, situações e nomes de campos, nunca valores pessoais, segredos ou texto de mensagem. O sucesso só é gravado depois do commit. Consulta e CSV em Configurações › Auditoria (`ADMIN`, só da própria conta). Abrir uma tela comum não gera evento. Um teste falha se surgir endpoint de alteração sem classificação. Ver `docs/seguranca/AUDITORIA-E-EXCLUSAO.md` e ADR 0009.

### 4.4b Atendimento por WhatsApp (fases 1, 1b e caixa de conversas)
- Bot **receptivo** e de fluxo simples (ADR 0006, plano em `docs/product/plano-comprovante-whatsapp.md`): menu com uma opção, "falar com a equipe", que pede o motivo em uma frase e abre um pedido para a equipe. Só responde a quem escreveu primeiro; sessão expira em 30 min; `menu` reinicia.
- Canais intercambiáveis: `meta` (Cloud API oficial, assinatura HMAC + `phone_number_id` único entre tenants) e `waha` (não oficial, só piloto; token por tenant guardado como SHA-256). Ambos **desligados por padrão** (`META_*`, `WAHA_*`).
- Cliente reconhecido pelo telefone do remetente (só se houver exatamente um cliente ativo com o número); o bot nunca devolve dado do cadastro, só o primeiro nome.
- Respostas saem por outbox (`atendimento_envio`), com novas tentativas (5 s a 30 min) e ordem por contato. Idempotência por id da mensagem; uma mensagem por contato por vez (`sp_getapplock`).
- Modo de teste (`numeros_teste`): o bot só atende os números listados.
- **Conexão do número por QR code** (`/configuracoes/whatsapp`, só ADMIN, canal WAHA): o cartão "Número do WhatsApp" cria a sessão no WAHA (webhook + token gerados no servidor, nunca passam pelo navegador), mostra o QR e acompanha o estado (sem sessão, iniciando, aguardando QR, conectado, falha, WAHA indisponível); desconectar remove a sessão. A sessão é sempre a configurada para o escritório logado. `WAHA_WEBHOOK_URL` (padrão `http://backend:8080/api/v1/atendimento/webhook/waha`) é o endereço do webhook visto pelo WAHA.
- **Caixa de conversas** (`/atendimento`, toda a equipe): lista de contatos/clientes (abas todas, não lidas, em atendimento, finalizadas; busca por nome, telefone ou texto de mensagem), histórico no estilo WhatsApp, painel do cliente (documento mascarado, placa, mensalidade, em aberto, pedidos para a equipe). Atualiza sozinha a cada 5 s (sem websocket).
- Situação da conversa (`atendimento_conversa.situacao`, script 015) é separada do estado do bot: `ASSISTENTE` (bot responde), `EM_ATENDIMENTO` (um atendente assumiu: o bot se cala e as mensagens ficam como não lidas) e `FINALIZADA` (volta ao assistente quando o contato escrever). **Assumir** passa os pedidos NOVO para EM_ATENDIMENTO; **finalizar** envia o aviso de encerramento e resolve os pedidos abertos. Só quem assumiu (ou ADMIN) responde; outro atendente recebe 409. Ações usam a mesma trava por contato do bot.
- Configuração do canal, modo de teste e token do webhook em `/configuracoes/whatsapp` (só `ADMIN`; o backend é quem autoriza).
- **Ainda não há:** notas internas, tarefas/agendamento, transferir conversa entre atendentes, envio de mídia, mídia/comprovante (fases 2 a 4; regra de placa + conta de destino no ADR 0006), rate limit no webhook, limpeza/retenção de mensagens e da outbox. Tela coberta por testes automatizados; o backend foi exercitado contra SQL Server real, mas o envio real pelo WhatsApp (Meta/WAHA) ainda não foi testado.

### 4.5 Frontend
- Telas públicas: login (com etapa de MFA), cadastro, esqueci a senha, redefinir senha, confirmar e-mail.
- Área logada: menu lateral de sete itens (Início, Cobranças, Clientes, Estacionamentos, Atendimento, Relatórios, Configurações); o Operador não vê Cobranças nem Relatórios. No celular o menu vira gaveta. O sino fica no topo de cada tela, e o menu da conta (senha e segurança, equipe, instalar o app, sair) no rodapé da barra lateral.
- Cobranças tem as abas Mensalidades e Pagamentos e conferência (`shared/abas`). Configurações é uma central de cartões filtrados pelo papel: Senha e segurança (todos), Equipe, Perfis e acessos, Revisão de acessos, Auditoria e WhatsApp (`ADMIN`).
- Nas listas, a paginação fica sempre no pé da área visível (classes `.pp-tela-lista` e `.pp-lista` em `styles.scss`).
- O mapa de vagas abre dentro de cada estacionamento. `shared/escolher-cliente` é a busca de cliente usada na conferência e nas vagas.
- Endereços antigos (`/mensalidades`, `/pagamentos`, `/empresas`, `/mapa-vagas`, `/seguranca`, `/atendimento/configuracao`) redirecionam para os novos.
- Fontes e ícones são servidos pelo próprio site: nada vem do Google, e a CSP não libera nenhum domínio externo.
- Guards de rota, interceptor (token, renovação automática em 401, `X-Requested-With`), tratamento de erros sem expor detalhes técnicos.

### 4.6 Operação
- Limpeza diária (03:30) de sessões/tokens/tentativas expirados e notificações antigas (`HousekeepingJob`); a auditoria **não** é apagada.
- `GET /actuator/health` para monitoramento.
- **Backup** diário (`deploy/vps/backup.sh`, 14 dias no servidor). Cifra com certificado público e cópia externa por `rclone` são opcionais, ligadas no `.env`; sem cifra, nada sai do servidor. `testar-restauracao.sh` restaura em um banco temporário, confere a integridade e compara as contagens.

---

## 5. Segurança — matriz de controles

| # | Controle | Como funciona | Evidência |
|---|---|---|---|
| 1 | **Limite de tentativas** | 5 falhas por e-mail / 30 por IP em 15 min → bloqueio de 15 min (HTTP 429 + `Retry-After`), guardado no banco (vale com várias instâncias). Vale também para e-mails inexistentes. nginx: 10 req/s por IP em `/api/v1/auth/` | Testes `cincoSenhasErradasBloqueiam…`, `emailInexistenteTambemEBloqueado…`, `throttleServiceBloqueia…`; teste manual: 120 requisições paralelas → 60 × `200` e 60 × `429` |
| 2 | **Logout real e refresh** | Sessão no banco; cada request confere se ela está ativa; refresh de uso único e rotativo; reuso = sessão revogada | `logoutInvalidaOAccessTokenNaHora…`, `logoutAllDerruba…`, `refreshRotacionaOTokenEReusoDoAntigoRevoga…`, `esqueciASenhaRedefineDerrubaSessoes…`, `trocarSenhaMantemSoASessaoAtual` |
| 3 | **Token fora do alcance do JavaScript** | Access token só em memória; refresh em cookie `HttpOnly; SameSite=Strict` | Teste manual no navegador: `localStorage` só tem `app.theme`, `sessionStorage` vazio, `document.cookie` vazio; sessão restaurada após recarregar; teste unitário confirma ausência de storage |
| 4 | **Recuperação de senha, e-mail verificado, MFA, cadastro controlável** | Ver §4.1 | `cadastroExigeVerificacaoDeEmail…`, `esqueciASenha…` (incl. e-mail inexistente = resposta idêntica, sem envio), `mfaLoginExige…`, `tokenMfaNaoAbreRotasProtegidas`, `codigoDeRecuperacaoFuncionaUmaUnicaVez`, `desativarMfaExigeSenhaECodigo`, `RegistrationDisabledIntegrationTest`; TOTP validado contra os vetores da RFC 6238 (`TotpServiceTest`) |
| 5 | **HTTPS e HSTS** | Override `docker-compose.https.yml`: nginx com TLS 1.2/1.3, redirecionamento HTTP→HTTPS, `Strict-Transport-Security` (2 anos), cookie `Secure` | Verificado com `curl` (cabeçalho HSTS, `Set-Cookie … Secure; HttpOnly; SameSite=Strict`, redirecionamento 301) usando certificado autoassinado |
| 6 | **Banco com menor privilégio** | A aplicação usa `app_runtime` (`db_datareader` + `db_datawriter`, sem DDL); `DENY UPDATE/DELETE` na auditoria, `DENY DELETE` em `pagamento`, `mensalidade`, `cliente`, `empresa`, `vaga`, `usuario` nas tabelas da revisão de acessos, em `cobranca` e `conta_recebimento`, e `DENY` de escrita em `schema_version`. O `sa` só roda o `apply.sh` | Verificado com `sqlcmd` como `app_runtime`: `DELETE/UPDATE` na auditoria, `UPDATE` em `schema_version`, `CREATE TABLE`, `DROP TABLE` → todos negados; leitura funciona; a aplicação sobe e opera nesse usuário. O `DENY DELETE` de `pagamento` e `mensalidade` é posterior a essa verificação |
| 7 | **Auditoria** | Ver §4.4 | `auditoriaRegistraFalhasDeLoginComEmailEIpMasSemSenha`, `areaAdminEAuditoriaSoParaAdminESoDoProprioTenant` |
| 8 | **Varredura de dependências** | Trivy no JAR (todas as bibliotecas, inclusive transitivas) e nas imagens + `npm audit` no CI e toda segunda-feira; Dependabot semanal | Execução local (§11) |
| 9 | **Multi-tenancy e posse** | `@TenantId` + `TenantScopedRepository`; cadastro cria tenant independente; consultas da equipe levam o tenant do administrador | `outraContaNaoAlcancaCobrancaClienteRelatorioNemEquipe` e testes de isolamento do atendimento |
| 10 | **Papéis** | Ver §4.2 | `operadorNaoVeDinheiroEFinanceiroNaoAdministra`, `conviteCriaSenhaPeloLinkEMudarOPapelEncerraASessao` |
| 11 | **Integridade dos pagamentos** | Ver §4.3b | `duasConferenciasSimultaneasDoMesmoPagamentoSoUmaPassa`, `bancoRecusaSegundoPagamentoConfirmadoDaMesmaCobrancaEChaveRepetida`, `conferenciaExigeMotivoParaDiferenca…` |
| 12 | **Asaas** | Chave cifrada e presa ao tenant, duas etapas para conectar e estornar, webhook com token e sem confiar no conteúdo (§4.3d) | `CofreDeChavesTest`, `CobrancaAsaasIntegrationTest` (`avisoSemTokenComTokenErradoOuDeOutraContaERecusado`, `doisCliquesEUmaRespostaPerdidaNaoCobramEmDobro`, `outraContaEOperadorNaoAlcancamACobranca`…) |

### Outros controles já ativos
- **Senhas** em BCrypt; tokens (refresh, e-mail, recuperação, códigos do MFA) guardados só como **hash SHA-256**; segredo TOTP **criptografado** (AES-256-GCM) com chave fora do banco.
- **JWT**: assinatura, emissor, validade e tipo (`access` ≠ `mfa`) validados; token adulterado, expirado, de outro emissor ou de outra chave é rejeitado.
- **Respostas de erro** uniformes (`ApiError`) sem stack trace/SQL; `X-Correlation-Id` em toda resposta.
- **Cabeçalhos**: CSP restritiva (só `'self'`, mais `data:` em imagens; sem script inline; estilos por nonce), `X-Content-Type-Options`, `X-Frame-Options: DENY`, `Referrer-Policy`, `Permissions-Policy`, `Cache-Control: no-store` na API.
- **Proteção CSRF** nos endpoints com cookie: `X-Requested-With` obrigatório + `SameSite=Strict`.
- **Configuração validada na partida**: `JWT_SECRET` < 32 caracteres ou `MFA_ENCRYPTION_KEY` inválida → a aplicação **não sobe**.
- **Imagens Docker**: usuário sem privilégios (backend), `apt/apk upgrade` na construção, binário `pebble` não usado removido.
- **Portas** do Docker presas a `127.0.0.1`.
- **Segredos**: nenhum no repositório; `.env` fora do Git; `.env.example` só com marcadores "troque".

---

## 6. Status dos 9 itens solicitados

| Item | Status |
|---|---|
| 1. Limite de tentativas de login | ✅ Implementado e testado |
| 2. Logout real e refresh token | ✅ Implementado e testado |
| 3. Token fora do `sessionStorage` (cookie HttpOnly) | ✅ Implementado e verificado no navegador |
| 4. Recuperação de senha, verificação de e-mail, MFA, cadastro controlável | ✅ Implementado e testado (MFA validado com o padrão RFC 6238; **não** testado com app autenticador real em celular — §13) |
| 5. HTTPS / HSTS | ✅ Implementado; verificado com certificado autoassinado. Certificado **real** é responsabilidade do seu ambiente |
| 6. Banco com usuário de menor privilégio | ✅ Implementado e verificado. `trustServerCertificate` permanece `true` **apenas** no Docker local; produção exige certificado válido (checklist) |
| 7. Auditoria de eventos | ✅ Implementada e testada |
| 8. Varredura de dependências no CI | ✅ Implementada (Trivy JAR/imagens, `npm audit`, Dependabot) e **executada com sucesso no GitHub Actions**. (As duas primeiras execuções falharam por um erro do instalador da *action* do Trivy — não por vulnerabilidade; trocado pelo contêiner oficial do Trivy, na versão validada localmente) |
| 9. Multi-tenancy e posse | ✅ Implementado, com testes de isolamento entre duas contas |

---

## 7. Modelo de dados

Scripts em `database/scripts/` (ver `database/README.md`):

| Script | Tabelas / mudanças |
|---|---|
| 000 | `schema_version` (controle de scripts; só `apply.sh`) |
| 001 | `usuario` |
| 002 | `tenant`; `usuario.tenant_id` (usuários antigos → tenant padrão) |
| 003 | `usuario.email_verificado` (antigos = verificados), `mfa_ativo`, `mfa_segredo`, `mfa_ultimo_passo` |
| 004 | `sessao`, `refresh_token` |
| 005 | `token_acao`, `mfa_recovery_code` |
| 006 | `login_tentativa` |
| 007 | `evento_auditoria` |
| 008 | `nota` (**exemplo** de entidade com tenant; removida na 010) |
| 009 | Provisiona sequência de tenants, separa usuários legados e revoga suas sessões |
| 010 | Remove `nota` |
| 011 | `empresa`, `cliente`, `vaga`, `mensalidade`, `pagamento` |
| 012 | `cliente.email` |
| 013 | `email_outbox` (ADR 0007) |
| 014 | `atendimento_config`, `atendimento_conversa`, `atendimento_mensagem`, `atendimento_pedido`, `atendimento_envio` (outbox) |
| 015 | `atendimento_conversa`: `situacao`, `nao_lidas`, `atendente_id/nome`, `previa` (caixa de conversas) |
| 016 | `pagamento`: `versao`, `ajuste`, `chave_externa` e índices únicos; `mensalidade.cancelamento_motivo` |
| 017 | Papel `FINANCEIRO`; quem era `USER` vira `FINANCEIRO` |
| 018 | `notificacao` (avisos do sino, um por usuário) |
| 019 | Exclusão lógica em `cliente`, `empresa` e `vaga` (`excluido_em`, `excluido_por`, `exclusao_motivo`), unicidade só entre vigentes e índice da auditoria por tipo |
| 020 | `revisao_acesso` e `revisao_acesso_item` (revisão periódica de acessos; uma aberta por conta) |
| 021 | `conta_recebimento`, `conta_recebimento_cliente`, `cobranca`, `cobranca_evento`; `pagamento` aceita origem `ASAAS`, situações `A_LIBERAR` e `ESTORNADO`, e `criado_por` nulo (baixa automática) |

**Antes de aplicar o `016`:** se uma mensalidade tiver mais de um pagamento confirmado, o primeiro fica e os outros voltam para a conferência (nada é apagado). O total recebido de meses passados pode diminuir até alguém resolver a fila.

Os scripts `009`, `016` e `017` alteram dados existentes: faça backup antes e valide em uma cópia.

---

## 8. API (`/api/v1`)

| Método e caminho | Acesso | Função |
|---|---|---|
| `GET /auth/config` | público | Informa se o cadastro está habilitado |
| `POST /auth/register` | público* | Cadastro (*se habilitado) |
| `POST /auth/login` | público | Login (devolve token ou desafio MFA) |
| `POST /auth/mfa/verify` | público (token MFA) | Conclui o login com MFA |
| `POST /auth/refresh` | cookie + `X-Requested-With` | Renova o access token |
| `POST /auth/logout` | cookie/token + `X-Requested-With` | Encerra a sessão |
| `POST /auth/verify-email`, `/resend-verification` | público | Confirmação de e-mail |
| `POST /auth/forgot-password`, `/reset-password` | público | Recuperação de senha |
| `GET /auth/me` | autenticado | Dados do usuário |
| `POST /auth/logout-all`, `/change-password` | autenticado | Sessões e senha |
| `POST /auth/mfa/setup`, `/enable`, `/disable` | autenticado | MFA |
| `GET /empresas`; `POST /empresas`, `PUT /empresas/{id}` | autenticado; escrita `ADMIN` | Estacionamentos, com total de vagas, ocupadas e mensalistas |
| `GET /vagas?empresaId=`, `PATCH /vagas/{id}/status` | autenticado | Mapa de vagas, status e mensalista vinculado |
| `POST /vagas/gerar` | `ADMIN` | Cria vagas em lote |
| `GET /clientes?busca=&empresaId=` (paginado) | autenticado | Lista com documento e telefone mascarados |
| `GET /clientes/{id}`, `POST /clientes`, `PUT /clientes/{id}` | `ADMIN`, `FINANCEIRO` | Ficha completa (auditada) e cadastro |
| `POST /clientes/{id}/eliminar-contatos` | `ADMIN` | Elimina placa, telefone e e-mail (LGPD) |
| `GET /mensalidades?mes=&situacao=&empresaId=&busca=` (paginado; `mes=todos` = qualquer mês) | `ADMIN`, `FINANCEIRO` | Cobranças |
| `GET /mensalidades/{id}`, `/resumo?mes=`, `/abertas?mes=&clienteId=`, `/cliente/{clienteId}` | `ADMIN`, `FINANCEIRO` | Detalhe, totais do mês, em aberto e histórico do cliente |
| `GET /mensalidades/previa?mes=`, `POST /mensalidades/gerar?mes=`, `POST /mensalidades/{id}/cancelar` | `ADMIN` | Prévia, emissão e cancelamento com motivo |
| `GET /pagamentos?status=` (paginado), `GET /pagamentos/mensalidade/{mensalidadeId}` | `ADMIN`, `FINANCEIRO` | Recebimentos |
| `POST /pagamentos/baixa`, `/comprovante`, `/conciliacao`, `/{id}/confirmar`, `/{id}/rejeitar` | `ADMIN`, `FINANCEIRO` | Baixa manual, reenvio do comprovante, planilha e conferência |
| `GET /cobrancas/mensalidade/{mensalidadeId}`, `GET /cobrancas/{id}/pix`, `POST /cobrancas/{id}/atualizar` | `ADMIN`, `FINANCEIRO` | Cobrança no Asaas: situação, Pix e nova consulta |
| `POST /cobrancas/mensalidade/{mensalidadeId}`, `GET /cobrancas/previa?mes=`, `POST /cobrancas/emitir?mes=`, `POST /cobrancas/{id}/tentar-de-novo`, `/cancelar`, `/estornar` | `ADMIN` | Emitir (uma ou o mês), repetir, cancelar e estornar |
| `GET, PUT /recebimento/conta`, `PUT .../opcoes`, `POST .../verificar`, `POST .../desconectar` | `ADMIN` | Conta do Asaas |
| `POST /cobrancas/webhook/asaas/{conta}` | pública (token no cabeçalho) | Avisos do Asaas |
| `GET /relatorios/cobrancas.csv?mes=`, `/relatorios/pagamentos.csv?mes=` | `ADMIN`, `FINANCEIRO` | CSV do mês (auditado) |
| `GET /relatorios/titular/{clienteId}` | `ADMIN` | Dados do titular em JSON (auditado) |
| `GET /notificacoes`, `POST /notificacoes/lidas` (`{ids}`) | autenticado | Avisos não lidos do próprio usuário (até 50) e marcar como lidos |
| `GET|POST /atendimento/webhook/{canal}` | pública (token por tenant ou assinatura HMAC) | Entrada do WhatsApp (`waha`, `meta`) |
| `GET|PUT /atendimento/config`, `POST /atendimento/config/token` | ADMIN | Canal, número, ativar, modo de teste, token do webhook |
| `GET /atendimento/pedidos`, `PATCH /atendimento/pedidos/{id}` | autenticado | Pedidos "falar com a equipe" abertos pelo bot |
| `GET /atendimento/config/conexao`, `GET .../conexao/qr`, `POST .../conexao/conectar`, `POST .../conexao/desconectar` | ADMIN | Estado, QR code (data URL), criar sessão e desconectar o número do WAHA |
| `GET /atendimento/conversas?filtro=&busca=&pagina=`, `GET /atendimento/conversas/{id}`, `GET /atendimento/conversas/{id}/mensagens?depois=` | autenticado | Caixa de conversas: lista (com contagens), detalhe do cliente e histórico |
| `POST /atendimento/conversas/{id}/lida|assumir|finalizar`, `POST /atendimento/conversas/{id}/mensagens` | autenticado | Marcar lida, assumir, finalizar e responder pelo WhatsApp |
| `GET /dashboard?mes=` | autenticado | Painel; para `USER`, os campos financeiros vêm vazios |
| `POST /admin/demo` | ADMIN, só com `APP_DEMO_ENABLED=true` | Dados de demonstração |
| `GET /admin/equipe`, `POST /admin/equipe`, `PUT /admin/equipe/{id}`, `POST /admin/equipe/{id}/convite` | `ADMIN` | Listar, convidar, mudar papel ou desativar, reenviar convite |
| `GET /admin/auditoria?de=&ate=&modulo=&pessoa=&resultado=` (paginado), `GET /admin/auditoria.csv` | `ADMIN` | Trilha de auditoria: consulta e exportação (até 10.000 linhas) |
| `DELETE /{clientes,empresas,vagas}/{id}` (com motivo), `POST .../{id}/restaurar`, `GET ...?situacao=EXCLUIDOS` | `ADMIN` | Exclusão lógica, restauração e lista de excluídos |
| `GET /admin/matriz-acesso` | `ADMIN` | Matriz de acesso |
| `GET, POST /admin/revisoes-acesso`, `GET .../situacao`, `GET .../{id}`, `PUT .../{id}/itens/{itemId}`, `POST .../{id}/concluir`, `GET .../{id}/evidencia.csv` | `ADMIN` | Revisão de acessos: histórico, abrir, decidir, concluir e evidência |
| `GET /actuator/health` | público | Saúde |

Swagger só com `SWAGGER_ENABLED=true`.

---

## 9. Configuração (variáveis de ambiente)

Obrigatórias no backend: `DB_URL`, `DB_USER`, `DB_PASSWORD`, `JWT_SECRET` (≥ 32), `MFA_ENCRYPTION_KEY` (32 bytes base64). Demais (com padrões seguros): `APP_BASE_URL`, `REGISTRATION_ENABLED` (padrão **false** na aplicação), `COOKIE_SECURE` (padrão **true**), `JWT_ACCESS_MINUTES` (15), `REFRESH_DAYS` (7), `REFRESH_REUSE_GRACE_SECONDS` (10), `THROTTLE_*`, `FORWARD_HEADERS_STRATEGY`, `CORS_ALLOWED_ORIGINS`, `SWAGGER_ENABLED`, `SPRING_MAIL_*`, `MAIL_FROM`, `ASAAS_ENCRYPTION_KEY` (32 bytes base64; vazia desliga o Asaas), `ASAAS_ENCRYPTION_KEY_ANTERIOR`, `ASAAS_PRODUCAO_LIBERADA` (padrão **false**). No Docker: `APP_DB_USER`, `APP_DB_PASSWORD`, `DB_NAME`, `DB_TRUST_SERVER_CERT`. Detalhes comentados em `.env.example`.

---

## 10. Qualidade e verificações realizadas

### 10.1 Testes automatizados
Resultado da última execução: backend 258 testes (128 unitários e 130 de integração), todos passando; frontend 116 testes, todos passando.

| Suíte | Cobre |
|---|---|
| `JwtServiceTest`, `AuthServiceTest`, `TotpServiceTest`, `SecretCipherTest` | token, regras de cadastro e login, MFA (RFC 6238), cifra |
| `AuthIntegrationTest`, `RegistrationDisabledIntegrationTest` | fluxos de conta e de negócio em SQL Server real (§5) |
| `CobrancasIntegrationTest` | conferência com motivo, concorrência, índices únicos, prévia e cancelamento, filtros, máscara e ficha auditada, eliminação de contatos, papéis, isolamento entre contas, convite, vagas |
| `PagamentoServiceTest`, `PlanilhaParserTest`, `CsvTest`, `DocumentoTest` | baixa e conciliação, leitura da planilha, CSV sem fórmulas, CPF/CNPJ |
| `CofreDeChavesTest`, `AsaasClientTest`, `CobrancaAsaasIntegrationTest` | cifra da chave, tradução das respostas do Asaas e o ciclo completo contra um servidor HTTP que imita o Asaas: conexão, emissão sem duplicar, avisos, cartão, valor divergente, pagamento em dobro, cancelamento, estorno, contestação, isolamento |
| `AuditoriaIntegrationTest`, `CatalogoEventosTest`, `ExclusaoLogicaIntegrationTest` | endpoint de alteração classificado, filtros e CSV da auditoria, acesso negado, excluir e restaurar, banco recusa apagar cadastro, isolamento |
| `MatrizDeAcesso*Test`, `RevisaoAcesso*Test` | matriz contra a regra real de cada endpoint, documento em dia, ciclo da revisão, segundo revisor, isolamento, lembrete |
| Notificações (`CobrancasVencidasJobTest`, `NotificacoesIntegrationTest`) | avisos por papel, leitura e isolamento |
| `ExcecoesDeVulnerabilidadeTest` | falha se o código passar a usar os recursos das CVEs aceitas (§11) |
| Atendimento (`*IntegrationTest`, `AssistenteServiceTest`, `MetaCanalTest`, `WahaCanalTest`, `WahaClientTest`, `TelefoneTest`) | webhook, bot, caixa de conversas, canais, isolamento |
| Frontend | autenticação, interceptor, guards, rotas e redirecionamentos, menu, sino, painel, clientes e ficha, pagamentos, mapa de vagas, equipe, atendimento |

O banco de teste é criado a partir dos **scripts reais** e o Hibernate roda com `validate`: se uma entidade divergir do SQL, os testes falham.

### 10.2 Verificações manuais (ambiente Docker)
- Migração `002`–`008` sobre banco com dados; `apply.sh` idempotente (segunda execução ignora scripts já aplicados).
- Conta antiga continuou entrando (verificada por padrão na migração).
- Navegador: cadastro pela tela → e-mail no Mailpit → login bloqueado antes da confirmação → confirmação → login → recarregar mantém a sessão → ativar MFA (QR code/chave) → logout → login pede o código → **código reutilizado recusado (replay)** → código do passo seguinte aceito.
- Layout em tela larga (menu fixo) e estreita (gaveta); rodapé sempre no fim da janela.
- Permissões do `app_runtime`, HTTPS/HSTS e limite do nginx (§5).

---

## 11. Vulnerabilidades (varredura de 2026-10-10, Trivy 0.58.0)

Comandos reproduzíveis estão no `CLAUDE.md`/CI. Resultado final: **0 HIGH/CRITICAL** em JAR, imagens (backend, frontend) e `package-lock.json`, **exceto** as 3 exceções abaixo, registradas em `.trivyignore.yaml` com justificativa. As duas do `spring-webmvc` foram reavaliadas em 2026-12-29; as três valem **até 2027-03-31** (depois disso o CI volta a falhar, forçando reavaliação).

**O que a varredura encontrou e foi corrigido**
- `mssql-jdbc` 12.6.4 → 12.10.2.jre11; Spring Boot 3.3.5 → 3.5.16; Jackson → 2.21.7; Tomcat → 10.1.60; micrometer/Spring atualizados pela BOM do Boot.
- Imagem do nginx desatualizada (43 achados) → `nginx:1.31-alpine` + `apk upgrade`; backend: `apt upgrade` + remoção do binário `pebble` não usado.
- Observação: a varredura só do `pom.xml` **não** enxerga as versões gerenciadas pelo Spring Boot; por isso o CI varre o **JAR final**.

**Exceções aceitas (3)**
| CVE | Motivo |
|---|---|
| CVE-2025-59250 (`mssql-jdbc`) | **Falso positivo**: usamos exatamente a versão corrigida (`12.10.2.jre11`); o Trivy lê a versão sem o sufixo |
| CVE-2026-47884 (`spring-webmvc`, crítica) | Só afeta `XsltView`; a API só devolve JSON. Correção só existe no Spring Framework 7 (Boot 4) |
| CVE-2026-47890 (`spring-webmvc`, crítica) | Só afeta SSE com *view fragments*; a API não usa SSE nem views. Idem |

O teste `ExcecoesDeVulnerabilidadeTest` falha se o código passar a usar XSLT, views ou SSE: nesse caso a exceção correspondente precisa sair.

**Risco estrutural**: o suporte de código aberto do Spring Boot 3.5 / Spring Framework 6.2 terminou em 2026. Correções futuras podem exigir a **migração para o Spring Boot 4** (mudanças relevantes: Spring 7, Jackson 3, Hibernate 7, Security 7). Recomenda-se planejá-la.

---

## 12. Limitações e riscos residuais

**Segurança**
- **Administrador do banco** ainda pode alterar a auditoria. A casca só impede alteração pelo usuário da aplicação; imutabilidade real exige WORM/SIEM/log externo.
- **Multi-tenancy é lógico** (mesmo banco/tabelas): não protege contra DBA nem contra SQL nativo que esqueça `tenant_id`. Regulações rígidas podem pedir banco por cliente.
- **XSS** continua sendo o maior risco de front-end: o access token (15 min) está em memória e o refresh é `HttpOnly`, mas um XSS ainda poderia agir *como* o usuário enquanto a página está aberta. Mitigado por CSP sem script inline e ausência de HTML dinâmico; manter essa disciplina.
- **HS256** (segredo compartilhado). Se outros serviços precisarem validar tokens, migrar para RS256/ES256 ou IdP.
- **`MFA_ENCRYPTION_KEY`**: perder/trocar invalida os MFAs configurados; não há rotação automática de chave.
- **Cadastro público** permite enumeração por "e-mail já cadastrado" (mitigada por limite por IP); o cadastro pode ser desligado, e a equipe entra por convite.
- Sem CAPTCHA/anti-bot, sem aviso por e-mail de login suspeito, sem política de expiração/histórico de senhas, sem exigência de MFA para `ADMIN` (a tela Equipe mostra quem não ativou), sem verificação de senhas vazadas.
- Cada request autenticado faz **1 consulta** de sessão (índice por PK) — escala bem, mas é um custo.
- O IP registrado depende do proxy: **no Docker Desktop local aparece o gateway** (`172.x.0.1`), não o IP real. Em produção, o proxy/balanceador precisa repassar `X-Forwarded-For` corretamente.
- **Registros até 2026-12-30** têm o IP do nginx: a lista de proxies confiáveis (`internal-proxies`) estava com a expressão errada, e o limite de tentativas por IP valia para todos juntos. Corrigido, com `ProxyConfiavelTest`.
- O redirecionamento HTTP→HTTPS do override assume a porta 443 (produção); localmente acesse `https://localhost:8443` direto.

**Produto/funcional**
- **Asaas só no ambiente de testes:** nenhuma cobrança real sai ainda. Fora dele, a baixa depende da planilha ou de alguém.
- Sem pagamento parcial (aceitar uma diferença quita a mensalidade inteira). Estorno só total e só do que foi pago pelo Asaas; estorno parcial feito no painel do Asaas gera apenas um aviso.
- Os arquivos dos titulares (LGPD) ainda não listam o cadastro criado no Asaas, e a eliminação de contatos não apaga o celular e o e-mail enviados a ele no estorno de boleto. No ambiente de testes ele é fictício; é preciso incluir antes da produção.
- Papéis fixos, sem permissão por estacionamento.
- O operador vê o valor da mensalidade e se o cliente está em dia, mas não o total em aberto, e não busca clientes por CPF/CNPJ (por tentativas ele descobriria os dígitos mascarados).
- **Auditoria:** nada é apagado e não há prazo de guarda definido.
- Voltar a uma versão anterior ao script `019` faz os cadastros excluídos reaparecerem como comuns.
- **LGPD:** não há prazo de retenção automático para clientes inativos nem para mensagens.
- Tarefas agendadas não carregam tenant automaticamente: devem definir o `TenantContext` (veja `CobrancasVencidasJob`).
- Os arquivos de `docs/exemplos/` usam os CPFs da demonstração antiga. Com dados de demonstração novos, as linhas caem em conferência.

---

## 13. O que NÃO foi verificado

- **Asaas:** em 2026-12-30, com uma conta sandbox real, foram conferidos no navegador a conexão, a emissão, o Pix, o cancelamento e a baixa manual. Em produção, com a mesma conta sandbox, o pagamento de um boleto chegou pelo aviso (webhook) e deu baixa sozinho, e o estorno do boleto, confirmado no painel do sandbox, reabriu a mensalidade. **Falta com a conta real de testes:** o formulário em que o pagador informa a conta (deu erro interno no sandbox: 210017 e 435944), o cartão e o envio de celular e e-mail no estorno; esses passaram só contra um servidor que imita a API. **Multa e juros** o sandbox não aplica.
- **Aplicativo autenticador real** (Google/Microsoft Authenticator no celular): o TOTP foi validado pelos vetores da RFC 6238 e por um gerador independente, não por um app real.
- **E-mail real**: só Mailpit (SMTP de testes). Entregabilidade, SPF/DKIM/DMARC e provedores reais não foram testados.
- **HTTPS no navegador**: validado com `curl` e certificado autoassinado; o navegador não foi usado nesse modo.
- **Execução agendada do CI** (toda segunda, 09:00 UTC): configurada; o resultado das execuções agendadas não foi conferido nesta revisão. O Trivy do CI usa a versão fixa 0.58.0 (precisa ser atualizada manualmente de tempos em tempos).
- **Proteção de branch** no GitHub (exigir CI verde antes de mesclar): não conferida nesta revisão.
- **Backup cifrado e cópia externa**: dependem de configurar certificado e destino no servidor; este documento não registra uma execução nem uma restauração a partir da cópia externa.
- **`HousekeepingJob`** (limpeza diária): só a limpeza das notificações tem teste automatizado.
- **Frontend**: sem testes automatizados para as telas *esqueci/redefinir senha*, *confirmar e-mail* e *Minha conta* (o fluxo foi exercitado manualmente no navegador), nem testes próprios para *Cobranças*, detalhe da cobrança, *Estacionamentos* e *Relatórios*.
- **Carga/desempenho**, **teste de intrusão** e **revisão de segurança independente**: não realizados.
- **Rodar contra o SQL Server local do usuário** (`GENERICOPRIVILEGIADO`): não executado (exigiria credenciais); há passo a passo no `README.md`.
- Imagens/dependências: a varredura do §11 é de 2026-10-10; novas CVEs surgirão — por isso o CI roda toda segunda-feira.

---

## 14. Operação rápida

```bash
cp .env.example .env            # troque DB_PASSWORD, APP_DB_PASSWORD, JWT_SECRET, MFA_ENCRYPTION_KEY
docker compose up --build       # app :3000 · API :8080 · e-mails de teste :8025
cd backend  && mvn verify                  # exige Docker
cd frontend && npx ng test --watch=false
```
Novo produto: `scripts/init-project.ps1` renomeia pacote/artefato; depois preencha `CLAUDE.md` e `docs/product/PRD.md`, siga o `launch-checklist.md`.

---

## 15. Próximos passos recomendados (ordem sugerida)

1. **Asaas:** testar o cartão com a conta sandbox (§13). Depois, produção em uma unidade, com a conta própria (ADR 0011, Consequências). Multa de 2% e juros de 1% ao mês só se estiverem no contrato.
2. Configurar o backup cifrado fora do servidor e provar a restauração (`deploy/vps/README.md`).
3. Planejar a migração para **Spring Boot 4** antes de 2027-03-31 (remove as exceções do `spring-webmvc`, §11).
4. Definir retenção de clientes inativos, de conversas do WhatsApp e da auditoria.
5. Decidir sobre MFA obrigatório para `ADMIN`.
6. Ligar a proteção de branch no GitHub exigindo CI verde; atualizar a versão fixa do Trivy no `ci.yml` periodicamente.
7. Testar o MFA com um aplicativo real e o fluxo de e-mail com SMTP real.
8. Revisão de segurança independente antes de abrir ao público.

---

## 16. Estrutura do repositório

```
backend/            API Spring Boot (auth/, user/, security/, tenant/, audit/, mail/, shared/, empresa/, cliente/, vaga/, mensalidade/, pagamento/, cobranca/, relatorio/, equipe/, acesso/, notificacao/, atendimento/, dashboard/, demo/)
frontend/           Angular (core/, layout/, features/, shared/) + nginx (nginx/*.conf) + Dockerfile
database/           scripts/ (000–021), post/grants.sql, apply.sh, README.md
docs/               ESTADO-ATUAL.md (este), GUIA-PRIMEIRO-ACESSO.md, adr/ (0001–0011), seguranca/ (matriz de acesso, auditoria e exclusão), product/ (PRD, checklist de lançamento)
infrastructure/https/  gerador de certificado autoassinado (teste local)
deploy/vps/         publicação, backup e teste de restauração
scripts/            init-project.ps1
.github/            workflows/ci.yml, dependabot.yml
docker-compose.yml · docker-compose.https.yml · .env.example · .trivyignore.yaml · CLAUDE.md · README.md
```
