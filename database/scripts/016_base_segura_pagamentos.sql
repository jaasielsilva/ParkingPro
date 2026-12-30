-- 016_base_segura_pagamentos.sql
-- Base segura para dinheiro real: controle de concorrencia no pagamento, diferenca aceita na conferencia e identificador unico.
--  versao        = @Version do JPA: duas conferencias simultaneas do mesmo pagamento nao passam.
--  ajuste        = valor pago - valor da mensalidade, quando o operador aceitou a diferenca (o motivo fica em observacao).
--  chave_externa = identificador de origem (linha da planilha hoje; numero da cobranca no provedor de pagamento depois).
-- O indice por mensalidade garante, no banco, no maximo um pagamento confirmado por mensalidade.
-- Rollback: DROP INDEX uq_pagamento_chave ON dbo.pagamento; DROP INDEX uq_pagamento_mensalidade_confirmado ON dbo.pagamento; ALTER TABLE dbo.pagamento DROP CONSTRAINT df_pagamento_versao; ALTER TABLE dbo.pagamento DROP COLUMN versao, ajuste, chave_externa;

SET QUOTED_IDENTIFIER ON;

ALTER TABLE dbo.pagamento ADD
    versao        BIGINT        NOT NULL CONSTRAINT df_pagamento_versao DEFAULT 0,
    ajuste        DECIMAL(12,2) NULL,
    chave_externa VARCHAR(80)   NULL;

-- Se ja houver mais de um pagamento confirmado para a mesma mensalidade, o primeiro fica e os outros voltam para a
-- conferencia (nada e apagado): alguem decide o que fazer com o valor a mais.
WITH repetidos AS (
    SELECT status, mensalidade_id, observacao, ROW_NUMBER() OVER (PARTITION BY tenant_id, mensalidade_id ORDER BY id) AS n
    FROM dbo.pagamento
    WHERE mensalidade_id IS NOT NULL AND status = 'CONFIRMADO'
)
UPDATE repetidos
SET status = 'EM_CONFERENCIA', mensalidade_id = NULL, observacao = N'Mensalidade já tinha outro pagamento confirmado'
WHERE n > 1;

-- EXEC: a coluna nasce neste mesmo lote, e o SQL Server so a enxerga em um lote proprio.
EXEC(N'CREATE UNIQUE INDEX uq_pagamento_chave ON dbo.pagamento (tenant_id, chave_externa) WHERE chave_externa IS NOT NULL');
CREATE UNIQUE INDEX uq_pagamento_mensalidade_confirmado ON dbo.pagamento (tenant_id, mensalidade_id) WHERE mensalidade_id IS NOT NULL AND status = 'CONFIRMADO';

-- Motivo do cancelamento de uma cobranca (quem cancelou e quando ficam na auditoria).
-- Rollback deste trecho: ALTER TABLE dbo.mensalidade DROP COLUMN cancelamento_motivo;
ALTER TABLE dbo.mensalidade ADD cancelamento_motivo NVARCHAR(200) NULL;
