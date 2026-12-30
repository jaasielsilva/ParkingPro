package com.jaasielsilva.parkingpro.cobranca.asaas;

import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasClient.Acesso;
import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasClient.NovaCobranca;
import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasFalha.Tipo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class AsaasClientTest {

    private static final String TESTE = "http://testes/v3";
    private static final Acesso ACESSO = new Acesso(Ambiente.SANDBOX, "$aact_hmlg_x");

    private MockRestServiceServer servidor;
    private AsaasClient client;

    @BeforeEach
    void montar() {
        RestClient.Builder b = RestClient.builder().baseUrl(TESTE);
        servidor = MockRestServiceServer.bindTo(b).build();
        client = new AsaasClient(Map.of(Ambiente.SANDBOX, b.build(), Ambiente.PRODUCAO, RestClient.create("http://producao")));
    }

    private void responder(String caminho, HttpStatus status, String corpo) {
        servidor.reset();
        servidor.expect(requestTo(TESTE + caminho)).andRespond(withStatus(status).contentType(MediaType.APPLICATION_JSON).body(corpo));
    }

    @Test
    void criaACobrancaComReferenciaMultaEJurosEMandaAChaveNoCabecalho() {
        servidor.expect(requestTo(TESTE + "/payments")).andExpect(method(HttpMethod.POST))
                .andExpect(header("access_token", "$aact_hmlg_x")).andExpect(header(HttpHeaders.USER_AGENT, "integracao-asaas"))
                .andExpect(jsonPath("$.billingType").value("UNDEFINED")).andExpect(jsonPath("$.dueDate").value("2027-01-05"))
                .andExpect(jsonPath("$.externalReference").value("ref-1")).andExpect(jsonPath("$.value").value(150.00))
                .andExpect(jsonPath("$.fine.value").value(2)).andExpect(jsonPath("$.fine.type").value("PERCENTAGE"))
                .andExpect(jsonPath("$.interest").doesNotExist())
                .andRespond(withSuccess("{\"id\":\"pay_1\",\"status\":\"PENDING\",\"value\":150,\"externalReference\":\"ref-1\","
                        + "\"invoiceUrl\":\"https://sandbox.asaas.com/i/1\",\"billingType\":\"UNDEFINED\"}", MediaType.APPLICATION_JSON));
        var d = client.criarCobranca(ACESSO, new NovaCobranca("cus_1", new BigDecimal("150.00"), LocalDate.of(2027, 1, 5), "Mensalidade",
                "ref-1", new BigDecimal("2"), BigDecimal.ZERO));
        assertThat(d.id()).isEqualTo("pay_1");
        assertThat(d.link()).isEqualTo("https://sandbox.asaas.com/i/1");
        servidor.verify();
    }

    @Test
    void cadaRespostaRuimTemOSeuTipoEOStatusNuncaE401() {
        responder("/payments/p", HttpStatus.UNAUTHORIZED, "{}");
        AsaasFalha recusada = catchThrowableOfType(AsaasFalha.class, () -> client.cobranca(ACESSO, "p"));
        assertThat(recusada.getTipo()).isEqualTo(Tipo.CHAVE_RECUSADA);
        assertThat(recusada.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(recusada.getMessage()).doesNotContain("aact");

        responder("/payments/p", HttpStatus.BAD_REQUEST, "{\"errors\":[{\"code\":\"x\",\"description\":\"O valor é inválido.\"}]}");
        AsaasFalha pedido = catchThrowableOfType(AsaasFalha.class, () -> client.cobranca(ACESSO, "p"));
        assertThat(pedido.getTipo()).isEqualTo(Tipo.RECUSADA);
        assertThat(pedido).hasMessage("O valor é inválido.");

        responder("/payments/p", HttpStatus.NOT_FOUND, "");
        assertThat(catchThrowableOfType(AsaasFalha.class, () -> client.cobranca(ACESSO, "p")).getTipo()).isEqualTo(Tipo.NAO_ENCONTRADA);

        for (HttpStatus s : new HttpStatus[] {HttpStatus.TOO_MANY_REQUESTS, HttpStatus.BAD_GATEWAY, HttpStatus.FOUND}) {
            responder("/payments/p", s, "{}");
            AsaasFalha fora = catchThrowableOfType(AsaasFalha.class, () -> client.cobranca(ACESSO, "p"));
            assertThat(fora.getTipo()).as("%s", s).isEqualTo(Tipo.INDISPONIVEL);
            assertThat(fora.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        }
        servidor.reset();
        servidor.expect(requestTo(TESTE + "/payments/p")).andRespond(withException(new IOException("tempo esgotado")));
        assertThat(catchThrowableOfType(AsaasFalha.class, () -> client.cobranca(ACESSO, "p")).getTipo()).isEqualTo(Tipo.INDISPONIVEL);
    }

    @Test
    void leValorOriginalDatasEEstornosEDescartaLinkSemHttps() {
        responder("/payments/p", HttpStatus.OK, "{\"id\":\"p\",\"status\":\"RECEIVED\",\"value\":153.5,\"originalValue\":150,"
                + "\"netValue\":152,\"billingType\":\"PIX\",\"clientPaymentDate\":null,\"paymentDate\":\"2027-01-06\","
                + "\"invoiceUrl\":\"javascript:alert(1)\",\"refunds\":[{\"status\":\"CANCELLED\"},{\"status\":\"PENDING\"}]}");
        var d = client.cobranca(ACESSO, "p");
        assertThat(d.valor()).isEqualByComparingTo("153.50");
        assertThat(d.valorOriginal()).isEqualByComparingTo("150");
        assertThat(d.pagaEm()).isEqualTo(LocalDate.of(2027, 1, 6));
        assertThat(d.link()).isNull();
        assertThat(d.estornoEmAndamento()).isTrue();
        assertThat(d.estornoRecusado()).isFalse();
    }

    @Test
    void campoComTipoInesperadoEIgnoradoSemLancar() {
        responder("/payments/p", HttpStatus.OK, "{\"id\":\"p\",\"status\":{\"x\":1},\"value\":\"150\",\"billingType\":[1],"
                + "\"deleted\":\"talvez\",\"paymentDate\":{},\"refunds\":[{\"status\":{\"x\":1}},\"texto\"]}");
        var d = client.cobranca(ACESSO, "p");
        assertThat(d.id()).isEqualTo("p");
        assertThat(d.status()).isEmpty();
        assertThat(d.forma()).isNull();
        assertThat(d.valor()).isNull();
        assertThat(d.pagaEm()).isNull();
        assertThat(d.excluida()).isFalse();
        assertThat(d.estornoEmAndamento()).isFalse();
    }

    @Test
    void clienteJaExistenteEReaproveitado() {
        servidor.expect(requestTo(TESTE + "/customers?externalReference=c-1&limit=1")).andRespond(withSuccess(
                "{\"data\":[{\"id\":\"cus_9\",\"externalReference\":\"c-1\"}]}", MediaType.APPLICATION_JSON));
        assertThat(client.cliente(ACESSO, "c-1", "Teste", "1")).isEqualTo("cus_9");
        servidor.verify();
    }
}
