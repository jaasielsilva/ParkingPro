package com.jaasielsilva.parkingpro.atendimento.canal;

import com.jaasielsilva.parkingpro.atendimento.Telefone;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Saida para o WAHA. O endereco vem so da configuracao do servidor. Nunca lanca: falha vira false. */
@Component
public class WahaClient {

    private static final Logger log = LoggerFactory.getLogger(WahaClient.class);

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int QR_MAX_BYTES = 300_000;

    /** Sessao do WAHA: {@code status} e o do WAHA (STOPPED, STARTING, SCAN_QR_CODE, WORKING, FAILED); {@code numero} so quando conectada. */
    public record Sessao(String status, String numero, String nome) {
    }

    /** Imagem do QR code pronta para um {@code data:} URL. */
    public record Qr(String mimetype, String base64) {
    }

    /** O WAHA nao respondeu como esperado (fora do ar, chave errada...). Sem detalhe do servidor na mensagem. */
    public static class Falha extends RuntimeException {
        public Falha(String mensagem) {
            super(mensagem);
        }
    }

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

    // ---------- gestao da sessao (conectar o numero pela tela) ----------

    private void chave(HttpHeaders h) {
        if (props.apiKey() != null && !props.apiKey().isBlank()) {
            h.set("X-Api-Key", props.apiKey());
        }
    }

    /** Estado da sessao; vazio se ela nao existe. Lanca {@link Falha} se o WAHA nao responde. */
    public Optional<Sessao> sessao(String nome) {
        try {
            JsonNode n = http.get().uri("/api/sessions/{s}", nome).headers(this::chave).retrieve().body(JsonNode.class);
            if (n == null) {
                throw new Falha("Resposta vazia do WAHA");
            }
            String id = n.path("me").path("id").asText("");
            return Optional.of(new Sessao(n.path("status").asText("UNKNOWN"),
                    id.isBlank() ? null : Telefone.deChatId(id), n.path("name").asText(nome)));
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        } catch (Falha e) {
            throw e;
        } catch (RuntimeException e) {
            log.warn("Falha ao consultar a sessao do WAHA: {}", e.getClass().getSimpleName());
            throw new Falha("WAHA indisponivel");
        }
    }

    /** QR code atual; vazio se a sessao ainda nao esta esperando leitura. Aceita imagem ou JSON base64. */
    public Optional<Qr> qr(String nome) {
        try {
            ResponseEntity<byte[]> r = http.get().uri("/api/{s}/auth/qr", nome)
                    .accept(MediaType.APPLICATION_JSON, MediaType.IMAGE_PNG, MediaType.IMAGE_JPEG)
                    .headers(this::chave).retrieve().toEntity(byte[].class);
            byte[] corpo = r.getBody();
            if (corpo == null || corpo.length == 0 || corpo.length > QR_MAX_BYTES) {
                return Optional.empty();
            }
            MediaType tipo = r.getHeaders().getContentType();
            if (tipo != null && tipo.isCompatibleWith(MediaType.APPLICATION_JSON)) {
                JsonNode n = JSON.readTree(corpo);
                String mime = n.path("mimetype").asText("image/png");
                String dados = n.path("data").asText("");
                return imagemValida(mime) && !dados.isBlank() && dados.length() <= QR_MAX_BYTES
                        ? Optional.of(new Qr(mime, dados)) : Optional.empty();
            }
            String mime = tipo == null ? "image/png" : tipo.getType() + "/" + tipo.getSubtype();
            return imagemValida(mime) ? Optional.of(new Qr(mime, Base64.getEncoder().encodeToString(corpo))) : Optional.empty();
        } catch (HttpClientErrorException e) {
            return Optional.empty(); // 404/422: a sessao ainda nao gerou o QR
        } catch (Exception e) {
            log.warn("Falha ao obter o QR do WAHA: {}", e.getClass().getSimpleName());
            throw new Falha("WAHA indisponivel");
        }
    }

    private static boolean imagemValida(String mime) {
        return "image/png".equals(mime) || "image/jpeg".equals(mime);
    }

    /** Recria a sessao com o webhook apontando para a API. O token vai so no cabecalho da chamada ao WAHA, nunca em log. */
    public void criarSessao(String nome, String webhookUrl, String token) {
        remover(nome, false); // sessao antiga (se houver) sai; se algo ficar, o POST abaixo acusa
        try {
            Map<String, Object> webhook = Map.of("url", webhookUrl, "events", List.of("message"),
                    "customHeaders", List.of(Map.of("name", "X-Webhook-Token", "value", token)));
            http.post().uri("/api/sessions").contentType(MediaType.APPLICATION_JSON).headers(this::chave)
                    .body(Map.of("name", nome, "start", true, "config", Map.of("webhooks", List.of(webhook))))
                    .retrieve().toBodilessEntity();
        } catch (RuntimeException e) {
            log.warn("Falha ao criar a sessao no WAHA: {}", e.getClass().getSimpleName());
            throw new Falha("WAHA recusou a criacao da sessao");
        }
    }

    /** Desconecta o aparelho e apaga a sessao. Idempotente. */
    public void removerSessao(String nome) {
        remover(nome, true);
    }

    private void remover(String nome, boolean estrito) {
        try {
            http.post().uri("/api/sessions/{s}/logout", nome).headers(this::chave).retrieve().toBodilessEntity();
        } catch (RuntimeException ignorada) {
            // sem sessao ou ja desconectada
        }
        try {
            http.delete().uri("/api/sessions/{s}", nome).headers(this::chave).retrieve().toBodilessEntity();
        } catch (HttpClientErrorException.NotFound ignorada) {
            // ja nao existia
        } catch (RuntimeException e) {
            if (estrito) {
                log.warn("Falha ao remover a sessao do WAHA: {}", e.getClass().getSimpleName());
                throw new Falha("WAHA indisponivel");
            }
        }
    }
}
