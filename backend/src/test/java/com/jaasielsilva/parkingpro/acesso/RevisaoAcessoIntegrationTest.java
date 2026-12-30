package com.jaasielsilva.parkingpro.acesso;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jaasielsilva.parkingpro.IntegrationTestBase;
import com.jaasielsilva.parkingpro.tenant.Tenant;
import com.jaasielsilva.parkingpro.tenant.TenantRepository;
import com.jaasielsilva.parkingpro.user.Papel;
import com.jaasielsilva.parkingpro.user.Usuario;
import com.jaasielsilva.parkingpro.user.UsuarioRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Revisao de acesso ponta a ponta (SQL Server real): regras, efeitos no acesso, evidencia, lembrete e isolamento. */
@SpringBootTest
@AutoConfigureMockMvc
class RevisaoAcessoIntegrationTest extends IntegrationTestBase {

    private static final String SENHA = "senha-forte-123";
    private static final String ROTA = "/api/v1/admin/revisoes-acesso";
    private static final String MANTER = "{\"decisao\":\"MANTER\"}";
    private static final String REMOVER = "{\"decisao\":\"REMOVER_ACESSO\",\"justificativa\":\"Saiu da empresa\"}";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UsuarioRepository usuarios;
    @Autowired TenantRepository tenants;
    @Autowired PasswordEncoder encoder;
    @Autowired RevisaoAcessoJob job;

    private record Pessoa(long id, String token) {
    }

    private final class Conta {
        final long tenant = tenants.nextId();
        final Pessoa admin;

        Conta() throws Exception {
            tenants.save(new Tenant(tenant, "Org " + tenant));
            admin = pessoa("Ana Admin", Papel.ADMIN);
        }

