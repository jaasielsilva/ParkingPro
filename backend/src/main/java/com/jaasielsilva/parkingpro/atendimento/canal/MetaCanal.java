package com.jaasielsilva.parkingpro.atendimento.canal;

import tools.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * Canal da WhatsApp Cloud API (Meta). A Meta nao deixa configurar header customizado; um unico webhook do app recebe todos os
 * numeros. Entao (1) a autenticidade vem da assinatura HMAC-SHA256 do corpo com o segredo do app e (2) o tenant e descoberto pelo
 * {@code phone_number_id} que recebeu a mensagem (guardado na configuracao, unico entre tenants).
 */
@Component
public class MetaCanal implements CanalWhatsApp {

    public static final String ID = "meta";
    private static final Logger log = LoggerFactory.getLogger(MetaCanal.class);
    private static final String PREFIXO_ASSINATURA = "sha256=";
    private static final int ID_MAX = 150;

    private final MetaClient client;
    private final MetaProperties props;

    public MetaCanal(MetaClient client, MetaProperties props) {
        this.client = client;
        this.props = props;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean disponivel() {
        return client.disponivel();
    }

    @Override
    public Identificacao identificacao() {
        return Identificacao.INSTANCIA;
    }

    @Override
    public boolean enviarTexto(String instancia, String telefone, String texto) {
        return client.enviarTexto(instancia, telefone, texto);
    }

    /** O "phone_number_id" da Meta: so digitos. Impede tambem que um valor estranho vire parte da URL da Graph API. */
    @Override
    public Optional<String> validarInstancia(String instancia) {
        return instancia != null && instancia.matches("\\d{5,30}")
                ? Optional.empty()
                : Optional.of("Informe o ID do numero de telefone (Phone number ID) da Meta: somente digitos");
    }

    @Override
    public boolean autentico(RequisicaoWebhook r) {
        String segredo = props.appSecret();
        String enviada = r.cabecalho().apply("X-Hub-Signature-256");
        if (segredo == null || segredo.isBlank() || enviada == null || !enviada.startsWith(PREFIXO_ASSINATURA)) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(segredo.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String esperada = HexFormat.of().formatHex(mac.doFinal(r.corpo()));
            return MessageDigest.isEqual(esperada.getBytes(StandardCharsets.UTF_8),
                    enviada.substring(PREFIXO_ASSINATURA.length()).toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            log.warn("Falha ao validar a assinatura do webhook da Meta: {}", e.getClass().getSimpleName());
            return false;
        }
    }

    /** GET de verificacao: devolve o hub.challenge so se o verify token bater (comparacao em tempo constante). */
    @Override
    public Optional<String> verificar(UnaryOperator<String> parametro) {
        String esperado = props.verifyToken();
        String informado = parametro.apply("hub.verify_token");
        String desafio = parametro.apply("hub.challenge");
        boolean ok = "subscribe".equals(parametro.apply("hub.mode"))
                && esperado != null && !esperado.isBlank() && informado != null
                && MessageDigest.isEqual(esperado.getBytes(StandardCharsets.UTF_8), informado.getBytes(StandardCharsets.UTF_8))
                && desafio != null && desafio.matches("[A-Za-z0-9_-]{1,100}"); // o desafio e devolvido: so formato seguro
        return ok ? Optional.of(desafio) : Optional.empty();
    }

    @Override
    public List<MensagemRecebida> interpretar(JsonNode corpo) {
        List<MensagemRecebida> saida = new ArrayList<>();
        if (!"whatsapp_business_account".equals(corpo.path("object").asString(""))) {
            return saida;
        }
        for (JsonNode entrada : corpo.path("entry")) {
            for (JsonNode mudanca : entrada.path("changes")) {
                if (!"messages".equals(mudanca.path("field").asString(""))) {
                    continue;
                }
                JsonNode valor = mudanca.path("value");
                String numero = valor.path("metadata").path("phone_number_id").asString("");
                if (numero.isBlank()) {
                    continue;
                }
                Map<String, String> nomes = new HashMap<>();
                for (JsonNode contato : valor.path("contacts")) {
                    nomes.put(contato.path("wa_id").asString(""), contato.path("profile").path("name").asString(null));
                }
                for (JsonNode m : valor.path("messages")) { // "statuses" (entregue/lido) nao entram aqui
                    if (m.hasNonNull("group_id") || m.path("from").asString("").contains("@")) {
                        continue; // grupo: o bot so atende conversa individual
                    }
                    String de = m.path("from").asString("");
                    String texto = m.path("text").path("body").asString("");
                    if (!"text".equals(m.path("type").asString("")) || !de.matches("\\d{10,15}") || texto.isBlank()) {
                        continue; // imagem, documento, audio, botao... entram na fase 2
                    }
                    String id = m.path("id").asString(null);
                    if (id != null && id.length() > ID_MAX) {
                        id = id.substring(0, ID_MAX);
                    }
                    saida.add(new MensagemRecebida(de, nomes.get(de), texto, id, numero));
                }
            }
        }
        return saida;
    }
}
