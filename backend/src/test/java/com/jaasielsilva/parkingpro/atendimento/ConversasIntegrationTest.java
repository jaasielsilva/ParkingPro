package com.jaasielsilva.parkingpro.atendimento;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.jaasielsilva.parkingpro.IntegrationTestBase;
import com.jaasielsilva.parkingpro.atendimento.canal.MetaClient;
import com.jaasielsilva.parkingpro.atendimento.canal.WahaClient;
import com.jaasielsilva.parkingpro.mail.AccountMailer;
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

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Caixa de conversas ponta a ponta (SQL Server real): lista, assumir, responder, finalizar, permissoes e isolamento. */
@SpringBootTest
@AutoConfigureMockMvc
class ConversasIntegrationTest extends IntegrationTestBase {

    private static final String SENHA = "senha-forte-123";
    private static final String TEL = "5511988887777";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UsuarioRepository usuarios;
    @Autowired PasswordEncoder encoder;
    @Autowired FilaEnvio fila;
    @MockitoBean AccountMailer mailer;
    @MockitoBean WahaClient waha;
    @MockitoBean MetaClient meta;

    record Conta(long tenantId, String email, String token, String webhookToken) {
    }

    @BeforeEach
    void provedoresDeMentira() {
        when(waha.disponivel()).thenReturn(true);
        when(waha.enviarTexto(any(), any(), any())).thenReturn(true);
        when(meta.disponivel()).thenReturn(false);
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

    /** Escritorio novo com o WAHA ativo e o token do webhook gerado. */
    private Conta novaConta() throws Exception {
        String email = "c" + UUID.randomUUID().toString().substring(0, 8) + "@teste.com";
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("nome", "Dona Ana", "organizacao", "Org", "email", email, "senha", SENHA))))
                .andExpect(status().isAccepted());
        ArgumentCaptor<String> verificacao = ArgumentCaptor.forClass(String.class);
        verify(mailer).sendVerification(eq(email), any(), verificacao.capture());
        mvc.perform(post("/api/v1/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("token", verificacao.getValue())))).andExpect(status().isOk());
        long tenant = jdbc.queryForObject("SELECT tenant_id FROM usuario WHERE email = ?", Long.class, email);
        String token = login(email);
        mvc.perform(put("/api/v1/atendimento/config").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"canal\":\"waha\",\"instancia\":\"s" + tenant + "\",\"ativo\":true}")).andExpect(status().isOk());
        String corpo = mvc.perform(post("/api/v1/atendimento/config/token").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return new Conta(tenant, email, token, json.readTree(corpo).path("token").asString());
    }

    private String login(String email) throws Exception {
        String corpo = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", email, "senha", SENHA))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(corpo).path("accessToken").asString();
    }

    /** Colega do mesmo escritorio (papel USER). */
    private String colega(Conta c) throws Exception {
        String email = "colega" + UUID.randomUUID().toString().substring(0, 8) + "@teste.com";
        Usuario u = new Usuario(c.tenantId(), "Colega Beto", email, encoder.encode(SENHA), Papel.USER);
        u.marcarEmailVerificado();
        usuarios.save(u);
        return login(email);
    }

    private void contatoDiz(Conta c, String texto) throws Exception {
        String corpo = json.writeValueAsString(Map.of("event", "message", "payload",
                Map.of("id", "m" + UUID.randomUUID(), "from", TEL + "@c.us", "fromMe", false, "body", texto)));
        mvc.perform(post("/api/v1/atendimento/webhook/waha").header("X-Webhook-Token", c.webhookToken())
                .contentType(MediaType.APPLICATION_JSON).content(corpo)).andExpect(status().isOk());
    }

    private ResultActions api(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder req, String token) throws Exception {
        return mvc.perform(req.header("Authorization", "Bearer " + token));
    }

    private JsonNode lista(String token, String query) throws Exception {
        String corpo = api(get("/api/v1/atendimento/conversas" + query), token).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(corpo);
    }

    private long primeiraConversa(Conta c) throws Exception {
        return lista(c.token(), "").path("itens").get(0).path("id").asLong();
    }

    private JsonNode mensagens(Conta c, long id) throws Exception {
        return json.readTree(api(get("/api/v1/atendimento/conversas/" + id + "/mensagens"), c.token())
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private int saidas(Conta c, String origem) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM atendimento_mensagem WHERE tenant_id = ? AND direcao = 'SAIDA' AND origem = ?",
                Integer.class, c.tenantId(), origem);
    }

    private ResultActions enviar(long id, String token, String texto) throws Exception {
        return api(post("/api/v1/atendimento/conversas/" + id + "/mensagens").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("texto", texto))), token);
    }

    // ---------- testes ----------

    @Test
    void conversaPassaDoAssistenteParaOAtendenteEVoltaAoFinalizar() throws Exception {
        Conta a = novaConta();
        contatoDiz(a, "oi");

        JsonNode l = lista(a.token(), "");
        assertThat(l.path("itens")).hasSize(1);
        JsonNode item = l.path("itens").get(0);
        assertThat(item.path("situacao").asString()).isEqualTo("ASSISTENTE");
        assertThat(item.path("naoLidas").asInt()).isEqualTo(1);
        assertThat(item.path("telefone").asString()).isEqualTo(TEL);
        assertThat(item.path("previa").asString()).contains("assistente virtual"); // ultima mensagem = resposta do bot
        assertThat(l.path("contagens").path("todas").asInt()).isEqualTo(1);
        assertThat(l.path("contagens").path("naoLidas").asInt()).isEqualTo(1);
        long id = item.path("id").asLong();

        JsonNode msgs = mensagens(a, id);
        assertThat(msgs).hasSize(2);
        assertThat(msgs.get(0).path("origem").asString()).isEqualTo("CONTATO");
        assertThat(msgs.get(1).path("origem").asString()).isEqualTo("BOT");

        api(post("/api/v1/atendimento/conversas/" + id + "/lida"), a.token()).andExpect(status().isNoContent());
        assertThat(lista(a.token(), "?filtro=NAO_LIDAS").path("itens")).isEmpty();

        // Assumir: o assistente se cala.
        api(post("/api/v1/atendimento/conversas/" + id + "/assumir"), a.token()).andExpect(status().isOk());
        assertThat(lista(a.token(), "?filtro=EM_ATENDIMENTO").path("itens").get(0).path("atendenteNome").asString()).isEqualTo("Dona Ana");
        int botAntes = saidas(a, "BOT");
        contatoDiz(a, "tem vaga hoje?");
        assertThat(saidas(a, "BOT")).isEqualTo(botAntes);
        assertThat(lista(a.token(), "?filtro=NAO_LIDAS").path("itens")).hasSize(1);

        // Responder sai pelo WhatsApp.
        api(post("/api/v1/atendimento/conversas/" + id + "/mensagens").contentType(MediaType.APPLICATION_JSON)
                .content("{\"texto\":\"  Temos vaga sim!  \"}"), a.token()).andExpect(status().isCreated());
        verify(waha, timeout(10000)).enviarTexto(any(), eq(TEL), eq("Temos vaga sim!"));
        assertThat(saidas(a, "ATENDENTE")).isEqualTo(1);

        // Finalizar avisa o contato e fecha.
        api(post("/api/v1/atendimento/conversas/" + id + "/finalizar"), a.token()).andExpect(status().isOk());
        verify(waha, timeout(10000)).enviarTexto(any(), eq(TEL), eq(ConversaService.ENCERRAMENTO));
        assertThat(lista(a.token(), "?filtro=FINALIZADAS").path("itens")).hasSize(1);
        assertThat(lista(a.token(), "?filtro=EM_ATENDIMENTO").path("itens")).isEmpty();
        api(post("/api/v1/atendimento/conversas/" + id + "/assumir"), a.token()).andExpect(status().isConflict());
        enviar(id, a.token(), "x").andExpect(status().isConflict());

        // O contato escreve de novo: volta para o assistente.
        contatoDiz(a, "oi");
        assertThat(lista(a.token(), "").path("itens").get(0).path("situacao").asString()).isEqualTo("ASSISTENTE");
        assertThat(saidas(a, "BOT")).isGreaterThan(botAntes + 1);
    }

    @Test
    void assumirEFinalizarAcompanhamOPedidoDaEquipe() throws Exception {
        Conta a = novaConta();
        contatoDiz(a, "1");
        contatoDiz(a, "Preciso da segunda via do boleto");
        assertThat(jdbc.queryForObject("SELECT status FROM atendimento_pedido WHERE tenant_id = ?", String.class, a.tenantId())).isEqualTo("NOVO");
        long id = primeiraConversa(a);

        JsonNode d = json.readTree(api(get("/api/v1/atendimento/conversas/" + id), a.token()).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(d.path("pedidos")).hasSize(1);
        assertThat(d.path("pedidos").get(0).path("motivo").asString()).contains("segunda via");

        api(post("/api/v1/atendimento/conversas/" + id + "/assumir"), a.token()).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM atendimento_pedido WHERE tenant_id = ?", String.class, a.tenantId())).isEqualTo("EM_ATENDIMENTO");
        api(post("/api/v1/atendimento/conversas/" + id + "/finalizar"), a.token()).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM atendimento_pedido WHERE tenant_id = ?", String.class, a.tenantId())).isEqualTo("RESOLVIDO");
    }

    @Test
    void soQuemAssumiuResponde_ColegaNaoToma_AdminPode() throws Exception {
        Conta a = novaConta();
        contatoDiz(a, "oi");
        long id = primeiraConversa(a);
        String colega = colega(a);

        // Sem assumir nao ha resposta.
        enviar(id, colega, "ola").andExpect(status().isConflict());

        api(post("/api/v1/atendimento/conversas/" + id + "/assumir"), colega).andExpect(status().isOk());
        // Idempotente para quem ja assumiu; outro nao toma a conversa.
        api(post("/api/v1/atendimento/conversas/" + id + "/assumir"), colega).andExpect(status().isOk());
        api(post("/api/v1/atendimento/conversas/" + id + "/assumir"), a.token()).andExpect(status().isConflict());

        // O admin pode responder por cima; texto vazio e recusado.
        enviar(id, a.token(), "Aqui e a gerente").andExpect(status().isCreated());
        enviar(id, colega, "   ").andExpect(status().isBadRequest());
        enviar(id, colega, "x".repeat(2001)).andExpect(status().isBadRequest());
        enviar(id, colega, "Posso ajudar?").andExpect(status().isCreated());
    }

    @Test
    void buscaFiltraPorNomeTelefoneETextoDeMensagem() throws Exception {
        Conta a = novaConta();
        contatoDiz(a, "quero saber do plano anual");
        assertThat(lista(a.token(), "?busca=plano anual").path("itens")).hasSize(1);
        assertThat(lista(a.token(), "?busca=988887777").path("itens")).hasSize(1);
        assertThat(lista(a.token(), "?busca=inexistente").path("itens")).isEmpty();
        // Curingas do LIKE valem como texto comum.
        assertThat(lista(a.token(), "?busca=%").path("itens")).isEmpty();
    }

    @Test
    void outroEscritorioNaoVeNemMexeNasConversas() throws Exception {
        Conta a = novaConta();
        Conta b = novaConta();
        contatoDiz(a, "segredo-do-escritorio-a");
        long idA = primeiraConversa(a);

        assertThat(lista(b.token(), "").path("itens")).isEmpty();
        assertThat(lista(b.token(), "").path("contagens").path("todas").asInt()).isZero();
        assertThat(lista(b.token(), "?busca=segredo-do-escritorio-a").path("itens")).isEmpty(); // busca por mensagem nao atravessa
        api(get("/api/v1/atendimento/conversas/" + idA), b.token()).andExpect(status().isNotFound());
        api(get("/api/v1/atendimento/conversas/" + idA + "/mensagens"), b.token()).andExpect(status().isNotFound());
        api(post("/api/v1/atendimento/conversas/" + idA + "/lida"), b.token()).andExpect(status().isNotFound());
        api(post("/api/v1/atendimento/conversas/" + idA + "/assumir"), b.token()).andExpect(status().isNotFound());
        enviar(idA, b.token(), "invasao").andExpect(status().isNotFound());
        api(post("/api/v1/atendimento/conversas/" + idA + "/finalizar"), b.token()).andExpect(status().isNotFound());
        assertThat(lista(a.token(), "").path("itens").get(0).path("situacao").asString()).isEqualTo("ASSISTENTE");
    }

    @Test
    void exigeLogin() throws Exception {
        mvc.perform(get("/api/v1/atendimento/conversas")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/atendimento/conversas/1/assumir")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/atendimento/conversas/1/mensagens").contentType(MediaType.APPLICATION_JSON)
                .content("{\"texto\":\"x\"}")).andExpect(status().isUnauthorized());
    }

    @Test
    void listaTemPaginacaoEMensagensNovasPorCursor() throws Exception {
        Conta a = novaConta();
        contatoDiz(a, "oi");
        long id = primeiraConversa(a);
        JsonNode todas = mensagens(a, id);
        long ultimo = todas.get(todas.size() - 1).path("id").asLong();

        api(post("/api/v1/atendimento/conversas/" + id + "/assumir"), a.token()).andExpect(status().isOk());
        contatoDiz(a, "mais uma");
        JsonNode novas = json.readTree(api(get("/api/v1/atendimento/conversas/" + id + "/mensagens?depois=" + ultimo), a.token())
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(novas).hasSize(1);
        assertThat(novas.get(0).path("conteudo").asString()).isEqualTo("mais uma");
        assertThat(lista(a.token(), "?tamanho=1").path("paginas").asInt()).isEqualTo(1);
    }
}
