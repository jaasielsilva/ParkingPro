package com.jaasielsilva.parkingpro.atendimento.canal;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class WahaClientTest {

    private static final String BASE = "http://waha:3000";

    private MockRestServiceServer servidor;
    private WahaClient client;

    @BeforeEach
    void montar() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        servidor = MockRestServiceServer.bindTo(builder).build();
        client = new WahaClient(new WahaProperties(true, BASE, "chave-x", 5, 15, "http://backend:8080/wh"), builder.build());
    }

    @Test
    void sessaoLeStatusENumeroConectadoEEnviaAChaveDeApi() {
        servidor.expect(requestTo(BASE + "/api/sessions/default")).andExpect(method(HttpMethod.GET))
                .andExpect(header("X-Api-Key", "chave-x"))
                .andRespond(withSuccess("{\"name\":\"default\",\"status\":\"WORKING\",\"me\":{\"id\":\"5511958684903@c.us\",\"pushName\":\"X\"}}",
                        MediaType.APPLICATION_JSON));
        var s = client.sessao("default").orElseThrow();
        assertThat(s.status()).isEqualTo("WORKING");
        assertThat(s.numero()).isEqualTo("5511958684903");
        servidor.verify();
    }

    @Test
    void sessaoInexistenteVirraVazioEErroDoServidorVirraFalha() {
        servidor.expect(requestTo(BASE + "/api/sessions/nada")).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThat(client.sessao("nada")).isEmpty();
        servidor.reset();
        servidor.expect(requestTo(BASE + "/api/sessions/erro")).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        assertThatThrownBy(() -> client.sessao("erro")).isInstanceOf(WahaClient.Falha.class)
                .hasMessageNotContaining("500");
    }

    @Test
    void qrAceitaJsonBase64EImagemBinaria() {
        servidor.expect(requestTo(BASE + "/api/default/auth/qr"))
                .andRespond(withSuccess("{\"mimetype\":\"image/png\",\"data\":\"QUJD\"}", MediaType.APPLICATION_JSON));
        var json = client.qr("default").orElseThrow();
        assertThat(json.mimetype()).isEqualTo("image/png");
        assertThat(json.base64()).isEqualTo("QUJD");

        servidor.reset();
        servidor.expect(requestTo(BASE + "/api/default/auth/qr"))
                .andRespond(withSuccess(new byte[]{'A', 'B', 'C'}, MediaType.IMAGE_PNG));
        assertThat(client.qr("default").orElseThrow().base64()).isEqualTo("QUJD");
    }

    @Test
    void qrRecusaTipoQueNaoEImagemEVazioQuandoAindaNaoExiste() {
        servidor.expect(requestTo(BASE + "/api/default/auth/qr"))
                .andRespond(withSuccess("{\"mimetype\":\"text/html\",\"data\":\"PHNjcmlwdD4=\"}", MediaType.APPLICATION_JSON));
        assertThat(client.qr("default")).isEmpty();
        servidor.reset();
        servidor.expect(requestTo(BASE + "/api/default/auth/qr")).andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY));
        assertThat(client.qr("default")).isEmpty();
    }

    @Test
    void criarSessaoRemoveAAntigaEEnviaWebhookComOTokenNoCabecalhoPersonalizado() {
        servidor.expect(requestTo(BASE + "/api/sessions/default/logout")).andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        servidor.expect(requestTo(BASE + "/api/sessions/default")).andExpect(method(HttpMethod.DELETE))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        servidor.expect(requestTo(BASE + "/api/sessions")).andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Api-Key", "chave-x"))
                .andExpect(jsonPath("$.name").value("default"))
                .andExpect(jsonPath("$.start").value(true))
                .andExpect(jsonPath("$.config.webhooks[0].url").value("http://backend:8080/wh"))
                .andExpect(jsonPath("$.config.webhooks[0].events[0]").value("message"))
                .andExpect(jsonPath("$.config.webhooks[0].customHeaders[0].name").value("X-Webhook-Token"))
                .andExpect(jsonPath("$.config.webhooks[0].customHeaders[0].value").value("tok-123"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        client.criarSessao("default", "http://backend:8080/wh", "tok-123");
        servidor.verify();
    }

    @Test
    void criarSessaoRecusadaPeloWahaViraFalhaSemVazarOToken() {
        servidor.expect(requestTo(BASE + "/api/sessions/s/logout")).andRespond(withStatus(HttpStatus.NOT_FOUND));
        servidor.expect(requestTo(BASE + "/api/sessions/s")).andRespond(withStatus(HttpStatus.NOT_FOUND));
        servidor.expect(requestTo(BASE + "/api/sessions")).andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY));
        assertThatThrownBy(() -> client.criarSessao("s", "http://x", "segredo-secreto"))
                .isInstanceOf(WahaClient.Falha.class).hasMessageNotContaining("segredo-secreto");
    }

    @Test
    void removerSessaoEIdempotenteMasAcusaWahaForaDoAr() {
        servidor.expect(requestTo(BASE + "/api/sessions/s/logout")).andRespond(withStatus(HttpStatus.NOT_FOUND));
        servidor.expect(requestTo(BASE + "/api/sessions/s")).andRespond(withStatus(HttpStatus.NOT_FOUND));
        client.removerSessao("s");

        servidor.reset();
        servidor.expect(requestTo(BASE + "/api/sessions/t/logout")).andRespond(withSuccess());
        servidor.expect(requestTo(BASE + "/api/sessions/t")).andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        assertThatThrownBy(() -> client.removerSessao("t")).isInstanceOf(WahaClient.Falha.class);
    }
}
