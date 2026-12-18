package com.jaasielsilva.parkingpro.atendimento.canal;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** WhatsApp Cloud API (Meta) da implantacao. Segura por padrao: desligada e sem credenciais. Nada aqui pode ir para log. */
@ConfigurationProperties(prefix = "app.meta")
public record MetaProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("https://graph.facebook.com") String graphBaseUrl,
        @DefaultValue("v22.0") String apiVersion,
        /** Token de acesso (usuario de sistema) com permissao whatsapp_business_messaging. */
        @DefaultValue("") String accessToken,
        /** Segredo do app: assina cada webhook (X-Hub-Signature-256). Sem ele todo webhook da Meta e recusado. */
        @DefaultValue("") String appSecret,
        /** Texto combinado com a Meta na verificacao (GET) do webhook. */
        @DefaultValue("") String verifyToken,
        @DefaultValue("5") int connectTimeoutSeconds,
        @DefaultValue("15") int readTimeoutSeconds) {

    public boolean disponivel() {
        return enabled && accessToken != null && !accessToken.isBlank() && graphBaseUrl != null && !graphBaseUrl.isBlank();
    }
}
