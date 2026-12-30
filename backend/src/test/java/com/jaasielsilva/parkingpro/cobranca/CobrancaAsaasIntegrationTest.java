package com.jaasielsilva.parkingpro.cobranca;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import com.jaasielsilva.parkingpro.ApiIntegrationTestBase;
import com.jaasielsilva.parkingpro.auth.mfa.SecretCipher;
import com.jaasielsilva.parkingpro.auth.mfa.TotpService;
import com.jaasielsilva.parkingpro.shared.Fuso;
import com.jaasielsilva.parkingpro.user.Papel;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Cobranca pelo Asaas de ponta a ponta, contra um Asaas de mentira ({@link AsaasFalso}) falando HTTP. */
class CobrancaAsaasIntegrationTest extends ApiIntegrationTestBase {

    private static final AsaasFalso ASAAS = new AsaasFalso();
    private static final String MES = YearMonth.from(Fuso.hoje()).plusMonths(1).toString();

    @DynamicPropertySource
    static void propriedades(DynamicPropertyRegistry r) {
        r.add("app.asaas.sandbox-url", ASAAS::url);
        r.add("app.asaas.producao-url", ASAAS::url);
        r.add("app.base-url", () -> "https://parking.exemplo.com");
    }

    @Autowired CobrancaWorker worker;
    @Autowired TotpService totp;
    @Autowired SecretCipher cipher;

    @AfterEach
    void limpar() {
        ASAAS.foraDoAr = false;
        ASAAS.perderResposta = false;
        ASAAS.recusar = null;
        jdbc.update("UPDATE conta_recebimento SET situacao = 'DESCONECTADA'"); // a fila e de todas as contas
    }

    /** Conta com MFA ligado, Asaas conectado, um cliente e uma mensalidade em aberto. */
    private final class Cena {
        final Conta conta = new Conta();
        final String chave = "$aact_hmlg_" + UUID.randomUUID() + "_1";
        final long cliente = conta.novoCliente(CPF);
        final long mensalidade;

        Cena() throws Exception {
            this(MES);
        }

        Cena(String mes) throws Exception {
            mensalidade = conta.cobrar(mes);
            ligarMfa(conta);
            conectar(conta, chave).andExpect(status().isOk());
        }

        /** Emite, roda o worker e devolve o numero no Asaas. */
        String emitida() throws Exception {
            chamar(post("/api/v1/cobrancas/mensalidade/" + mensalidade), conta.admin, null).andExpect(status().isCreated());
            worker.rodar();
            JsonNode c = cobranca();
            assertThat(c.path("status").asString()).isEqualTo("ABERTA");
            return c.path("numeroNoAsaas").asString();
        }

        JsonNode cobranca() throws Exception {
            return corpo(chamar(get("/api/v1/cobrancas/mensalidade/" + mensalidade), conta.admin, null)).path("cobranca");
        }

        String situacaoDaMensalidade() throws Exception {
            return corpo(chamar(get("/api/v1/mensalidades/" + mensalidade), conta.admin, null)).path("status").asString();
        }

        List<String> pagamentos() {
            return jdbc.queryForList("SELECT origem + ' ' + status FROM pagamento WHERE tenant_id = ? ORDER BY id", String.class, conta.tenant);
        }

        double resumo(String campo) throws Exception {
            return corpo(chamar(get("/api/v1/mensalidades/resumo?mes=" + MES), conta.admin, null)).path(campo).asDouble();
        }

        void avisar(String tipo, String asaasId) throws Exception {
            aviso(this, UUID.randomUUID().toString(), tipo, asaasId).andExpect(status().isOk());
            worker.rodar();
        }

        ResultActions estornar(String token) throws Exception {
            return chamar(post("/api/v1/cobrancas/" + cobranca().path("id").asLong() + "/estornar"), token,
                    "{\"motivo\":\"pago em dobro\",\"codigo\":\"" + codigo(conta) + "\"}");
        }
    }

    private void ligarMfa(Conta c) throws Exception {
        chamar(post("/api/v1/auth/mfa/setup"), c.admin, null).andExpect(status().isOk());
        chamar(post("/api/v1/auth/mfa/enable"), c.admin, "{\"codigo\":\"" + codigo(c) + "\"}").andExpect(status().isOk());
    }

