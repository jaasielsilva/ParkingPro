package com.jaasielsilva.parkingpro;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jaasielsilva.parkingpro.atendimento.canal.WahaClient;
import com.jaasielsilva.parkingpro.mail.AccountMailer;
import com.jaasielsilva.parkingpro.tenant.Tenant;
import com.jaasielsilva.parkingpro.tenant.TenantRepository;
import com.jaasielsilva.parkingpro.user.Papel;
import com.jaasielsilva.parkingpro.user.Usuario;
import com.jaasielsilva.parkingpro.user.UsuarioRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Apoio aos testes que exercitam a API inteira: contas isoladas, pessoas com papel e chamadas autenticadas. */
@SpringBootTest(properties = "app.demo.enabled=true")
@AutoConfigureMockMvc
public abstract class ApiIntegrationTestBase extends IntegrationTestBase {

    protected static final String CPF = "52998224725";
    private static final String SENHA = "senha-forte-123";

    @Autowired protected MockMvc mvc;
    @Autowired protected ObjectMapper json;
    @Autowired protected JdbcTemplate jdbc;
    @Autowired UsuarioRepository usuarios;
    @Autowired TenantRepository tenants;
    @Autowired PasswordEncoder encoder;
    @MockitoBean protected AccountMailer mailer;
    @MockitoBean protected WahaClient waha;

    /** Conta nova com um administrador e um estacionamento. */
    protected final class Conta {
        public final long tenant = tenants.nextId();
        public final String admin;
        public final long empresa;

        public Conta() throws Exception {
            tenants.save(new Tenant(tenant, "Org " + tenant));
            admin = pessoa(Papel.ADMIN);
            empresa = novaEmpresa("Centro");
        }

        public String pessoa(Papel papel) throws Exception {
            String email = "p" + UUID.randomUUID().toString().substring(0, 8) + "@teste.com";
            Usuario u = new Usuario(tenant, "Pessoa " + papel, email, encoder.encode(SENHA), papel);
            u.marcarEmailVerificado();
            usuarios.save(u);
            return corpo(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("email", email, "senha", SENHA)))).andExpect(status().isOk()))
                    .path("accessToken").asText();
        }

        public long novaEmpresa(String nome) throws Exception {
            return id(chamar(post("/api/v1/empresas"), admin, "{\"nome\":\"" + nome + "\"}").andExpect(status().isCreated()));
        }

        public long novoCliente(String documento) throws Exception {
            return id(chamar(post("/api/v1/clientes"), admin, clienteJson(empresa, documento, true)).andExpect(status().isCreated()));
        }

        /** Gera uma vaga e devolve o id dela (a de maior codigo). */
        public long novaVaga() throws Exception {
            chamar(post("/api/v1/vagas/gerar"), admin, "{\"empresaId\":" + empresa + ",\"quantidade\":1}").andExpect(status().isCreated());
            JsonNode vagas = corpo(chamar(get("/api/v1/vagas?empresaId=" + empresa), admin, null)).path("vagas");
            return vagas.get(vagas.size() - 1).path("id").asLong();
        }

        /** Emite a competencia e devolve a unica cobranca dela. */
        public long cobrar(String mes) throws Exception {
            chamar(post("/api/v1/mensalidades/gerar?mes=" + mes), admin, null).andExpect(status().isCreated());
            return corpo(chamar(get("/api/v1/mensalidades?mes=" + mes), admin, null)).path("content").get(0).path("id").asLong();
        }

        public List<String> detalhes(String tipo) {
            return jdbc.queryForList("SELECT detalhe FROM evento_auditoria WHERE tenant_id = ? AND tipo = ? ORDER BY id",
                    String.class, tenant, tipo);
        }
    }

    protected static String clienteJson(long empresa, String documento, boolean ativo) {
        return "{\"empresaId\":" + empresa + ",\"nome\":\"Maria Silva\",\"documento\":\"" + documento
                + "\",\"placa\":\"ABC1D23\",\"telefone\":\"(11) 98888-7777\",\"email\":\"maria@teste.com\","
                + "\"valorMensalidade\":150.00,\"diaVencimento\":5,\"ativo\":" + ativo + "}";
    }

    protected ResultActions chamar(MockHttpServletRequestBuilder req, String token, String corpo) throws Exception {
        req.header("Authorization", "Bearer " + token);
        return mvc.perform(corpo == null ? req : req.contentType(MediaType.APPLICATION_JSON).content(corpo));
    }

    protected JsonNode corpo(ResultActions r) throws Exception {
        return json.readTree(texto(r));
    }

    protected static String texto(ResultActions r) throws Exception {
        return r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    protected long id(ResultActions r) throws Exception {
        return corpo(r).path("id").asLong();
    }
}
