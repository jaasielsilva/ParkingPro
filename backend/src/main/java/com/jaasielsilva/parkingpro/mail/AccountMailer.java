package com.jaasielsilva.parkingpro.mail;

import com.jaasielsilva.parkingpro.config.AppProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * E-mails de conta. Metodos @Async: gravar na outbox nao atrasa a resposta (e o tempo de resposta nao revela se o
 * e-mail existe). O envio e as novas tentativas ficam com o {@link OutboxDispatcher}.
 */
@Component
public class AccountMailer {

    private static final Logger log = LoggerFactory.getLogger(AccountMailer.class);

    private final EmailOutbox outbox;
    private final String baseUrl;

    public AccountMailer(EmailOutbox outbox, AppProperties props) {
        this.outbox = outbox;
        this.baseUrl = props.baseUrl().replaceAll("/+$", "");
    }

    @Async
    public void sendVerification(String to, String nome, String token) {
        safe(to, "Confirme seu e-mail",
                "Ola, " + nome + "!\n\nConfirme seu e-mail para ativar sua conta (o link vale por 24 horas):\n"
                        + link("/verificar-email", token)
                        + "\n\nSe voce nao criou esta conta, ignore esta mensagem.");
    }

    @Async
    public void sendPasswordReset(String to, String nome, String token) {
        safe(to, "Redefinicao de senha",
                "Ola, " + nome + ".\n\nRecebemos um pedido para redefinir sua senha. Use o link abaixo (vale por 1 hora, uso unico):\n"
                        + link("/redefinir-senha", token)
                        + "\n\nSe voce nao pediu isso, ignore esta mensagem: sua senha continua a mesma.");
    }

    @Async
    public void sendInvite(String to, String nome, String token) {
        safe(to, "Seu acesso ao ParkingPro",
                "Ola, " + nome + "!\n\nVoce foi convidado para a equipe no ParkingPro. Crie sua senha pelo link abaixo "
                        + "(vale por 48 horas, uso unico):\n"
                        + link("/redefinir-senha", token)
                        + "\n\nSe voce nao esperava este convite, ignore esta mensagem.");
    }

    private String link(String path, String token) {
        return baseUrl + path + "?token=" + URLEncoder.encode(token, StandardCharsets.UTF_8);
    }

    private void safe(String to, String subject, String body) {
        try {
            outbox.enfileirar(null, to, subject, body);
        } catch (RuntimeException ex) {
            log.error("Falha ao enfileirar e-mail '{}'", subject, ex);
        }
    }
}
