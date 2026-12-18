-- 014_create_atendimento.sql
-- Modulo Atendimento: bot de WhatsApp (receptivo), historico de conversas, pedidos para a equipe e outbox de envio.
-- Todas as tabelas sao de negocio: tenant_id NOT NULL + FK + indice com tenant_id na frente.
-- telefone = somente digitos com DDI (ex.: 5511988887777), como o WhatsApp entrega.
-- webhook_token_hash = SHA-256 do token do webhook (o token em si so aparece uma vez). Unico entre tenants.
-- instancia = sessao do WAHA ou "Phone number ID" da Meta; no canal 'meta' e unica entre tenants (roteia a mensagem).
-- Indices filtrados exigem QUOTED_IDENTIFIER ON (o sqlcmd do apply.sh nao liga por padrao).
-- Rollback: DROP TABLE dbo.atendimento_envio; DROP TABLE dbo.atendimento_pedido; DROP TABLE dbo.atendimento_mensagem; DROP TABLE dbo.atendimento_conversa; DROP TABLE dbo.atendimento_config;

SET QUOTED_IDENTIFIER ON;

CREATE TABLE dbo.atendimento_config (
    id                 BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT pk_atendimento_config PRIMARY KEY,
    tenant_id          BIGINT               NOT NULL CONSTRAINT fk_atendimento_config_tenant REFERENCES dbo.tenant (id),
    ativo              BIT                  NOT NULL CONSTRAINT df_atendimento_config_ativo DEFAULT 0,
    canal              VARCHAR(20)          NOT NULL CONSTRAINT df_atendimento_config_canal DEFAULT 'waha',
    instancia          VARCHAR(60)          NOT NULL CONSTRAINT df_atendimento_config_instancia DEFAULT 'default',
    numeros_teste      VARCHAR(500)         NULL,
    webhook_token_hash VARCHAR(64)          NULL,
    criado_em          DATETIME2(3)         NOT NULL CONSTRAINT df_atendimento_config_criado DEFAULT SYSUTCDATETIME(),
    atualizado_em      DATETIME2(3)         NOT NULL CONSTRAINT df_atendimento_config_atualizado DEFAULT SYSUTCDATETIME(),
    CONSTRAINT uq_atendimento_config_tenant UNIQUE (tenant_id),
    CONSTRAINT ck_atendimento_config_canal CHECK (canal NOT LIKE '%[^a-z0-9-]%' AND LEN(canal) > 0)
);
CREATE UNIQUE INDEX ux_atendimento_config_token ON dbo.atendimento_config (webhook_token_hash) WHERE webhook_token_hash IS NOT NULL;
-- Dois tenants nao podem ter o mesmo numero da Meta, senao a mensagem de um cliente iria para o tenant errado.
CREATE UNIQUE INDEX ux_atendimento_config_meta_numero ON dbo.atendimento_config (instancia) WHERE canal = 'meta';

CREATE TABLE dbo.atendimento_conversa (
    id               BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT pk_atendimento_conversa PRIMARY KEY,
    tenant_id        BIGINT               NOT NULL CONSTRAINT fk_atendimento_conversa_tenant REFERENCES dbo.tenant (id),
    telefone         VARCHAR(20)          NOT NULL,
    nome_contato     NVARCHAR(200)        NULL,
    cliente_id       BIGINT               NULL CONSTRAINT fk_atendimento_conversa_cliente REFERENCES dbo.cliente (id),
    estado           VARCHAR(30)          NOT NULL CONSTRAINT df_atendimento_conversa_estado DEFAULT 'MENU',
    ultima_interacao DATETIME2(3)         NOT NULL CONSTRAINT df_atendimento_conversa_ult DEFAULT SYSUTCDATETIME(),
    criado_em        DATETIME2(3)         NOT NULL CONSTRAINT df_atendimento_conversa_criado DEFAULT SYSUTCDATETIME(),
    CONSTRAINT uq_atendimento_conversa_tel UNIQUE (tenant_id, telefone),
    CONSTRAINT ck_atendimento_conversa_estado CHECK (estado IN ('MENU', 'AGUARDANDO_MOTIVO', 'AGUARDANDO_COMPROVANTE', 'FINALIZADO'))
);

