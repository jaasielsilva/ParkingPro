-- 018_notificacao.sql
-- Avisos do sino: uma linha por usuario destinatario. O texto nunca leva dado pessoal (CPF, telefone, nome de cliente).
-- Rollback: DROP TABLE dbo.notificacao;

CREATE TABLE dbo.notificacao (
    id         BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT pk_notificacao PRIMARY KEY,
    tenant_id  BIGINT               NOT NULL CONSTRAINT fk_notificacao_tenant REFERENCES dbo.tenant (id),
    usuario_id BIGINT               NOT NULL CONSTRAINT fk_notificacao_usuario REFERENCES dbo.usuario (id),
    titulo     NVARCHAR(120)        NOT NULL,
    mensagem   NVARCHAR(300)        NOT NULL,
    link       VARCHAR(200)         NULL,
    lida       BIT                  NOT NULL CONSTRAINT df_notificacao_lida DEFAULT 0,
    criado_em  DATETIME2(3)         NOT NULL CONSTRAINT df_notificacao_criado DEFAULT SYSUTCDATETIME(),
    expira_em  DATETIME2(3)         NULL
);
CREATE INDEX ix_notificacao_usuario ON dbo.notificacao (tenant_id, usuario_id, lida, criado_em DESC);
