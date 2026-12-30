package com.jaasielsilva.parkingpro.atendimento;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.jaasielsilva.parkingpro.atendimento.canal.MensagemRecebida;
import com.jaasielsilva.parkingpro.atendimento.canal.MetaCanal;
import com.jaasielsilva.parkingpro.atendimento.canal.MetaClient;
import com.jaasielsilva.parkingpro.atendimento.canal.MetaProperties;
import com.jaasielsilva.parkingpro.atendimento.canal.RequisicaoWebhook;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class MetaCanalTest {

    private static final String SEGREDO = "segredo-do-app";
    private final ObjectMapper json = new ObjectMapper();
    private final MetaProperties props = new MetaProperties(true, "https://graph.facebook.com", "v22.0", "tok", SEGREDO, "verifica", 5, 15);
    private final MetaCanal canal = new MetaCanal(mock(MetaClient.class), props);

    private static String assinar(byte[] corpo, String segredo) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(segredo.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(corpo));
    }

    private static String mensagem(String tipo, String corpoTexto, String de) {
        return """
                {"object":"whatsapp_business_account","entry":[{"changes":[{"field":"messages","value":{
                  "metadata":{"phone_number_id":"111222333"},
                  "contacts":[{"wa_id":"%s","profile":{"name":"Maria"}}],
                  "messages":[{"from":"%s","id":"wamid.ABC","type":"%s","text":{"body":"%s"}}]}}]}]}
                """.formatted(de, de, tipo, corpoTexto);
    }

    @Test
    void assinaturaValidaEAceita() throws Exception {
        byte[] corpo = "{\"a\":1}".getBytes(StandardCharsets.UTF_8);
        String assinatura = assinar(corpo, SEGREDO);
        assertThat(canal.autentico(new RequisicaoWebhook(corpo, h -> assinatura))).isTrue();
    }

    @Test
    void assinaturaDeOutroSegredoAusenteOuAdulteradaERecusada() throws Exception {
        byte[] corpo = "{\"a\":1}".getBytes(StandardCharsets.UTF_8);
        assertThat(canal.autentico(new RequisicaoWebhook(corpo, h -> {
            try {
                return assinar(corpo, "outro-segredo");
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }))).isFalse();
        assertThat(canal.autentico(new RequisicaoWebhook(corpo, h -> null))).isFalse();
        String valida = assinar(corpo, SEGREDO);
        assertThat(canal.autentico(new RequisicaoWebhook("{\"a\":2}".getBytes(StandardCharsets.UTF_8), h -> valida))).isFalse();
    }

    @Test
    void semSegredoConfiguradoTudoERecusado() throws Exception {
        MetaCanal semSegredo = new MetaCanal(mock(MetaClient.class),
                new MetaProperties(true, "https://graph.facebook.com", "v22.0", "tok", "", "", 5, 15));
        byte[] corpo = "{}".getBytes(StandardCharsets.UTF_8);
        // Sem segredo no servidor nao ha como validar: mesmo uma assinatura bem formada e recusada.
        String assinatura = assinar(corpo, "qualquer-coisa");
        assertThat(semSegredo.autentico(new RequisicaoWebhook(corpo, h -> assinatura))).isFalse();
    }

    @Test
    void interpretaTextoComNumeroENome() throws Exception {
        JsonNode corpo = json.readTree(mensagem("text", "oi", "5511988887777"));
        List<MensagemRecebida> r = canal.interpretar(corpo);
        assertThat(r).hasSize(1);
        assertThat(r.get(0).telefone()).isEqualTo("5511988887777");
        assertThat(r.get(0).texto()).isEqualTo("oi");
        assertThat(r.get(0).nome()).isEqualTo("Maria");
        assertThat(r.get(0).externalId()).isEqualTo("wamid.ABC");
        assertThat(r.get(0).instancia()).isEqualTo("111222333");
    }

    @Test
    void ignoraImagemGrupoEStatus() throws Exception {
        assertThat(canal.interpretar(json.readTree(mensagem("image", "", "5511988887777")))).isEmpty();
        assertThat(canal.interpretar(json.readTree(mensagem("text", "oi", "123@g.us")))).isEmpty();
        assertThat(canal.interpretar(json.readTree("{\"object\":\"whatsapp_business_account\",\"entry\":[{\"changes\":"
                + "[{\"field\":\"messages\",\"value\":{\"metadata\":{\"phone_number_id\":\"1\"},\"statuses\":[{\"id\":\"x\"}]}}]}]}")))
                .isEmpty();
        assertThat(canal.interpretar(json.readTree("{\"object\":\"page\"}"))).isEmpty();
    }

    @Test
    void campoComTipoInesperadoEIgnoradoSemLancar() throws Exception {
        assertThat(canal.interpretar(json.readTree("{\"object\":{\"a\":1}}"))).isEmpty();
        assertThat(canal.interpretar(json.readTree("{\"object\":\"whatsapp_business_account\",\"entry\":[{\"changes\":"
                + "[{\"field\":[\"messages\"]},{\"field\":\"messages\",\"value\":{\"metadata\":{\"phone_number_id\":\"1\"},"
                + "\"messages\":[{\"from\":\"5511988887777\",\"type\":{},\"text\":{\"body\":\"oi\"}}]}}]}]}"))).isEmpty();
    }

    @Test
    void verificacaoDevolveODesafioSoComOTokenCerto() {
        assertThat(canal.verificar(Map.of("hub.mode", "subscribe", "hub.verify_token", "verifica", "hub.challenge", "abc123")::get))
                .contains("abc123");
        assertThat(canal.verificar(Map.of("hub.mode", "subscribe", "hub.verify_token", "errado", "hub.challenge", "abc123")::get)).isEmpty();
        assertThat(canal.verificar(Map.of("hub.mode", "subscribe", "hub.challenge", "abc123")::get)).isEmpty();
        // O desafio e devolvido na resposta: formato estranho (HTML, por exemplo) e recusado.
        assertThat(canal.verificar(Map.of("hub.mode", "subscribe", "hub.verify_token", "verifica", "hub.challenge", "<script>")::get)).isEmpty();
    }

    @Test
    void instanciaDaMetaSoAceitaDigitos() {
        assertThat(canal.validarInstancia("111222333444")).isEmpty();
        assertThat(canal.validarInstancia("../admin")).isPresent();
        assertThat(canal.validarInstancia("default")).isPresent();
        assertThat(canal.validarInstancia(null)).isPresent();
    }
}
