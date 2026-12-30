package com.jaasielsilva.parkingpro.cobranca.asaas;

import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasFalha.Tipo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.HttpURLConnection;
import java.time.Duration;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Chamadas ao Asaas (API v3). Os enderecos vem so da configuracao do servidor e o ambiente, da propria chave. Toda falha vira
 * {@link AsaasFalha}. Log so com o tipo da falha: nunca a chave, o corpo ou dados do pagador.
 */
@Component
public class AsaasClient {

    private static final Logger log = LoggerFactory.getLogger(AsaasClient.class);
    private static final int MENSAGEM_MAX = 200;

    /** Avisos que mudam a situacao de uma cobranca; os demais so gastariam a fila. */
    public static final List<String> EVENTOS = List.of("PAYMENT_UPDATED", "PAYMENT_CONFIRMED", "PAYMENT_RECEIVED",
            "PAYMENT_OVERDUE", "PAYMENT_DELETED", "PAYMENT_RESTORED", "PAYMENT_REFUNDED", "PAYMENT_PARTIALLY_REFUNDED",
            "PAYMENT_REFUND_IN_PROGRESS", "PAYMENT_REFUND_DENIED", "PAYMENT_RECEIVED_IN_CASH_UNDONE", "PAYMENT_CHARGEBACK_REQUESTED",
            "PAYMENT_CHARGEBACK_DISPUTE", "PAYMENT_AWAITING_CHARGEBACK_REVERSAL", "PAYMENT_REPROVED_BY_RISK_ANALYSIS");

    /** Credencial decifrada, so em memoria e pelo tempo da chamada. */
    public record Acesso(Ambiente ambiente, String chave) {
        @Override
        public String toString() {
            return "Acesso[" + ambiente + "]";
        }
    }

    public record DadosDaConta(String carteira, String nome, String email) {
    }

    public record Webhook(String id, boolean funcionando) {
    }

    public record NovaCobranca(String cliente, BigDecimal valor, LocalDate vencimento, String descricao, String referencia,
                               BigDecimal multa, BigDecimal juros) {
    }

    /** {@code imagem}: PNG em base64. {@code codigo}: Pix copia e cola. */
    public record Pix(String imagem, String codigo) {
    }

    /** Como a cobranca esta no Asaas agora. {@code valorOriginal} so vem quando houve multa e juros. */
    public record Dados(String id, String referencia, String status, String forma, BigDecimal valor, BigDecimal valorOriginal, BigDecimal valorLiquido,
                        LocalDate pagaEm, String link, boolean excluida, boolean estornoEmAndamento, boolean estornoRecusado) {
    }

    private static final ObjectMapper JSON = new ObjectMapper();

    private final Map<Ambiente, RestClient> http;

    @Autowired
    public AsaasClient(AsaasProperties props) {
        this(Map.of(Ambiente.SANDBOX, construir(props, props.sandboxUrl()).build(),
                Ambiente.PRODUCAO, construir(props, props.producaoUrl()).build()));
    }

    /** Uso interno/testes: recebe os clientes prontos. */
    AsaasClient(Map<Ambiente, RestClient> http) {
        this.http = http;
    }

    private static RestClient.Builder construir(AsaasProperties props, String url) {
        // Sem seguir redirecionamento: o cabecalho com a chave iria junto para o destino.
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory() {
            @Override
            protected void prepareConnection(HttpURLConnection c, String metodo) throws IOException {
                super.prepareConnection(c, metodo);
                c.setInstanceFollowRedirects(false);
            }
        };
        factory.setConnectTimeout(Duration.ofSeconds(props.connectTimeoutSeconds()));
        factory.setReadTimeout(Duration.ofSeconds(props.readTimeoutSeconds()));
        return RestClient.builder().requestFactory(factory).baseUrl(url);
    }

    // ---------- conta e avisos ----------

    public DadosDaConta conta(Acesso a) {
        JsonNode carteiras = chamar(a, HttpMethod.GET, "/wallets/", null);
        String carteira = texto(carteiras.path("data").path(0), "id");
        if (carteira == null) {
            throw new AsaasFalha(Tipo.INDISPONIVEL, "O Asaas não informou a conta desta chave. Tente de novo em instantes");
        }
        JsonNode n = chamar(a, HttpMethod.GET, "/myAccount/commercialInfo/", null);
        String nome = texto(n, "companyName");
        return new DadosDaConta(carteira, nome == null ? texto(n, "name") : nome, texto(n, "email"));
    }

    public Webhook criarWebhook(Acesso a, String url, String token, String email) {
        Map<String, Object> corpo = new HashMap<>(Map.of("name", "integracao-asaas", "url", url, "email", email, "enabled", true,
                "interrupted", false, "apiVersion", 3, "authToken", token, "sendType", "SEQUENTIALLY", "events", EVENTOS));
        return webhook(chamar(a, HttpMethod.POST, "/webhooks", corpo));
    }

