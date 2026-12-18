-- E-mail opcional do mensalista, usado para enviar o comprovante de pagamento.
-- Rollback: ALTER TABLE dbo.cliente DROP COLUMN email;

ALTER TABLE dbo.cliente ADD email NVARCHAR(254) NULL;
