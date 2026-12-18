package com.jaasielsilva.parkingpro.atendimento.canal;

/**
 * Mensagem de texto recebida, ja normalizada e independente do provedor de WhatsApp.
 * {@code telefone} = somente digitos com DDI; {@code externalId} = id da mensagem no provedor (idempotencia);
 * {@code instancia} = numero que recebeu (so canais que identificam o tenant por ele). Nome, id e instancia podem ser null.
 */
public record MensagemRecebida(String telefone, String nome, String texto, String externalId, String instancia) {

    public MensagemRecebida(String telefone, String nome, String texto, String externalId) {
        this(telefone, nome, texto, externalId, null);
    }
}
