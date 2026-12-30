package com.jaasielsilva.parkingpro.mail;

import com.jaasielsilva.parkingpro.auth.mfa.SecretCipher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

/**
 * Porta de saida de todo e-mail: grava na fila. Chamado dentro de uma transacao, participa dela: se o fato (a baixa)
 * for desfeito, o e-mail tambem e. Quem envia e o {@link OutboxDispatcher}.
 */
@Component
public class EmailOutbox {

    private final JdbcTemplate jdbc;
    private final SecretCipher cipher;

    public EmailOutbox(JdbcTemplate jdbc, SecretCipher cipher) {
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    /** tenantId vem do usuario autenticado (nunca do cliente HTTP); nulo apenas nos e-mails de conta. */
    @Transactional
    public void enfileirar(Long tenantId, String destinatario, String assunto, String corpo) {
        jdbc.update("INSERT INTO dbo.email_outbox (tenant_id, destinatario, assunto, corpo) VALUES (?, ?, ?, ?)",
                tenantId, destinatario, assunto, cipher.encrypt(corpo.getBytes(StandardCharsets.UTF_8)));
    }

    /** Pedido de eliminacao do titular: tira da fila e do historico os e-mails da conta para este endereco. */
    @Transactional
    public void apagarDestinatario(Long tenantId, String destinatario) {
        jdbc.update("DELETE FROM dbo.email_outbox WHERE tenant_id = ? AND destinatario = ?", tenantId, destinatario);
    }
}
