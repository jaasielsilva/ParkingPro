package com.jaasielsilva.parkingpro.auth;

import com.jaasielsilva.parkingpro.IntegrationTestBase;
import com.jaasielsilva.parkingpro.auth.mfa.SecretCipher;
import com.jaasielsilva.parkingpro.auth.mfa.TotpService;
import com.jaasielsilva.parkingpro.auth.throttle.ThrottleService;
import com.jaasielsilva.parkingpro.mail.AccountMailer;
import com.jaasielsilva.parkingpro.mail.EmailSender;
import com.jaasielsilva.parkingpro.mail.OutboxDispatcher;
import com.jaasielsilva.parkingpro.shared.TooManyRequestsException;
import com.jaasielsilva.parkingpro.tenant.Tenant;
import com.jaasielsilva.parkingpro.tenant.TenantRepository;
import com.jaasielsilva.parkingpro.user.Papel;
import com.jaasielsilva.parkingpro.user.Usuario;
import com.jaasielsilva.parkingpro.user.UsuarioRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.timeout;
import static org.mockito.ArgumentMatchers.argThat;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Integracao ponta a ponta contra SQL Server real: autenticacao, sessoes, MFA, bloqueio, auditoria e isolamento de tenant. */
@SpringBootTest
@AutoConfigureMockMvc
class AuthIntegrationTest extends IntegrationTestBase {

    private static final String PASSWORD = "senha-forte-123";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UsuarioRepository usuarios;
    @Autowired TenantRepository tenants;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired SecretCipher cipher;
    @Autowired TotpService totp;
    @Autowired ThrottleService throttle;
    @MockitoBean AccountMailer mailer;
    @MockitoBean EmailSender emailSender;
    @Autowired OutboxDispatcher outbox;

    // ---------- helpers ----------

    record Tokens(String access, String refresh) {
    }

    private static String email() {
        return "u" + UUID.randomUUID().toString().substring(0, 8) + "@teste.com";
    }

