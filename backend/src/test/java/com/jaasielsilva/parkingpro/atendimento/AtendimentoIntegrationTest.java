package com.jaasielsilva.parkingpro.atendimento;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.jaasielsilva.parkingpro.IntegrationTestBase;
import com.jaasielsilva.parkingpro.atendimento.canal.MetaClient;
import com.jaasielsilva.parkingpro.atendimento.canal.WahaClient;
import com.jaasielsilva.parkingpro.cliente.Cliente;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.empresa.Empresa;
import com.jaasielsilva.parkingpro.empresa.EmpresaRepository;
import com.jaasielsilva.parkingpro.mail.AccountMailer;
import com.jaasielsilva.parkingpro.tenant.TenantContext;
import com.jaasielsilva.parkingpro.user.Papel;
import com.jaasielsilva.parkingpro.user.Usuario;
import com.jaasielsilva.parkingpro.user.UsuarioRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Atendimento ponta a ponta contra SQL Server real: webhook publico, bot, outbox, permissoes e isolamento entre dois tenants. */
@SpringBootTest
@AutoConfigureMockMvc
class AtendimentoIntegrationTest extends IntegrationTestBase {

    private static final String SENHA = "senha-forte-123";
    private static final String TEL = "5511988887777";
    private static final String SEGREDO_META = "segredo-de-teste"; // application-test.yml

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UsuarioRepository usuarios;
    @Autowired PasswordEncoder encoder;
    @Autowired EmpresaRepository empresas;
    @Autowired ClienteRepository clientes;
    @Autowired FilaEnvio fila;
    @MockitoBean AccountMailer mailer;
    @MockitoBean WahaClient waha;
    @MockitoBean MetaClient meta;

    /** Um escritorio: tenant, e-mail do administrador e o access token dele. */
    record Conta(long tenantId, String email, String token) {
    }

    @BeforeEach
    void provedoresDeMentira() {
        when(waha.disponivel()).thenReturn(true);
        when(waha.enviarTexto(any(), any(), any())).thenReturn(true);
        when(meta.disponivel()).thenReturn(true);
        when(meta.enviarTexto(any(), any(), any())).thenReturn(true);
    }

    /**
     * O envio roda em outra thread. Se ela usar o simulador enquanto o proximo teste o configura, o Mockito perde a configuracao:
     * por isso a fila esvazia antes de o teste terminar.
     */
    @AfterEach
    void esperarAFila() throws Exception {
        fila.processar(Instant.now());
        for (int i = 0; i < 200 && emEnvio() > 0; i++) {
            Thread.sleep(50);
        }
        assertThat(emEnvio()).as("mensagens ainda em envio").isZero();
    }

