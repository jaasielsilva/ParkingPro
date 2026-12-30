package com.jaasielsilva.parkingpro.audit;

import com.fasterxml.jackson.databind.JsonNode;
import com.jaasielsilva.parkingpro.ApiIntegrationTestBase;
import com.jaasielsilva.parkingpro.shared.Fuso;
import com.jaasielsilva.parkingpro.user.Papel;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static com.jaasielsilva.parkingpro.audit.TipoEvento.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Trilha de auditoria ponta a ponta: cobertura dos endpoints, conteudo dos eventos, consulta, exportacao e isolamento. */
class AuditoriaIntegrationTest extends ApiIntegrationTestBase {

    /** Endpoint que altera algo -> evento que ele grava. Endpoint novo entra aqui ou em ISENTOS (com o motivo). */
    private static final Map<String, TipoEvento> AUDITADOS = new HashMap<>();
    /** Endpoint que altera algo e nao gera evento de sucesso -> por que. */
    private static final Map<String, String> ISENTOS = Map.of(
            "POST /api/v1/auth/refresh", "renovacao automatica a cada poucos minutos; so o reuso suspeito vira evento",
            "POST /api/v1/atendimento/conversas/{id}/lida", "marca de leitura, disparada ao abrir a conversa",
            "POST /api/v1/notificacoes/lidas", "marca de leitura do proprio sino",
            "POST /api/v1/atendimento/webhook/{canal}", "entrada automatica de mensagem, sem usuario; a recusa vira evento",
            "POST /api/v1/cobrancas/webhook/asaas/{conta}", "aviso automatico, sem usuario; a recusa e a mudanca de situacao viram evento",
            "POST /api/v1/cobrancas/{id}/atualizar", "so consulta o Asaas; o que mudar vira COBRANCA_SITUACAO e PAGAMENTO_ASAAS");

