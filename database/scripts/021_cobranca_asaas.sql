-- 021_cobranca_asaas.sql
-- Cobranca pelo Asaas (ADR 0011): conta que recebe, cobranca emitida, cliente no provedor e avisos (webhook) recebidos.
--  conta_recebimento.chave_cifrada = AES-256-GCM com chave propria do servidor; nunca volta para a tela.
--  cobranca.referencia             = numero nosso enviado ao Asaas: a consulta por ele evita cobrar em dobro.
--  cobranca_evento                 = so identificadores do aviso (sem o corpo): a situacao vem da consulta a API.
-- pagamento ganha a origem ASAAS (sem usuario), A_LIBERAR (cartao aprovado, dinheiro ainda nao disponivel) e ESTORNADO.
-- Rollback (so se nao houver pagamento ASAAS): DROP TABLE dbo.cobranca_evento; DROP TABLE dbo.cobranca; DROP TABLE dbo.conta_recebimento_cliente; DROP TABLE dbo.conta_recebimento; ALTER TABLE dbo.pagamento DROP CONSTRAINT ck_pagamento_origem; ALTER TABLE dbo.pagamento ADD CONSTRAINT ck_pagamento_origem CHECK (origem IN ('MANUAL', 'PLANILHA')); ALTER TABLE dbo.pagamento DROP CONSTRAINT ck_pagamento_status; ALTER TABLE dbo.pagamento ADD CONSTRAINT ck_pagamento_status CHECK (status IN ('CONFIRMADO', 'EM_CONFERENCIA', 'REJEITADO')); ALTER TABLE dbo.pagamento ALTER COLUMN criado_por BIGINT NOT NULL;

SET QUOTED_IDENTIFIER ON;

CREATE TABLE dbo.conta_recebimento (
    id                 BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT pk_conta_recebimento PRIMARY KEY,
    tenant_id          BIGINT               NOT NULL CONSTRAINT fk_conta_recebimento_tenant REFERENCES dbo.tenant (id),
    empresa_id         BIGINT               NULL CONSTRAINT fk_conta_recebimento_empresa REFERENCES dbo.empresa (id),
    codigo             VARCHAR(36)          NOT NULL CONSTRAINT uq_conta_recebimento_codigo UNIQUE,
    ambiente           VARCHAR(10)          NOT NULL,
    carteira           VARCHAR(60)          NOT NULL,
    nome               NVARCHAR(150)        NULL,
    chave_cifrada      VARCHAR(2000)        NULL,
    chave_final        VARCHAR(4)           NULL,
    situacao           VARCHAR(16)          NOT NULL,
    multa_percentual   DECIMAL(5,2)         NOT NULL CONSTRAINT df_conta_recebimento_multa DEFAULT 0,
    juros_percentual   DECIMAL(5,2)         NOT NULL CONSTRAINT df_conta_recebimento_juros DEFAULT 0,
    webhook_id         VARCHAR(60)          NULL,
    webhook_token_hash VARCHAR(64)          NULL,
    webhook_pausado    BIT                  NOT NULL CONSTRAINT df_conta_recebimento_pausado DEFAULT 0,
    ultimo_evento_em   DATETIME2(3)         NULL,
    verificada_em      DATETIME2(3)         NULL,
    versao             BIGINT               NOT NULL CONSTRAINT df_conta_recebimento_versao DEFAULT 0,
    criado_em          DATETIME2(3)         NOT NULL CONSTRAINT df_conta_recebimento_criado DEFAULT SYSUTCDATETIME(),
    CONSTRAINT ck_conta_recebimento_ambiente CHECK (ambiente IN ('SANDBOX', 'PRODUCAO')),
    CONSTRAINT ck_conta_recebimento_situacao CHECK (situacao IN ('CONECTADA', 'CHAVE_RECUSADA', 'DESCONECTADA')),
    CONSTRAINT ck_conta_recebimento_atraso CHECK (multa_percentual BETWEEN 0 AND 2 AND juros_percentual BETWEEN 0 AND 1)
);
-- Uma conta em uso por vez; as desconectadas ficam para o historico das cobrancas.
CREATE UNIQUE INDEX uq_conta_recebimento_em_uso ON dbo.conta_recebimento (tenant_id) WHERE situacao <> 'DESCONECTADA';

CREATE TABLE dbo.conta_recebimento_cliente (
    id         BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT pk_conta_recebimento_cliente PRIMARY KEY,
    tenant_id  BIGINT               NOT NULL CONSTRAINT fk_conta_cliente_tenant REFERENCES dbo.tenant (id),
    conta_id   BIGINT               NOT NULL CONSTRAINT fk_conta_cliente_conta REFERENCES dbo.conta_recebimento (id),
    cliente_id BIGINT               NOT NULL CONSTRAINT fk_conta_cliente_cliente REFERENCES dbo.cliente (id),
    asaas_id   VARCHAR(40)          NOT NULL,
    CONSTRAINT uq_conta_cliente UNIQUE (tenant_id, conta_id, cliente_id)
);

