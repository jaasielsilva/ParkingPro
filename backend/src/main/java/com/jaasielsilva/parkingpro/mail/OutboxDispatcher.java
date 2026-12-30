package com.jaasielsilva.parkingpro.mail;

import com.jaasielsilva.parkingpro.auth.mfa.SecretCipher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Envia a fila de e-mails. Cada lote e reservado num unico UPDATE (READPAST): duas instancias nao pegam a mesma linha,
 * e se o processo cair no meio a reserva vence e a mensagem volta (entrega "pelo menos uma vez").
 */
@Component
public class OutboxDispatcher {

    static final int MAX_TENTATIVAS = 5;
    private static final int[] ESPERA_SEGUNDOS = {60, 300, 1800, 7200};
    private static final Logger log = LoggerFactory.getLogger(OutboxDispatcher.class);

    private record Mensagem(long id, String destinatario, String assunto, String corpo, int tentativas) {
    }

    private final JdbcTemplate jdbc;
    private final SecretCipher cipher;
    private final EmailSender sender;

    public OutboxDispatcher(JdbcTemplate jdbc, SecretCipher cipher, EmailSender sender) {
        this.jdbc = jdbc;
        this.cipher = cipher;
        this.sender = sender;
    }

    @Scheduled(fixedDelayString = "${app.outbox.delay-ms:5000}", initialDelayString = "${app.outbox.delay-ms:5000}")
    public void despachar() {
        List<Mensagem> lote = jdbc.query("UPDATE TOP (20) dbo.email_outbox WITH (UPDLOCK, READPAST, ROWLOCK) "
                        + "SET tentativas = tentativas + 1, proxima_tentativa_em = DATEADD(MINUTE, 5, SYSUTCDATETIME()) "
                        + "OUTPUT inserted.id, inserted.destinatario, inserted.assunto, inserted.corpo, inserted.tentativas "
                        + "WHERE status = 'PENDENTE' AND proxima_tentativa_em <= DATEADD(SECOND, 1, SYSUTCDATETIME())", // folga: DATETIME2(3) arredonda para cima
                (rs, i) -> new Mensagem(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getInt(5)));
        lote.forEach(this::enviar);
    }

    private void enviar(Mensagem m) {
        try {
            sender.send(m.destinatario(), m.assunto(), new String(cipher.decrypt(m.corpo()), StandardCharsets.UTF_8));
            jdbc.update("UPDATE dbo.email_outbox SET status = 'ENVIADO', enviado_em = SYSUTCDATETIME(), corpo = NULL, "
                    + "ultimo_erro = NULL WHERE id = ?", m.id());
        } catch (RuntimeException ex) {
            // So o tipo do erro: a mensagem do servidor SMTP pode conter o endereco do destinatario.
            String erro = ex.getClass().getSimpleName();
            log.error("Falha ao enviar e-mail da fila id={} tentativa={} erro={}", m.id(), m.tentativas(), erro);
            if (m.tentativas() >= MAX_TENTATIVAS) {
                jdbc.update("UPDATE dbo.email_outbox SET status = 'FALHOU', corpo = NULL, ultimo_erro = ? WHERE id = ?",
                        erro, m.id());
            } else {
                jdbc.update("UPDATE dbo.email_outbox SET ultimo_erro = ?, "
                                + "proxima_tentativa_em = DATEADD(SECOND, ?, SYSUTCDATETIME()) WHERE id = ?",
                        erro, ESPERA_SEGUNDOS[m.tentativas() - 1], m.id());
            }
        }
    }
}
