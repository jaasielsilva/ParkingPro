package com.jaasielsilva.parkingpro.atendimento.canal;

import com.jaasielsilva.parkingpro.atendimento.Telefone;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Map;

/** Saida para o WAHA. O endereco vem so da configuracao do servidor. Nunca lanca: falha vira false. */
@Component
public class WahaClient {

    private static final Logger log = LoggerFactory.getLogger(WahaClient.class);

    private final WahaProperties props;
    private final RestClient http;

    @Autowired
    public WahaClient(WahaProperties props) {
        this(props, construir(props));
    }

    /** Uso interno/testes: recebe o RestClient pronto. */
    WahaClient(WahaProperties props, RestClient http) {
        this.props = props;
        this.http = http;
    }

    /** Cliente proprio, sem o RestClient.Builder do Spring: so precisa de timeouts e do endereco da configuracao. */
    private static RestClient construir(WahaProperties props) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(props.connectTimeoutSeconds()));
        factory.setReadTimeout(Duration.ofSeconds(props.readTimeoutSeconds()));
        return RestClient.builder().requestFactory(factory).baseUrl(props.baseUrl()).build();
    }

    public boolean disponivel() {
        return props.disponivel();
    }

    /** Envia texto pela sessao {@code sessao} para o telefone (digitos com DDI). true = o WAHA aceitou. */
    public boolean enviarTexto(String sessao, String telefone, String texto) {
        if (!props.disponivel()) {
            log.warn("WAHA desativado: resposta nao enviada");
            return false;
        }
        try {
            RestClient.RequestBodySpec req = http.post().uri("/api/sendText").contentType(MediaType.APPLICATION_JSON);
            if (props.apiKey() != null && !props.apiKey().isBlank()) {
                req = req.header("X-Api-Key", props.apiKey());
            }
            req.body(Map.of("session", sessao, "chatId", Telefone.chatId(telefone), "text", texto))
                    .retrieve().toBodilessEntity();
            return true;
        } catch (RuntimeException e) {
            log.warn("Falha ao enviar mensagem pelo WAHA: {}", e.getClass().getSimpleName());
            return false;
        }
    }
}