    public Webhook webhook(Acesso a, String id) {
        return webhook(chamar(a, HttpMethod.GET, "/webhooks/{id}", null, id));
    }

    /** O Asaas pausa a fila depois de 15 falhas seguidas; isto a religa. Os avisos guardados voltam a chegar. */
    public Webhook reativarWebhook(Acesso a, String id) {
        return webhook(chamar(a, HttpMethod.PUT, "/webhooks/{id}", Map.of("enabled", true, "interrupted", false), id));
    }

    public void removerWebhook(Acesso a, String id) {
        chamar(a, HttpMethod.DELETE, "/webhooks/{id}", null, id);
    }

    private static Webhook webhook(JsonNode n) {
        return new Webhook(texto(n, "id"), n.path("enabled").asBoolean(false) && !n.path("interrupted").asBoolean(false));
    }

    // ---------- clientes ----------

    /** Procura antes de criar: o Asaas aceita clientes repetidos. Avisos do Asaas ao pagador ficam desligados. */
    public String cliente(Acesso a, String referencia, String nome, String documento) {
        JsonNode achados = chamar(a, HttpMethod.GET, "/customers?externalReference={r}&limit=1", null, referencia).path("data");
        for (JsonNode c : achados) {
            if (referencia.equals(texto(c, "externalReference")) && !c.path("deleted").asBoolean(false)) {
                return texto(c, "id");
            }
        }
        return exigirId(chamar(a, HttpMethod.POST, "/customers", Map.of("name", nome, "cpfCnpj", documento,
                "externalReference", referencia, "notificationDisabled", true)));
    }

    /** Celular e e-mail do pagador: o Asaas so estorna boleto de cliente com os dois. Os avisos continuam desligados. */
    public void contatos(Acesso a, String cliente, String celular, String email) {
        chamar(a, HttpMethod.PUT, "/customers/{id}", Map.of("mobilePhone", celular, "email", email, "notificationDisabled", true), cliente);
    }

    // ---------- cobrancas ----------

    public Optional<Dados> cobrancaPorReferencia(Acesso a, String referencia) {
        for (JsonNode c : chamar(a, HttpMethod.GET, "/payments?externalReference={r}&limit=1", null, referencia).path("data")) {
            if (referencia.equals(texto(c, "externalReference"))) {
                return Optional.of(dados(c));
            }
        }
        return Optional.empty();
    }

    /** UNDEFINED = o pagador escolhe Pix, boleto ou cartao na pagina do Asaas. */
    public Dados criarCobranca(Acesso a, NovaCobranca c) {
        Map<String, Object> corpo = new HashMap<>(Map.of("customer", c.cliente(), "billingType", "UNDEFINED", "value", c.valor(),
                "dueDate", c.vencimento().toString(), "description", c.descricao(), "externalReference", c.referencia()));
        if (c.multa().signum() > 0) {
            corpo.put("fine", Map.of("value", c.multa(), "type", "PERCENTAGE"));
        }
        if (c.juros().signum() > 0) {
            corpo.put("interest", Map.of("value", c.juros()));
        }
        JsonNode n = chamar(a, HttpMethod.POST, "/payments", corpo);
        exigirId(n);
        return dados(n);
    }

    public Dados cobranca(Acesso a, String id) {
        return dados(chamar(a, HttpMethod.GET, "/payments/{id}", null, id));
    }

    public Pix pix(Acesso a, String id) {
        JsonNode n = chamar(a, HttpMethod.GET, "/payments/{id}/pixQrCode", null, id);
        return new Pix(texto(n, "encodedImage"), texto(n, "payload"));
    }

    public void excluir(Acesso a, String id) {
        chamar(a, HttpMethod.DELETE, "/payments/{id}", null, id);
    }

    /** Encerra a cobranca paga por fora: o Pix e o boleto deixam de valer. Nao gera saldo no Asaas. */
    public void receberEmDinheiro(Acesso a, String id, LocalDate data, BigDecimal valor) {
        chamar(a, HttpMethod.POST, "/payments/{id}/receiveInCash",
                Map.of("paymentDate", data.toString(), "value", valor, "notifyCustomer", false), id);
    }

    /** Estorno total de Pix ou cartao. */
    public void estornar(Acesso a, String id) {
        chamar(a, HttpMethod.POST, "/payments/{id}/refund", Map.of("description", "Estorno da mensalidade"), id);
    }

    /** No boleto, o pagador informa a conta de destino no link devolvido. */
    public String estornarBoleto(Acesso a, String id) {
        return https(texto(chamar(a, HttpMethod.POST, "/payments/{id}/bankSlip/refund", Map.of(), id), "requestUrl"));
    }

