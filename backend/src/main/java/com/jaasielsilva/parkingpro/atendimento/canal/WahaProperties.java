package com.jaasielsilva.parkingpro.atendimento.canal;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** WAHA (WhatsApp HTTP API auto-hospedada) da implantacao. Desligada por padrao. Nao e um canal oficial: use so em piloto. */
@ConfigurationProperties(prefix = "app.waha")
public record WahaProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("http://waha:3000") String baseUrl,
        @DefaultValue("") String apiKey,
        @DefaultValue("5") int connectTimeoutSeconds,
        @DefaultValue("15") int readTimeoutSeconds,
        @DefaultValue("http://backend:8080/api/v1/atendimento/webhook/waha") String webhookUrl) {

    public boolean disponivel() {
        return enabled && baseUrl != null && !baseUrl.isBlank();
    }
}
