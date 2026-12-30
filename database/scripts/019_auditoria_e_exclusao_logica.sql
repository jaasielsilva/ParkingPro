-- 019_auditoria_e_exclusao_logica.sql
-- Exclusao logica (o D_E_L_E_T_ do Protheus) de cliente, estacionamento e vaga: excluido_em nulo = registro vigente.
-- O registro some das telas, mas cobrancas, pagamentos e relatorios antigos continuam mostrando o nome.
-- A unicidade passa a valer so entre os vigentes: um excluido nao pode impedir um cadastro novo.
-- Indices filtrados exigem QUOTED_IDENTIFIER ON tambem em quem grava nestas tabelas: script futuro que fizer
-- INSERT/UPDATE em cliente, empresa ou vaga pelo sqlcmd precisa do mesmo SET no inicio.
-- Rollback (falha se um excluido repetir documento, nome ou codigo de um vigente: resolva antes): DROP INDEX ix_auditoria_tenant_tipo ON dbo.evento_auditoria; DROP INDEX uq_cliente_documento_vigente ON dbo.cliente; DROP INDEX uq_empresa_nome_vigente ON dbo.empresa; DROP INDEX uq_vaga_codigo_vigente ON dbo.vaga; ALTER TABLE dbo.cliente ADD CONSTRAINT uq_cliente_documento UNIQUE (tenant_id, documento); ALTER TABLE dbo.empresa ADD CONSTRAINT uq_empresa_nome UNIQUE (tenant_id, nome); ALTER TABLE dbo.vaga ADD CONSTRAINT uq_vaga_codigo UNIQUE (tenant_id, empresa_id, codigo); ALTER TABLE dbo.cliente DROP COLUMN excluido_em, excluido_por, exclusao_motivo; ALTER TABLE dbo.empresa DROP COLUMN excluido_em, excluido_por, exclusao_motivo; ALTER TABLE dbo.vaga DROP COLUMN excluido_em, excluido_por, exclusao_motivo;

SET QUOTED_IDENTIFIER ON;

ALTER TABLE dbo.cliente ADD
    excluido_em     DATETIME2(3)  NULL,
    excluido_por    BIGINT        NULL,
    exclusao_motivo NVARCHAR(200) NULL;

ALTER TABLE dbo.empresa ADD
    excluido_em     DATETIME2(3)  NULL,
    excluido_por    BIGINT        NULL,
    exclusao_motivo NVARCHAR(200) NULL;

ALTER TABLE dbo.vaga ADD
    excluido_em     DATETIME2(3)  NULL,
    excluido_por    BIGINT        NULL,
    exclusao_motivo NVARCHAR(200) NULL;

ALTER TABLE dbo.cliente DROP CONSTRAINT uq_cliente_documento;
ALTER TABLE dbo.empresa DROP CONSTRAINT uq_empresa_nome;
ALTER TABLE dbo.vaga DROP CONSTRAINT uq_vaga_codigo;

-- EXEC: as colunas nascem neste mesmo lote, e o SQL Server so as enxerga em um lote proprio.
EXEC(N'CREATE UNIQUE INDEX uq_cliente_documento_vigente ON dbo.cliente (tenant_id, documento) WHERE excluido_em IS NULL');
EXEC(N'CREATE UNIQUE INDEX uq_empresa_nome_vigente ON dbo.empresa (tenant_id, nome) WHERE excluido_em IS NULL');
EXEC(N'CREATE UNIQUE INDEX uq_vaga_codigo_vigente ON dbo.vaga (tenant_id, empresa_id, codigo) WHERE excluido_em IS NULL');

-- Consulta da auditoria por modulo (conjunto de tipos) dentro de um periodo. O filtro so por data ja tem indice (007).
CREATE INDEX ix_auditoria_tenant_tipo ON dbo.evento_auditoria (tenant_id, tipo, ocorrido_em DESC);