    private static Dados dados(JsonNode n) {
        boolean emAndamento = false;
        boolean recusado = false;
        for (JsonNode e : n.path("refunds")) {
            String s = e.path("status").asString("");
            emAndamento |= s.equals("PENDING") || s.startsWith("AWAITING_");
            recusado |= s.equals("CANCELLED");
        }
        return new Dados(texto(n, "id"), texto(n, "externalReference"), n.path("status").asString(""), texto(n, "billingType"), valor(n, "value"),
                valor(n, "originalValue"), valor(n, "netValue"), data(n, "clientPaymentDate", "paymentDate", "confirmedDate"),
                https(texto(n, "invoiceUrl")), n.path("deleted").asBoolean(false), emAndamento, recusado && !emAndamento);
    }

    // ---------- transporte ----------

    private JsonNode chamar(Acesso a, HttpMethod metodo, String caminho, Object corpo, Object... variaveis) {
        try {
            RestClient.RequestBodySpec req = http.get(a.ambiente()).method(metodo).uri(caminho, variaveis)
                    .header("access_token", a.chave()).header("User-Agent", "integracao-asaas").accept(MediaType.APPLICATION_JSON);
            if (corpo != null) {
                req.contentType(MediaType.APPLICATION_JSON).body(bytes(corpo));
            }
            var resposta = req.retrieve().toEntity(JsonNode.class);
            // Redirecionamento nao seguido chega aqui como 3xx: nao e uma resposta do Asaas.
            if (!resposta.getStatusCode().is2xxSuccessful() || resposta.getBody() == null) {
                throw indisponivel(metodo, caminho, "resposta " + resposta.getStatusCode().value());
            }
            return resposta.getBody();
        } catch (RestClientResponseException e) {
            throw traduzir(metodo, caminho, e);
        } catch (AsaasFalha e) {
            throw e;
        } catch (RuntimeException e) {
            throw indisponivel(metodo, caminho, e.getClass().getSimpleName());
        }
    }

    /** Em bytes o pedido sai com Content-Length; como objeto sairia em partes (chunked), que nem todo servidor aceita. */
    private static byte[] bytes(Object corpo) {
        try {
            return JSON.writeValueAsBytes(corpo);
        } catch (JacksonException e) {
            throw new IllegalStateException("Corpo do pedido ao Asaas invalido");
        }
    }

    private static AsaasFalha traduzir(HttpMethod metodo, String caminho, RestClientResponseException e) {
        int status = e.getStatusCode().value();
        if (status == 401) {
            return new AsaasFalha(Tipo.CHAVE_RECUSADA, "O Asaas recusou a chave. Confira se ela foi copiada inteira e continua ativa");
        }
        if (status == 404) {
            return new AsaasFalha(Tipo.NAO_ENCONTRADA, "O Asaas não encontrou este registro");
        }
        if (status == 408 || status == 429 || status >= 500) {
            return indisponivel(metodo, caminho, "status " + status);
        }
        log.warn("Asaas recusou {} {}: status {}", metodo, caminho, status);
        return new AsaasFalha(Tipo.RECUSADA, motivo(e));
    }

    private static AsaasFalha indisponivel(HttpMethod metodo, String caminho, String detalhe) {
        log.warn("Asaas indisponivel em {} {}: {}", metodo, caminho, detalhe);
        return new AsaasFalha(Tipo.INDISPONIVEL, "O Asaas não respondeu. Tente de novo em instantes");
    }

    /** O Asaas explica a recusa em errors[].description, em portugues e feito para quem usa. */
    private static String motivo(RestClientResponseException e) {
        String m = null;
        try {
            JsonNode corpo = e.getResponseBodyAs(JsonNode.class);
            m = corpo == null ? null : texto(corpo.path("errors").path(0), "description");
        } catch (RuntimeException ignorado) {
            // Corpo que nao e JSON: fica a mensagem padrao.
        }
        String t = m == null ? "O Asaas recusou o pedido" : m.strip();
        return t.length() <= MENSAGEM_MAX ? t : t.substring(0, MENSAGEM_MAX);
    }

    private static String exigirId(JsonNode n) {
        String id = texto(n, "id");
        if (id == null) {
            throw new AsaasFalha(Tipo.INDISPONIVEL, "O Asaas respondeu sem o número do registro");
        }
        return id;
    }

    /** Sempre com valor padrao: no Jackson 3, sem ele um campo de tipo inesperado lanca excecao. */
    private static String texto(JsonNode n, String campo) {
        String v = n.path(campo).asString(null);
        return v == null || v.isBlank() || n.path(campo).isNull() ? null : v;
    }

    private static BigDecimal valor(JsonNode n, String campo) {
        return n.path(campo).isNumber() ? n.path(campo).decimalValue().setScale(2, RoundingMode.HALF_UP) : null;
    }

    private static LocalDate data(JsonNode n, String... campos) {
        for (String campo : campos) {
            String v = texto(n, campo);
            if (v != null && v.length() >= 10) {
                return LocalDate.parse(v.substring(0, 10));
            }
        }
        return null;
    }

    /** O link vai para a tela e para o pagador: so aceita https. */
    private static String https(String url) {
        return url != null && url.startsWith("https://") && url.length() <= 500 ? url : null;
    }
}
