package com.jaasielsilva.parkingpro.notificacao;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jaasielsilva.parkingpro.IntegrationTestBase;
import com.jaasielsilva.parkingpro.atendimento.AssistenteService;
import com.jaasielsilva.parkingpro.shared.Fuso;
import com.jaasielsilva.parkingpro.shared.HousekeepingJob;
import com.jaasielsilva.parkingpro.tenant.Tenant;
import com.jaasielsilva.parkingpro.tenant.TenantContext;
import com.jaasielsilva.parkingpro.tenant.TenantRepository;
import com.jaasielsilva.parkingpro.user.Papel;
import com.jaasielsilva.parkingpro.user.Usuario;
import com.jaasielsilva.parkingpro.user.UsuarioRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Sino de notificacoes ponta a ponta (SQL Server real): quem recebe, leitura, isolamento, aviso diario e limpeza. */
@SpringBootTest
@AutoConfigureMockMvc
class NotificacoesIntegrationTest extends IntegrationTestBase {

    private static final String SENHA = "senha-forte-123";
    private static final String CPF = "52998224725";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UsuarioRepository usuarios;
    @Autowired TenantRepository tenants;
    @Autowired PasswordEncoder encoder;
    @Autowired AssistenteService assistente;
    @Autowired CobrancasVencidasJob vencidas;
    @Autowired HousekeepingJob limpeza;

    private record Pessoa(long id, String token) {
    }

    /** Conta nova com uma pessoa de cada papel. */
    private final class Conta {
        final long tenant = tenants.nextId();
        final Pessoa admin;
        final Pessoa financeiro;
        final Pessoa operador;

        Conta() throws Exception {
            tenants.save(new Tenant(tenant, "Org " + tenant));
            admin = pessoa(Papel.ADMIN);
            financeiro = pessoa(Papel.FINANCEIRO);
            operador = pessoa(Papel.USER);
        }

