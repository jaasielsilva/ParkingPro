package com.jaasielsilva.parkingpro.cobranca;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jaasielsilva.parkingpro.IntegrationTestBase;
import com.jaasielsilva.parkingpro.mail.AccountMailer;
import com.jaasielsilva.parkingpro.shared.Documento;
import com.jaasielsilva.parkingpro.tenant.Tenant;
import com.jaasielsilva.parkingpro.tenant.TenantRepository;
import com.jaasielsilva.parkingpro.user.Papel;
import com.jaasielsilva.parkingpro.user.Usuario;
import com.jaasielsilva.parkingpro.user.UsuarioRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Cobrancas, clientes, relatorios e equipe ponta a ponta (SQL Server real): regras, papeis, auditoria e isolamento. */
@SpringBootTest
@AutoConfigureMockMvc
class CobrancasIntegrationTest extends IntegrationTestBase {

    private static final String SENHA = "senha-forte-123";
    private static final String CPF = "52998224725";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UsuarioRepository usuarios;
    @Autowired TenantRepository tenants;
    @Autowired PasswordEncoder encoder;
    @MockitoBean AccountMailer mailer;

    /** Conta nova com um administrador, um estacionamento e um mensalista de R$ 150,00. */
    private final class Conta {
        final long tenant = tenants.nextId();
        final String admin;
        final long empresa;
        final long cliente;

        Conta() throws Exception {
            tenants.save(new Tenant(tenant, "Org " + tenant));
            admin = pessoa(Papel.ADMIN);
            empresa = id(chamar(post("/api/v1/empresas"), admin, "{\"nome\":\"Centro\"}").andExpect(status().isCreated()));
            cliente = novoCliente(CPF);
        }

        String pessoa(Papel papel) throws Exception {
            String email = "p" + UUID.randomUUID().toString().substring(0, 8) + "@teste.com";
            Usuario u = new Usuario(tenant, "Pessoa " + papel, email, encoder.encode(SENHA), papel);
            u.marcarEmailVerificado();
            usuarios.save(u);
            return login(email, SENHA);
        }

        long novoCliente(String documento) throws Exception {
            return id(chamar(post("/api/v1/clientes"), admin, clienteJson(documento, "(11) 98888-7777"))
                    .andExpect(status().isCreated()));
        }

        String clienteJson(String documento, String telefone) {
            return "{\"empresaId\":" + empresa + ",\"nome\":\"Maria Silva\",\"documento\":\"" + documento
                    + "\",\"placa\":\"ABC1D23\",\"telefone\":\"" + telefone + "\",\"email\":\"maria@teste.com\","
                    + "\"valorMensalidade\":150.00,\"diaVencimento\":5}";
        }

        /** Emite a competencia e devolve a cobranca do mensalista. */
        long cobrar(String mes) throws Exception {
            chamar(post("/api/v1/mensalidades/gerar?mes=" + mes), admin, null).andExpect(status().isCreated());
            return corpo(chamar(get("/api/v1/mensalidades?mes=" + mes), admin, null)).path("content").get(0).path("id").asLong();
        }

        long emConferencia(String linha) throws Exception {
            chamar(post("/api/v1/pagamentos/conciliacao"), admin, json.writeValueAsString(Map.of("csv", linha)))
                    .andExpect(jsonPath("$.emConferencia").value(1));
            return corpo(chamar(get("/api/v1/pagamentos?status=EM_CONFERENCIA"), admin, null)).path("content").get(0).path("id").asLong();
        }

        int eventos(String tipo) {
            return jdbc.queryForObject("SELECT COUNT(*) FROM evento_auditoria WHERE tenant_id = ? AND tipo = ?", Integer.class, tenant, tipo);
        }
    }