    /** Codigo valido agora. Zera o ultimo passo usado: o teste nao pode esperar 30 segundos por outro codigo. */
    private String codigo(Conta c) {
        jdbc.update("UPDATE usuario SET mfa_ultimo_passo = NULL WHERE tenant_id = ? AND papel = 'ADMIN'", c.tenant);
        String segredo = jdbc.queryForObject("SELECT mfa_segredo FROM usuario WHERE tenant_id = ? AND papel = 'ADMIN'", String.class, c.tenant);
        return totp.codeFor(cipher.decrypt(segredo), totp.stepAt(Instant.now()));
    }

    private ResultActions conectar(Conta c, String chave) throws Exception {
        return chamar(put("/api/v1/recebimento/conta"), c.admin, "{\"chave\":\"" + chave + "\",\"codigo\":\"" + codigo(c) + "\"}");
    }

    private String token(Cena s) {
        String codigo = jdbc.queryForObject("SELECT codigo FROM conta_recebimento WHERE tenant_id = ? AND situacao <> 'DESCONECTADA'",
                String.class, s.conta.tenant);
        return ASAAS.webhooks.values().stream().filter(w -> w.path("url").asString().endsWith(codigo)).findFirst().orElseThrow()
                .path("authToken").asString();
    }

    private ResultActions aviso(Cena s, String evento, String tipo, String asaasId) throws Exception {
        return aviso(s, token(s), evento, tipo, asaasId);
    }