    static {
        String v = "/api/v1";
        AUDITADOS.put("POST " + v + "/auth/register", CADASTRO);
        AUDITADOS.put("POST " + v + "/auth/login", LOGIN_SUCESSO);
        AUDITADOS.put("POST " + v + "/auth/mfa/verify", LOGIN_SUCESSO);
        AUDITADOS.put("POST " + v + "/auth/logout", LOGOUT);
        AUDITADOS.put("POST " + v + "/auth/logout-all", LOGOUT_TODOS);
        AUDITADOS.put("POST " + v + "/auth/verify-email", EMAIL_VERIFICADO);
        AUDITADOS.put("POST " + v + "/auth/resend-verification", EMAIL_VERIFICACAO_REENVIADA);
        AUDITADOS.put("POST " + v + "/auth/forgot-password", SENHA_RESET_SOLICITADO);
        AUDITADOS.put("POST " + v + "/auth/reset-password", SENHA_REDEFINIDA);
        AUDITADOS.put("POST " + v + "/auth/change-password", SENHA_ALTERADA);
        AUDITADOS.put("POST " + v + "/auth/mfa/setup", MFA_CONFIGURACAO_INICIADA);
        AUDITADOS.put("POST " + v + "/auth/mfa/enable", MFA_HABILITADO);
        AUDITADOS.put("POST " + v + "/auth/mfa/disable", MFA_DESABILITADO);
        AUDITADOS.put("POST " + v + "/admin/equipe", EQUIPE_CONVITE);
        AUDITADOS.put("POST " + v + "/admin/equipe/{id}/convite", EQUIPE_CONVITE);
        AUDITADOS.put("PUT " + v + "/admin/equipe/{id}", EQUIPE_ALTERADA);
        AUDITADOS.put("POST " + v + "/admin/revisoes-acesso", REVISAO_ACESSO_ABERTA);
        AUDITADOS.put("PUT " + v + "/admin/revisoes-acesso/{id}/itens/{itemId}", REVISAO_ACESSO_DECISAO);
        AUDITADOS.put("POST " + v + "/admin/revisoes-acesso/{id}/concluir", REVISAO_ACESSO_CONCLUIDA);
        AUDITADOS.put("POST " + v + "/admin/demo", DADOS_DEMONSTRACAO_CRIADOS);
        AUDITADOS.put("POST " + v + "/clientes", CLIENTE_CADASTRADO);
        AUDITADOS.put("PUT " + v + "/clientes/{id}", CLIENTE_ALTERADO);
        AUDITADOS.put("DELETE " + v + "/clientes/{id}", CLIENTE_EXCLUIDO);
        AUDITADOS.put("POST " + v + "/clientes/{id}/restaurar", CLIENTE_RESTAURADO);
        AUDITADOS.put("POST " + v + "/clientes/{id}/eliminar-contatos", CLIENTE_CONTATOS_ELIMINADOS);
        AUDITADOS.put("POST " + v + "/empresas", ESTACIONAMENTO_CADASTRADO);
        AUDITADOS.put("PUT " + v + "/empresas/{id}", ESTACIONAMENTO_ALTERADO);
        AUDITADOS.put("DELETE " + v + "/empresas/{id}", ESTACIONAMENTO_EXCLUIDO);
        AUDITADOS.put("POST " + v + "/empresas/{id}/restaurar", ESTACIONAMENTO_RESTAURADO);
        AUDITADOS.put("POST " + v + "/vagas/gerar", VAGAS_GERADAS);
        AUDITADOS.put("PATCH " + v + "/vagas/{id}/status", VAGA_ALTERADA);
        AUDITADOS.put("DELETE " + v + "/vagas/{id}", VAGA_EXCLUIDA);
        AUDITADOS.put("POST " + v + "/vagas/{id}/restaurar", VAGA_RESTAURADA);
        AUDITADOS.put("POST " + v + "/mensalidades/gerar", MENSALIDADES_GERADAS);
        AUDITADOS.put("POST " + v + "/mensalidades/{id}/cancelar", MENSALIDADE_CANCELADA);
        AUDITADOS.put("POST " + v + "/cobrancas/mensalidade/{mensalidadeId}", COBRANCA_EMITIDA);
        AUDITADOS.put("POST " + v + "/cobrancas/emitir", COBRANCA_EMITIDA);
        AUDITADOS.put("POST " + v + "/cobrancas/{id}/tentar-de-novo", COBRANCA_EMITIDA);
        AUDITADOS.put("POST " + v + "/cobrancas/{id}/cancelar", COBRANCA_CANCELADA);
        AUDITADOS.put("POST " + v + "/cobrancas/{id}/estornar", COBRANCA_ESTORNO);
        AUDITADOS.put("PUT " + v + "/recebimento/conta", ASAAS_CONTA_CONECTADA);
        AUDITADOS.put("PUT " + v + "/recebimento/conta/opcoes", ASAAS_CONTA_ALTERADA);
        AUDITADOS.put("POST " + v + "/recebimento/conta/verificar", ASAAS_CONTA_ALTERADA);
        AUDITADOS.put("POST " + v + "/recebimento/conta/desconectar", ASAAS_CONTA_DESCONECTADA);
        AUDITADOS.put("POST " + v + "/pagamentos/baixa", PAGAMENTO_BAIXA);
        AUDITADOS.put("POST " + v + "/pagamentos/comprovante", COMPROVANTE_REENVIADO);
        AUDITADOS.put("POST " + v + "/pagamentos/conciliacao", CONCILIACAO_IMPORTADA);
        AUDITADOS.put("POST " + v + "/pagamentos/{id}/confirmar", PAGAMENTO_CONFERIDO);
        AUDITADOS.put("POST " + v + "/pagamentos/{id}/rejeitar", PAGAMENTO_CONFERIDO);
        AUDITADOS.put("PUT " + v + "/atendimento/config", ATENDIMENTO_CONFIG_ALTERADA);
        AUDITADOS.put("POST " + v + "/atendimento/config/token", ATENDIMENTO_TOKEN_GERADO);
        AUDITADOS.put("POST " + v + "/atendimento/config/conexao/conectar", ATENDIMENTO_WHATSAPP_CONECTADO);
        AUDITADOS.put("POST " + v + "/atendimento/config/conexao/desconectar", ATENDIMENTO_WHATSAPP_DESCONECTADO);
        AUDITADOS.put("PATCH " + v + "/atendimento/pedidos/{id}", ATENDIMENTO_PEDIDO_ALTERADO);
        AUDITADOS.put("POST " + v + "/atendimento/conversas/{id}/assumir", ATENDIMENTO_CONVERSA_ASSUMIDA);
        AUDITADOS.put("POST " + v + "/atendimento/conversas/{id}/mensagens", ATENDIMENTO_MENSAGEM_ENVIADA);
        AUDITADOS.put("POST " + v + "/atendimento/conversas/{id}/finalizar", ATENDIMENTO_CONVERSA_FINALIZADA);
    }