    private String login(String email, String senha) throws Exception {
        return corpo(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("email", email, "senha", senha)))).andExpect(status().isOk()))
                .path("accessToken").asText();
    }

    private ResultActions chamar(MockHttpServletRequestBuilder req, String token, String corpo) throws Exception {
        req.header("Authorization", "Bearer " + token);
        return mvc.perform(corpo == null ? req : req.contentType(MediaType.APPLICATION_JSON).content(corpo));
    }

    private JsonNode corpo(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private long id(ResultActions r) throws Exception {
        return corpo(r).path("id").asLong();
    }

    @Test
    void conferenciaExigeMotivoParaDiferencaEMostraCobrancaDeOutroMes() throws Exception {
        Conta a = new Conta();
        long antiga = a.cobrar("2020-03");
        long pagamento = a.emConferencia(CPF + ";145,50;10/03/2020");

        // A cobranca antiga aparece para conferir: a busca e por cliente, em qualquer mes.
        chamar(get("/api/v1/mensalidades/abertas?clienteId=" + a.cliente), a.admin, null)
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].competencia").value("2020-03"));
        chamar(post("/api/v1/pagamentos/" + pagamento + "/confirmar"), a.admin, "{\"mensalidadeId\":" + antiga + "}")
                .andExpect(status().isBadRequest());
        chamar(post("/api/v1/pagamentos/" + pagamento + "/confirmar"), a.admin,
                "{\"mensalidadeId\":" + antiga + ",\"motivo\":\"Desconto combinado\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.ajuste").value(-4.5));
        // O total recebido e o que entrou, nao o valor cheio da cobranca.
        chamar(get("/api/v1/mensalidades/resumo?mes=2020-03"), a.admin, null)
                .andExpect(jsonPath("$.recebido").value(145.5)).andExpect(jsonPath("$.vencido").value(0));
        chamar(get("/api/v1/pagamentos/mensalidade/" + antiga), a.admin, null)
                .andExpect(jsonPath("$[0].observacao").value("Desconto combinado"));
    }

    @Test
    void duasConferenciasSimultaneasDoMesmoPagamentoSoUmaPassa() throws Exception {
        Conta a = new Conta();
        long m1 = a.cobrar("2020-04");
        long m2 = a.cobrar("2020-05");
        long pagamento = a.emConferencia(CPF + ";99,00;10/04/2020");

        CyclicBarrier juntos = new CyclicBarrier(2);
        List<Callable<Integer>> tarefas = new ArrayList<>();
        for (long m : new long[]{m1, m2}) {
            tarefas.add(() -> {
                juntos.await();
                return chamar(post("/api/v1/pagamentos/" + pagamento + "/confirmar"), a.admin,
                        "{\"mensalidadeId\":" + m + ",\"motivo\":\"x\"}").andReturn().getResponse().getStatus();
            });
        }
        List<Integer> status = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            for (var f : pool.invokeAll(tarefas)) {
                status.add(f.get());
            }
        }
        assertThat(status).containsExactlyInAnyOrder(200, 409);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mensalidade WHERE tenant_id = ? AND status = 'PAGA'",
                Integer.class, a.tenant)).isEqualTo(1);
    }

    @Test
    void pixIguaisEntramOsDoisERejeitadoPodeSerReimportado() throws Exception {
        Conta a = new Conta();
        Conta b = new Conta();
        a.cobrar("2020-08");
        a.cobrar("2020-09");
        String linha = CPF + ";150,00;10/08/2020";
        String dois = json.writeValueAsString(Map.of("csv", linha + "\n" + linha));

        // O primeiro da baixa; o segundo igual entra, mas espera alguem conferir.
        chamar(post("/api/v1/pagamentos/conciliacao"), a.admin, dois).andExpect(jsonPath("$.baixados").value(1))
                .andExpect(jsonPath("$.emConferencia").value(1)).andExpect(jsonPath("$.duplicados").value(0));
        chamar(post("/api/v1/pagamentos/conciliacao"), a.admin, dois).andExpect(jsonPath("$.duplicados").value(2));
        // O que a outra conta importou nao conta como repeticao.
        chamar(post("/api/v1/pagamentos/conciliacao"), b.admin, dois).andExpect(jsonPath("$.duplicados").value(0));

        long segundo = corpo(chamar(get("/api/v1/pagamentos?status=EM_CONFERENCIA"), a.admin, null))
                .path("content").get(0).path("id").asLong();
        chamar(post("/api/v1/pagamentos/" + segundo + "/rejeitar"), a.admin, "{\"motivo\":\"engano\"}").andExpect(status().isOk());
        chamar(post("/api/v1/pagamentos/conciliacao"), a.admin, dois).andExpect(jsonPath("$.duplicados").value(1))
                .andExpect(jsonPath("$.baixados").value(0)).andExpect(jsonPath("$.emConferencia").value(1));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mensalidade WHERE tenant_id = ? AND status = 'PAGA'",
                Integer.class, a.tenant)).isEqualTo(1);
    }

    @Test
    void mesmaPlanilhaEnviadaDuasVezesAoMesmoTempoNaoDuplica() throws Exception {
        Conta a = new Conta();
        String csv = json.writeValueAsString(Map.of("csv", CPF + ";77,00;10/10/2020"));
        CyclicBarrier juntos = new CyclicBarrier(2);
        Callable<Integer> envio = () -> {
            juntos.await();
            return chamar(post("/api/v1/pagamentos/conciliacao"), a.admin, csv).andReturn().getResponse().getStatus();
        };
        List<Integer> status = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            for (var f : pool.invokeAll(List.of(envio, envio))) {
                status.add(f.get());
            }
        }
        assertThat(status).contains(200).allMatch(s -> s == 200 || s == 409);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM pagamento WHERE tenant_id = ?", Integer.class, a.tenant)).isEqualTo(1);
    }

    @Test
    void bancoRecusaSegundoPagamentoConfirmadoDaMesmaCobrancaEChaveRepetida() throws Exception {
        Conta a = new Conta();
        long m = a.cobrar("2020-06");
        chamar(post("/api/v1/pagamentos/baixa"), a.admin, "{\"mensalidadeId\":" + m + ",\"data\":\"2020-06-05\"}")
                .andExpect(status().isCreated());
        String sql = "INSERT INTO pagamento (tenant_id, mensalidade_id, valor, pago_em, origem, status, criado_por, criado_em, chave_externa) "
                + "SELECT TOP 1 tenant_id, ?, valor, pago_em, origem, status, criado_por, criado_em, ? FROM pagamento WHERE tenant_id = ?";
        assertThatThrownBy(() -> jdbc.update(sql, m, null, a.tenant)).isInstanceOf(DataIntegrityViolationException.class);
        jdbc.update(sql, null, "k1", a.tenant);
        assertThatThrownBy(() -> jdbc.update(sql, null, "k1", a.tenant)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void emissaoTemPreviaECancelamentoExigeMotivoEFicaAuditado() throws Exception {
        Conta a = new Conta();
        chamar(get("/api/v1/mensalidades/previa?mes=2020-07"), a.admin, null).andExpect(jsonPath("$.novas").value(1))
                .andExpect(jsonPath("$.total").value(150.0)).andExpect(jsonPath("$.problemas.length()").value(0));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM mensalidade WHERE tenant_id = ?", Integer.class, a.tenant)).isZero();
        long m = a.cobrar("2020-07");
        chamar(post("/api/v1/mensalidades/" + m + "/cancelar"), a.admin, "{\"motivo\":\" \"}").andExpect(status().isBadRequest());
        chamar(post("/api/v1/mensalidades/" + m + "/cancelar"), a.admin, "{\"motivo\":\"Saiu antes do mes\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.cancelamentoMotivo").value("Saiu antes do mes"));
        assertThat(a.eventos("MENSALIDADES_GERADAS")).isEqualTo(1);
        assertThat(a.eventos("MENSALIDADE_CANCELADA")).isEqualTo(1);
    }

    @Test
    void filtrosDeCobrancaValemParaTodosOsMeses() throws Exception {
        Conta a = new Conta();
        a.cobrar("2020-08");
        a.cobrar("2020-09");
        chamar(get("/api/v1/mensalidades?mes=todos&situacao=VENCIDAS"), a.admin, null).andExpect(jsonPath("$.totalElements").value(2));
        chamar(get("/api/v1/mensalidades?mes=todos&situacao=A_VENCER"), a.admin, null).andExpect(jsonPath("$.totalElements").value(0));
        chamar(get("/api/v1/mensalidades?mes=2020-08&busca=maria&empresaId=" + a.empresa), a.admin, null)
                .andExpect(jsonPath("$.totalElements").value(1));
        chamar(get("/api/v1/mensalidades?mes=todos&busca=ninguem"), a.admin, null).andExpect(jsonPath("$.totalElements").value(0));
        chamar(get("/api/v1/clientes"), a.admin, null).andExpect(jsonPath("$.content[0].vencidas").value(2));
    }

    @Test
    void listaMascaraDadosEFichaCompletaFicaAuditada() throws Exception {
        Conta a = new Conta();
        String lista = chamar(get("/api/v1/clientes"), a.admin, null).andReturn().getResponse().getContentAsString();
        assertThat(lista).doesNotContain(CPF).doesNotContain("98888").doesNotContain("maria@teste.com").contains("***.982.247-**");
        assertThat(a.eventos("CLIENTE_DADOS_CONSULTADOS")).isZero();
        chamar(get("/api/v1/clientes/" + a.cliente), a.admin, null).andExpect(jsonPath("$.documento").value(CPF));
        assertThat(a.eventos("CLIENTE_DADOS_CONSULTADOS")).isEqualTo(1);
        // A auditoria guarda os nomes dos campos, nunca os valores.
        chamar(put("/api/v1/clientes/" + a.cliente), a.admin, a.clienteJson(CPF, "(11) 97777-0000")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT detalhe FROM evento_auditoria WHERE tenant_id = ? AND tipo = 'CLIENTE_ALTERADO'",
                String.class, a.tenant)).isEqualTo("cliente=" + a.cliente + " campos=telefone");
    }

    @Test
    void documentoInvalidoNaoEntraNoCadastro() throws Exception {
        Conta a = new Conta();
        chamar(post("/api/v1/clientes"), a.admin, a.clienteJson("12345678900", "")).andExpect(status().isBadRequest());
        chamar(put("/api/v1/clientes/" + a.cliente), a.admin, a.clienteJson("12345678900", "")).andExpect(status().isBadRequest());
        chamar(post("/api/v1/empresas"), a.admin, "{\"nome\":\"X\",\"cnpj\":\"11.222.333/0001-80\"}").andExpect(status().isBadRequest());
        chamar(post("/api/v1/empresas"), a.admin, "{\"nome\":\"X\",\"cnpj\":\"11.222.333/0001-81\"}").andExpect(status().isCreated());
    }

    @Test
    void eliminarContatosPreservaHistoricoEExigeContaQuitada() throws Exception {
        Conta a = new Conta();
        long m = a.cobrar("2020-10");
        chamar(post("/api/v1/clientes/" + a.cliente + "/eliminar-contatos"), a.admin, null).andExpect(status().isConflict());
        chamar(post("/api/v1/pagamentos/baixa"), a.admin, "{\"mensalidadeId\":" + m + "}").andExpect(status().isCreated());
        chamar(get("/api/v1/relatorios/titular/" + a.cliente), a.admin, null)
                .andExpect(jsonPath("$.cobrancas.length()").value(1)).andExpect(jsonPath("$.pagamentos.length()").value(1));
        chamar(post("/api/v1/clientes/" + a.cliente + "/eliminar-contatos"), a.admin, null).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT CONCAT(ativo, '|', placa, telefone, email, '|', documento) FROM cliente WHERE id = ?",
                String.class, a.cliente)).isEqualTo("0||" + CPF);
        assertThat(a.eventos("DADOS_EXPORTADOS")).isEqualTo(1);
    }

    @Test
    void operadorNaoVeDinheiroEFinanceiroNaoAdministra() throws Exception {
        Conta a = new Conta();
        long m = a.cobrar("2020-11");
        String operador = a.pessoa(Papel.USER);
        String financeiro = a.pessoa(Papel.FINANCEIRO);
        for (String rota : List.of("/mensalidades", "/mensalidades/resumo", "/mensalidades/" + m, "/pagamentos",
                "/relatorios/cobrancas.csv", "/relatorios/pagamentos.csv", "/clientes/" + a.cliente, "/admin/equipe")) {
            chamar(get("/api/v1" + rota), operador, null).andExpect(status().isForbidden());
        }
        chamar(post("/api/v1/pagamentos/baixa"), operador, "{\"mensalidadeId\":" + m + "}").andExpect(status().isForbidden());
        chamar(post("/api/v1/clientes"), operador, a.clienteJson("12345678909", "")).andExpect(status().isForbidden());
        chamar(get("/api/v1/clientes"), operador, null).andExpect(status().isOk());
        chamar(get("/api/v1/dashboard"), operador, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.cobrancas").isEmpty()).andExpect(jsonPath("$.recebido").isEmpty());

        chamar(post("/api/v1/mensalidades/gerar?mes=2020-12"), financeiro, null).andExpect(status().isForbidden());
        chamar(post("/api/v1/mensalidades/" + m + "/cancelar"), financeiro, "{\"motivo\":\"x\"}").andExpect(status().isForbidden());
        chamar(post("/api/v1/clientes/" + a.cliente + "/eliminar-contatos"), financeiro, null).andExpect(status().isForbidden());
        chamar(get("/api/v1/relatorios/titular/" + a.cliente), financeiro, null).andExpect(status().isForbidden());
        chamar(get("/api/v1/admin/equipe"), financeiro, null).andExpect(status().isForbidden());
        chamar(post("/api/v1/pagamentos/baixa"), financeiro, "{\"mensalidadeId\":" + m + "}").andExpect(status().isCreated());
        chamar(get("/api/v1/dashboard?mes=2020-11"), financeiro, null).andExpect(jsonPath("$.cobrancas.recebido").value(150.0));
    }

    @Test
    void outraContaNaoAlcancaCobrancaClienteRelatorioNemEquipe() throws Exception {
        Conta a = new Conta();
        Conta b = new Conta();
        long m = a.cobrar("2021-01");
        long pagamento = a.emConferencia(CPF + ";10,00;10/01/2021");
        long mb = b.cobrar("2021-01");

        for (String rota : List.of("/mensalidades/" + m, "/clientes/" + a.cliente, "/relatorios/titular/" + a.cliente)) {
            chamar(get("/api/v1" + rota), b.admin, null).andExpect(status().isNotFound());
        }
        chamar(get("/api/v1/mensalidades/cliente/" + a.cliente), b.admin, null).andExpect(jsonPath("$.length()").value(0));
        chamar(get("/api/v1/mensalidades/abertas?clienteId=" + a.cliente), b.admin, null).andExpect(jsonPath("$.length()").value(0));
        chamar(get("/api/v1/pagamentos/mensalidade/" + m), b.admin, null).andExpect(jsonPath("$.length()").value(0));
        chamar(post("/api/v1/mensalidades/" + m + "/cancelar"), b.admin, "{\"motivo\":\"x\"}").andExpect(status().isNotFound());
        chamar(post("/api/v1/clientes/" + a.cliente + "/eliminar-contatos"), b.admin, null).andExpect(status().isNotFound());
        chamar(post("/api/v1/pagamentos/" + pagamento + "/confirmar"), b.admin, "{\"mensalidadeId\":" + mb + ",\"motivo\":\"x\"}")
                .andExpect(status().isNotFound());
        // Pagamento proprio nao quita cobranca de outra conta.
        long pb = b.emConferencia(CPF + ";10,00;10/01/2021");
        chamar(post("/api/v1/pagamentos/" + pb + "/confirmar"), b.admin, "{\"mensalidadeId\":" + m + ",\"motivo\":\"x\"}")
                .andExpect(status().isBadRequest());

        String csv = chamar(get("/api/v1/relatorios/cobrancas.csv?mes=2021-01"), b.admin, null).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv.split("\r\n")).hasSize(2);
        long pessoaA = corpo(chamar(get("/api/v1/admin/equipe"), a.admin, null)).get(0).path("id").asLong();
        chamar(put("/api/v1/admin/equipe/" + pessoaA), b.admin, "{\"papel\":\"USER\",\"ativo\":false}").andExpect(status().isNotFound());
        chamar(post("/api/v1/admin/equipe/" + pessoaA + "/convite"), b.admin, null).andExpect(status().isNotFound());
        chamar(get("/api/v1/admin/equipe"), b.admin, null).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void conviteCriaSenhaPeloLinkEMudarOPapelEncerraASessao() throws Exception {
        Conta a = new Conta();
        String email = "novo" + UUID.randomUUID().toString().substring(0, 8) + "@teste.com";
        long novo = id(chamar(post("/api/v1/admin/equipe"), a.admin,
                "{\"nome\":\"Beto\",\"email\":\"" + email + "\",\"papel\":\"FINANCEIRO\"}").andExpect(status().isCreated())
                .andExpect(jsonPath("$.convitePendente").value(true)));
        ArgumentCaptor<String> token = ArgumentCaptor.forClass(String.class);
        verify(mailer).sendInvite(eq(email), any(), token.capture());
        mvc.perform(post("/api/v1/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("token", token.getValue(), "novaSenha", SENHA)))).andExpect(status().isOk());
        String beto = login(email, SENHA);
        chamar(get("/api/v1/pagamentos"), beto, null).andExpect(status().isOk());

        chamar(put("/api/v1/admin/equipe/" + novo), a.admin, "{\"papel\":\"USER\",\"ativo\":true}").andExpect(status().isOk());
        chamar(get("/api/v1/pagamentos"), beto, null).andExpect(status().isUnauthorized());
        chamar(get("/api/v1/pagamentos"), login(email, SENHA), null).andExpect(status().isForbidden());

        long eu = corpo(chamar(get("/api/v1/auth/me"), a.admin, null)).path("id").asLong();
        chamar(put("/api/v1/admin/equipe/" + eu), a.admin, "{\"papel\":\"USER\",\"ativo\":true}").andExpect(status().isBadRequest());
        chamar(post("/api/v1/admin/equipe"), a.admin, "{\"nome\":\"Outro\",\"email\":\"" + email + "\",\"papel\":\"USER\"}")
                .andExpect(status().isConflict());
    }

    @Test
    void vagaSoAceitaMensalistaDoMesmoEstacionamento() throws Exception {
        Conta a = new Conta();
        chamar(post("/api/v1/vagas/gerar"), a.admin, "{\"empresaId\":" + a.empresa + ",\"quantidade\":1}").andExpect(status().isCreated());
        long vaga = corpo(chamar(get("/api/v1/vagas"), a.admin, null)).path("vagas").get(0).path("id").asLong();
        long outra = id(chamar(post("/api/v1/empresas"), a.admin, "{\"nome\":\"Shopping\"}"));
        long deFora = id(chamar(post("/api/v1/clientes"), a.admin,
                a.clienteJson(Documento.cpfFicticio(123L), "").replace("\"empresaId\":" + a.empresa, "\"empresaId\":" + outra)));
        String corpo = "{\"status\":\"OCUPADA\",\"clienteId\":%d}";
        chamar(patch("/api/v1/vagas/" + vaga + "/status"), a.admin, corpo.formatted(deFora)).andExpect(status().isBadRequest());
        chamar(patch("/api/v1/vagas/" + vaga + "/status"), a.admin, corpo.formatted(a.cliente)).andExpect(jsonPath("$.clienteNome").value("Maria Silva"));
        chamar(get("/api/v1/empresas"), a.admin, null).andExpect(jsonPath("$[0].vagas").value(1))
                .andExpect(jsonPath("$[0].ocupadas").value(1)).andExpect(jsonPath("$[0].mensalistas").value(1));
    }

    @Test
    void operadorNaoDescobreDocumentoPelaBuscaNemDividaPeloAtendimento() throws Exception {
        Conta a = new Conta();
        a.cobrar("2021-01");
        long conversa = conversa(a, "5511988887777", a.cliente);
        String operador = a.pessoa(Papel.USER);
        for (String busca : List.of(CPF, "982247", "529.982.247-25")) {
            chamar(get("/api/v1/clientes").param("busca", busca), operador, null).andExpect(jsonPath("$.totalElements").value(0));
            chamar(get("/api/v1/clientes").param("busca", busca), a.admin, null).andExpect(jsonPath("$.totalElements").value(1));
        }
        chamar(get("/api/v1/clientes").param("busca", "maria"), operador, null).andExpect(jsonPath("$.totalElements").value(1));

        chamar(get("/api/v1/atendimento/conversas/" + conversa), operador, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.cliente.nome").value("Maria Silva")).andExpect(jsonPath("$.cliente.telefone").doesNotExist())
                .andExpect(jsonPath("$.cliente.mensalidadesAbertas").isEmpty()).andExpect(jsonPath("$.cliente.totalAberto").isEmpty());
        chamar(get("/api/v1/atendimento/conversas/" + conversa), a.pessoa(Papel.FINANCEIRO), null)
                .andExpect(jsonPath("$.cliente.mensalidadesAbertas").value(1)).andExpect(jsonPath("$.cliente.totalAberto").value(150.0));
    }

    @Test
    void eliminarContatosLevaAsConversasEOsEmailsSoDesteCliente() throws Exception {
        Conta a = new Conta();
        Conta b = new Conta();
        conversa(a, "5511988887777", a.cliente);
        conversa(a, "551188887777", null); // o mesmo celular sem o nono digito, de antes do cadastro
        conversa(a, "5511900001111", null);
        conversa(b, "5511988887777", b.cliente);
        for (Conta c : List.of(a, b)) {
            jdbc.update("INSERT INTO email_outbox (tenant_id, destinatario, assunto, corpo) VALUES (?, 'maria@teste.com', 'x', 'y')", c.tenant);
        }

        chamar(get("/api/v1/relatorios/titular/" + a.cliente), a.admin, null).andExpect(jsonPath("$.conversas.length()").value(2))
                .andExpect(jsonPath("$.conversas[0].mensagens[0].texto").value("oi")).andExpect(jsonPath("$.conversas[0].pedidos[0]").value("segunda via"));
        chamar(post("/api/v1/clientes/" + a.cliente + "/eliminar-contatos"), a.admin, null).andExpect(status().isOk());

        assertThat(jdbc.queryForList("SELECT telefone FROM atendimento_conversa WHERE tenant_id = ?", String.class, a.tenant))
                .containsExactly("5511900001111");
        for (String tabela : List.of("atendimento_mensagem", "atendimento_pedido", "atendimento_envio")) {
            assertThat(contar(tabela, a.tenant)).isEqualTo(1);
            assertThat(contar(tabela, b.tenant)).isEqualTo(1);
        }
        assertThat(contar("email_outbox", a.tenant)).isZero();
        assertThat(contar("email_outbox", b.tenant)).isEqualTo(1);
    }

    @Test
    void pagadorCadastradoDepoisDaImportacaoEReconhecidoSemPedirMotivo() throws Exception {
        Conta a = new Conta();
        String outro = Documento.cpfFicticio(77L);
        long pagamento = a.emConferencia(outro + ";150,00;10/02/2021");
        long novo = a.novoCliente(outro);
        chamar(get("/api/v1/pagamentos?status=EM_CONFERENCIA"), a.admin, null)
                .andExpect(jsonPath("$.content[0].clienteId").value(novo)).andExpect(jsonPath("$.content[0].clienteNome").value("Maria Silva"));
        a.cobrar("2021-02");
        long m = corpo(chamar(get("/api/v1/mensalidades/cliente/" + novo), a.admin, null)).get(0).path("id").asLong();
        assertThat(jdbc.queryForObject("SELECT cliente_id FROM mensalidade WHERE id = ?", Long.class, m)).isEqualTo(novo);
        chamar(post("/api/v1/pagamentos/" + pagamento + "/confirmar"), a.admin, "{\"mensalidadeId\":" + m + "}").andExpect(status().isOk());
        String csv = chamar(get("/api/v1/relatorios/cobrancas.csv?mes=2021-02"), a.admin, null).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv).contains("150,00;150,00;PAGA").contains("150,00;;VENCIDA");
    }

    @Test
    void doisAdministradoresNaoConseguemSeRebaixarAoMesmoTempo() throws Exception {
        Conta a = new Conta();
        String outro = a.pessoa(Papel.ADMIN);
        long idA = corpo(chamar(get("/api/v1/auth/me"), a.admin, null)).path("id").asLong();
        long idOutro = corpo(chamar(get("/api/v1/auth/me"), outro, null)).path("id").asLong();
        CyclicBarrier juntos = new CyclicBarrier(2);
        List<Callable<Integer>> tarefas = new ArrayList<>();
        for (var par : List.of(Map.entry(a.admin, idOutro), Map.entry(outro, idA))) {
            tarefas.add(() -> {
                juntos.await();
                return chamar(put("/api/v1/admin/equipe/" + par.getValue()), par.getKey(), "{\"papel\":\"USER\",\"ativo\":true}")
                        .andReturn().getResponse().getStatus();
            });
        }
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            for (var f : pool.invokeAll(tarefas)) {
                assertThat(f.get()).isIn(200, 401, 409);
            }
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM usuario WHERE tenant_id = ? AND papel = 'ADMIN' AND ativo = 1",
                Integer.class, a.tenant)).isEqualTo(1);
    }

    @Test
    void rotaInexistenteResponde404() throws Exception {
        chamar(get("/api/v1/nao-existe"), new Conta().admin, null).andExpect(status().isNotFound());
    }

    private int contar(String tabela, long tenant) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + tabela + " WHERE tenant_id = ?", Integer.class, tenant);
    }

    /** Conversa com uma mensagem, o registro de envio e um pedido. */
    private long conversa(Conta a, String telefone, Long cliente) {
        long id = jdbc.queryForObject("INSERT INTO atendimento_conversa (tenant_id, telefone, cliente_id) OUTPUT INSERTED.id VALUES (?, ?, ?)",
                Long.class, a.tenant, telefone, cliente);
        jdbc.update("INSERT INTO atendimento_mensagem (tenant_id, conversa_id, direcao, origem, conteudo) VALUES (?, ?, 'ENTRADA', 'CONTATO', 'oi')",
                a.tenant, id);
        jdbc.update("INSERT INTO atendimento_envio (tenant_id, mensagem_id, canal, instancia, telefone, status) "
                + "SELECT tenant_id, id, 'waha', 's', ?, 'ENVIADO' FROM atendimento_mensagem WHERE conversa_id = ?", telefone, id);
        jdbc.update("INSERT INTO atendimento_pedido (tenant_id, conversa_id, cliente_id, nome, telefone, motivo) VALUES (?, ?, ?, 'M', ?, 'segunda via')",
                a.tenant, id, cliente, telefone);
        return id;
    }
}
