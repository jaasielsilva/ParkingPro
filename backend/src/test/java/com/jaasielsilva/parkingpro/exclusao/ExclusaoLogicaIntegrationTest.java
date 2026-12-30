package com.jaasielsilva.parkingpro.exclusao;

import com.jaasielsilva.parkingpro.ApiIntegrationTestBase;
import com.jaasielsilva.parkingpro.atendimento.AssistenteService;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.shared.Documento;
import com.jaasielsilva.parkingpro.shared.Fuso;
import com.jaasielsilva.parkingpro.tenant.TenantContext;
import com.jaasielsilva.parkingpro.user.Papel;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Exclusao logica de cliente, estacionamento e vaga: o que some, o que fica, como volta e quem pode. */
class ExclusaoLogicaIntegrationTest extends ApiIntegrationTestBase {

    private static final String MOTIVO = "{\"motivo\":\"cadastro errado\"}";

    @Autowired AssistenteService assistente;
    @Autowired ClienteRepository clientes;
    @Autowired TransactionTemplate tx;
    @Value("${spring.datasource.url}") String url;
    @Value("${spring.datasource.username}") String dono;
    @Value("${spring.datasource.password}") String senhaDono;

    @Test
    void clienteExcluidoSomeDasTelasMasOHistoricoMantemONome() throws Exception {
        Conta a = new Conta();
        long cliente = a.novoCliente(CPF);
        String mes = YearMonth.from(Fuso.hoje()).toString();
        long cobranca = a.cobrar(mes);
        long vaga = a.novaVaga();
        chamar(patch("/api/v1/vagas/" + vaga + "/status"), a.admin, "{\"status\":\"OCUPADA\",\"clienteId\":" + cliente + "}").andExpect(status().isOk());

        chamar(delete("/api/v1/clientes/" + cliente), a.admin, MOTIVO).andExpect(status().isConflict());
        chamar(post("/api/v1/pagamentos/baixa"), a.admin, "{\"mensalidadeId\":" + cobranca + "}").andExpect(status().isCreated());
        chamar(delete("/api/v1/clientes/" + cliente), a.admin, "{\"motivo\":\" \"}").andExpect(status().isBadRequest());
        chamar(delete("/api/v1/clientes/" + cliente), a.admin, MOTIVO).andExpect(status().isNoContent());
        chamar(delete("/api/v1/clientes/" + cliente), a.admin, MOTIVO).andExpect(status().isNotFound());

        // A linha continua no banco, marcada; a vaga foi liberada.
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cliente WHERE id = ? AND excluido_em IS NOT NULL AND excluido_por IS NOT NULL "
                + "AND exclusao_motivo = 'cadastro errado'", Integer.class, cliente)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM vaga WHERE id = ? AND cliente_id IS NULL", String.class, vaga)).isEqualTo("LIVRE");

        chamar(get("/api/v1/clientes"), a.admin, null).andExpect(jsonPath("$.totalElements").value(0));
        chamar(get("/api/v1/clientes?busca=maria"), a.admin, null).andExpect(jsonPath("$.totalElements").value(0));
        chamar(get("/api/v1/empresas"), a.admin, null).andExpect(jsonPath("$[0].mensalistas").value(0));
        chamar(get("/api/v1/mensalidades/previa?mes=2020-01"), a.admin, null).andExpect(jsonPath("$.novas").value(0));
        chamar(post("/api/v1/mensalidades/gerar?mes=2020-01"), a.admin, null).andExpect(jsonPath("$.geradas").value(0));
        chamar(put("/api/v1/clientes/" + cliente), a.admin, clienteJson(a.empresa, CPF, true)).andExpect(status().isNotFound());
        chamar(patch("/api/v1/vagas/" + vaga + "/status"), a.admin, "{\"status\":\"OCUPADA\",\"clienteId\":" + cliente + "}")
                .andExpect(status().isBadRequest());
        chamar(post("/api/v1/pagamentos/conciliacao"), a.admin, json.writeValueAsString(Map.of("csv", CPF + ";150,00;10/01/2020")))
                .andExpect(jsonPath("$.baixados").value(0)).andExpect(jsonPath("$.emConferencia").value(1));
        chamar(get("/api/v1/pagamentos?status=EM_CONFERENCIA"), a.admin, null)
                .andExpect(jsonPath("$.content[0].observacao").value("Documento nao cadastrado"))
                .andExpect(jsonPath("$.content[0].clienteNome").isEmpty());

