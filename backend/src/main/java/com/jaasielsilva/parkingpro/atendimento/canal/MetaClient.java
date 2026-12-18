package com.jaasielsilva.parkingpro.atendimento.canal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Map;

/**
 * Saida para a WhatsApp Cloud API (Graph API). O endereco vem so da configuracao. Texto livre so e aceito pela Meta dentro da
 * janela de 24 h apos a ultima mensagem do contato; fora dela a Meta recusa e este cliente devolve false (sem excecao).
 */
@Component
public class MetaClient {

    private static final Logger log = LoggerFactory.getLogger(MetaClient.class);

    private final MetaProperties props;
    private final RestClient http;

    @Autowired
    public MetaClient(MetaProperties props) {
        this(props, construir(props));
    }

    /** Uso interno/testes: recebe o RestClient pronto. */
    MetaClient(MetaProperties props, RestClient http) {
        this.props = props;
        this.http = http;
    }

    /** Cliente proprio, sem o RestClient.Builder do Spring: so precisa de timeouts e do endereco da configuracao. */
    private static RestClient construir(MetaProperties props) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(props.connectTimeoutSeconds()));
        factory.setReadTimeout(Duration.ofSeconds(props.readTimeoutSeconds()));
        return RestClient.builder().requestFactory(factory).baseUrl(props.graphBaseUrl()).build();
    }

    public boolean disponivel() {
        return props.disponivel();
    }

    /** Envia texto pelo numero {@code phoneNumberId} para o telefone (digitos com DDI). true = a Meta aceitou. */
    public boolean enviarTexto(String phoneNumberId, String telefone, String texto) {
        if (!props.disponivel()) {
            log.warn("Meta Cloud API desativada: resposta nao enviada");
            return false;
        }
        try {
            http.post().uri("/{versao}/{numero}/messages", props.apiVersion(), phoneNumberId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("Authorization", "Bearer " + props.accessToken())
                    .body(Map.of("messaging_product", "whatsapp", "recipient_type", "individual", "to", telefone,
                            "type", "text", "text", Map.of("preview_url", false, "body", texto)))
                    .retrieve().toBodilessEntity();
            return true;
        } catch (RuntimeException e) {
            log.warn("Falha ao enviar mensagem pela Meta Cloud API: {}", e.getClass().getSimpleName());
            return false;
        }
    }
}