    @Autowired @Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping rotas;
    @Autowired AuditService audit;
    @Autowired TransactionTemplate tx;

    @Test
    void todoEndpointQueAlteraAlgoEstaClassificadoNaAuditoria() {
        Set<String> reais = new TreeSet<>();
        rotas.getHandlerMethods().forEach((info, metodo) -> {
            if (!metodo.getBeanType().getPackageName().startsWith("com.jaasielsilva")) {
                return;
            }
            Set<RequestMethod> verbos = info.getMethodsCondition().getMethods();
            assertThat(verbos).as("sem verbo declarado, aceita todos: " + metodo).isNotEmpty();
            for (RequestMethod verbo : verbos) {
                if (verbo != RequestMethod.GET) {
                    info.getPatternValues().forEach(p -> reais.add(verbo + " " + p));
                }
            }
        });
        Set<String> classificados = new TreeSet<>(AUDITADOS.keySet());
        classificados.addAll(ISENTOS.keySet());
        assertThat(classificados).as("faltando = endpoint novo: classifique em AUDITADOS ou ISENTOS; sobrando = rota que nao existe mais")
                .containsExactlyInAnyOrderElementsOf(reais);
        assertThat(AUDITADOS.keySet()).doesNotContainAnyElementsOf(ISENTOS.keySet());
    }

    @Test
    void estacionamentoEVagaGeramUmEventoPorMudancaESemValores() throws Exception {
        Conta a = new Conta();
        String rota = "/api/v1/empresas/" + a.empresa;
        chamar(put(rota), a.admin, "{\"nome\":\"Nome Novo\"}").andExpect(status().isOk());
        chamar(put(rota), a.admin, "{\"nome\":\"Nome Novo\"}").andExpect(status().isOk());
        assertThat(a.detalhes("ESTACIONAMENTO_CADASTRADO")).containsExactly("estacionamento=" + a.empresa);
        assertThat(a.detalhes("ESTACIONAMENTO_ALTERADO")).containsExactly("estacionamento=" + a.empresa + " campos=nome");

        long cliente = a.novoCliente(CPF);
        long vaga = a.novaVaga();
        String corpo = "{\"status\":\"OCUPADA\",\"clienteId\":" + cliente + "}";
        chamar(patch("/api/v1/vagas/" + vaga + "/status"), a.admin, corpo).andExpect(status().isOk());
        chamar(patch("/api/v1/vagas/" + vaga + "/status"), a.admin, corpo).andExpect(status().isOk());
        chamar(patch("/api/v1/vagas/" + vaga + "/status"), a.admin, "{\"status\":\"LIVRE\"}").andExpect(status().isOk());
        assertThat(a.detalhes("VAGAS_GERADAS")).containsExactly("estacionamento=" + a.empresa + " quantidade=1");
        assertThat(a.detalhes("VAGA_ALTERADA")).containsExactly("vaga=" + vaga + " de=LIVRE para=OCUPADA cliente=" + cliente,
                "vaga=" + vaga + " de=OCUPADA para=LIVRE clienteAnterior=" + cliente);
    }