        chamar(get("/api/v1/mensalidades/" + cobranca), a.admin, null).andExpect(jsonPath("$.clienteNome").value("Maria Silva"));
        chamar(get("/api/v1/pagamentos?status=CONFIRMADO"), a.admin, null).andExpect(jsonPath("$.content[0].clienteNome").value("Maria Silva"));
        chamar(get("/api/v1/dashboard"), a.admin, null).andExpect(jsonPath("$.ultimosPagamentos[0].clienteNome").value("Maria Silva"));
        assertThat(texto(chamar(get("/api/v1/relatorios/cobrancas.csv?mes=" + mes), a.admin, null))).contains("Maria Silva");
        // Pedidos do titular (LGPD) valem tambem para o excluido.
        chamar(get("/api/v1/relatorios/titular/" + cliente), a.admin, null).andExpect(status().isOk());
        assertThat(a.detalhes("CLIENTE_EXCLUIDO")).containsExactly("cliente=" + cliente + " vagasLiberadas=1");
    }

    @Test
    void documentoDeExcluidoFicaLivreERestaurarComConflitoERecusado() throws Exception {
        Conta a = new Conta();
        long antigo = a.novoCliente(CPF);
        chamar(post("/api/v1/clientes/" + antigo + "/restaurar"), a.admin, null).andExpect(status().isConflict());
        chamar(delete("/api/v1/clientes/" + antigo), a.admin, MOTIVO).andExpect(status().isNoContent());
        long novo = a.novoCliente(CPF);
        chamar(post("/api/v1/clientes/" + antigo + "/restaurar"), a.admin, null).andExpect(status().isConflict());
        chamar(post("/api/v1/pagamentos/conciliacao"), a.admin, json.writeValueAsString(Map.of("csv", CPF + ";1,00;10/01/2020")))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT cliente_id FROM pagamento WHERE tenant_id = ?", Long.class, a.tenant)).isEqualTo(novo);

        chamar(delete("/api/v1/clientes/" + novo), a.admin, MOTIVO).andExpect(status().isNoContent());
        chamar(get("/api/v1/clientes?situacao=EXCLUIDOS"), a.admin, null).andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].exclusaoMotivo").value("cadastro errado"));
        chamar(post("/api/v1/clientes/" + antigo + "/restaurar"), a.admin, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.excluidoEm").isEmpty()).andExpect(jsonPath("$.ativo").value(true));
        chamar(get("/api/v1/clientes"), a.admin, null).andExpect(jsonPath("$.totalElements").value(1));
        assertThat(a.detalhes("CLIENTE_RESTAURADO")).containsExactly("cliente=" + antigo);
    }

    @Test
    void estacionamentoSoSaiVazioELevaAsVagasEVoltaComElas() throws Exception {
        Conta a = new Conta();
        long cliente = a.novoCliente(CPF);
        long vaga = a.novaVaga();
        String rota = "/api/v1/empresas/" + a.empresa;
        chamar(delete(rota), a.admin, MOTIVO).andExpect(status().isConflict());
        chamar(delete("/api/v1/clientes/" + cliente), a.admin, MOTIVO).andExpect(status().isNoContent());
        chamar(patch("/api/v1/vagas/" + vaga + "/status"), a.admin, "{\"status\":\"OCUPADA\"}").andExpect(status().isOk());
        chamar(delete(rota), a.admin, MOTIVO).andExpect(status().isConflict());
        chamar(patch("/api/v1/vagas/" + vaga + "/status"), a.admin, "{\"status\":\"LIVRE\"}").andExpect(status().isOk());
        chamar(delete(rota), a.admin, MOTIVO).andExpect(status().isNoContent());

        chamar(get("/api/v1/empresas"), a.admin, null).andExpect(jsonPath("$.length()").value(0));
        chamar(get("/api/v1/empresas?situacao=EXCLUIDOS"), a.admin, null).andExpect(jsonPath("$[0].id").value(a.empresa));
        chamar(get("/api/v1/dashboard"), a.admin, null).andExpect(jsonPath("$.vagas.total").value(0))
                .andExpect(jsonPath("$.porEmpresa.length()").value(0));
        chamar(get("/api/v1/vagas"), a.admin, null).andExpect(jsonPath("$.vagas.length()").value(0));
        chamar(patch("/api/v1/vagas/" + vaga + "/status"), a.admin, "{\"status\":\"LIVRE\"}").andExpect(status().isNotFound());
        chamar(post("/api/v1/vagas/gerar"), a.admin, "{\"empresaId\":" + a.empresa + ",\"quantidade\":1}").andExpect(status().isBadRequest());
        chamar(post("/api/v1/clientes"), a.admin, clienteJson(a.empresa, Documento.cpfFicticio(9L), true)).andExpect(status().isBadRequest());
        chamar(post("/api/v1/clientes/" + cliente + "/restaurar"), a.admin, null).andExpect(status().isConflict());

        long outra = a.novaEmpresa("Centro");
        chamar(post(rota + "/restaurar"), a.admin, null).andExpect(status().isConflict());
        chamar(delete("/api/v1/empresas/" + outra), a.admin, MOTIVO).andExpect(status().isNoContent());
        chamar(post(rota + "/restaurar"), a.admin, null).andExpect(status().isOk()).andExpect(jsonPath("$.nome").value("Centro"));
        chamar(get("/api/v1/vagas"), a.admin, null).andExpect(jsonPath("$.vagas[0].id").value(vaga));
    }

    @Test
    void dinheiroDeEstacionamentoExcluidoContinuaNoFechamentoDoMes() throws Exception {
        Conta a = new Conta();
        long cliente = a.novoCliente(CPF);
        long cobranca = a.cobrar("2020-02");
        chamar(post("/api/v1/pagamentos/baixa"), a.admin, "{\"mensalidadeId\":" + cobranca + ",\"data\":\"2020-02-05\"}").andExpect(status().isCreated());
        chamar(delete("/api/v1/clientes/" + cliente), a.admin, MOTIVO).andExpect(status().isNoContent());
        chamar(delete("/api/v1/empresas/" + a.empresa), a.admin, MOTIVO).andExpect(status().isNoContent());
        chamar(get("/api/v1/dashboard?mes=2020-02"), a.admin, null).andExpect(jsonPath("$.porEmpresa[0].nome").value("Centro"))
                .andExpect(jsonPath("$.porEmpresa[0].percentual").value(100));
        chamar(get("/api/v1/mensalidades/" + cobranca), a.admin, null).andExpect(jsonPath("$.empresaNome").value("Centro"));
        assertThat(texto(chamar(get("/api/v1/relatorios/pagamentos.csv?mes=2020-02"), a.admin, null))).contains("Maria Silva").contains("Centro");
    }

    @Test
    void vagaOcupadaNaoSaiEANumeracaoNaoReaproveitaCodigo() throws Exception {
        Conta a = new Conta();
        long vaga = a.novaVaga();
        String rota = "/api/v1/vagas/" + vaga;
        chamar(patch(rota + "/status"), a.admin, "{\"status\":\"OCUPADA\"}").andExpect(status().isOk());
        chamar(delete(rota), a.admin, MOTIVO).andExpect(status().isConflict());
        chamar(patch(rota + "/status"), a.admin, "{\"status\":\"RESERVADA\"}").andExpect(status().isOk());
        chamar(delete(rota), a.admin, MOTIVO).andExpect(status().isNoContent());
        chamar(get("/api/v1/vagas"), a.admin, null).andExpect(jsonPath("$.resumo.total").value(0));
        chamar(get("/api/v1/vagas?situacao=EXCLUIDOS"), a.admin, null).andExpect(jsonPath("$.vagas[0].codigo").value("V001"));
        a.novaVaga();
        chamar(get("/api/v1/vagas"), a.admin, null).andExpect(jsonPath("$.vagas[0].codigo").value("V002"));

        jdbc.update("INSERT INTO vaga (tenant_id, empresa_id, codigo) VALUES (?, ?, 'V001')", a.tenant, a.empresa);
        chamar(post(rota + "/restaurar"), a.admin, null).andExpect(status().isConflict());
        jdbc.update("UPDATE vaga SET codigo = 'V003' WHERE tenant_id = ? AND codigo = 'V001' AND excluido_em IS NULL", a.tenant);
        chamar(post(rota + "/restaurar"), a.admin, null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("LIVRE"));
        assertThat(a.detalhes("VAGA_EXCLUIDA")).containsExactly("vaga=" + vaga);
        assertThat(a.detalhes("VAGA_RESTAURADA")).containsExactly("vaga=" + vaga);
    }

    @Test
    void soAdministradorExcluiRestauraEVeExcluidos() throws Exception {
        Conta a = new Conta();
        long cliente = a.novoCliente(CPF);
        long vaga = a.novaVaga();
        long excluido = a.novoCliente(Documento.cpfFicticio(5L));
        chamar(delete("/api/v1/clientes/" + excluido), a.admin, MOTIVO).andExpect(status().isNoContent());
        for (Papel papel : List.of(Papel.USER, Papel.FINANCEIRO)) {
            String token = a.pessoa(papel);
            for (String rota : List.of("/clientes/" + cliente, "/empresas/" + a.empresa, "/vagas/" + vaga)) {
                chamar(delete("/api/v1" + rota), token, MOTIVO).andExpect(status().isForbidden());
                chamar(post("/api/v1" + rota + "/restaurar"), token, null).andExpect(status().isForbidden());
            }
            for (String lista : List.of("/clientes", "/empresas", "/vagas")) {
                chamar(get("/api/v1" + lista + "?situacao=EXCLUIDOS"), token, null).andExpect(status().isForbidden());
            }
        }
        chamar(get("/api/v1/clientes/" + excluido), a.pessoa(Papel.FINANCEIRO), null).andExpect(status().isNotFound());
        chamar(get("/api/v1/clientes/" + excluido), a.admin, null).andExpect(jsonPath("$.exclusaoMotivo").value("cadastro errado"));
    }

    @Test
    void outraContaNaoExcluiNaoRestauraENaoVeExcluidos() throws Exception {
        Conta a = new Conta();
        Conta b = new Conta();
        long cliente = a.novoCliente(CPF);
        long vaga = a.novaVaga();
        List<String> rotas = List.of("/clientes/" + cliente, "/vagas/" + vaga, "/empresas/" + a.empresa);
        for (String rota : rotas) {
            chamar(delete("/api/v1" + rota), b.admin, MOTIVO).andExpect(status().isNotFound());
        }
        for (String rota : rotas) {
            chamar(delete("/api/v1" + rota), a.admin, MOTIVO).andExpect(status().isNoContent());
            chamar(post("/api/v1" + rota + "/restaurar"), b.admin, null).andExpect(status().isNotFound());
        }
        chamar(get("/api/v1/clientes?situacao=EXCLUIDOS"), b.admin, null).andExpect(jsonPath("$.totalElements").value(0));
        chamar(get("/api/v1/empresas?situacao=EXCLUIDOS"), b.admin, null).andExpect(jsonPath("$.length()").value(0));
        chamar(get("/api/v1/vagas?situacao=EXCLUIDOS"), b.admin, null).andExpect(jsonPath("$.vagas.length()").value(0));
        // O mesmo CPF excluido em A nao interfere no cadastro de B.
        b.novoCliente(CPF);
    }

    @Test
    void botNaoReconheceClienteExcluidoEReencontraOCadastroNovo() throws Exception {
        Conta a = new Conta();
        long antigo = a.novoCliente(CPF);
        jdbc.update("INSERT INTO atendimento_config (tenant_id, ativo, instancia) VALUES (?, 1, ?)", a.tenant, "b" + a.tenant);
        assertThat(respostaDoBot(a, "1")).contains("Maria");
        chamar(delete("/api/v1/clientes/" + antigo), a.admin, MOTIVO).andExpect(status().isNoContent());
        assertThat(respostaDoBot(a, "2")).doesNotContain("Maria");
        long conversa = jdbc.queryForObject("SELECT id FROM atendimento_conversa WHERE tenant_id = ?", Long.class, a.tenant);
        chamar(get("/api/v1/atendimento/conversas/" + conversa), a.admin, null).andExpect(jsonPath("$.cliente").isEmpty())
                .andExpect(jsonPath("$.conversa.nome").value("Maria Silva"));
        long novo = a.novoCliente(CPF);
        assertThat(respostaDoBot(a, "3")).contains("Maria");
        assertThat(jdbc.queryForObject("SELECT cliente_id FROM atendimento_conversa WHERE tenant_id = ?", Long.class, a.tenant)).isEqualTo(novo);
    }

    private String respostaDoBot(Conta a, String externalId) {
        TenantContext.set(a.tenant);
        try {
            assertThat(assistente.receber("5511988887777", null, "menu", externalId)).isTrue();
        } finally {
            TenantContext.clear();
        }
        return jdbc.queryForObject("SELECT TOP 1 conteudo FROM atendimento_mensagem WHERE tenant_id = ? AND direcao = 'SAIDA' ORDER BY id DESC",
                String.class, a.tenant);
    }

    @Test
    void edicaoQueJaEstavaAbertaNaoDesfazAExclusao() throws Exception {
        Conta a = new Conta();
        long cliente = a.novoCliente(CPF);
        TenantContext.set(a.tenant);
        try {
            tx.executeWithoutResult(s -> {
                var c = clientes.findById(cliente).orElseThrow();
                // Outra pessoa exclui entre a leitura e a gravacao (conexao fora desta transacao).
                excluirPorFora(cliente);
                c.atualizar(a.empresa, "Outro nome", null, null, new BigDecimal("10.00"), 1, true);
            });
        } finally {
            TenantContext.clear();
        }
        assertThat(jdbc.queryForObject("SELECT nome FROM cliente WHERE id = ? AND excluido_em IS NOT NULL", String.class, cliente))
                .isEqualTo("Outro nome");
    }

    private void excluirPorFora(long cliente) {
        try (Connection c = DriverManager.getConnection(url, dono, senhaDono); Statement st = c.createStatement()) {
            st.executeUpdate("UPDATE cliente SET excluido_em = SYSUTCDATETIME(), excluido_por = 1 WHERE id = " + cliente);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Aplica o grants.sql real e entra com o usuario de runtime: apagar e negado no banco, nao so no codigo. */
    @Test
    void usuarioDeRuntimeNaoApagaCadastroNemMexeNaAuditoria() throws Exception {
        Conta a = new Conta();
        long cliente = a.novoCliente(CPF);
        String usuario = "app_teste_grants";
        String senha = "Grants-Teste-2026";
        jdbc.execute("IF OBJECT_ID('dbo.schema_version') IS NULL CREATE TABLE dbo.schema_version (script VARCHAR(200) NOT NULL)");
        String grants = Files.readString(Path.of("../database/post/grants.sql"))
                .replace("$(APP_DB_USER)", usuario).replace("$(APP_DB_PASSWORD)", senha);
        jdbc.execute(grants);
        try (Connection c = DriverManager.getConnection(url, usuario, senha); Statement st = c.createStatement()) {
            for (String tabela : List.of("cliente", "empresa", "vaga", "usuario", "pagamento", "mensalidade", "evento_auditoria")) {
                assertThatThrownBy(() -> st.executeUpdate("DELETE FROM dbo." + tabela + " WHERE id = -1")).as(tabela)
                        .isInstanceOf(SQLException.class).hasMessageContaining("DELETE permission was denied");
            }
            assertThatThrownBy(() -> st.executeUpdate("UPDATE dbo.evento_auditoria SET detalhe = 'x' WHERE id = -1"))
                    .hasMessageContaining("UPDATE permission was denied");
            assertThatCode(() -> st.executeUpdate("UPDATE dbo.cliente SET excluido_em = SYSUTCDATETIME() WHERE id = " + cliente))
                    .doesNotThrowAnyException();
        }
    }
}