        Pessoa pessoa(Papel papel) throws Exception {
            String email = "n" + UUID.randomUUID().toString().substring(0, 8) + "@teste.com";
            Usuario u = new Usuario(tenant, "Pessoa " + papel, email, encoder.encode(SENHA), papel);
            u.marcarEmailVerificado();
            usuarios.save(u);
            String token = corpo(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("email", email, "senha", SENHA)))).andExpect(status().isOk()))
                    .path("accessToken").asText();
            return new Pessoa(u.getId(), token);
        }

        /** Importa uma linha de documento desconhecido: vai para a conferencia. */
        void importar(Pessoa quem, String valor) throws Exception {
            chamar(post("/api/v1/pagamentos/conciliacao"), quem, json.writeValueAsString(Map.of("csv", CPF + ";" + valor + ";10/01/2021")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.emConferencia").value(1));
        }

        /** Cobrancas do mesmo mensalista, uma por vencimento, com o status informado. */
        void cobranca(LocalDate vencimento, String status) {
            jdbc.update("IF NOT EXISTS (SELECT 1 FROM empresa WHERE tenant_id = ?) INSERT INTO empresa (tenant_id, nome) VALUES (?, 'Centro')",
                    tenant, tenant);
            jdbc.update("IF NOT EXISTS (SELECT 1 FROM cliente WHERE tenant_id = ?) INSERT INTO cliente (tenant_id, empresa_id, nome, "
                    + "documento, valor_mensalidade, dia_vencimento) SELECT tenant_id, id, 'Maria', ?, 150, 5 FROM empresa WHERE tenant_id = ?",
                    tenant, CPF, tenant);
            int n = jdbc.queryForObject("SELECT COUNT(*) FROM mensalidade WHERE tenant_id = ?", Integer.class, tenant);
            jdbc.update("INSERT INTO mensalidade (tenant_id, empresa_id, cliente_id, competencia, valor, vencimento, status) "
                    + "SELECT tenant_id, empresa_id, id, ?, 150, ?, ? FROM cliente WHERE tenant_id = ?",
                    LocalDate.of(2020, 1, 1).plusMonths(n).toString(), vencimento.toString(), status, tenant);
        }

        long gravar(Pessoa quem, String titulo, boolean lida, int criadaHaDias, Integer expirouHaDias) {
            return jdbc.queryForObject("INSERT INTO notificacao (tenant_id, usuario_id, titulo, mensagem, lida, criado_em, expira_em) "
                    + "OUTPUT INSERTED.id VALUES (?, ?, ?, 'm', ?, DATEADD(DAY, -CAST(? AS INT), SYSUTCDATETIME()), "
                    + "DATEADD(DAY, -CAST(? AS INT), SYSUTCDATETIME()))",
                    Long.class, tenant, quem.id(), titulo, lida, criadaHaDias, expirouHaDias);
        }
    }

    private ResultActions chamar(MockHttpServletRequestBuilder req, Pessoa quem, String corpo) throws Exception {
        req.header("Authorization", "Bearer " + quem.token());
        return mvc.perform(corpo == null ? req : req.contentType(MediaType.APPLICATION_JSON).content(corpo));
    }

    private JsonNode corpo(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private JsonNode avisos(Pessoa quem) throws Exception {
        return corpo(chamar(get("/api/v1/notificacoes"), quem, null).andExpect(status().isOk()));
    }

    private ResultActions ler(Pessoa quem, List<Long> ids) throws Exception {
        return chamar(post("/api/v1/notificacoes/lidas"), quem, json.writeValueAsString(Map.of("ids", ids)));
    }

    @Test
    void conferenciaAvisaFinanceiroEAdminMasNaoOperadorNemQuemImportou() throws Exception {
        Conta a = new Conta();
        Pessoa outroFinanceiro = a.pessoa(Papel.FINANCEIRO);
        Pessoa desligado = a.pessoa(Papel.FINANCEIRO);
        jdbc.update("UPDATE usuario SET ativo = 0 WHERE id = ?", desligado.id());

        a.importar(a.financeiro, "10,00");

        JsonNode aviso = avisos(a.admin).get(0);
        assertThat(aviso.path("titulo").asText()).isEqualTo("1 pagamento para conferir");
        assertThat(aviso.path("mensagem").asText()).isEqualTo("A importação da planilha deixou pagamentos sem baixa automática.");
        assertThat(aviso.path("link").asText()).isEqualTo("/cobrancas/pagamentos");
        assertThat(Instant.parse(aviso.path("criadoEm").asText())).isCloseTo(Instant.now(), within(Duration.ofMinutes(5)));
        assertThat(avisos(outroFinanceiro)).hasSize(1);
        assertThat(avisos(a.financeiro)).isEmpty();
        assertThat(avisos(a.operador)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notificacao WHERE tenant_id = ?", Integer.class, a.tenant)).isEqualTo(2);
    }

    @Test
    void marcarComoLidaSoValeParaAPropria() throws Exception {
        Conta a = new Conta();
        a.importar(a.pessoa(Papel.ADMIN), "10,00");
        long doAdmin = avisos(a.admin).get(0).path("id").asLong();
        long doFinanceiro = avisos(a.financeiro).get(0).path("id").asLong();

        ler(a.admin, List.of(doAdmin, doFinanceiro)).andExpect(status().isNoContent());
        assertThat(avisos(a.admin)).isEmpty();
        assertThat(avisos(a.financeiro)).hasSize(1);

        ler(a.admin, List.of()).andExpect(status().isBadRequest());
        ler(a.admin, LongStream.rangeClosed(1, 101).boxed().toList()).andExpect(status().isBadRequest());
        chamar(post("/api/v1/notificacoes/lidas"), a.admin, "{\"ids\":[null]}").andExpect(status().isBadRequest());
    }

    @Test
    void listaTrazSoPendentesMaisNovasPrimeiroNoMaximoCinquenta() throws Exception {
        Conta a = new Conta();
        a.gravar(a.admin, "lida", true, 0, null);
        a.gravar(a.admin, "expirada", false, 0, 1);
        a.gravar(a.admin, "mais antiga", false, 3, null);
        a.gravar(a.admin, "ontem", false, 1, null);
        long nova = a.gravar(a.admin, "nova", false, 0, null);
        assertThat(avisos(a.admin).findValuesAsText("titulo")).containsExactly("nova", "ontem", "mais antiga");

        for (int i = 0; i < 50; i++) {
            a.gravar(a.admin, "n" + i, false, 0, null);
        }
        assertThat(avisos(a.admin)).hasSize(50).noneMatch(n -> n.path("id").asLong() == nova);
    }

    @Test
    void outraContaNaoVeNemMarcaOsAvisos() throws Exception {
        Conta a = new Conta();
        Conta b = new Conta();
        a.importar(a.financeiro, "10,00");
        long id = avisos(a.admin).get(0).path("id").asLong();

        for (Pessoa p : List.of(b.admin, b.financeiro, b.operador)) {
            assertThat(avisos(p)).isEmpty();
        }
        ler(b.admin, List.of(id)).andExpect(status().isNoContent());
        assertThat(avisos(a.admin)).hasSize(1);
    }

    @Test
    void semLoginResponde401() throws Exception {
        mvc.perform(get("/api/v1/notificacoes")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/notificacoes/lidas").contentType(MediaType.APPLICATION_JSON).content("{\"ids\":[1]}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void pedidoNovoNoAtendimentoAvisaTodosSemDadoPessoal() throws Exception {
        Conta a = new Conta();
        jdbc.update("INSERT INTO atendimento_config (tenant_id, ativo, instancia) VALUES (?, 1, ?)", a.tenant, "s" + a.tenant);
        TenantContext.set(a.tenant);
        try {
            for (String texto : List.of("oi", "1", "Preciso da segunda via")) {
                assistente.receber("5511977776666", "Joaquim", texto, null);
            }
        } finally {
            TenantContext.clear();
        }
        for (Pessoa p : List.of(a.admin, a.financeiro, a.operador)) {
            JsonNode avisos = avisos(p);
            assertThat(avisos).hasSize(1);
            assertThat(avisos.get(0).path("titulo").asText()).isEqualTo("Novo pedido no atendimento");
            assertThat(avisos.get(0).path("link").asText()).isEqualTo("/atendimento");
            assertThat(avisos.toString()).doesNotContain("Joaquim").doesNotContain("97777").doesNotContain("segunda via");
        }
    }

    @Test
    void avisoDeVencidasContaSoAsDeOntemENaoRepeteNoDia() throws Exception {
        Conta a = new Conta();
        Conta b = new Conta();
        LocalDate ontem = Fuso.hoje().minusDays(1);
        a.cobranca(ontem, "ABERTA");
        a.cobranca(ontem, "ABERTA");
        a.cobranca(ontem, "PAGA");
        a.cobranca(ontem.minusDays(1), "ABERTA");
        a.cobranca(Fuso.hoje(), "ABERTA");
        b.cobranca(ontem, "CANCELADA");

        vencidas.avisar();
        vencidas.avisar();

        for (Pessoa p : List.of(a.admin, a.financeiro)) {
            JsonNode avisos = avisos(p);
            assertThat(avisos).hasSize(1);
            assertThat(avisos.get(0).path("titulo").asText()).isEqualTo("2 cobranças venceram ontem");
            assertThat(avisos.get(0).path("link").asText()).isEqualTo("/cobrancas?mes=todos&situacao=VENCIDAS");
        }
        assertThat(avisos(a.operador)).isEmpty();
        assertThat(avisos(b.admin)).isEmpty();

        // Ler o aviso tambem nao o traz de volta; no dia seguinte ele pode sair de novo.
        ler(a.admin, List.of(avisos(a.admin).get(0).path("id").asLong())).andExpect(status().isNoContent());
        vencidas.avisar();
        assertThat(avisos(a.admin)).isEmpty();
        jdbc.update("UPDATE notificacao SET criado_em = DATEADD(DAY, -1, criado_em) WHERE tenant_id = ?", a.tenant);
        vencidas.avisar();
        assertThat(avisos(a.admin)).hasSize(1);
    }

    @Test
    void limpezaApagaSoLidasAntigasEExpiradasDeTodasAsContas() throws Exception {
        Conta a = new Conta();
        Conta b = new Conta();
        for (Conta c : List.of(a, b)) {
            c.gravar(c.admin, "apagar lida", true, 31, null);
            c.gravar(c.admin, "apagar expirada", false, 15, 8);
            c.gravar(c.admin, "lida recente", true, 29, null);
            c.gravar(c.admin, "expirada recente", false, 13, 6);
            c.gravar(c.admin, "antiga nao lida", false, 40, null);
        }

        limpeza.limpar();

        for (Conta c : List.of(a, b)) {
            assertThat(jdbc.queryForList("SELECT titulo FROM notificacao WHERE tenant_id = ?", String.class, c.tenant))
                    .containsExactlyInAnyOrder("lida recente", "expirada recente", "antiga nao lida");
        }
    }
}