    private int emEnvio() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM atendimento_envio WHERE status = 'ENVIANDO'", Integer.class);
    }

    // ---------- helpers ----------

    private Conta novaConta() throws Exception {
        String email = "u" + UUID.randomUUID().toString().substring(0, 8) + "@teste.com";
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("nome", "Teste", "organizacao", "Org Teste", "email", email, "senha", SENHA))))
                .andExpect(status().isAccepted());
        ArgumentCaptor<String> verificacao = ArgumentCaptor.forClass(String.class);
        verify(mailer).sendVerification(eq(email), any(), verificacao.capture());
        mvc.perform(post("/api/v1/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("token", verificacao.getValue())))).andExpect(status().isOk());
        long tenant = jdbc.queryForObject("SELECT tenant_id FROM usuario WHERE email = ?", Long.class, email);
        return new Conta(tenant, email, login(email));
    }

    private String login(String email) throws Exception {
        String corpo = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "senha", SENHA))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(corpo).path("accessToken").asString();
    }

    private ResultActions configurar(Conta c, String canal, String instancia, boolean ativo, String numerosTeste) throws Exception {
        Map<String, Object> corpo = new java.util.HashMap<>(Map.of("canal", canal, "instancia", instancia, "ativo", ativo));
        if (numerosTeste != null) {
            corpo.put("numerosTeste", numerosTeste);
        }
        return mvc.perform(put("/api/v1/atendimento/config").header("Authorization", "Bearer " + c.token())
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(corpo)));
    }

    private String gerarToken(Conta c) throws Exception {
        String corpo = mvc.perform(post("/api/v1/atendimento/config/token").header("Authorization", "Bearer " + c.token()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(corpo).path("token").asString();
    }

    /** Escritorio com WAHA ativo e token do webhook ja gerado. */
    private String wahaAtivo(Conta c, String numerosTeste) throws Exception {
        configurar(c, "waha", "sessao-" + c.tenantId(), true, numerosTeste).andExpect(status().isOk());
        return gerarToken(c);
    }

    private ResultActions wahaMensagem(String token, String id, String de, String texto) throws Exception {
        String corpo = json.writeValueAsString(Map.of("event", "message", "payload",
                Map.of("id", id, "from", de + "@c.us", "fromMe", false, "body", texto)));
        var req = post("/api/v1/atendimento/webhook/waha").contentType(MediaType.APPLICATION_JSON).content(corpo);
        if (token != null) {
            req = req.header("X-Webhook-Token", token);
        }
        return mvc.perform(req);
    }

    private static String assinar(String corpo, String segredo) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(segredo.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(corpo.getBytes(StandardCharsets.UTF_8)));
    }

    private static String corpoMeta(String numero, String de, String id, String texto) {
        return """
                {"object":"whatsapp_business_account","entry":[{"changes":[{"field":"messages","value":{
                  "metadata":{"phone_number_id":"%s"},
                  "messages":[{"from":"%s","id":"%s","type":"text","text":{"body":"%s"}}]}}]}]}
                """.formatted(numero, de, id, texto);
    }

    private ResultActions metaMensagem(String corpo, String assinatura) throws Exception {
        var req = post("/api/v1/atendimento/webhook/meta").contentType(MediaType.APPLICATION_JSON).content(corpo);
        if (assinatura != null) {
            req = req.header("X-Hub-Signature-256", assinatura);
        }
        return mvc.perform(req);
    }

    private int mensagens(Conta c, String direcao) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM atendimento_mensagem WHERE tenant_id = ? AND direcao = ?",
                Integer.class, c.tenantId(), direcao);
    }

    private int rejeicoes() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM evento_auditoria WHERE tipo = 'ATENDIMENTO_WEBHOOK_REJEITADO'", Integer.class);
    }

    private JsonNode pedidos(Conta c) throws Exception {
        String corpo = mvc.perform(get("/api/v1/atendimento/pedidos").header("Authorization", "Bearer " + c.token()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(corpo);
    }

    // ---------- fluxo do bot ----------

    @Test
    void fluxoCompletoPeloWebhookGravaRespondeEnviaEAbrePedido() throws Exception {
        Conta a = novaConta();
        Conta b = novaConta();
        String tokenA = wahaAtivo(a, null);
        wahaAtivo(b, null);

        wahaMensagem(tokenA, "m1", TEL, "oi").andExpect(status().isOk());
        assertThat(mensagens(a, "ENTRADA")).isEqualTo(1);
        assertThat(mensagens(a, "SAIDA")).isEqualTo(1);
        // A resposta sai pelo canal escolhido, na sessao do proprio escritorio.
        verify(waha, timeout(5000)).enviarTexto(eq("sessao-" + a.tenantId()), eq(TEL), contains("assistente virtual"));
        await().atMost(java.time.Duration.ofSeconds(5)).untilAsserted(() -> assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM atendimento_envio WHERE tenant_id = ? AND status = 'ENVIADO'", Integer.class, a.tenantId()))
                .isEqualTo(1));

        wahaMensagem(tokenA, "m2", TEL, "1").andExpect(status().isOk());
        wahaMensagem(tokenA, "m3", TEL, "Preciso de ajuda com a minha vaga").andExpect(status().isOk());

        JsonNode lista = pedidos(a);
        assertThat(lista.path("total").asInt()).isEqualTo(1);
        assertThat(lista.path("itens").get(0).path("motivo").asString()).isEqualTo("Preciso de ajuda com a minha vaga");
        assertThat(lista.path("itens").get(0).path("status").asString()).isEqualTo("NOVO");

        // O provedor reenvia o webhook: nada e processado duas vezes.
        wahaMensagem(tokenA, "m3", TEL, "Preciso de ajuda com a minha vaga").andExpect(status().isOk());
        assertThat(mensagens(a, "ENTRADA")).isEqualTo(3);
        assertThat(pedidos(a).path("total").asInt()).isEqualTo(1);

        // Isolamento: o outro escritorio nao tem conversa, mensagem nem pedido.
        assertThat(mensagens(b, "ENTRADA")).isZero();
        assertThat(pedidos(b).path("total").asInt()).isZero();
    }

    @Test
    void pedidoDeUmEscritorioNaoPodeSerAlteradoPorOutro() throws Exception {
        Conta a = novaConta();
        Conta b = novaConta();
        String tokenA = wahaAtivo(a, null);
        wahaMensagem(tokenA, "p1", TEL, "oi");
        wahaMensagem(tokenA, "p2", TEL, "1");
        wahaMensagem(tokenA, "p3", TEL, "Quero cancelar o contrato");
        long id = pedidos(a).path("itens").get(0).path("id").asLong();
        String corpo = json.writeValueAsString(Map.of("status", "RESOLVIDO", "observacao", "ligamos"));

        mvc.perform(patch("/api/v1/atendimento/pedidos/" + id).header("Authorization", "Bearer " + b.token())
                .contentType(MediaType.APPLICATION_JSON).content(corpo)).andExpect(status().isNotFound());
        assertThat(pedidos(a).path("itens").get(0).path("status").asString()).isEqualTo("NOVO");

        mvc.perform(patch("/api/v1/atendimento/pedidos/" + id).header("Authorization", "Bearer " + a.token())
                        .contentType(MediaType.APPLICATION_JSON).content(corpo))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("RESOLVIDO"));
    }

    @Test
    void clienteEReconhecidoPeloTelefoneSoDentroDoProprioEscritorio() throws Exception {
        Conta a = novaConta();
        Conta b = novaConta();
        String tokenA = wahaAtivo(a, null);
        // O cliente com este telefone (cadastrado com mascara) existe so no escritorio B.
        TenantContext.set(b.tenantId());
        try {
            Long empresa = empresas.save(new Empresa("Garagem B", null)).getId();
            clientes.save(new Cliente(empresa, "Beatriz Souza", "52998224725", null, "(11) 98888-7777", new BigDecimal("150.00"), 5));
        } finally {
            TenantContext.clear();
        }
        wahaMensagem(tokenA, "c1", TEL, "oi").andExpect(status().isOk());
        assertThat(ultimaResposta(a)).startsWith("Ola!").doesNotContain("Beatriz");

        // No escritorio B o mesmo telefone e reconhecido, pelo primeiro nome apenas.
        String tokenB = wahaAtivo(b, null);
        wahaMensagem(tokenB, "c2", TEL, "oi").andExpect(status().isOk());
        assertThat(ultimaResposta(b)).startsWith("Ola, Beatriz!").doesNotContain("Souza").doesNotContain("52998224725");
    }

    private String ultimaResposta(Conta c) {
        return jdbc.queryForObject("SELECT TOP 1 conteudo FROM atendimento_mensagem WHERE tenant_id = ? AND direcao = 'SAIDA' "
                + "ORDER BY id DESC", String.class, c.tenantId());
    }

    @Test
    void modoDeTesteSoAtendeOsNumerosListados() throws Exception {
        Conta a = novaConta();
        String token = wahaAtivo(a, "(11) 97777-6666");

        wahaMensagem(token, "t1", TEL, "oi").andExpect(status().isOk());
        assertThat(mensagens(a, "ENTRADA")).isZero();

        wahaMensagem(token, "t2", "5511977776666", "oi").andExpect(status().isOk());
        assertThat(mensagens(a, "ENTRADA")).isEqualTo(1);
        assertThat(mensagens(a, "SAIDA")).isEqualTo(1);
    }

    @Test
    void botDesligadoGuardaAMensagemMasNaoResponde() throws Exception {
        Conta a = novaConta();
        String token = wahaAtivo(a, null);
        configurar(a, "waha", "sessao-" + a.tenantId(), false, null).andExpect(status().isOk());

        wahaMensagem(token, "d1", TEL, "oi").andExpect(status().isOk());

        assertThat(mensagens(a, "ENTRADA")).isEqualTo(1);
        assertThat(mensagens(a, "SAIDA")).isZero();
    }

    // ---------- autenticacao do webhook ----------

    @Test
    void webhookDoWahaRecusaTokenAusenteInvalidoOuRevogado() throws Exception {
        Conta a = novaConta();
        String antigo = wahaAtivo(a, null);
        int antes = rejeicoes();

        wahaMensagem(null, "w1", TEL, "oi").andExpect(status().isUnauthorized());
        wahaMensagem("token-que-nao-existe", "w2", TEL, "oi").andExpect(status().isUnauthorized());
        assertThat(rejeicoes()).isEqualTo(antes + 2);
        assertThat(mensagens(a, "ENTRADA")).isZero();

        // Gerar outro token revoga o anterior.
        String novo = gerarToken(a);
        wahaMensagem(antigo, "w3", TEL, "oi").andExpect(status().isUnauthorized());
        wahaMensagem(novo, "w4", TEL, "oi").andExpect(status().isOk());
        assertThat(mensagens(a, "ENTRADA")).isEqualTo(1);
    }

    @Test
    void tokenDoWahaNaoServeNoWebhookDaMeta() throws Exception {
        Conta a = novaConta();
        String token = wahaAtivo(a, null);
        mvc.perform(post("/api/v1/atendimento/webhook/meta").header("X-Webhook-Token", token)
                .contentType(MediaType.APPLICATION_JSON).content(corpoMeta("1", TEL, "x1", "oi"))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/atendimento/webhook/inexistente").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void metaExigeAssinaturaERoteiaPeloNumeroQueRecebeu() throws Exception {
        Conta a = novaConta();
        Conta b = novaConta();
        String numeroA = String.valueOf(ThreadLocalRandom.current().nextLong(100_000_000_000L, 999_999_999_999L));
        String numeroB = String.valueOf(ThreadLocalRandom.current().nextLong(100_000_000_000L, 999_999_999_999L));
        configurar(a, "meta", numeroA, true, null).andExpect(status().isOk());
        configurar(b, "meta", numeroB, true, null).andExpect(status().isOk());
        String corpo = corpoMeta(numeroA, TEL, "wamid.1", "oi");
        int antes = rejeicoes();

        metaMensagem(corpo, null).andExpect(status().isUnauthorized());
        metaMensagem(corpo, assinar(corpo, "segredo-errado")).andExpect(status().isUnauthorized());
        assertThat(rejeicoes()).isEqualTo(antes + 2);
        assertThat(mensagens(a, "ENTRADA")).isZero();

        metaMensagem(corpo, assinar(corpo, SEGREDO_META)).andExpect(status().isOk());
        assertThat(mensagens(a, "ENTRADA")).isEqualTo(1);
        assertThat(mensagens(a, "SAIDA")).isEqualTo(1);
        assertThat(mensagens(b, "ENTRADA")).isZero();
        verify(meta, timeout(5000)).enviarTexto(eq(numeroA), eq(TEL), contains("assistente virtual"));

        // Numero que nao pertence a nenhum escritorio: aceito (a Meta nao deve reenviar), mas nada e gravado.
        String desconhecido = corpoMeta("555555555", TEL, "wamid.2", "oi");
        metaMensagem(desconhecido, assinar(desconhecido, SEGREDO_META)).andExpect(status().isOk());
        assertThat(mensagens(a, "ENTRADA")).isEqualTo(1);
    }

    @Test
    void corpoQueNaoEJsonRecebe400ENao500() throws Exception {
        String corpo = "{isto nao e json";
        metaMensagem(corpo, assinar(corpo, "segredo-de-teste")).andExpect(status().isBadRequest());
    }

    @Test
    void metaVerificacaoDoWebhook() throws Exception {
        mvc.perform(get("/api/v1/atendimento/webhook/meta").param("hub.mode", "subscribe")
                        .param("hub.verify_token", "verifica-teste").param("hub.challenge", "desafio123"))
                .andExpect(status().isOk()).andExpect(content().string("desafio123"));
        mvc.perform(get("/api/v1/atendimento/webhook/meta").param("hub.mode", "subscribe")
                        .param("hub.verify_token", "errado").param("hub.challenge", "desafio123"))
                .andExpect(status().isForbidden());
    }

    // ---------- configuracao ----------

    @Test
    void configuracaoExigeLoginEPapelAdmin() throws Exception {
        Conta a = novaConta();
        mvc.perform(get("/api/v1/atendimento/config")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/atendimento/pedidos")).andExpect(status().isUnauthorized());

        String email = "op" + UUID.randomUUID().toString().substring(0, 8) + "@teste.com";
        Usuario operador = new Usuario(a.tenantId(), "Operador", email, encoder.encode(SENHA), Papel.USER);
        operador.marcarEmailVerificado();
        usuarios.save(operador);
        String token = login(email);

        mvc.perform(get("/api/v1/atendimento/config").header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
        mvc.perform(put("/api/v1/atendimento/config").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"canal\":\"waha\",\"instancia\":\"x\",\"ativo\":true}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/atendimento/config/token").header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
        // A equipe (USER) trabalha os pedidos normalmente.
        mvc.perform(get("/api/v1/atendimento/pedidos").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
    }

    @Test
    void configuracaoRecusaEntradaInvalida() throws Exception {
        Conta a = novaConta();
        configurar(a, "canal-que-nao-existe", "x", false, null).andExpect(status().isBadRequest());
        configurar(a, "meta", "nao-e-numero", false, null).andExpect(status().isBadRequest());
        configurar(a, "waha", "sessao com espaco", false, null).andExpect(status().isBadRequest());
        configurar(a, "waha", "ok", false, "123").andExpect(status().isBadRequest());
        configurar(a, "waha", "ok", false, null).andExpect(status().isOk());
    }

    @Test
    void doisEscritoriosNaoPodemUsarOMesmoNumeroDaMeta() throws Exception {
        Conta a = novaConta();
        Conta b = novaConta();
        String numero = String.valueOf(ThreadLocalRandom.current().nextLong(100_000_000_000L, 999_999_999_999L));
        configurar(a, "meta", numero, true, null).andExpect(status().isOk());
        configurar(b, "meta", numero, true, null).andExpect(status().isConflict());
    }

    @Test
    void canalDaMetaNaoUsaTokenDeWebhook() throws Exception {
        Conta a = novaConta();
        configurar(a, "meta", "123456789012", false, null).andExpect(status().isOk());
        mvc.perform(post("/api/v1/atendimento/config/token").header("Authorization", "Bearer " + a.token()))
                .andExpect(status().isBadRequest());
    }

    // ---------- conexao do numero (QR code) pela tela ----------

    private ResultActions conexao(Conta c, String metodo, String caminho) throws Exception {
        var req = "GET".equals(metodo) ? get("/api/v1/atendimento/config/conexao" + caminho)
                : post("/api/v1/atendimento/config/conexao" + caminho);
        return mvc.perform(req.header("Authorization", "Bearer " + c.token()));
    }

    @Test
    void conectarCriaASessaoComUmTokenQueValeNoWebhookEMostraOQr() throws Exception {
        Conta a = novaConta();
        String sessao = "sessao-" + a.tenantId();
        configurar(a, "waha", sessao, false, null).andExpect(status().isOk());

        when(waha.sessao(sessao)).thenReturn(java.util.Optional.empty());
        conexao(a, "GET", "").andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("SEM_SESSAO"));

        conexao(a, "POST", "/conectar").andExpect(status().isOk());
        ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(waha).criarSessao(eq(sessao), contains("/api/v1/atendimento/webhook/waha"), token.capture());
        // O token entregue ao WAHA e o que o webhook aceita, e a tela passa a mostrar "token configurado".
        wahaMensagem(token.getValue(), "wamid.c1", "5511999990001", "oi").andExpect(status().isOk());
        mvc.perform(get("/api/v1/atendimento/config").header("Authorization", "Bearer " + a.token()))
                .andExpect(jsonPath("$.tokenConfigurado").value(true));

        when(waha.sessao(sessao)).thenReturn(java.util.Optional.of(new WahaClient.Sessao("SCAN_QR_CODE", null, sessao)));
        when(waha.qr(sessao)).thenReturn(java.util.Optional.of(new WahaClient.Qr("image/png", "QUJD")));
        conexao(a, "GET", "").andExpect(jsonPath("$.estado").value("AGUARDANDO_QR"));
        conexao(a, "GET", "/qr").andExpect(status().isOk()).andExpect(jsonPath("$.imagem").value("data:image/png;base64,QUJD"));

        when(waha.sessao(sessao)).thenReturn(java.util.Optional.of(new WahaClient.Sessao("WORKING", "5511958684903", sessao)));
        conexao(a, "GET", "").andExpect(jsonPath("$.estado").value("CONECTADO")).andExpect(jsonPath("$.numero").value("5511958684903"));
    }

    @Test
    void naoConectaDeNovoQuemJaEstaConectadoEDesconectarRemoveSoASessaoDoProprioEscritorio() throws Exception {
        Conta a = novaConta();
        Conta b = novaConta();
        String sa = "sessao-" + a.tenantId();
        String sb = "sessao-" + b.tenantId();
        configurar(a, "waha", sa, false, null).andExpect(status().isOk());
        configurar(b, "waha", sb, false, null).andExpect(status().isOk());

        when(waha.sessao(sa)).thenReturn(java.util.Optional.of(new WahaClient.Sessao("WORKING", "5511958684903", sa)));
        conexao(a, "POST", "/conectar").andExpect(status().isConflict());
        verify(waha, org.mockito.Mockito.never()).criarSessao(any(), any(), any());

        when(waha.sessao(sb)).thenReturn(java.util.Optional.empty());
        conexao(b, "POST", "/desconectar").andExpect(status().isOk());
        verify(waha).removerSessao(sb);
        verify(waha, org.mockito.Mockito.never()).removerSessao(sa);
    }

    @Test
    void conexaoExigeAdminESoValeParaOCanalWaha() throws Exception {
        Conta a = novaConta();
        mvc.perform(get("/api/v1/atendimento/config/conexao")).andExpect(status().isUnauthorized());

        String email = "op" + UUID.randomUUID().toString().substring(0, 8) + "@teste.com";
        Usuario operador = new Usuario(a.tenantId(), "Operador", email, encoder.encode(SENHA), Papel.USER);
        operador.marcarEmailVerificado();
        usuarios.save(operador);
        Conta op = new Conta(a.tenantId(), email, login(email));
        conexao(op, "GET", "").andExpect(status().isForbidden());
        conexao(op, "GET", "/qr").andExpect(status().isForbidden());
        conexao(op, "POST", "/conectar").andExpect(status().isForbidden());
        conexao(op, "POST", "/desconectar").andExpect(status().isForbidden());

        // Sem canal WAHA salvo (aqui: Meta), nao ha o que conectar.
        String numeroMeta = String.valueOf(ThreadLocalRandom.current().nextLong(100_000_000_000L, 999_999_999_999L));
        configurar(a, "meta", numeroMeta, false, null).andExpect(status().isOk());
        conexao(a, "GET", "").andExpect(jsonPath("$.estado").value("NAO_APLICAVEL"));
        conexao(a, "POST", "/conectar").andExpect(status().isBadRequest());
        conexao(a, "GET", "/qr").andExpect(status().isBadRequest());
        verify(waha, org.mockito.Mockito.never()).criarSessao(any(), any(), any());
    }

    @Test
    void wahaForaDoArNaoQuebraATela() throws Exception {
        Conta a = novaConta();
        String sessao = "sessao-" + a.tenantId();
        configurar(a, "waha", sessao, false, null).andExpect(status().isOk());
        when(waha.sessao(sessao)).thenThrow(new WahaClient.Falha("fora"));
        conexao(a, "GET", "").andExpect(status().isOk()).andExpect(jsonPath("$.estado").value("INDISPONIVEL"));
        conexao(a, "POST", "/conectar").andExpect(status().isBadGateway());
        when(waha.qr(sessao)).thenReturn(java.util.Optional.empty());
        conexao(a, "GET", "/qr").andExpect(status().isConflict());
    }
}
