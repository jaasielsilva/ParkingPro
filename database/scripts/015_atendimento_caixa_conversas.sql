-- 015_atendimento_caixa_conversas.sql
-- Caixa de conversas: situacao do atendimento (assistente x atendente x finalizada), nao lidas, atendente que assumiu e previa
-- da ultima mensagem para a lista. situacao e diferente de estado: estado e o passo do bot; situacao diz quem esta conversando.
-- atendente_nome e copia do nome no momento em que assumiu (a lista nao precisa consultar usuarios).
-- Rollback: DROP INDEX ix_atendimento_conversa_lista ON dbo.atendimento_conversa; ALTER TABLE dbo.atendimento_conversa DROP CONSTRAINT ck_atendimento_conversa_situacao, df_atendimento_conversa_situacao, df_atendimento_conversa_nl, fk_atendimento_conversa_atendente; ALTER TABLE dbo.atendimento_conversa DROP COLUMN situacao, nao_lidas, atendente_id, atendente_nome, previa;

SET QUOTED_IDENTIFIER ON;

ALTER TABLE dbo.atendimento_conversa ADD
    situacao       VARCHAR(20)   NOT NULL CONSTRAINT df_atendimento_conversa_situacao DEFAULT 'ASSISTENTE'
                   CONSTRAINT ck_atendimento_conversa_situacao CHECK (situacao IN ('ASSISTENTE', 'EM_ATENDIMENTO', 'FINALIZADA')),
    nao_lidas      INT           NOT NULL CONSTRAINT df_atendimento_conversa_nl DEFAULT 0,
    atendente_id   BIGINT        NULL CONSTRAINT fk_atendimento_conversa_atendente REFERENCES dbo.usuario (id),
    atendente_nome NVARCHAR(150) NULL,
    previa         NVARCHAR(200) NULL;

-- A coluna nova so e vista em outro lote: o preenchimento das conversas ja existentes vai por EXEC.
EXEC('UPDATE c SET previa = LEFT(u.conteudo, 200) FROM dbo.atendimento_conversa c CROSS APPLY (SELECT TOP 1 m.conteudo FROM dbo.atendimento_mensagem m WHERE m.tenant_id = c.tenant_id AND m.conversa_id = c.id ORDER BY m.id DESC) u');

CREATE INDEX ix_atendimento_conversa_lista ON dbo.atendimento_conversa (tenant_id, ultima_interacao DESC, id DESC) INCLUDE (situacao, nao_lidas);