    private ResultActions postJson(String path, String body) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String body(String... kv) {
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i < kv.length; i += 2) {
            sb.append(i > 0 ? "," : "").append('"').append(kv[i]).append("\":\"").append(kv[i + 1]).append('"');
        }
        return sb.append('}').toString();
    }

    /** Cadastra e devolve o token de verificacao que seria enviado por e-mail. */
    private String register(String email) throws Exception {
        postJson("/api/v1/auth/register", body("nome", "Teste", "organizacao", "Org Teste",
                "email", email, "senha", PASSWORD))
                .andExpect(status().isAccepted());
        ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(mailer).sendVerification(eq(email), any(), token.capture());
        return token.getValue();
    }

    private void verifyEmail(String token) throws Exception {
        postJson("/api/v1/auth/verify-email", body("token", token)).andExpect(status().isOk());
    }

    private String registerAndVerify(String email) throws Exception {
        verifyEmail(register(email));
        return email;
    }

    private Tokens tokensFrom(MvcResult result) throws Exception {
        JsonNode node = json.readTree(result.getResponse().getContentAsString());
        Cookie cookie = result.getResponse().getCookie("refresh_token");
        return new Tokens(node.path("accessToken").asText(null), cookie == null ? null : cookie.getValue());
    }

    private Tokens login(String email, String password) throws Exception {
        MvcResult r = postJson("/api/v1/auth/login", body("email", email, "senha", password))
                .andExpect(status().isOk()).andReturn();
        return tokensFrom(r);
    }

    private ResultActions me(String access) throws Exception {
        return mvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + access));
    }

    private ResultActions refresh(String refreshToken) throws Exception {
        return mvc.perform(post("/api/v1/auth/refresh").header("X-Requested-With", "XMLHttpRequest")
                .cookie(new Cookie("refresh_token", refreshToken)));
    }

    // ---------- cadastro, verificacao de e-mail e login ----------

    @Test
    void cadastroExigeVerificacaoDeEmailAntesDoLogin() throws Exception {
        String email = email();
        String token = register(email);

        postJson("/api/v1/auth/login", body("email", email, "senha", PASSWORD))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Confirme seu e-mail antes de entrar"));

        verifyEmail(token);
        Tokens t = login(email, PASSWORD);

        me(t.access()).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.papel").value("ADMIN"))
                .andExpect(jsonPath("$.emailVerificado").value(true))
                .andExpect(jsonPath("$.mfaAtivo").value(false))
                .andExpect(jsonPath("$.tenantId").value(org.hamcrest.Matchers.greaterThan(1)))
                .andExpect(jsonPath("$.senhaHash").doesNotExist());
        // o mesmo link nao vale duas vezes
        postJson("/api/v1/auth/verify-email", body("token", token)).andExpect(status().isBadRequest());
    }

    @Test
    void loginDevolveRefreshEmCookieHttpOnlySameSiteStrictESemVazarNoCorpo() throws Exception {
        String email = registerAndVerify(email());

        MvcResult r = postJson("/api/v1/auth/login", body("email", email, "senha", PASSWORD)).andReturn();

        String setCookie = r.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).contains("refresh_token=", "HttpOnly", "SameSite=Strict", "Path=/api/v1/auth");
        assertThat(r.getResponse().getContentAsString()).doesNotContain("refresh");
    }

    @Test
    void cadastroDuplicadoNaoRevelaExistenciaESenhaFracaOuEmailInvalidoRetorna400() throws Exception {
        String email = registerAndVerify(email());
        postJson("/api/v1/auth/register", body("nome", "X", "organizacao", "Org X",
                "email", email, "senha", PASSWORD))
                .andExpect(status().isAccepted());
        postJson("/api/v1/auth/register", body("nome", "X", "organizacao", "Org X",
                "email", "nao-e-email", "senha", "curta"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations").isNotEmpty());
    }

    @Test
    void loginInvalidoRetorna401SemVazarDetalhes() throws Exception {
        postJson("/api/v1/auth/login", body("email", email(), "senha", "qualquer"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Credenciais invalidas"));
    }

    @Test
    void rotaProtegidaSemTokenOuComTokenInvalidoRetorna401() throws Exception {
        mvc.perform(get("/api/v1/auth/me")).andExpect(status().isUnauthorized());
        me("lixo").andExpect(status().isUnauthorized());
    }

    @Test
    void respostasTemCabecalhosDeSegurancaEJsonInvalidoNaoVazaDetalhes() throws Exception {
        mvc.perform(get("/api/v1/auth/config"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.registrationEnabled").value(true))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")))
                .andExpect(header().exists("X-Correlation-Id"));
        postJson("/api/v1/auth/login", "{quebrado")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(not(containsString("Exception"))));
    }

    // ---------- limite de tentativas ----------

    @Test
    void cincoSenhasErradasBloqueiamAContaMesmoComASenhaCorreta() throws Exception {
        String email = registerAndVerify(email());
        for (int i = 0; i < 5; i++) {
            postJson("/api/v1/auth/login", body("email", email, "senha", "errada-" + i)).andExpect(status().isUnauthorized());
        }

        postJson("/api/v1/auth/login", body("email", email, "senha", PASSWORD))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
    }

    @Test
    void emailInexistenteTambemEBloqueadoParaNaoRevelarQuaisContasExistem() throws Exception {
        String ghost = email();
        for (int i = 0; i < 5; i++) {
            postJson("/api/v1/auth/login", body("email", ghost, "senha", "x" + i)).andExpect(status().isUnauthorized());
        }
        postJson("/api/v1/auth/login", body("email", ghost, "senha", "x")).andExpect(status().isTooManyRequests());
    }

    @Test
    void throttleServiceBloqueiaNoLimiteELiberaNoReset() {
        String key = "teste:" + UUID.randomUUID();
        throttle.hit(key, 3);
        throttle.hit(key, 3);
        throttle.assertNotBlocked(key);
        throttle.hit(key, 3);

        assertThatThrownBy(() -> throttle.assertNotBlocked(key)).isInstanceOf(TooManyRequestsException.class);
        throttle.reset(key);
        throttle.assertNotBlocked(key);
    }

    // ---------- sessao, refresh e logout ----------

    @Test
    void refreshRotacionaOTokenEReusoDoAntigoRevogaASessaoInteira() throws Exception {
        String email = registerAndVerify(email());
        Tokens first = login(email, PASSWORD);

        MvcResult renewed = refresh(first.refresh()).andExpect(status().isOk()).andReturn();
        Tokens second = tokensFrom(renewed);
        assertThat(second.refresh()).isNotEqualTo(first.refresh());
        me(second.access()).andExpect(status().isOk());

        // Reapresentar o refresh token antigo = possivel roubo: derruba a sessao inteira.
        refresh(first.refresh()).andExpect(status().isUnauthorized())
                .andExpect(header().string("Set-Cookie", containsString("Max-Age=0")));
        refresh(second.refresh()).andExpect(status().isUnauthorized());
        me(second.access()).andExpect(status().isUnauthorized());
    }

    @Test
    void refreshSemCabecalhoXRequestedWithOuSemCookieENegado() throws Exception {
        String email = registerAndVerify(email());
        Tokens t = login(email, PASSWORD);

        mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("refresh_token", t.refresh())))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/auth/refresh").header("X-Requested-With", "XMLHttpRequest"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logoutInvalidaOAccessTokenNaHoraENaoDeixaRenovar() throws Exception {
        String email = registerAndVerify(email());
        Tokens t = login(email, PASSWORD);
        me(t.access()).andExpect(status().isOk());

        mvc.perform(post("/api/v1/auth/logout").header("X-Requested-With", "XMLHttpRequest")
                        .header("Authorization", "Bearer " + t.access())
                        .cookie(new Cookie("refresh_token", t.refresh())))
                .andExpect(status().isNoContent());

        me(t.access()).andExpect(status().isUnauthorized());
        refresh(t.refresh()).andExpect(status().isUnauthorized());
    }

    @Test
    void logoutAllDerrubaTodosOsDispositivos() throws Exception {
        String email = registerAndVerify(email());
        Tokens a = login(email, PASSWORD);
        Tokens b = login(email, PASSWORD);

        mvc.perform(post("/api/v1/auth/logout-all").header("Authorization", "Bearer " + a.access()))
                .andExpect(status().isNoContent());

        me(a.access()).andExpect(status().isUnauthorized());
        me(b.access()).andExpect(status().isUnauthorized());
    }

    // ---------- recuperacao e troca de senha ----------

    @Test
    void esqueciASenhaRedefineDerrubaSessoesEOLinkValeUmaVez() throws Exception {
        String email = registerAndVerify(email());
        Tokens old = login(email, PASSWORD);

        postJson("/api/v1/auth/forgot-password", body("email", email)).andExpect(status().isAccepted());
        ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(mailer).sendPasswordReset(eq(email), any(), token.capture());

        postJson("/api/v1/auth/reset-password", body("token", token.getValue(), "novaSenha", "nova-senha-456"))
                .andExpect(status().isOk());

        me(old.access()).andExpect(status().isUnauthorized()); // sessoes antigas caem
        postJson("/api/v1/auth/login", body("email", email, "senha", PASSWORD)).andExpect(status().isUnauthorized());
        login(email, "nova-senha-456");
        postJson("/api/v1/auth/reset-password", body("token", token.getValue(), "novaSenha", "outra-senha-789"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void esqueciASenhaDeEmailInexistenteResponde202IgualENaoEnviaEmail() throws Exception {
        String ghost = email();
        postJson("/api/v1/auth/forgot-password", body("email", ghost))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.message").value("Se existir uma conta para este e-mail, enviamos as instrucoes."));
        verify(mailer, never()).sendPasswordReset(eq(ghost), any(), any());
    }

    @Test
    void trocarSenhaExigeSenhaAtualEMantemSoASessaoAtual() throws Exception {
        String email = registerAndVerify(email());
        Tokens current = login(email, PASSWORD);
        Tokens other = login(email, PASSWORD);

        mvc.perform(post("/api/v1/auth/change-password").header("Authorization", "Bearer " + current.access())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("senhaAtual", "errada-errada", "novaSenha", "nova-senha-456")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/auth/change-password").header("Authorization", "Bearer " + current.access())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("senhaAtual", PASSWORD, "novaSenha", "nova-senha-456")))
                .andExpect(status().isOk());

        me(current.access()).andExpect(status().isOk());
        me(other.access()).andExpect(status().isUnauthorized());
        login(email, "nova-senha-456");
    }

    // ---------- MFA ----------

    private byte[] secretOf(String email) {
        Usuario u = usuarios.findByEmail(email).orElseThrow();
        return cipher.decrypt(u.getMfaSegredo());
    }

    private String enableMfa(String email, Tokens t) throws Exception {
        mvc.perform(post("/api/v1/auth/mfa/setup").header("Authorization", "Bearer " + t.access()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.secret").isNotEmpty())
                .andExpect(jsonPath("$.otpauthUri").value(containsString("otpauth://totp/")));
        // codigo errado nao ativa
        mvc.perform(post("/api/v1/auth/mfa/enable").header("Authorization", "Bearer " + t.access())
                        .contentType(MediaType.APPLICATION_JSON).content(body("codigo", "000000")))
                .andExpect(status().isBadRequest());
        String code = totp.codeFor(secretOf(email), totp.stepAt(Instant.now()));
        MvcResult r = mvc.perform(post("/api/v1/auth/mfa/enable").header("Authorization", "Bearer " + t.access())
                        .contentType(MediaType.APPLICATION_JSON).content(body("codigo", code)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codigos.length()").value(8))
                .andReturn();
        return json.readTree(r.getResponse().getContentAsString()).path("codigos").get(0).asText();
    }

    @Test
    void mfaLoginExigeSegundoFatorAceitaTotpEBloqueiaReplay() throws Exception {
        String email = registerAndVerify(email());
        enableMfa(email, login(email, PASSWORD));
        assertThat(usuarios.findByEmail(email).orElseThrow().getMfaSegredo()).doesNotContain(totp.base32(secretOf(email)));

        MvcResult step1 = postJson("/api/v1/auth/login", body("email", email, "senha", PASSWORD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mfaRequired").value(true))
                .andExpect(jsonPath("$.accessToken").doesNotExist())
                .andReturn();
        assertThat(step1.getResponse().getHeader("Set-Cookie")).isNull();
        String mfaToken = json.readTree(step1.getResponse().getContentAsString()).path("mfaToken").asText();

        postJson("/api/v1/auth/mfa/verify", body("mfaToken", mfaToken, "codigo", "000000")).andExpect(status().isUnauthorized());
        // o passo do codigo usado na ativacao nao serve de novo (replay); o do proximo passo serve
        String replay = totp.codeFor(secretOf(email), totp.stepAt(Instant.now()));
        postJson("/api/v1/auth/mfa/verify", body("mfaToken", mfaToken, "codigo", replay)).andExpect(status().isUnauthorized());
        String next = totp.codeFor(secretOf(email), totp.stepAt(Instant.now()) + 1);
        MvcResult ok = postJson("/api/v1/auth/mfa/verify", body("mfaToken", mfaToken, "codigo", next))
                .andExpect(status().isOk()).andReturn();
        me(tokensFrom(ok).access()).andExpect(status().isOk()).andExpect(jsonPath("$.mfaAtivo").value(true));
    }

    @Test
    void tokenMfaNaoAbreRotasProtegidas() throws Exception {
        String email = registerAndVerify(email());
        enableMfa(email, login(email, PASSWORD));
        String mfaToken = json.readTree(postJson("/api/v1/auth/login", body("email", email, "senha", PASSWORD))
                .andReturn().getResponse().getContentAsString()).path("mfaToken").asText();

        me(mfaToken).andExpect(status().isUnauthorized());
    }

    @Test
    void codigoDeRecuperacaoFuncionaUmaUnicaVez() throws Exception {
        String email = registerAndVerify(email());
        String recovery = enableMfa(email, login(email, PASSWORD));

        for (int attempt = 0; attempt < 2; attempt++) {
            String mfaToken = json.readTree(postJson("/api/v1/auth/login", body("email", email, "senha", PASSWORD))
                    .andReturn().getResponse().getContentAsString()).path("mfaToken").asText();
            postJson("/api/v1/auth/mfa/verify", body("mfaToken", mfaToken, "codigo", recovery))
                    .andExpect(attempt == 0 ? status().isOk() : status().isUnauthorized());
        }
    }

    @Test
    void desativarMfaExigeSenhaECodigo() throws Exception {
        String email = registerAndVerify(email());
        Tokens t = login(email, PASSWORD);
        String recovery = enableMfa(email, t);

        mvc.perform(post("/api/v1/auth/mfa/disable").header("Authorization", "Bearer " + t.access())
                        .contentType(MediaType.APPLICATION_JSON).content(body("senha", "errada-errada", "codigo", recovery)))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/mfa/disable").header("Authorization", "Bearer " + t.access())
                        .contentType(MediaType.APPLICATION_JSON).content(body("senha", PASSWORD, "codigo", recovery)))
                .andExpect(status().isOk());

        Usuario u = usuarios.findByEmail(email).orElseThrow();
        assertThat(u.isMfaAtivo()).isFalse();
        assertThat(u.getMfaSegredo()).isNull();
        login(email, PASSWORD); // volta a logar so com a senha
    }

    // ---------- autorizacao, auditoria e tenant ----------

    @Test
    void areaAdminEAuditoriaSoParaAdminESoDoProprioTenant() throws Exception {
        String user = registerAndVerify(email());
        String admin = registerAndVerify(email());
        jdbc.update("UPDATE usuario SET papel = 'USER' WHERE email = ?", user);
        jdbc.update("UPDATE usuario SET papel = 'ADMIN' WHERE email = ?", admin);
        Tokens userTokens = login(user, PASSWORD);
        Tokens adminTokens = login(admin, PASSWORD);

        mvc.perform(get("/api/v1/admin/auditoria").header("Authorization", "Bearer " + userTokens.access()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Acesso negado"));
        mvc.perform(get("/api/v1/admin/auditoria").header("Authorization", "Bearer " + adminTokens.access()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.itens[?(@.tipo=='LOGIN_SUCESSO')]").isNotEmpty())
                .andExpect(jsonPath("$.itens[?(@.tipo=='CADASTRO')]").isNotEmpty());
    }

    @Test
    void auditoriaRegistraFalhasDeLoginComEmailEIpMasSemSenha() throws Exception {
        String email = registerAndVerify(email());
        postJson("/api/v1/auth/login", body("email", email, "senha", "senha-errada-xyz")).andExpect(status().isUnauthorized());

        Integer falhas = jdbc.queryForObject(
                "SELECT COUNT(*) FROM evento_auditoria WHERE tipo = 'LOGIN_FALHA' AND resultado = 'FALHA' AND email_informado = ?",
                Integer.class, email);
        Integer vazouSenha = jdbc.queryForObject(
                "SELECT COUNT(*) FROM evento_auditoria WHERE detalhe LIKE '%senha-errada-xyz%'", Integer.class);

        assertThat(falhas).isEqualTo(1);
        assertThat(vazouSenha).isZero();
    }

    @Test
    void tenantNaoEnxergaDadosDeOutroTenantPorListagemIdOuAlteracao() throws Exception {
        long tenantB = tenants.nextId();
        tenants.save(new Tenant(tenantB, "Empresa B"));
        String emailA = registerAndVerify(email());
        String emailB = email();
        Usuario b = new Usuario(tenantB, "Usuario B", emailB, encoder.encode(PASSWORD), Papel.USER);
        b.marcarEmailVerificado();
        usuarios.save(b);
        Tokens a = login(emailA, PASSWORD);
        Tokens tb = login(emailB, PASSWORD);

        MvcResult empresa = mvc.perform(post("/api/v1/empresas").header("Authorization", "Bearer " + a.access())
                        .contentType(MediaType.APPLICATION_JSON).content(body("nome", "Estacionamento A")))
                .andExpect(status().isCreated()).andReturn();
        long empresaId = json.readTree(empresa.getResponse().getContentAsString()).path("id").asLong();
        String clienteJson = "{\"empresaId\":" + empresaId + ",\"nome\":\"Maria\",\"documento\":\"123.456.789-09\","
                + "\"valorMensalidade\":150.00,\"diaVencimento\":10}";
        MvcResult cliente = mvc.perform(post("/api/v1/clientes").header("Authorization", "Bearer " + a.access())
                        .contentType(MediaType.APPLICATION_JSON).content(clienteJson))
                .andExpect(status().isCreated()).andReturn();
        long clienteId = json.readTree(cliente.getResponse().getContentAsString()).path("id").asLong();
        long tenantA = usuarios.findByEmail(emailA).orElseThrow().getTenantId();
        assertThat(jdbc.queryForObject("SELECT tenant_id FROM cliente WHERE id = ?", Long.class, clienteId)).isEqualTo(tenantA);

        // Tenant B nao ve nem altera dados do tenant A, nem usa a empresa dele num cadastro proprio.
        mvc.perform(get("/api/v1/clientes").header("Authorization", "Bearer " + tb.access()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/clientes?busca=Maria").header("Authorization", "Bearer " + tb.access()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/empresas").header("Authorization", "Bearer " + tb.access()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(put("/api/v1/clientes/" + clienteId).header("Authorization", "Bearer " + tb.access())
                        .contentType(MediaType.APPLICATION_JSON).content(clienteJson))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/clientes").header("Authorization", "Bearer " + tb.access())
                        .contentType(MediaType.APPLICATION_JSON).content(clienteJson.replace("Maria", "Intruso")))
                .andExpect(status().isBadRequest());

        // Dashboard e conciliacao do tenant B nao enxergam o pagamento/cliente do tenant A.
        mvc.perform(get("/api/v1/dashboard").header("Authorization", "Bearer " + tb.access()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.vagas.total").value(0));
        mvc.perform(post("/api/v1/pagamentos/conciliacao").header("Authorization", "Bearer " + tb.access())
                        .contentType(MediaType.APPLICATION_JSON).content(body("csv", "12345678909;150,00;01/01/2026")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.baixados").value(0))
                .andExpect(jsonPath("$.emConferencia").value(1));

        mvc.perform(get("/api/v1/clientes").header("Authorization", "Bearer " + a.access()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cliente WHERE id = ?", Integer.class, clienteId)).isEqualTo(1);
    }

    @Test
    void conciliacaoPorPlanilhaDaBaixaSoNoDocumentoEValorCorretos() throws Exception {
        String emailA = registerAndVerify(email());
        Tokens a = login(emailA, PASSWORD);
        String auth = "Bearer " + a.access();
        long empresaId = json.readTree(mvc.perform(post("/api/v1/empresas").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content(body("nome", "Centro")))
                .andReturn().getResponse().getContentAsString()).path("id").asLong();
        mvc.perform(post("/api/v1/clientes").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"empresaId\":" + empresaId + ",\"nome\":\"Joao\",\"documento\":\"98765432100\","
                        + "\"valorMensalidade\":150.00,\"diaVencimento\":5}")).andExpect(status().isCreated());
        mvc.perform(post("/api/v1/mensalidades/gerar").header("Authorization", auth))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.geradas").value(1));

        String csv = "documento;valor;data\\n987.654.321-00;150,00;10/01/2026\\n98765432100;99,00;11/01/2026\\nxx;1;01/01/2026";
        mvc.perform(post("/api/v1/pagamentos/conciliacao").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content(body("csv", csv)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.baixados").value(1))
                .andExpect(jsonPath("$.emConferencia").value(1))
                .andExpect(jsonPath("$.erros.length()").value(1));
        // Reenviar a mesma planilha nao duplica nada.
        mvc.perform(post("/api/v1/pagamentos/conciliacao").header("Authorization", auth)
                        .contentType(MediaType.APPLICATION_JSON).content(body("csv", csv)))
                .andExpect(jsonPath("$.baixados").value(0)).andExpect(jsonPath("$.duplicados").value(2));
    }

    @Test
    void listagensSaoPaginadasEBuscaValeParaTodasAsPaginas() throws Exception {
        Tokens a = login(registerAndVerify(email()), PASSWORD);
        String auth = "Bearer " + a.access();
        long empresaId = json.readTree(mvc.perform(post("/api/v1/empresas").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content(body("nome", "Paginado")))
                .andReturn().getResponse().getContentAsString()).path("id").asLong();
        String[][] pessoas = {{"Ana", "11111111111"}, {"Bruno", "22222222222"}, {"Zeca 100%", "33333333333"}};
        for (String[] p : pessoas) {
            mvc.perform(post("/api/v1/clientes").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"empresaId\":" + empresaId + ",\"nome\":\"" + p[0] + "\",\"documento\":\"" + p[1]
                            + "\",\"valorMensalidade\":150.00,\"diaVencimento\":5}")).andExpect(status().isCreated());
        }
        mvc.perform(get("/api/v1/clientes?size=2&page=1").header("Authorization", auth))
                .andExpect(jsonPath("$.totalElements").value(3)).andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.content.length()").value(1))
                .andExpect(jsonPath("$.content[0].nome").value("Zeca 100%"));
        // A busca acha quem esta na segunda pagina, por documento formatado, e % nao vira curinga.
        mvc.perform(get("/api/v1/clientes").param("busca", "333.333").param("size", "2").header("Authorization", auth))
                .andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get("/api/v1/clientes").param("busca", "%").header("Authorization", auth))
                .andExpect(jsonPath("$.totalElements").value(1));
        // Tamanho absurdo na URL e limitado no servidor.
        mvc.perform(get("/api/v1/clientes?size=100000&page=-1").header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.size").value(200)).andExpect(jsonPath("$.page").value(0));

        mvc.perform(post("/api/v1/mensalidades/gerar?mes=2020-01").header("Authorization", auth))
                .andExpect(status().isCreated());
        mvc.perform(get("/api/v1/mensalidades?mes=2020-01&size=2").header("Authorization", auth))
                .andExpect(jsonPath("$.totalElements").value(3)).andExpect(jsonPath("$.content.length()").value(2));
        mvc.perform(get("/api/v1/mensalidades?mes=2020-01&situacao=VENCIDAS").header("Authorization", auth))
                .andExpect(jsonPath("$.totalElements").value(3));
        mvc.perform(get("/api/v1/mensalidades?mes=2020-01&situacao=PAGA").header("Authorization", auth))
                .andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/v1/mensalidades/resumo?mes=2020-01").header("Authorization", auth))
                .andExpect(jsonPath("$.aReceber").value(450.0)).andExpect(jsonPath("$.recebido").value(0));
        mvc.perform(get("/api/v1/mensalidades/abertas?mes=2020-01").header("Authorization", auth))
                .andExpect(jsonPath("$.length()").value(3));
        // Em aberto de todos os meses, so do proprio tenant (a conferencia de pagamentos usa esta lista).
        mvc.perform(get("/api/v1/mensalidades/em-aberto").header("Authorization", auth))
                .andExpect(jsonPath("$.length()").value(3)).andExpect(jsonPath("$[0].competencia").value("2020-01"));
        Tokens outro = login(registerAndVerify(email()), PASSWORD);
        mvc.perform(get("/api/v1/mensalidades/em-aberto").header("Authorization", "Bearer " + outro.access()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/pagamentos?size=2").header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void comprovanteSaiNaBaixaPodeSerReenviadoENaoAtravessaTenants() throws Exception {
        Tokens a = login(registerAndVerify(email()), PASSWORD);
        Tokens b = login(registerAndVerify(email()), PASSWORD);
        String auth = "Bearer " + a.access();
        long empresaId = json.readTree(mvc.perform(post("/api/v1/empresas").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content(body("nome", "Com Recibo")))
                .andReturn().getResponse().getContentAsString()).path("id").asLong();
        String cliente = "{\"empresaId\":" + empresaId + ",\"nome\":\"Rita\",\"documento\":\"44444444444\","
                + "\"valorMensalidade\":150.00,\"diaVencimento\":5,\"email\":\"%s\"}";
        mvc.perform(post("/api/v1/clientes").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content(cliente.formatted("nao-e-email"))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/clientes").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content(cliente.formatted("rita@teste.com"))).andExpect(status().isCreated());
        mvc.perform(post("/api/v1/mensalidades/gerar?mes=2020-02").header("Authorization", auth))
                .andExpect(status().isCreated());
        long mensalidadeId = json.readTree(mvc.perform(get("/api/v1/mensalidades?mes=2020-02").header("Authorization", auth))
                .andReturn().getResponse().getContentAsString()).path("content").get(0).path("id").asLong();
        String pedido = "{\"mensalidadeId\":" + mensalidadeId + "}";

        // Ainda em aberto: nao ha o que comprovar.
        mvc.perform(post("/api/v1/pagamentos/comprovante").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content(pedido)).andExpect(status().isConflict());
        mvc.perform(post("/api/v1/pagamentos/baixa").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content(pedido)).andExpect(status().isCreated());
        // A baixa so grava na outbox (cifrada); nada e enviado dentro da requisicao.
        verify(emailSender, never()).send(eq("rita@teste.com"), any(), any());
        assertThat(jdbc.queryForObject("SELECT corpo FROM email_outbox WHERE destinatario = 'rita@teste.com'", String.class))
                .doesNotContain("Recibo");

        // Servidor de e-mail fora do ar: continua pendente e volta a ser tentado.
        doThrow(new IllegalStateException("smtp")).doNothing().when(emailSender).send(any(), any(), any());
        outbox.despachar();
        assertThat(jdbc.queryForObject("SELECT CONCAT(status, ':', tentativas) FROM email_outbox "
                + "WHERE destinatario = 'rita@teste.com'", String.class)).isEqualTo("PENDENTE:1");
        jdbc.update("UPDATE email_outbox SET proxima_tentativa_em = SYSUTCDATETIME() WHERE destinatario = 'rita@teste.com'");
        outbox.despachar();
        verify(emailSender, times(2)).send(eq("rita@teste.com"), eq("Comprovante de pagamento - 02/2020"),
                argThat(t -> t.contains("Com Recibo") && t.contains("150,00")));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM email_outbox WHERE destinatario = 'rita@teste.com' "
                + "AND status = 'ENVIADO' AND corpo IS NULL", Integer.class)).isEqualTo(1);

        mvc.perform(post("/api/v1/pagamentos/comprovante").header("Authorization", "Bearer " + b.access())
                .contentType(MediaType.APPLICATION_JSON).content(pedido)).andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/pagamentos/comprovante").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content(pedido)).andExpect(status().isAccepted());
        outbox.despachar();
        verify(emailSender, times(3)).send(eq("rita@teste.com"), any(), any());
    }

    @Test
    void rotasDeNegocioSemLoginRetornam401() throws Exception {
        mvc.perform(get("/api/v1/clientes")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/dashboard")).andExpect(status().isUnauthorized());
    }
}
