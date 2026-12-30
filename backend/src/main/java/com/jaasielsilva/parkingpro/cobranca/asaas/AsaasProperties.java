package com.jaasielsilva.parkingpro.cobranca.asaas;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Integracao com o Asaas. Sem {@code encryptionKey} o modulo fica desligado. {@code producaoLiberada} nasce falso: so chave do
 * ambiente de testes e aceita, entao nenhuma cobranca real sai por engano.
 */
@ConfigurationProperties(prefix = "app.asaas")
public record AsaasProperties(
        @DefaultValue("https://api-sandbox.asaas.com/v3") String sandboxUrl,
        @DefaultValue("https://api.asaas.com/v3") String producaoUrl,
        @DefaultValue("false") boolean producaoLiberada,
        @DefaultValue("") String encryptionKey,
        @DefaultValue("") String encryptionKeyAnterior,
        @DefaultValue("5") int connectTimeoutSeconds,
        @DefaultValue("20") int readTimeoutSeconds) {

    /** Nunca aparece em log com a chave. */
    @Override
    public String toString() {
        return "AsaasProperties[producaoLiberada=" + producaoLiberada + "]";
    }
}
