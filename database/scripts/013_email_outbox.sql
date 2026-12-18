-- Outbox de e-mail: a mensagem e gravada na mesma transacao do fato que a gerou e enviada depois, com novas tentativas.
-- corpo vai cifrado (AES-256-GCM) porque pode levar token de uso unico, e e apagado depois do envio.
-- tenant_id e nulo so nos e-mails de conta (verificacao e redefinicao de senha), que sao da plataforma.
-- Rollback: DROP TABLE dbo.email_outbox;

CREATE TABLE dbo.email_outbox (
    id                   BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT pk_email_outbox PRIMARY KEY,
    tenant_id            BIGINT               NULL CONSTRAINT fk_email_outbox_tenant REFERENCES dbo.tenant (id),
    destinatario         NVARCHAR(254)        NOT NULL,
    assunto              NVARCHAR(200)        NOT NULL,
    corpo                VARCHAR(MAX)         NULL,
    status               VARCHAR(10)          NOT NULL CONSTRAINT df_email_outbox_status DEFAULT 'PENDENTE',
    tentativas           INT                  NOT NULL CONSTRAINT df_email_outbox_tentativas DEFAULT 0,
    proxima_tentativa_em DATETIME2(3)         NOT NULL CONSTRAINT df_email_outbox_proxima DEFAULT SYSUTCDATETIME(),
    criado_em            DATETIME2(3)         NOT NULL CONSTRAINT df_email_outbox_criado DEFAULT SYSUTCDATETIME(),
    enviado_em           DATETIME2(3)         NULL,
    ultimo_erro          VARCHAR(100)         NULL,
    CONSTRAINT ck_email_outbox_status CHECK (status IN ('PENDENTE', 'ENVIADO', 'FALHOU'))
);

CREATE INDEX ix_email_outbox_tenant ON dbo.email_outbox (tenant_id, criado_em);

CREATE INDEX ix_email_outbox_fila ON dbo.email_outbox (status, proxima_tentativa_em);