    private ResultActions aviso(Cena s, String token, String evento, String tipo, String asaasId) throws Exception {
        String codigo = jdbc.queryForObject("SELECT TOP 1 codigo FROM conta_recebimento WHERE tenant_id = ? ORDER BY id DESC", String.class, s.conta.tenant);
        var req = post("/api/v1/cobrancas/webhook/asaas/" + codigo).contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":\"" + evento + "\",\"event\":\"" + tipo + "\",\"payment\":{\"id\":\"" + asaasId + "\"}}");
        return mvc.perform(token == null ? req : req.header("asaas-access-token", token));
    }

    // ---------- conta ----------

    @Test
    void conectarExigeMfaGuardaAChaveCifradaENuncaADevolve() throws Exception {
        Conta c = new Conta();
        String chave = "$aact_hmlg_" + UUID.randomUUID() + "_9";
        String corpo = "{\"chave\":\"" + chave + "\",\"codigo\":\"000000\"}";
        chamar(put("/api/v1/recebimento/conta"), c.admin, corpo).andExpect(status().isConflict());
        ligarMfa(c);
        chamar(put("/api/v1/recebimento/conta"), c.admin, corpo).andExpect(status().isBadRequest());
        chamar(put("/api/v1/recebimento/conta"), c.pessoa(Papel.FINANCEIRO), corpo).andExpect(status().isForbidden());

        String resposta = texto(conectar(c, chave).andExpect(status().isOk())
                .andExpect(jsonPath("$.conta.ambiente").value("SANDBOX")).andExpect(jsonPath("$.conta.avisos").value("LIGADOS")));
        assertThat(resposta).doesNotContain(chave).doesNotContain("cifrada");
        assertThat(jdbc.queryForObject("SELECT chave_cifrada FROM conta_recebimento WHERE tenant_id = ?", String.class, c.tenant))
                .doesNotContain("aact");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM evento_auditoria WHERE detalhe LIKE '%aact%'", Integer.class)).isZero();
        assertThat(c.detalhes("ASAAS_CONTA_CONECTADA")).hasSize(1);
    }

    @Test
    void chaveDeProducaoDesconhecidaOuRecusadaNaoEntraEAChaveAtualContinua() throws Exception {
        Cena s = new Cena();
        conectar(s.conta, "$aact_prod_real_1").andExpect(status().isConflict());
        conectar(s.conta, "qualquer-coisa").andExpect(status().isBadRequest());
        String ruim = "$aact_hmlg_outra_1";
        ASAAS.chavesRecusadas.add(ruim);
        conectar(s.conta, ruim).andExpect(status().isConflict());
        chamar(get("/api/v1/recebimento/conta"), s.conta.admin, null).andExpect(jsonPath("$.conta.situacao").value("CONECTADA"))
                .andExpect(jsonPath("$.conta.chaveFinal").value(s.chave.substring(s.chave.length() - 4)));
        s.emitida();
    }

    @Test
    void trocarPorOutraContaEDesconectarSoSemCobrancaEmAndamento() throws Exception {
        Cena s = new Cena();
        String id = s.emitida();
        String mesmaConta = s.chave.substring(0, s.chave.length() - 1) + "2";
        conectar(s.conta, mesmaConta).andExpect(status().isOk());
        conectar(s.conta, "$aact_hmlg_" + UUID.randomUUID() + "_1").andExpect(status().isConflict());
        chamar(post("/api/v1/recebimento/conta/desconectar"), s.conta.admin, null).andExpect(status().isConflict());

        chamar(post("/api/v1/cobrancas/" + s.cobranca().path("id").asLong() + "/cancelar"), s.conta.admin, null).andExpect(status().isOk());
        worker.rodar();
        assertThat(ASAAS.cobrancas.get(id).path("deleted").asBoolean()).isTrue();
        assertThat(s.situacaoDaMensalidade()).isEqualTo("ABERTA");
        String token = token(s);
        chamar(post("/api/v1/recebimento/conta/desconectar"), s.conta.admin, null).andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM conta_recebimento WHERE tenant_id = ? AND (chave_cifrada IS NOT NULL "
                + "OR webhook_token_hash IS NOT NULL)", Integer.class, s.conta.tenant)).isZero();
        aviso(s, token, "e1", "PAYMENT_RECEIVED", id).andExpect(status().isUnauthorized());
    }

    @Test
    void chaveRecusadaNoMeioDoCaminhoParaAFilaEAvisaUmaVez() throws Exception {
        Cena s = new Cena();
        ASAAS.chavesRecusadas.add(s.chave);
        chamar(post("/api/v1/cobrancas/mensalidade/" + s.mensalidade), s.conta.admin, null).andExpect(status().isCreated());
        worker.rodar();
        worker.rodar();
        assertThat(s.cobranca().path("status").asString()).isEqualTo("PENDENTE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notificacao WHERE tenant_id = ? AND titulo LIKE '%recusou a chave%'",
                Integer.class, s.conta.tenant)).isEqualTo(1);
        // Chave nova: a cobranca parada sai sozinha, mesmo com o horario arredondado um pouco para a frente.
        conectar(s.conta, s.chave.substring(0, s.chave.length() - 1) + "2").andExpect(status().isOk());
        jdbc.update("UPDATE cobranca SET proxima_tentativa_em = DATEADD(MILLISECOND, 500, SYSUTCDATETIME()) WHERE tenant_id = ?", s.conta.tenant);
        worker.rodar();
        assertThat(s.cobranca().path("status").asString()).isEqualTo("ABERTA");
    }

    @Test
    void multaEJurosTemTetoEVaoNaCobranca() throws Exception {
        Cena s = new Cena();
        chamar(put("/api/v1/recebimento/conta/opcoes"), s.conta.admin, "{\"multa\":2.5,\"juros\":1}").andExpect(status().isBadRequest());
        chamar(put("/api/v1/recebimento/conta/opcoes"), s.conta.admin, "{\"multa\":2,\"juros\":1.5}").andExpect(status().isBadRequest());
        chamar(put("/api/v1/recebimento/conta/opcoes"), s.conta.admin, "{\"multa\":2,\"juros\":1}").andExpect(status().isOk());
        ObjectNode c = ASAAS.cobrancas.get(s.emitida());
        assertThat(c.path("fine").path("value").asInt()).isEqualTo(2);
        assertThat(c.path("interest").path("value").asInt()).isEqualTo(1);
    }

    // ---------- emissao ----------

    @Test
    void mensalidadeVencidaSaiNaHoraComVencimentoHoje() throws Exception {
        Cena s = new Cena(YearMonth.from(Fuso.hoje()).minusMonths(1).toString());
        ObjectNode c = ASAAS.cobrancas.get(s.emitida());
        assertThat(c.path("dueDate").asString()).isEqualTo(Fuso.hoje().toString());
        assertThat(s.cobranca().path("vencimento").asString()).isEqualTo(Fuso.hoje().toString());
        // A mensalidade continua com o vencimento combinado.
        assertThat(corpo(chamar(get("/api/v1/mensalidades/" + s.mensalidade), s.conta.admin, null)).path("vencida").asBoolean()).isTrue();
    }

    @Test
    void noAmbienteDeTestesNenhumDadoRealDoClienteSai() throws Exception {
        Cena s = new Cena();
        String cliente = ASAAS.cobrancas.get(s.emitida()).path("customer").asString();
        String enviado = ASAAS.clientes.get(cliente).toString();
        assertThat(enviado).doesNotContain("Maria").doesNotContain(CPF).doesNotContain("maria@teste.com").contains("Cliente de teste");
        assertThat(ASAAS.clientes.get(cliente).path("notificationDisabled").asBoolean()).isTrue();
    }

    @Test
    void doisCliquesEUmaRespostaPerdidaNaoCobramEmDobro() throws Exception {
        Cena s = new Cena();
        int antes = ASAAS.criadas.get();
        String rota = "/api/v1/cobrancas/mensalidade/" + s.mensalidade;
        try (var pool = Executors.newFixedThreadPool(4)) {
            Callable<Integer> clique = () -> chamar(post(rota), s.conta.admin, null).andReturn().getResponse().getStatus();
            var r = pool.invokeAll(List.of(clique, clique, clique, clique));
            int criados = 0;
            for (var f : r) {
                assertThat(f.get()).isIn(201, 409);
                criados += f.get() == 201 ? 1 : 0;
            }
            assertThat(criados).isEqualTo(1);
        }
        ASAAS.perderResposta = true;
        worker.rodar();
        assertThat(s.cobranca().path("status").asString()).isEqualTo("PENDENTE");
        assertThat(s.cobranca().path("erro").asString()).contains("não respondeu");
        ASAAS.perderResposta = false;
        jdbc.update("UPDATE cobranca SET proxima_tentativa_em = SYSUTCDATETIME() WHERE tenant_id = ?", s.conta.tenant);
        worker.rodar();
        assertThat(s.cobranca().path("status").asString()).isEqualTo("ABERTA");
        assertThat(ASAAS.criadas.get() - antes).isEqualTo(1);
    }

    @Test
    void emissaoDoMesNaoRepeteEORecusadoPodeSerTentadoDeNovo() throws Exception {
        Cena s = new Cena();
        chamar(get("/api/v1/cobrancas/previa?mes=" + MES), s.conta.admin, null).andExpect(jsonPath("$.novas").value(1))
                .andExpect(jsonPath("$.total").value(150.0)).andExpect(jsonPath("$.ambiente").value("SANDBOX"));
        ASAAS.recusar = "O valor mínimo é R$ 5,00.";
        chamar(post("/api/v1/cobrancas/emitir?mes=" + MES), s.conta.admin, null).andExpect(jsonPath("$.emitidas").value(1));
        worker.rodar();
        assertThat(s.cobranca().path("status").asString()).isEqualTo("ERRO");
        assertThat(s.cobranca().path("erro").asString()).isEqualTo("O valor mínimo é R$ 5,00.");
        chamar(post("/api/v1/cobrancas/emitir?mes=" + MES), s.conta.admin, null).andExpect(jsonPath("$.emitidas").value(0));
        ASAAS.recusar = null;
        chamar(post("/api/v1/cobrancas/" + s.cobranca().path("id").asLong() + "/tentar-de-novo"), s.conta.admin, null).andExpect(status().isOk());
        worker.rodar();
        assertThat(s.cobranca().path("link").asString()).startsWith("https://sandbox.asaas.com/");
        chamar(get("/api/v1/cobrancas/" + s.cobranca().path("id").asLong() + "/pix"), s.conta.pessoa(Papel.FINANCEIRO), null)
                .andExpect(status().isOk()).andExpect(jsonPath("$.codigo").value("000201pix"));
    }

    // ---------- avisos e dinheiro ----------

    @Test
    void avisoSemTokenComTokenErradoOuDeOutraContaERecusado() throws Exception {
        Cena a = new Cena();
        Cena b = new Cena();
        String id = a.emitida();
        ASAAS.situacao(id, "RECEIVED", "PIX");
        for (String token : new String[] {null, "", "errado", token(b)}) {
            aviso(a, token, "e1", "PAYMENT_RECEIVED", id).andExpect(status().isUnauthorized());
        }
        mvc.perform(post("/api/v1/cobrancas/webhook/asaas/inexistente").header("asaas-access-token", "x")
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
        worker.rodar();
        assertThat(a.situacaoDaMensalidade()).isEqualTo("ABERTA");
        assertThat(a.conta.detalhes("ASAAS_AVISO_REJEITADO")).isNotEmpty().allMatch(d -> !d.contains("errado"));
        // B avisa, com o token dela, sobre a cobranca de A: nada acontece.
        b.avisar("PAYMENT_RECEIVED", id);
        assertThat(a.situacaoDaMensalidade()).isEqualTo("ABERTA");
        assertThat(b.pagamentos()).isEmpty();
    }

    @Test
    void avisoComCorpoQueNaoEJsonRecebe400ECampoDeTipoInesperadoEIgnorado() throws Exception {
        Cena s = new Cena();
        s.emitida();
        String token = token(s);
        String codigo = jdbc.queryForObject("SELECT codigo FROM conta_recebimento WHERE tenant_id = ?", String.class, s.conta.tenant);
        String rota = "/api/v1/cobrancas/webhook/asaas/" + codigo;
        mvc.perform(post(rota).header("asaas-access-token", token).contentType(MediaType.APPLICATION_JSON).content("{nao e json"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(rota).header("asaas-access-token", token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"id\":{\"x\":1},\"event\":[1],\"payment\":\"pay_1\"}")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cobranca_evento WHERE tenant_id = ?", Integer.class, s.conta.tenant)).isZero();
    }

    @Test
    void pixPagoDaBaixaUmaVezMesmoComAvisosRepetidosEForaDeOrdem() throws Exception {
        Cena s = new Cena();
        String id = s.emitida();
        ASAAS.situacao(id, "RECEIVED", "PIX");
        String token = token(s);
        aviso(s, token, "evt-1", "PAYMENT_RECEIVED", id).andExpect(status().isOk());
        aviso(s, token, "evt-1", "PAYMENT_RECEIVED", id).andExpect(status().isOk());
        aviso(s, token, "evt-2", "PAYMENT_CONFIRMED", id).andExpect(status().isOk());
        aviso(s, token, "evt-3", "PAYMENT_OVERDUE", id).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cobranca_evento WHERE tenant_id = ?", Integer.class, s.conta.tenant)).isEqualTo(3);
        worker.rodar();

        assertThat(s.situacaoDaMensalidade()).isEqualTo("PAGA");
        assertThat(s.pagamentos()).containsExactly("ASAAS CONFIRMADO");
        assertThat(s.resumo("recebido")).isEqualTo(150.0);
        assertThat(s.conta.detalhes("PAGAMENTO_ASAAS")).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM email_outbox WHERE tenant_id = ?", Integer.class, s.conta.tenant)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT criado_por FROM pagamento WHERE tenant_id = ?", Long.class, s.conta.tenant)).isNull();
    }

    @Test
    void cartaoAprovadoQuitaMasSoContaComoRecebidoQuandoODinheiroChega() throws Exception {
        Cena s = new Cena();
        String id = s.emitida();
        ASAAS.situacao(id, "CONFIRMED", "CREDIT_CARD");
        s.avisar("PAYMENT_CONFIRMED", id);
        assertThat(s.situacaoDaMensalidade()).isEqualTo("PAGA");
        assertThat(s.resumo("recebido")).isZero();
        assertThat(s.resumo("aLiberar")).isEqualTo(150.0);
        ASAAS.situacao(id, "RECEIVED", null);
        s.avisar("PAYMENT_RECEIVED", id);
        assertThat(s.resumo("recebido")).isEqualTo(150.0);
        assertThat(s.resumo("aLiberar")).isZero();
        assertThat(s.pagamentos()).containsExactly("ASAAS CONFIRMADO");
    }

    @Test
    void multaEJurosViramAjusteEValorDiferenteVaiParaConferencia() throws Exception {
        Cena s = new Cena();
        String id = s.emitida();
        ASAAS.cobrancas.get(id).put("value", 154.5).put("originalValue", 150);
        ASAAS.situacao(id, "RECEIVED", "BOLETO");
        s.avisar("PAYMENT_RECEIVED", id);
        assertThat(jdbc.queryForObject("SELECT ajuste FROM pagamento WHERE tenant_id = ?", Double.class, s.conta.tenant)).isEqualTo(4.5);

        Cena t = new Cena();
        String outra = t.emitida();
        ASAAS.cobrancas.get(outra).put("value", 90);
        ASAAS.situacao(outra, "RECEIVED", "PIX");
        t.avisar("PAYMENT_RECEIVED", outra);
        assertThat(t.situacaoDaMensalidade()).isEqualTo("ABERTA");
        assertThat(t.pagamentos()).containsExactly("ASAAS EM_CONFERENCIA");
        long pagamento = jdbc.queryForObject("SELECT id FROM pagamento WHERE tenant_id = ?", Long.class, t.conta.tenant);
        chamar(post("/api/v1/pagamentos/" + pagamento + "/rejeitar"), t.conta.admin, "{}").andExpect(status().isConflict());
        chamar(post("/api/v1/pagamentos/" + pagamento + "/confirmar"), t.conta.admin, "{\"mensalidadeId\":" + t.mensalidade
                + ",\"motivo\":\"desconto combinado\"}").andExpect(status().isOk());
        assertThat(t.situacaoDaMensalidade()).isEqualTo("PAGA");
    }

    @Test
    void semAvisoAConferenciaPeriodicaDescobreOPagamento() throws Exception {
        Cena s = new Cena();
        String id = s.emitida();
        ASAAS.situacao(id, "RECEIVED", "PIX");
        worker.rodar();
        assertThat(s.situacaoDaMensalidade()).isEqualTo("ABERTA"); // ainda nao e hora
        jdbc.update("UPDATE cobranca SET sincronizada_em = DATEADD(HOUR, -7, SYSUTCDATETIME()) WHERE tenant_id = ?", s.conta.tenant);
        worker.rodar();
        assertThat(s.situacaoDaMensalidade()).isEqualTo("PAGA");
    }

    @Test
    void asaasForaDoArNaoPerdeOAviso() throws Exception {
        Cena s = new Cena();
        String id = s.emitida();
        ASAAS.situacao(id, "RECEIVED", "PIX");
        ASAAS.foraDoAr = true;
        s.avisar("PAYMENT_RECEIVED", id);
        chamar(post("/api/v1/cobrancas/" + s.cobranca().path("id").asLong() + "/atualizar"), s.conta.admin, null)
                .andExpect(status().isServiceUnavailable());
        assertThat(s.situacaoDaMensalidade()).isEqualTo("ABERTA");
        ASAAS.foraDoAr = false;
        jdbc.update("UPDATE cobranca_evento SET proxima_tentativa_em = SYSUTCDATETIME() WHERE tenant_id = ?", s.conta.tenant);
        worker.rodar();
        assertThat(s.situacaoDaMensalidade()).isEqualTo("PAGA");
    }

    // ---------- encerrar ----------

    @Test
    void baixaManualTiraACobrancaDoAr() throws Exception {
        Cena s = new Cena();
        String id = s.emitida();
        chamar(post("/api/v1/pagamentos/baixa"), s.conta.admin, "{\"mensalidadeId\":" + s.mensalidade + "}").andExpect(status().isCreated());
        assertThat(s.cobranca().path("status").asString()).isEqualTo("ENCERRANDO");
        worker.rodar();
        assertThat(ASAAS.cobrancas.get(id).path("status").asString()).isEqualTo("RECEIVED_IN_CASH");
        assertThat(s.cobranca().path("status").asString()).isEqualTo("RECEBIDA_FORA");
        s.avisar("PAYMENT_RECEIVED", id);
        assertThat(s.pagamentos()).containsExactly("MANUAL CONFIRMADO");
    }

    @Test
    void pagamentoEmDobroVaiParaConferenciaEOEstornoNaoReabreAMensalidade() throws Exception {
        Cena s = new Cena();
        String id = s.emitida();
        // O cliente paga o Pix e, antes do aviso, alguem da baixa a mao.
        ASAAS.situacao(id, "RECEIVED", "PIX");
        chamar(post("/api/v1/pagamentos/baixa"), s.conta.admin, "{\"mensalidadeId\":" + s.mensalidade + "}").andExpect(status().isCreated());
        worker.rodar();
        assertThat(s.cobranca().path("status").asString()).isEqualTo("RECEBIDA");
        assertThat(s.pagamentos()).containsExactly("MANUAL CONFIRMADO", "ASAAS EM_CONFERENCIA");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notificacao WHERE tenant_id = ? AND mensagem LIKE '%em dobro%'",
                Integer.class, s.conta.tenant)).isEqualTo(1);
        s.estornar(s.conta.admin).andExpect(status().isOk());
        s.avisar("PAYMENT_REFUNDED", id);
        assertThat(s.pagamentos()).containsExactly("MANUAL CONFIRMADO", "ASAAS ESTORNADO");
        assertThat(s.situacaoDaMensalidade()).isEqualTo("PAGA");
    }

    @Test
    void cancelarAMensalidadeApagaACobrancaInclusiveAAindaNaoCriada() throws Exception {
        Cena s = new Cena();
        String id = s.emitida();
        chamar(post("/api/v1/mensalidades/" + s.mensalidade + "/cancelar"), s.conta.admin, "{\"motivo\":\"saiu\"}").andExpect(status().isOk());
        worker.rodar();
        assertThat(ASAAS.cobrancas.get(id).path("deleted").asBoolean()).isTrue();
        assertThat(s.cobranca().path("status").asString()).isEqualTo("CANCELADA");

        Cena t = new Cena();
        int antes = ASAAS.criadas.get();
        chamar(post("/api/v1/cobrancas/mensalidade/" + t.mensalidade), t.conta.admin, null).andExpect(status().isCreated());
        chamar(post("/api/v1/mensalidades/" + t.mensalidade + "/cancelar"), t.conta.admin, "{\"motivo\":\"saiu\"}").andExpect(status().isOk());
        worker.rodar();
        assertThat(t.cobranca().path("status").asString()).isEqualTo("CANCELADA");
        assertThat(ASAAS.criadas.get()).isEqualTo(antes);
    }

    // ---------- estorno e contestacao ----------

    @Test
    void estornoExigeAdminMotivoECodigoEReabreAMensalidade() throws Exception {
        Cena s = new Cena();
        String id = s.emitida();
        ASAAS.situacao(id, "RECEIVED", "PIX");
        s.avisar("PAYMENT_RECEIVED", id);
        String rota = "/api/v1/cobrancas/" + s.cobranca().path("id").asLong() + "/estornar";
        s.estornar(s.conta.pessoa(Papel.FINANCEIRO)).andExpect(status().isForbidden());
        chamar(post(rota), s.conta.admin, "{\"motivo\":\"\",\"codigo\":\"1\"}").andExpect(status().isBadRequest());
        chamar(post(rota), s.conta.admin, "{\"motivo\":\"x\",\"codigo\":\"000000\"}").andExpect(status().isBadRequest());
        assertThat(ASAAS.cobrancas.get(id).path("status").asString()).isEqualTo("RECEIVED");

        s.estornar(s.conta.admin).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ESTORNANDO"));
        s.estornar(s.conta.admin).andExpect(status().isConflict());
        s.avisar("PAYMENT_REFUNDED", id);
        assertThat(s.cobranca().path("status").asString()).isEqualTo("ESTORNADA");
        assertThat(s.situacaoDaMensalidade()).isEqualTo("ABERTA");
        assertThat(s.resumo("recebido")).isZero();
        assertThat(s.pagamentos()).containsExactly("ASAAS ESTORNADO");
        // Volta a dever: da para emitir outra.
        assertThat(s.emitida()).isNotEqualTo(id);
    }

    @Test
    void estornoRecusadoVoltaParaRecebidaEBoletoDevolveOLinkDoPagador() throws Exception {
        Cena s = new Cena();
        String id = s.emitida();
        ASAAS.situacao(id, "RECEIVED", "BOLETO");
        s.avisar("PAYMENT_RECEIVED", id);
        ASAAS.recusar = "Saldo insuficiente para o estorno.";
        s.estornar(s.conta.admin).andExpect(status().isConflict()).andExpect(jsonPath("$.message").value("Saldo insuficiente para o estorno."));
        assertThat(s.cobranca().path("status").asString()).isEqualTo("RECEBIDA");
        ASAAS.recusar = null;
        // No ambiente de testes nao vai contato real: quem testa preenche o cliente de teste no painel do Asaas.
        s.estornar(s.conta.admin).andExpect(status().isConflict()).andExpect(jsonPath("$.message", containsString("celular válido")));
        assertThat(s.cobranca().path("status").asText()).isEqualTo("RECEBIDA");
        ObjectNode pagador = ASAAS.clientes.get(ASAAS.cobrancas.get(id).path("customer").asText());
        assertThat(pagador.has("mobilePhone")).isFalse();
        pagador.put("mobilePhone", "11900000000").put("email", "teste@teste.com");
        s.estornar(s.conta.admin).andExpect(status().isOk()).andExpect(jsonPath("$.linkEstorno").value("https://sandbox.asaas.com/estorno/1"));
        // Enquanto o pagador nao informa a conta dele, nada muda.
        s.avisar("PAYMENT_UPDATED", id);
        assertThat(s.cobranca().path("status").asString()).isEqualTo("ESTORNANDO");
        assertThat(s.situacaoDaMensalidade()).isEqualTo("PAGA");
        ASAAS.cobrancas.get(id).putArray("refunds");
        s.avisar("PAYMENT_REFUND_DENIED", id);
        assertThat(s.cobranca().path("status").asString()).isEqualTo("RECEBIDA");
    }

    @Test
    void estornoDeBoletoNaContaRealEnviaCelularEEmailSoNessaHoraEAvisaQuandoFalta() throws Exception {
        Cena s = new Cena();
        String id = s.emitida();
        jdbc.update("UPDATE conta_recebimento SET ambiente = 'PRODUCAO' WHERE tenant_id = ?", s.conta.tenant);
        ASAAS.situacao(id, "RECEIVED", "BOLETO");
        s.avisar("PAYMENT_RECEIVED", id);
        ObjectNode pagador = ASAAS.clientes.get(ASAAS.cobrancas.get(id).path("customer").asText());

        // Telefone fixo e sem e-mail: avisa o que falta, sem chamar o Asaas e sem mudar a cobranca.
        jdbc.update("UPDATE cliente SET telefone = '(11) 3888-7777', email = NULL WHERE id = ?", s.cliente);
        s.estornar(s.conta.admin).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("um celular com DDD e o e-mail")));
        assertThat(s.cobranca().path("status").asText()).isEqualTo("RECEBIDA");
        assertThat(pagador.has("mobilePhone") || pagador.has("email")).isFalse();

        jdbc.update("UPDATE cliente SET telefone = '+55 (11) 98888-7777', email = 'maria@teste.com' WHERE id = ?", s.cliente);
        // Codigo errado: o contato nao sai.
        chamar(post("/api/v1/cobrancas/" + s.cobranca().path("id").asLong() + "/estornar"), s.conta.admin,
                "{\"motivo\":\"x\",\"codigo\":\"000000\"}").andExpect(status().isBadRequest());
        assertThat(pagador.has("mobilePhone")).isFalse();

        s.estornar(s.conta.admin).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ESTORNANDO"))
                .andExpect(jsonPath("$.linkEstorno").value("https://sandbox.asaas.com/estorno/1"));
        assertThat(pagador.path("mobilePhone").asText()).isEqualTo("11988887777");
        assertThat(pagador.path("email").asText()).isEqualTo("maria@teste.com");
        assertThat(pagador.path("notificationDisabled").asBoolean()).isTrue();
        // A auditoria diz que campos sairam, nunca o valor.
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM evento_auditoria WHERE tenant_id = ? AND detalhe LIKE '%enviados ao Asaas: telefone, email%'",
                Integer.class, s.conta.tenant)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM evento_auditoria WHERE tenant_id = ? AND (detalhe LIKE '%98888%' OR detalhe LIKE '%maria@%')",
                Integer.class, s.conta.tenant)).isZero();
    }

    @Test
    void contestacaoNoCartaoAvisaENaoMexeNoDinheiroAteOAsaasDecidir() throws Exception {
        Cena s = new Cena();
        String id = s.emitida();
        ASAAS.situacao(id, "RECEIVED", "CREDIT_CARD");
        s.avisar("PAYMENT_RECEIVED", id);
        ASAAS.situacao(id, "CHARGEBACK_REQUESTED", null);
        s.avisar("PAYMENT_CHARGEBACK_REQUESTED", id);
        assertThat(s.cobranca().path("status").asString()).isEqualTo("CONTESTADA");
        assertThat(s.pagamentos()).containsExactly("ASAAS CONFIRMADO");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notificacao WHERE tenant_id = ? AND titulo LIKE 'Pagamento contestado%'",
                Integer.class, s.conta.tenant)).isEqualTo(1);
    }

    // ---------- isolamento ----------

    @Test
    void outraContaEOperadorNaoAlcancamACobranca() throws Exception {
        Cena a = new Cena();
        a.emitida();
        long id = a.cobranca().path("id").asLong();
        Conta b = new Conta();
        ligarMfa(b);
        chamar(get("/api/v1/cobrancas/mensalidade/" + a.mensalidade), b.admin, null).andExpect(status().isNotFound());
        chamar(post("/api/v1/cobrancas/mensalidade/" + a.mensalidade), b.admin, null).andExpect(status().is4xxClientError());
        for (String acao : List.of("atualizar", "cancelar")) {
            chamar(post("/api/v1/cobrancas/" + id + "/" + acao), b.admin, null).andExpect(status().isNotFound());
        }
        chamar(get("/api/v1/cobrancas/" + id + "/pix"), b.admin, null).andExpect(status().isNotFound());
        chamar(post("/api/v1/cobrancas/" + id + "/estornar"), b.admin, "{\"motivo\":\"x\",\"codigo\":\"" + codigo(b) + "\"}")
                .andExpect(status().isNotFound());
        chamar(get("/api/v1/recebimento/conta"), b.admin, null).andExpect(status().isOk()).andExpect(jsonPath("$.conta").doesNotExist());
        String operador = a.conta.pessoa(Papel.USER);
        chamar(get("/api/v1/cobrancas/mensalidade/" + a.mensalidade), operador, null).andExpect(status().isForbidden());
        chamar(post("/api/v1/cobrancas/emitir"), a.conta.pessoa(Papel.FINANCEIRO), null).andExpect(status().isForbidden());
    }
}
