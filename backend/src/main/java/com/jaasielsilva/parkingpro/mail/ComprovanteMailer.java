package com.jaasielsilva.parkingpro.mail;

import org.springframework.stereotype.Component;

import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Monta o comprovante do mensalista e o coloca na outbox, dentro da transacao da baixa. */
@Component
public class ComprovanteMailer {

    private static final Locale BR = Locale.forLanguageTag("pt-BR");

    private final EmailOutbox outbox;

    public ComprovanteMailer(EmailOutbox outbox) {
        this.outbox = outbox;
    }

    public void enfileirar(Long tenantId, ComprovanteEmitido c) {
        String mes = c.competencia().format(DateTimeFormatter.ofPattern("MM/yyyy"));
        String corpo = "Olá, " + c.cliente() + "!\n\nRecebemos o pagamento da sua mensalidade.\n\n"
                + "Estacionamento: " + c.estacionamento() + "\n"
                + "Referência: " + mes + "\n"
                + "Valor pago: " + NumberFormat.getCurrencyInstance(BR).format(c.valor()) + "\n"
                + "Data do pagamento: " + c.pagoEm().format(DateTimeFormatter.ofPattern("dd/MM/yyyy")) + "\n\n"
                + "Este comprovante não é uma nota fiscal.";
        outbox.enfileirar(tenantId, c.email(), "Comprovante de pagamento - " + mes, corpo);
    }
}
