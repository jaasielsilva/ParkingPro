-- 017_papel_financeiro.sql
-- Segregacao de funcoes: papel FINANCEIRO (cobrancas, baixas e cadastro de clientes) entre o operador (USER) e o ADMIN.
-- Rollback: UPDATE dbo.usuario SET papel = 'USER' WHERE papel = 'FINANCEIRO'; ALTER TABLE dbo.usuario DROP CONSTRAINT ck_usuario_papel; ALTER TABLE dbo.usuario ADD CONSTRAINT ck_usuario_papel CHECK (papel IN ('USER', 'ADMIN'));

ALTER TABLE dbo.usuario DROP CONSTRAINT ck_usuario_papel;
ALTER TABLE dbo.usuario ADD CONSTRAINT ck_usuario_papel CHECK (papel IN ('USER', 'FINANCEIRO', 'ADMIN'));

-- Quem ja era USER fazia baixas e cadastros: vira FINANCEIRO para nao perder acesso. O ADMIN reduz para operador na tela Equipe.
UPDATE dbo.usuario SET papel = 'FINANCEIRO' WHERE papel = 'USER';