        Pessoa pessoa(String nome, Papel papel) throws Exception {
            String email = "r" + UUID.randomUUID().toString().substring(0, 8) + "@teste.com";
            Usuario u = new Usuario(tenant, nome, email, encoder.encode(SENHA), papel);
            u.marcarEmailVerificado();
            usuarios.save(u);
            return new Pessoa(u.getId(), corpo(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("email", email, "senha", SENHA)))).andExpect(status().isOk()))
                    .path("accessToken").asText());
        }

        long abrir() throws Exception {
            return corpo(chamar(post(ROTA), admin, null).andExpect(status().isCreated())).path("revisao").path("id").asLong();
        }

        long item(long revisao, Pessoa p) {
            return jdbc.queryForObject("SELECT id FROM revisao_acesso_item WHERE revisao_id = ? AND usuario_id = ?", Long.class, revisao, p.id());
        }

        ResultActions decidir(long revisao, Pessoa sobre, String corpo, Pessoa quem) throws Exception {
            return chamar(put(ROTA + "/" + revisao + "/itens/" + item(revisao, sobre)), quem, corpo);
        }

        List<String> eventos(String tipo) {
            return jdbc.queryForList("SELECT detalhe FROM evento_auditoria WHERE tenant_id = ? AND tipo = ? ORDER BY id", String.class, tenant, tipo);
        }

        int avisos() {
            return jdbc.queryForObject("SELECT COUNT(*) FROM notificacao WHERE tenant_id = ? AND link = ?", Integer.class, tenant,
                    RevisaoAcessoJob.LINK);
        }
    }

    private ResultActions chamar(MockHttpServletRequestBuilder req, Pessoa quem, String corpo) throws Exception {
        req.header("Authorization", "Bearer " + quem.token());
        return mvc.perform(corpo == null ? req : req.contentType(MediaType.APPLICATION_JSON).content(corpo));
    }

    private JsonNode corpo(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    @Test
    void aberturaFotografaTodasAsPessoasInclusiveDesativadas() throws Exception {
        Conta a = new Conta();
        Pessoa beto = a.pessoa("Beto", Papel.USER);
        jdbc.update("UPDATE usuario SET ativo = 0, mfa_ativo = 1 WHERE id = ?", beto.id());

        JsonNode itens = corpo(chamar(post(ROTA), a.admin, null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.revisao.pendentes").value(2))).path("itens");

        assertThat(itens).hasSize(2);
        assertThat(itens.get(0).path("papel").asText()).isEqualTo("ADMIN");
        assertThat(itens.get(0).path("proprio").asBoolean()).isTrue();
        assertThat(itens.get(1).path("ativo").asBoolean()).isFalse();
        assertThat(itens.get(1).path("mfaAtivo").asBoolean()).isTrue();
        assertThat(Instant.parse(itens.get(1).path("ultimoAcesso").asText())).isCloseTo(Instant.now(), within(Duration.ofMinutes(5)));
        assertThat(a.eventos("REVISAO_ACESSO_ABERTA")).singleElement().asString().endsWith("pessoas=2");
        // Uma por vez, tambem no banco.
        chamar(post(ROTA), a.admin, null).andExpect(status().isConflict());
        assertThatThrownBy(() -> jdbc.update("INSERT INTO revisao_acesso (tenant_id, aberta_por, aberta_por_nome) VALUES (?, ?, 'x')",
                a.tenant, a.admin.id())).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void ultimoAcessoVemDaUltimaRenovacaoDeSessaoEFicaVazioParaQuemNuncaEntrou() throws Exception {
        Conta a = new Conta();
        Pessoa beto = a.pessoa("Beto", Papel.USER);
        Usuario nunca = usuarios.save(new Usuario(a.tenant, "Carla", "c" + UUID.randomUUID() + "@teste.com", "x", Papel.USER));
        // Entrou ha 40 dias e renovou a sessao ha 10 (validade de 1 dia nos testes).
        jdbc.update("UPDATE evento_auditoria SET ocorrido_em = DATEADD(DAY, -40, ocorrido_em) WHERE usuario_id = ?", beto.id());
        jdbc.update("UPDATE sessao SET expira_em = DATEADD(DAY, -9, SYSUTCDATETIME()) WHERE usuario_id = ?", beto.id());

        JsonNode itens = corpo(chamar(post(ROTA), a.admin, null)).path("itens");

        assertThat(Instant.parse(itens.get(1).path("ultimoAcesso").asText()))
                .isCloseTo(Instant.now().minus(Duration.ofDays(10)), within(Duration.ofMinutes(5)));
        assertThat(itens.get(2).path("usuarioId").asLong()).isEqualTo(nunca.getId());
        assertThat(itens.get(2).path("ultimoAcesso").isNull()).isTrue();
        assertThat(itens.get(2).path("convitePendente").asBoolean()).isTrue();
    }

    @Test
    void decisoesMudamOAcessoNaHoraEAConcluidaEImutavel() throws Exception {
        Conta a = new Conta();
        Pessoa outroAdmin = a.pessoa("Bia Admin", Papel.ADMIN);
        Pessoa financeiro = a.pessoa("Caio", Papel.FINANCEIRO);
        Pessoa operador = a.pessoa("=Duda", Papel.USER);
        long r = a.abrir();

        a.decidir(r, operador, "{\"decisao\":\"REMOVER_ACESSO\",\"justificativa\":\"  \"}", a.admin).andExpect(status().isBadRequest());
        a.decidir(r, financeiro, "{\"decisao\":\"ALTERAR_PAPEL\",\"justificativa\":\"x\"}", a.admin).andExpect(status().isBadRequest());
        a.decidir(r, financeiro, "{\"decisao\":\"ALTERAR_PAPEL\",\"novoPapel\":\"FINANCEIRO\",\"justificativa\":\"x\"}", a.admin)
                .andExpect(status().isBadRequest());
        a.decidir(r, operador, "{}", a.admin).andExpect(status().isBadRequest());

        a.decidir(r, operador, REMOVER, a.admin).andExpect(status().isOk());
        a.decidir(r, financeiro, "{\"decisao\":\"ALTERAR_PAPEL\",\"novoPapel\":\"USER\",\"justificativa\":\"Mudou de area\"}", a.admin)
                .andExpect(status().isOk());
        // Vale na hora: o papel e a situacao mudam e as sessoes caem.
        chamar(get("/api/v1/vagas"), operador, null).andExpect(status().isUnauthorized());
        chamar(get("/api/v1/vagas"), financeiro, null).andExpect(status().isUnauthorized());
        assertThat(usuarios.findById(operador.id()).orElseThrow().isAtivo()).isFalse();
        assertThat(usuarios.findById(financeiro.id()).orElseThrow().getPapel()).isEqualTo(Papel.USER);
        a.decidir(r, operador, MANTER, a.admin).andExpect(status().isConflict());

        // Ninguem aprova o proprio acesso quando ha outro administrador.
        a.decidir(r, a.admin, MANTER, a.admin).andExpect(status().isConflict());
        a.decidir(r, outroAdmin, MANTER, a.admin).andExpect(status().isOk());
        chamar(post(ROTA + "/" + r + "/concluir"), a.admin, null).andExpect(status().isConflict());
        chamar(get(ROTA + "/" + r + "/evidencia.csv"), a.admin, null).andExpect(status().isConflict());
        a.decidir(r, a.admin, MANTER, outroAdmin).andExpect(status().isOk());

        JsonNode concluida = corpo(chamar(post(ROTA + "/" + r + "/concluir"), a.admin, null).andExpect(status().isOk())).path("revisao");
        assertThat(concluida.path("papeisAlterados").asInt()).isEqualTo(1);
        assertThat(concluida.path("acessosRemovidos").asInt()).isEqualTo(1);
        assertThat(concluida.path("semSegundoRevisor").asInt()).isZero();
        assertThat(Instant.parse(concluida.path("proximaEm").asText()))
                .isCloseTo(Instant.now().plus(Duration.ofDays(90)), within(Duration.ofMinutes(5)));

        a.decidir(r, outroAdmin, REMOVER, a.admin).andExpect(status().isConflict());
        chamar(post(ROTA + "/" + r + "/concluir"), a.admin, null).andExpect(status().isConflict());
        assertThat(usuarios.findById(outroAdmin.id()).orElseThrow().isAtivo()).isTrue();

        String csv = chamar(get(ROTA + "/" + r + "/evidencia.csv"), a.admin, null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv.split("\r\n")).hasSize(5);
        assertThat(csv).contains("'=Duda").contains("Remover acesso;;Saiu da empresa;Ana Admin").contains("Alterar papel;Operador;Mudou de area")
                .doesNotContain("Sem segundo revisor");
        chamar(get(ROTA), a.admin, null).andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content[0].pessoas").value(4));
        chamar(get(ROTA + "/situacao"), a.admin, null).andExpect(jsonPath("$.vencida").value(false)).andExpect(jsonPath("$.abertaId").isEmpty());

        assertThat(a.eventos("REVISAO_ACESSO_DECISAO")).hasSize(4).first().asString()
                .isEqualTo("revisao=" + r + " usuario=" + operador.id() + " decisao=REMOVER_ACESSO");
        assertThat(a.eventos("REVISAO_ACESSO_CONCLUIDA")).hasSize(1);
        assertThat(a.eventos("REVISAO_ACESSO_EXPORTADA")).hasSize(1);
        assertThat(a.eventos("EQUIPE_ALTERADA")).hasSize(2);
        // Depois de concluida, da para abrir a proxima.
        a.abrir();
    }

    @Test
    void unicaAdministradoraConfirmaOProprioAcessoEFicaSinalizado() throws Exception {
        Conta a = new Conta();
        // Convite que nunca foi aceito nao conta como segundo administrador: travaria a conta.
        Usuario convidada = usuarios.save(new Usuario(a.tenant, "Zoe", "z" + UUID.randomUUID() + "@teste.com", "x", Papel.ADMIN));
        long r = a.abrir();
        a.decidir(r, a.admin, REMOVER, a.admin).andExpect(status().isBadRequest());
        a.decidir(r, a.admin, MANTER, a.admin).andExpect(status().isOk());
        a.decidir(r, new Pessoa(convidada.getId(), ""), MANTER, a.admin).andExpect(status().isOk());
        chamar(post(ROTA + "/" + r + "/concluir"), a.admin, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.revisao.semSegundoRevisor").value(1));
        assertThat(a.eventos("REVISAO_ACESSO_DECISAO").get(0)).endsWith("semSegundoRevisor=true");
        assertThat(chamar(get(ROTA + "/" + r + "/evidencia.csv"), a.admin, null).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8)).contains("Sem segundo revisor");
    }

    @Test
    void acessoMudadoForaDaRevisaoVoltaParaPendenteComOsDadosAtuais() throws Exception {
        Conta a = new Conta();
        Pessoa beto = a.pessoa("Beto", Papel.USER);
        long r = a.abrir();
        String equipe = "/api/v1/admin/equipe/" + beto.id();

        // Mudou antes da decisao: recusa e atualiza a fotografia.
        chamar(put(equipe), a.admin, "{\"papel\":\"FINANCEIRO\",\"ativo\":true}").andExpect(status().isOk());
        a.decidir(r, beto, MANTER, a.admin).andExpect(status().isConflict());
        assertThat(corpo(chamar(get(ROTA + "/" + r), a.admin, null)).path("itens").get(1).path("papel").asText()).isEqualTo("FINANCEIRO");
        a.decidir(r, beto, MANTER, a.admin).andExpect(status().isOk());
        a.decidir(r, a.admin, MANTER, a.admin).andExpect(status().isOk());

        // Mudou depois da decisao: a conclusao nao atesta um acesso que ninguem viu.
        chamar(put(equipe), a.admin, "{\"papel\":\"ADMIN\",\"ativo\":true}").andExpect(status().isOk());
        chamar(post(ROTA + "/" + r + "/concluir"), a.admin, null).andExpect(status().isConflict());
        chamar(get(ROTA + "/" + r), a.admin, null).andExpect(jsonPath("$.revisao.pendentes").value(1))
                .andExpect(jsonPath("$.itens[1].papel").value("ADMIN"));
    }

    @Test
    void soAdministradorDaPropriaContaAlcancaARevisao() throws Exception {
        Conta a = new Conta();
        Conta b = new Conta();
        long r = a.abrir();
        for (Pessoa p : List.of(a.pessoa("Caio", Papel.FINANCEIRO), a.pessoa("Duda", Papel.USER))) {
            chamar(post(ROTA), p, null).andExpect(status().isForbidden());
            chamar(get(ROTA + "/" + r), p, null).andExpect(status().isForbidden());
            chamar(get("/api/v1/admin/matriz-acesso"), p, null).andExpect(status().isForbidden());
        }
        chamar(get(ROTA + "/" + r), b.admin, null).andExpect(status().isNotFound());
        a.decidir(r, a.admin, MANTER, b.admin).andExpect(status().isNotFound());
        chamar(post(ROTA + "/" + r + "/concluir"), b.admin, null).andExpect(status().isNotFound());
        chamar(get(ROTA + "/" + r + "/evidencia.csv"), b.admin, null).andExpect(status().isNotFound());
        chamar(get(ROTA + "/situacao"), b.admin, null).andExpect(jsonPath("$.abertaId").isEmpty());

        // A revisao aberta em A nao impede B de abrir a sua, e o item de A nao e alcancado por dentro da revisao de B.
        long rb = b.abrir();
        chamar(put(ROTA + "/" + rb + "/itens/" + a.item(r, a.admin)), b.admin, MANTER).andExpect(status().isNotFound());
        assertThat(corpo(chamar(get(ROTA + "/" + rb), b.admin, null)).path("itens")).hasSize(1);
        assertThatThrownBy(() -> jdbc.update("INSERT INTO revisao_acesso_item (tenant_id, revisao_id, usuario_id, nome, email, papel, ativo, "
                + "convite_pendente, mfa_ativo) VALUES (?, ?, ?, 'x', 'x', 'USER', 1, 0, 0)", b.tenant, r, a.admin.id()))
                .isInstanceOf(DataIntegrityViolationException.class);
        chamar(get(ROTA), b.admin, null).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void lembreteSoVaiParaAdministradorDeContaVencidaENaoRepeteNaSemana() throws Exception {
        Conta nova = new Conta();
        Conta antiga = new Conta();
        antiga.pessoa("Caio", Papel.FINANCEIRO);
        jdbc.update("UPDATE tenant SET criado_em = DATEADD(DAY, -91, SYSUTCDATETIME()) WHERE id = ?", antiga.tenant);
        chamar(get(ROTA + "/situacao"), antiga.admin, null).andExpect(jsonPath("$.vencida").value(true));

        job.avisar();
        job.avisar();
        assertThat(nova.avisos()).isZero();
        assertThat(antiga.avisos()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT usuario_id FROM notificacao WHERE tenant_id = ?", Long.class, antiga.tenant))
                .isEqualTo(antiga.admin.id());

        jdbc.update("UPDATE notificacao SET criado_em = DATEADD(DAY, -7, criado_em) WHERE tenant_id = ?", antiga.tenant);
        job.avisar();
        assertThat(antiga.avisos()).isEqualTo(2);

        // Concluida, so volta a lembrar quando a proxima vencer.
        long r = antiga.abrir();
        for (JsonNode i : corpo(chamar(get(ROTA + "/" + r), antiga.admin, null)).path("itens")) {
            chamar(put(ROTA + "/" + r + "/itens/" + i.path("id").asLong()), antiga.admin, MANTER).andExpect(status().isOk());
        }
        chamar(post(ROTA + "/" + r + "/concluir"), antiga.admin, null).andExpect(status().isOk());
        jdbc.update("DELETE FROM notificacao WHERE tenant_id = ?", antiga.tenant);
        job.avisar();
        assertThat(antiga.avisos()).isZero();
        jdbc.update("UPDATE revisao_acesso SET proxima_em = SYSUTCDATETIME() WHERE id = ?", r);
        job.avisar();
        assertThat(antiga.avisos()).isEqualTo(1);
    }
}
