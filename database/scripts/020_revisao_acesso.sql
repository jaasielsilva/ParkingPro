-- 020_revisao_acesso.sql
-- Revisao periodica de acesso (apoia a ISO/IEC 27001:2022, A.5.18): o administrador confirma, pessoa a pessoa, quem continua na conta.
--  revisao_acesso      = uma rodada; no maximo uma ABERTA por conta (indice unico filtrado). Concluida, nao muda mais.
--  revisao_acesso_item = fotografia do acesso de cada pessoa e a decisao tomada. Nome e e-mail sao copiados: a evidencia
--                        precisa continuar legivel se o cadastro mudar depois.
--  sem_segundo_revisor = a pessoa confirmou o proprio acesso por ser a unica administradora da conta.
-- Rollback: DROP TABLE dbo.revisao_acesso_item; DROP TABLE dbo.revisao_acesso;  (destrutivo - perde a evidencia das revisoes)

SET QUOTED_IDENTIFIER ON;

CREATE TABLE dbo.revisao_acesso (
    id                 BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT pk_revisao_acesso PRIMARY KEY,
    tenant_id          BIGINT               NOT NULL CONSTRAINT fk_revisao_acesso_tenant REFERENCES dbo.tenant (id),
    status             VARCHAR(10)          NOT NULL CONSTRAINT df_revisao_acesso_status DEFAULT 'ABERTA',
    aberta_por         BIGINT               NOT NULL CONSTRAINT fk_revisao_acesso_aberta_por REFERENCES dbo.usuario (id),
    aberta_por_nome    NVARCHAR(150)        NOT NULL,
    aberta_em          DATETIME2(3)         NOT NULL CONSTRAINT df_revisao_acesso_aberta DEFAULT SYSUTCDATETIME(),
    concluida_por      BIGINT               NULL CONSTRAINT fk_revisao_acesso_concluida_por REFERENCES dbo.usuario (id),
    concluida_por_nome NVARCHAR(150)        NULL,
    concluida_em       DATETIME2(3)         NULL,
    proxima_em         DATETIME2(3)         NULL,
    CONSTRAINT uq_revisao_acesso_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT ck_revisao_acesso_status CHECK (
        (status = 'ABERTA' AND concluida_por IS NULL AND concluida_em IS NULL AND proxima_em IS NULL)
        OR (status = 'CONCLUIDA' AND concluida_por IS NOT NULL AND concluida_em IS NOT NULL AND proxima_em IS NOT NULL))
);
CREATE UNIQUE INDEX uq_revisao_acesso_aberta ON dbo.revisao_acesso (tenant_id) WHERE status = 'ABERTA';
CREATE INDEX ix_revisao_acesso_concluida ON dbo.revisao_acesso (tenant_id, status, concluida_em DESC);

-- A FK composta impede, no banco, um item apontar para a revisao de outra conta.
CREATE TABLE dbo.revisao_acesso_item (
    id                  BIGINT IDENTITY(1,1) NOT NULL CONSTRAINT pk_revisao_acesso_item PRIMARY KEY,
    tenant_id           BIGINT               NOT NULL CONSTRAINT fk_revisao_acesso_item_tenant REFERENCES dbo.tenant (id),
    revisao_id          BIGINT               NOT NULL,
    usuario_id          BIGINT               NOT NULL CONSTRAINT fk_revisao_acesso_item_usuario REFERENCES dbo.usuario (id),
    nome                NVARCHAR(150)        NOT NULL,
    email               NVARCHAR(255)        NOT NULL,
    papel               VARCHAR(30)          NOT NULL,
    ativo               BIT                  NOT NULL,
    convite_pendente    BIT                  NOT NULL,
    mfa_ativo           BIT                  NOT NULL,
    ultimo_acesso       DATETIME2(3)         NULL,
    decisao             VARCHAR(20)          NULL,
    novo_papel          VARCHAR(30)          NULL,
    justificativa       NVARCHAR(300)        NULL,
    decidido_por        BIGINT               NULL CONSTRAINT fk_revisao_acesso_item_decidido_por REFERENCES dbo.usuario (id),
    decidido_por_nome   NVARCHAR(150)        NULL,
    decidido_em         DATETIME2(3)         NULL,
    sem_segundo_revisor BIT                  NOT NULL CONSTRAINT df_revisao_acesso_item_segundo DEFAULT 0,
    CONSTRAINT fk_revisao_acesso_item_revisao FOREIGN KEY (tenant_id, revisao_id) REFERENCES dbo.revisao_acesso (tenant_id, id),
    CONSTRAINT uq_revisao_acesso_item_pessoa UNIQUE (tenant_id, revisao_id, usuario_id),
    CONSTRAINT ck_revisao_acesso_item_decisao CHECK (
        (decisao IS NULL AND decidido_por IS NULL AND decidido_em IS NULL)
        OR (decisao = 'MANTER' AND decidido_por IS NOT NULL AND decidido_em IS NOT NULL AND novo_papel IS NULL)
        OR (decisao = 'ALTERAR_PAPEL' AND decidido_por IS NOT NULL AND decidido_em IS NOT NULL AND novo_papel IS NOT NULL AND justificativa IS NOT NULL)
        OR (decisao = 'REMOVER_ACESSO' AND decidido_por IS NOT NULL AND decidido_em IS NOT NULL AND novo_papel IS NULL AND justificativa IS NOT NULL))
);