    @Test
    void atendimentoRegistraSoIdsENuncaOTexto() throws Exception {
        when(waha.disponivel()).thenReturn(true);
        Conta a = new Conta();
        chamar(put("/api/v1/atendimento/config"), a.admin, "{\"canal\":\"waha\",\"instancia\":\"s" + a.tenant + "\",\"ativo\":true}")
                .andExpect(status().isOk());
        long conversa = jdbc.queryForObject("INSERT INTO atendimento_conversa (tenant_id, telefone) OUTPUT INSERTED.id VALUES (?, '5511977776666')",
                Long.class, a.tenant);
        long pedido = jdbc.queryForObject("INSERT INTO atendimento_pedido (tenant_id, conversa_id, nome, telefone, motivo) "
                + "OUTPUT INSERTED.id VALUES (?, ?, 'M', '5511977776666', 'x')", Long.class, a.tenant, conversa);
        String rota = "/api/v1/atendimento/conversas/" + conversa;
        chamar(patch("/api/v1/atendimento/pedidos/" + pedido), a.admin, "{\"status\":\"NOVO\",\"observacao\":\"segredo-da-observacao\"}")
                .andExpect(status().isOk());
        // Recusada (ninguem assumiu): nao pode virar evento de sucesso.
        chamar(post(rota + "/mensagens"), a.admin, "{\"texto\":\"segredo-do-texto\"}").andExpect(status().isConflict());
        assertThat(a.detalhes("ATENDIMENTO_MENSAGEM_ENVIADA")).isEmpty();
        chamar(post(rota + "/assumir"), a.admin, null).andExpect(status().isOk());
        chamar(post(rota + "/assumir"), a.admin, null).andExpect(status().isOk());
        long mensagem = id(chamar(post(rota + "/mensagens"), a.admin, "{\"texto\":\"segredo-do-texto\"}").andExpect(status().isCreated()));
        chamar(post(rota + "/finalizar"), a.admin, null).andExpect(status().isOk());

        assertThat(a.detalhes("ATENDIMENTO_PEDIDO_ALTERADO")).containsExactly("pedido=" + pedido + " status=NOVO campos=observacao");
        assertThat(a.detalhes("ATENDIMENTO_CONVERSA_ASSUMIDA")).containsExactly("conversa=" + conversa);
        assertThat(a.detalhes("ATENDIMENTO_MENSAGEM_ENVIADA")).containsExactly("conversa=" + conversa + " mensagem=" + mensagem);
        assertThat(a.detalhes("ATENDIMENTO_CONVERSA_FINALIZADA")).containsExactly("conversa=" + conversa);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM evento_auditoria WHERE tenant_id = ? AND (detalhe LIKE '%segredo%' "
                + "OR detalhe LIKE '%97777%')", Integer.class, a.tenant)).isZero();
    }

    @Test
    void acessoNegadoGeraUmEventoSoSemQueryString() throws Exception {
        Conta a = new Conta();
        String operador = a.pessoa(Papel.USER);
        // Regra por URL (SecurityConfig) e regra por metodo (@PreAuthorize) chegam por caminhos diferentes.
        chamar(get("/api/v1/admin/auditoria?pessoa=1"), operador, null).andExpect(status().isForbidden());
        chamar(get("/api/v1/mensalidades?busca=maria"), operador, null).andExpect(status().isForbidden());
        chamar(delete("/api/v1/clientes/1"), operador, "{\"motivo\":\"x\"}").andExpect(status().isForbidden());
        chamar(get("/api/v1/clientes?situacao=EXCLUIDOS"), operador, null).andExpect(status().isForbidden());
        assertThat(a.detalhes("ACESSO_NEGADO")).containsExactly("GET /api/v1/admin/auditoria", "GET /api/v1/mensalidades",
                "DELETE /api/v1/clientes/1", "GET /api/v1/clientes");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM evento_auditoria WHERE tenant_id = ? AND tipo = 'ACESSO_NEGADO' "
                + "AND resultado = 'FALHA' AND usuario_id IS NOT NULL AND ip IS NOT NULL", Integer.class, a.tenant)).isEqualTo(4);
        // Sem login e 401, nao 403: nao ha a quem atribuir.
        mvc.perform(get("/api/v1/clientes")).andExpect(status().isUnauthorized());
    }

    @Test
    void operacaoDesfeitaNaoDeixaEventoDeSucessoMasMantemODeFalha() throws Exception {
        Conta a = new Conta();
        tx.executeWithoutResult(s -> {
            audit.sucesso(CLIENTE_CADASTRADO, 1L, a.tenant, "desfeito");
            audit.falha(LOGIN_FALHA, 1L, a.tenant, null, "fica");
            s.setRollbackOnly();
        });
        tx.executeWithoutResult(s -> audit.sucesso(CLIENTE_ALTERADO, 1L, a.tenant, "confirmado"));
        assertThat(a.detalhes("CLIENTE_CADASTRADO")).isEmpty();
        assertThat(a.detalhes("LOGIN_FALHA")).containsExactly("fica");
        assertThat(a.detalhes("CLIENTE_ALTERADO")).containsExactly("confirmado");
    }

    @Test
    void consultaFiltraPaginaMostraNomeERotuloEFicaRegistrada() throws Exception {
        Conta a = new Conta();
        a.novoCliente(CPF);
        long eu = corpo(chamar(get("/api/v1/auth/me"), a.admin, null)).path("id").asLong();
        String rota = "/api/v1/admin/auditoria";
        chamar(get(rota + "?modulo=CLIENTES"), a.admin, null).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].rotulo").value("Cliente cadastrado"))
                .andExpect(jsonPath("$.content[0].moduloRotulo").value("Clientes"))
                .andExpect(jsonPath("$.content[0].usuarioNome").value("Pessoa ADMIN"));
        String hoje = Fuso.hoje().toString();
        chamar(get(rota + "?modulo=CLIENTES&de=" + hoje + "&ate=" + hoje + "&pessoa=" + eu + "&resultado=SUCESSO"), a.admin, null)
                .andExpect(jsonPath("$.totalElements").value(1));
        chamar(get(rota + "?ate=" + Fuso.hoje().minusDays(1)), a.admin, null).andExpect(jsonPath("$.totalElements").value(0));
        chamar(get(rota + "?resultado=FALHA"), a.admin, null).andExpect(jsonPath("$.totalElements").value(0));
        chamar(get(rota + "?pessoa=" + (eu + 1_000_000)), a.admin, null).andExpect(jsonPath("$.totalElements").value(0));
        assertThat(a.detalhes("AUDITORIA_CONSULTADA")).hasSize(5).first().isEqualTo("pagina=0 modulo=CLIENTES");

        // ateId congela a lista: os eventos gerados pela propria consulta nao empurram as linhas.
        JsonNode primeira = corpo(chamar(get(rota + "?size=3"), a.admin, null));
        long topo = primeira.path("content").get(0).path("id").asLong();
        JsonNode segunda = corpo(chamar(get(rota + "?size=3&page=1&ateId=" + topo), a.admin, null));
        assertThat(segunda.path("totalElements").asLong()).isEqualTo(primeira.path("totalElements").asLong());
        assertThat(segunda.path("content").get(0).path("id").asLong()).isLessThan(primeira.path("content").get(2).path("id").asLong());

        for (String ruim : new String[]{"?de=ontem", "?modulo=NADA", "?de=2026-12-10&ate=2026-12-01", "?ate=9999-12-31"}) {
            chamar(get(rota + ruim), a.admin, null).andExpect(status().isBadRequest());
        }
    }

    @Test
    void exportacaoNeutralizaFormulaEFicaRegistrada() throws Exception {
        Conta a = new Conta();
        audit.falha(LOGIN_FALHA, null, a.tenant, "=cmd()@x.com", "tentativa; com separador");
        String csv = texto(chamar(get("/api/v1/admin/auditoria.csv?resultado=FALHA"), a.admin, null).andExpect(status().isOk()));
        assertThat(csv.split("\r\n")).hasSize(2);
        assertThat(csv).contains("Falha ao entrar;LOGIN_FALHA;FALHA").contains(";'=cmd()@x.com;").contains("\"tentativa; com separador\"");
        assertThat(a.detalhes("AUDITORIA_EXPORTADA")).containsExactly("linhas=1 resultado=FALHA");
    }

    @Test
    void auditoriaDeUmaContaNaoApareceNaOutraEESoDoAdministrador() throws Exception {
        Conta a = new Conta();
        Conta b = new Conta();
        long deA = corpo(chamar(get("/api/v1/auth/me"), a.admin, null)).path("id").asLong();
        JsonNode vistos = corpo(chamar(get("/api/v1/admin/auditoria?size=200"), b.admin, null)).path("content");
        assertThat(vistos).isNotEmpty().allSatisfy(e -> assertThat(e.path("usuarioId").asLong()).isNotEqualTo(deA));
        chamar(get("/api/v1/admin/auditoria?pessoa=" + deA), b.admin, null).andExpect(jsonPath("$.totalElements").value(0));
        assertThat(texto(chamar(get("/api/v1/admin/auditoria.csv?pessoa=" + deA), b.admin, null)).split("\r\n")).hasSize(1);
        for (Papel papel : new Papel[]{Papel.USER, Papel.FINANCEIRO}) {
            String token = a.pessoa(papel);
            chamar(get("/api/v1/admin/auditoria"), token, null).andExpect(status().isForbidden());
            chamar(get("/api/v1/admin/auditoria.csv"), token, null).andExpect(status().isForbidden());
        }
    }
}