CREATE TABLE dbo.cobranca (
    id                   BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT pk_cobranca PRIMARY KEY,
    tenant_id            BIGINT               NOT NULL CONSTRAINT fk_cobranca_tenant REFERENCES dbo.tenant (id),
    conta_id             BIGINT               NOT NULL CONSTRAINT fk_cobranca_conta REFERENCES dbo.conta_recebimento (id),
    mensalidade_id       BIGINT               NOT NULL CONSTRAINT fk_cobranca_mensalidade REFERENCES dbo.mensalidade (id),
    cliente_id           BIGINT               NOT NULL CONSTRAINT fk_cobranca_cliente REFERENCES dbo.cliente (id),
    referencia           VARCHAR(50)          NOT NULL CONSTRAINT uq_cobranca_referencia UNIQUE,
    asaas_id             VARCHAR(40)          NULL,
    status               VARCHAR(16)          NOT NULL,
    valor                DECIMAL(12,2)        NOT NULL,
    vencimento           DATE                 NOT NULL,
    forma                VARCHAR(20)          NULL,
    valor_pago           DECIMAL(12,2)        NULL,
    valor_liquido        DECIMAL(12,2)        NULL,
    link_pagamento       VARCHAR(500)         NULL,
    link_estorno         VARCHAR(500)         NULL,
    encerrar_como        VARCHAR(10)          NULL,
    estorno_motivo       NVARCHAR(200)        NULL,
    tentativas           INT                  NOT NULL CONSTRAINT df_cobranca_tentativas DEFAULT 0,
    proxima_tentativa_em DATETIME2(3)         NOT NULL CONSTRAINT df_cobranca_proxima DEFAULT SYSUTCDATETIME(),
    ultimo_erro          NVARCHAR(200)        NULL,
    sincronizada_em      DATETIME2(3)         NULL,
    versao               BIGINT               NOT NULL CONSTRAINT df_cobranca_versao DEFAULT 0,
    criado_por           BIGINT               NOT NULL,
    criado_em            DATETIME2(3)         NOT NULL CONSTRAINT df_cobranca_criado DEFAULT SYSUTCDATETIME(),
    CONSTRAINT ck_cobranca_status CHECK (status IN ('PENDENTE', 'ABERTA', 'A_LIBERAR', 'RECEBIDA', 'RECEBIDA_FORA', 'ENCERRANDO',
        'CANCELADA', 'ESTORNANDO', 'ESTORNADA', 'CONTESTADA', 'ERRO')),
    CONSTRAINT ck_cobranca_encerrar CHECK (encerrar_como IN ('CANCELAR', 'DINHEIRO')),
    CONSTRAINT ck_cobranca_valor CHECK (valor > 0)
);
-- No maximo uma cobranca a pagar por mensalidade: dois cliques em "emitir" nao cobram duas vezes.
CREATE UNIQUE INDEX uq_cobranca_a_pagar ON dbo.cobranca (tenant_id, mensalidade_id)
    WHERE status IN ('PENDENTE', 'ABERTA', 'ENCERRANDO', 'ERRO');
CREATE UNIQUE INDEX uq_cobranca_asaas ON dbo.cobranca (tenant_id, asaas_id) WHERE asaas_id IS NOT NULL;
CREATE INDEX ix_cobranca_mensalidade ON dbo.cobranca (tenant_id, mensalidade_id, id);
CREATE INDEX ix_cobranca_fila ON dbo.cobranca (proxima_tentativa_em) WHERE status IN ('PENDENTE', 'ENCERRANDO');
CREATE INDEX ix_cobranca_verificar ON dbo.cobranca (conta_id, status, sincronizada_em);

CREATE TABLE dbo.cobranca_evento (
    id                   BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT pk_cobranca_evento PRIMARY KEY,
    tenant_id            BIGINT               NOT NULL CONSTRAINT fk_cobranca_evento_tenant REFERENCES dbo.tenant (id),
    conta_id             BIGINT               NOT NULL CONSTRAINT fk_cobranca_evento_conta REFERENCES dbo.conta_recebimento (id),
    evento_id            VARCHAR(100)         NOT NULL,
    tipo                 VARCHAR(60)          NOT NULL,
    asaas_id             VARCHAR(40)          NOT NULL,
    referencia           VARCHAR(50)          NULL,
    situacao             VARCHAR(12)          NOT NULL CONSTRAINT df_cobranca_evento_situacao DEFAULT 'PENDENTE',
    tentativas           INT                  NOT NULL CONSTRAINT df_cobranca_evento_tentativas DEFAULT 0,
    proxima_tentativa_em DATETIME2(3)         NOT NULL CONSTRAINT df_cobranca_evento_proxima DEFAULT SYSUTCDATETIME(),
    recebido_em          DATETIME2(3)         NOT NULL CONSTRAINT df_cobranca_evento_recebido DEFAULT SYSUTCDATETIME(),
    processado_em        DATETIME2(3)         NULL,
    CONSTRAINT uq_cobranca_evento UNIQUE (tenant_id, conta_id, evento_id),
    CONSTRAINT ck_cobranca_evento_situacao CHECK (situacao IN ('PENDENTE', 'PROCESSADO', 'IGNORADO', 'FALHOU'))
);
CREATE INDEX ix_cobranca_evento_fila ON dbo.cobranca_evento (id) INCLUDE (proxima_tentativa_em) WHERE situacao = 'PENDENTE';

-- Entrada automatica nao tem usuario: criado_por passa a aceitar nulo (origem ASAAS).
ALTER TABLE dbo.pagamento ALTER COLUMN criado_por BIGINT NULL;
ALTER TABLE dbo.pagamento DROP CONSTRAINT ck_pagamento_origem;
ALTER TABLE dbo.pagamento ADD CONSTRAINT ck_pagamento_origem CHECK (origem IN ('MANUAL', 'PLANILHA', 'ASAAS'));
ALTER TABLE dbo.pagamento DROP CONSTRAINT ck_pagamento_status;
ALTER TABLE dbo.pagamento ADD CONSTRAINT ck_pagamento_status CHECK (status IN ('CONFIRMADO', 'EM_CONFERENCIA', 'REJEITADO', 'A_LIBERAR', 'ESTORNADO'));