CREATE TABLE dbo.atendimento_mensagem (
    id          BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT pk_atendimento_mensagem PRIMARY KEY,
    tenant_id   BIGINT               NOT NULL CONSTRAINT fk_atendimento_mensagem_tenant REFERENCES dbo.tenant (id),
    conversa_id BIGINT               NOT NULL CONSTRAINT fk_atendimento_mensagem_conversa REFERENCES dbo.atendimento_conversa (id),
    direcao     VARCHAR(10)          NOT NULL,
    origem      VARCHAR(10)          NOT NULL,
    conteudo    NVARCHAR(4000)       NOT NULL,
    external_id VARCHAR(150)         NULL,
    criado_em   DATETIME2(3)         NOT NULL CONSTRAINT df_atendimento_mensagem_criado DEFAULT SYSUTCDATETIME(),
    CONSTRAINT ck_atendimento_mensagem_direcao CHECK (direcao IN ('ENTRADA', 'SAIDA')),
    CONSTRAINT ck_atendimento_mensagem_origem CHECK (origem IN ('CONTATO', 'BOT', 'ATENDENTE'))
);
CREATE INDEX ix_atendimento_mensagem_conversa ON dbo.atendimento_mensagem (tenant_id, conversa_id, id);
-- Idempotencia: o provedor reenvia o webhook se nao receber 200; a mesma mensagem nunca e processada duas vezes.
CREATE UNIQUE INDEX ux_atendimento_mensagem_external ON dbo.atendimento_mensagem (tenant_id, external_id) WHERE external_id IS NOT NULL;

CREATE TABLE dbo.atendimento_pedido (
    id            BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT pk_atendimento_pedido PRIMARY KEY,
    tenant_id     BIGINT               NOT NULL CONSTRAINT fk_atendimento_pedido_tenant REFERENCES dbo.tenant (id),
    conversa_id   BIGINT               NOT NULL CONSTRAINT fk_atendimento_pedido_conversa REFERENCES dbo.atendimento_conversa (id),
    cliente_id    BIGINT               NULL CONSTRAINT fk_atendimento_pedido_cliente REFERENCES dbo.cliente (id),
    nome          NVARCHAR(200)        NOT NULL,
    telefone      VARCHAR(20)          NOT NULL,
    motivo        NVARCHAR(1000)       NOT NULL,
    status        VARCHAR(20)          NOT NULL CONSTRAINT df_atendimento_pedido_status DEFAULT 'NOVO',
    observacao    NVARCHAR(1000)       NULL,
    criado_em     DATETIME2(3)         NOT NULL CONSTRAINT df_atendimento_pedido_criado DEFAULT SYSUTCDATETIME(),
    atualizado_em DATETIME2(3)         NOT NULL CONSTRAINT df_atendimento_pedido_atualizado DEFAULT SYSUTCDATETIME(),
    CONSTRAINT ck_atendimento_pedido_status CHECK (status IN ('NOVO', 'EM_ATENDIMENTO', 'RESOLVIDO'))
);
CREATE INDEX ix_atendimento_pedido_status ON dbo.atendimento_pedido (tenant_id, status, criado_em DESC, id DESC);
CREATE INDEX ix_atendimento_pedido_conversa ON dbo.atendimento_pedido (tenant_id, conversa_id, status);

-- Outbox: toda mensagem de saida e gravada aqui na MESMA transacao da conversa; um despachante envia ao provedor,
-- repete em caso de falha e respeita a ordem por contato. O texto fica so em atendimento_mensagem.
CREATE TABLE dbo.atendimento_envio (
    id               BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT pk_atendimento_envio PRIMARY KEY,
    tenant_id        BIGINT               NOT NULL CONSTRAINT fk_atendimento_envio_tenant REFERENCES dbo.tenant (id),
    mensagem_id      BIGINT               NOT NULL CONSTRAINT fk_atendimento_envio_mensagem REFERENCES dbo.atendimento_mensagem (id),
    canal            VARCHAR(20)          NOT NULL,
    instancia        VARCHAR(60)          NOT NULL,
    telefone         VARCHAR(20)          NOT NULL,
    status           VARCHAR(10)          NOT NULL CONSTRAINT df_atendimento_envio_status DEFAULT 'PENDENTE',
    tentativas       INT                  NOT NULL CONSTRAINT df_atendimento_envio_tentativas DEFAULT 0,
    proximo_envio_em DATETIME2(3)         NOT NULL CONSTRAINT df_atendimento_envio_proximo DEFAULT SYSUTCDATETIME(),
    criado_em        DATETIME2(3)         NOT NULL CONSTRAINT df_atendimento_envio_criado DEFAULT SYSUTCDATETIME(),
    enviado_em       DATETIME2(3)         NULL,
    CONSTRAINT ck_atendimento_envio_status CHECK (status IN ('PENDENTE', 'ENVIANDO', 'ENVIADO', 'FALHOU'))
);
CREATE UNIQUE INDEX ux_atendimento_envio_mensagem ON dbo.atendimento_envio (tenant_id, mensagem_id);
-- Fila: so o que ainda nao saiu, na ordem de vencimento (o despachante atende todos os tenants).
CREATE INDEX ix_atendimento_envio_fila ON dbo.atendimento_envio (proximo_envio_em, id) INCLUDE (tenant_id, telefone, status)
    WHERE status IN ('PENDENTE', 'ENVIANDO');
-- Ordem por contato: existe algo mais antigo ainda nao enviado?
CREATE INDEX ix_atendimento_envio_contato ON dbo.atendimento_envio (tenant_id, telefone, id) INCLUDE (status)
    WHERE status IN ('PENDENTE', 'ENVIANDO');
