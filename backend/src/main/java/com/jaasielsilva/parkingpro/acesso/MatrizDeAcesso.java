package com.jaasielsilva.parkingpro.acesso;

import com.jaasielsilva.parkingpro.user.Papel;

import java.util.List;

/**
 * Matriz de acesso do produto: quem pode o que, em portugues. NAO autoriza nada (isso e do SecurityConfig, do
 * {@code @PreAuthorize} e dos services); descreve. O MatrizDeAcessoIntegrationTest chama cada endpoint com cada papel e falha
 * se a descricao nao bater com a regra real ou se um endpoint novo ficar de fora.
 *
 * <p>Endpoint novo: acrescente-o a uma linha de {@link #LINHAS} (ou crie outra), no modulo dele, e regenere o documento com
 * {@code mvn test -Dtest=MatrizDeAcessoTest -Dmatriz.atualizar=true}. Se ele nao for de um modulo (publico ou da propria
 * conta), vai em {@link #EXCECOES}, com o motivo.
 */
public final class MatrizDeAcesso {

    /** {@code restricao} nula = pode sem ressalva (ou nao pode). */
    public record Acesso(boolean permitido, String restricao) {
    }

    /** {@code endpoints} no formato "METODO /caminho", igual ao mapeado no controller. */
    public record Linha(String modulo, String acao, Acesso administrador, Acesso financeiro, Acesso operador, List<String> endpoints) {

        public Acesso de(Papel papel) {
            return switch (papel) {
                case ADMIN -> administrador;
                case FINANCEIRO -> financeiro;
                case USER -> operador;
            };
        }
    }

    public record Perfil(Papel papel, String rotulo, String resumo, List<String> faz, List<String> naoFaz) {
    }

    public enum TipoExcecao { PUBLICO, PROPRIA_CONTA }

    public record Excecao(String endpoint, TipoExcecao tipo, String motivo) {
    }

    private static final Acesso PODE = new Acesso(true, null);
    private static final Acesso NAO = new Acesso(false, null);

    public static final List<Perfil> PERFIS = List.of(
            new Perfil(Papel.ADMIN, "Administrador", "Responde pela conta: faz tudo, inclusive decidir quem entra.",
                    List.of("tudo o que o Financeiro e o Operador fazem",
                            "cadastra estacionamentos e cria vagas",
                            "emite e cancela cobranças",
                            "conecta a conta do Asaas e estorna pagamentos",
                            "convida pessoas, muda papéis, desativa e revisa acessos",
                            "configura o WhatsApp e consulta a auditoria",
                            "atende pedidos de privacidade (exportar dados do titular e eliminar contatos)"),
                    List.of("alterar o próprio acesso: outro administrador precisa fazer isso",
                            "deixar a conta sem nenhum administrador ativo",
                            "ver dados de outra conta")),
            new Perfil(Papel.FINANCEIRO, "Financeiro", "Cuida do dinheiro e do cadastro de clientes.",
                    List.of("tudo o que o Operador faz",
                            "vê cobranças, recebimentos e os valores do painel",
                            "dá baixa, importa a planilha e confere pagamentos",
                            "cadastra e altera clientes, com a ficha completa",
                            "exporta os relatórios do mês"),
                    List.of("emitir ou cancelar cobranças, nem estornar pagamentos",
                            "conectar a conta do Asaas",
                            "cadastrar estacionamentos ou criar vagas",
                            "convidar pessoas, mudar papéis ou ver a auditoria",
                            "configurar o WhatsApp",
                            "exportar os dados do titular ou eliminar contatos")),
            new Perfil(Papel.USER, "Operador", "Trabalha no pátio e no atendimento.",
                    List.of("vê o mapa e muda a situação das vagas",
                            "atende as conversas e os pedidos do WhatsApp",
                            "consulta a lista de clientes com documento e telefone mascarados"),
                    List.of("ver cobranças, recebimentos, relatórios ou os valores do painel",
                            "abrir a ficha completa, cadastrar ou alterar clientes",
                            "buscar clientes por CPF ou CNPJ",
                            "administrar estacionamentos, equipe, WhatsApp ou auditoria")));

    public static final List<Linha> LINHAS = List.of(
            // ---- Início ----
            linha("Início", "Ver o painel do mês", PODE, PODE, com("só a ocupação das vagas, sem valores"),
                    "GET /api/v1/dashboard"),

            // ---- Cobranças ----
            linha("Cobranças", "Ver cobranças, histórico do cliente e totais do mês",
                    com("documento mascarado"), com("documento mascarado"), NAO,
                    "GET /api/v1/mensalidades", "GET /api/v1/mensalidades/{id}", "GET /api/v1/mensalidades/abertas",
                    "GET /api/v1/mensalidades/cliente/{clienteId}", "GET /api/v1/mensalidades/resumo"),
            linha("Cobranças", "Emitir as cobranças do mês", PODE, NAO, NAO,
                    "GET /api/v1/mensalidades/previa", "POST /api/v1/mensalidades/gerar"),
            linha("Cobranças", "Cancelar cobrança", com("só em aberto e com motivo"), NAO, NAO,
                    "POST /api/v1/mensalidades/{id}/cancelar"),
            linha("Cobranças", "Ver a cobrança do Asaas, copiar o Pix e atualizar a situação", PODE, PODE, NAO,
                    "GET /api/v1/cobrancas/mensalidade/{mensalidadeId}", "GET /api/v1/cobrancas/{id}/pix",
                    "POST /api/v1/cobrancas/{id}/atualizar"),
            linha("Cobranças", "Emitir pelo Asaas, tentar de novo e cancelar a cobrança de lá", PODE, NAO, NAO,
                    "GET /api/v1/cobrancas/previa", "POST /api/v1/cobrancas/emitir", "POST /api/v1/cobrancas/mensalidade/{mensalidadeId}",
                    "POST /api/v1/cobrancas/{id}/tentar-de-novo", "POST /api/v1/cobrancas/{id}/cancelar"),
            linha("Cobranças", "Estornar pagamento do Asaas", com("com motivo e código das duas etapas"), NAO, NAO,
                    "POST /api/v1/cobrancas/{id}/estornar"),
            linha("Cobranças", "Conectar a conta do Asaas e definir multa e juros",
                    com("a chave exige o código das duas etapas e nunca volta a aparecer"), NAO, NAO,
                    "GET /api/v1/recebimento/conta", "PUT /api/v1/recebimento/conta", "PUT /api/v1/recebimento/conta/opcoes",
                    "POST /api/v1/recebimento/conta/verificar", "POST /api/v1/recebimento/conta/desconectar"),

            // ---- Pagamentos ----
            linha("Pagamentos", "Ver recebimentos e a fila de conferência",
                    com("documento completo só na conferência de pagador sem cadastro"),
                    com("documento completo só na conferência de pagador sem cadastro"), NAO,
                    "GET /api/v1/pagamentos", "GET /api/v1/pagamentos/mensalidade/{mensalidadeId}"),
            linha("Pagamentos", "Dar baixa manual", PODE, PODE, NAO, "POST /api/v1/pagamentos/baixa"),
            linha("Pagamentos", "Importar a planilha de pagamentos", PODE, PODE, NAO, "POST /api/v1/pagamentos/conciliacao"),
            linha("Pagamentos", "Confirmar ou rejeitar pagamento em conferência",
                    com("diferença de valor ou de pagador só com motivo"), com("diferença de valor ou de pagador só com motivo"), NAO,
                    "POST /api/v1/pagamentos/{id}/confirmar", "POST /api/v1/pagamentos/{id}/rejeitar"),
            linha("Pagamentos", "Reenviar o comprovante por e-mail", PODE, PODE, NAO, "POST /api/v1/pagamentos/comprovante"),

            // ---- Clientes ----
            linha("Clientes", "Ver a lista de clientes",
                    com("documento e telefone mascarados"), com("documento e telefone mascarados"),
                    com("documento e telefone mascarados; vê o valor da mensalidade e quantas estão vencidas; não busca por CPF/CNPJ"),
                    "GET /api/v1/clientes"),
            linha("Clientes", "Abrir a ficha completa",
                    com("cada abertura fica na auditoria"), com("cada abertura fica na auditoria"), NAO,
                    "GET /api/v1/clientes/{id}"),
            linha("Clientes", "Cadastrar e alterar cliente", PODE, PODE, NAO,
                    "POST /api/v1/clientes", "PUT /api/v1/clientes/{id}"),
            linha("Clientes", "Exportar os dados do titular (LGPD)", com("fica na auditoria"), NAO, NAO,
                    "GET /api/v1/relatorios/titular/{clienteId}"),
            linha("Clientes", "Eliminar contatos a pedido do titular (LGPD)", com("só sem cobrança em aberto"), NAO, NAO,
                    "POST /api/v1/clientes/{id}/eliminar-contatos"),
            linha("Clientes", "Excluir, ver excluídos e restaurar cliente",
                    com("exclui só com motivo e sem cobrança em aberto; fica na auditoria"), NAO, NAO,
                    "DELETE /api/v1/clientes/{id}", "POST /api/v1/clientes/{id}/restaurar"),

            // ---- Estacionamentos e vagas ----
            linha("Estacionamentos", "Ver os estacionamentos", PODE, PODE, PODE, "GET /api/v1/empresas"),
            linha("Estacionamentos", "Cadastrar e alterar estacionamento", PODE, NAO, NAO,
                    "POST /api/v1/empresas", "PUT /api/v1/empresas/{id}"),
            linha("Estacionamentos", "Excluir, ver excluídos e restaurar estacionamento",
                    com("exclui só com motivo, sem cliente ativo nem vaga ocupada; fica na auditoria"), NAO, NAO,
                    "DELETE /api/v1/empresas/{id}", "POST /api/v1/empresas/{id}/restaurar"),
            linha("Vagas", "Ver o mapa de vagas", com("mostra o nome do mensalista"), com("mostra o nome do mensalista"),
                    com("mostra o nome do mensalista"), "GET /api/v1/vagas"),
            linha("Vagas", "Mudar a situação da vaga e vincular mensalista", PODE, PODE, PODE, "PATCH /api/v1/vagas/{id}/status"),
            linha("Vagas", "Criar vagas em lote", PODE, NAO, NAO, "POST /api/v1/vagas/gerar"),
            linha("Vagas", "Excluir, ver excluídas e restaurar vaga",
                    com("exclui só com motivo e sem estar ocupada; fica na auditoria"), NAO, NAO,
                    "DELETE /api/v1/vagas/{id}", "POST /api/v1/vagas/{id}/restaurar"),

            // ---- Atendimento ----
            linha("Atendimento", "Ver as conversas do WhatsApp",
                    com("telefone completo, documento mascarado"), com("telefone completo, documento mascarado"),
                    com("telefone completo, documento mascarado; não vê o total em aberto"),
                    "GET /api/v1/atendimento/conversas", "GET /api/v1/atendimento/conversas/{id}",
                    "GET /api/v1/atendimento/conversas/{id}/mensagens", "POST /api/v1/atendimento/conversas/{id}/lida"),
            linha("Atendimento", "Assumir, responder e finalizar conversa",
                    com("responde também a conversa assumida por outra pessoa"),
                    com("só responde a conversa que assumiu"), com("só responde a conversa que assumiu"),
                    "POST /api/v1/atendimento/conversas/{id}/assumir", "POST /api/v1/atendimento/conversas/{id}/mensagens",
                    "POST /api/v1/atendimento/conversas/{id}/finalizar"),
            linha("Atendimento", "Ver e atualizar os pedidos à equipe", PODE, PODE, PODE,
                    "GET /api/v1/atendimento/pedidos", "PATCH /api/v1/atendimento/pedidos/{id}"),
            linha("Atendimento", "Configurar e conectar o WhatsApp", PODE, NAO, NAO,
                    "GET /api/v1/atendimento/config", "PUT /api/v1/atendimento/config", "POST /api/v1/atendimento/config/token",
                    "GET /api/v1/atendimento/config/conexao", "GET /api/v1/atendimento/config/conexao/qr",
                    "POST /api/v1/atendimento/config/conexao/conectar", "POST /api/v1/atendimento/config/conexao/desconectar"),

            // ---- Relatórios ----
            linha("Relatórios", "Exportar cobranças e pagamentos do mês (CSV)",
                    com("documento completo; fica na auditoria"), com("documento completo; fica na auditoria"), NAO,
                    "GET /api/v1/relatorios/cobrancas.csv", "GET /api/v1/relatorios/pagamentos.csv"),

            // ---- Equipe e acessos ----
            linha("Equipe e acessos", "Ver a equipe e convidar pessoas", PODE, NAO, NAO,
                    "GET /api/v1/admin/equipe", "POST /api/v1/admin/equipe", "POST /api/v1/admin/equipe/{id}/convite"),
            linha("Equipe e acessos", "Mudar o papel ou desativar uma pessoa",
                    com("nunca o próprio acesso; sempre fica um administrador"), NAO, NAO,
                    "PUT /api/v1/admin/equipe/{id}"),
            linha("Equipe e acessos", "Ver a matriz de acesso", PODE, NAO, NAO, "GET /api/v1/admin/matriz-acesso"),
            linha("Equipe e acessos", "Revisar os acessos e exportar a evidência",
                    com("o próprio acesso é revisto por outro administrador, se houver"), NAO, NAO,
                    "GET /api/v1/admin/revisoes-acesso", "GET /api/v1/admin/revisoes-acesso/situacao",
                    "POST /api/v1/admin/revisoes-acesso", "GET /api/v1/admin/revisoes-acesso/{id}",
                    "PUT /api/v1/admin/revisoes-acesso/{id}/itens/{itemId}",
                    "POST /api/v1/admin/revisoes-acesso/{id}/concluir", "GET /api/v1/admin/revisoes-acesso/{id}/evidencia.csv"),

            // ---- Auditoria ----
            linha("Auditoria", "Consultar e exportar a trilha de auditoria (CSV)",
                    com("só da própria conta; ninguém altera nem apaga; a exportação fica na auditoria"), NAO, NAO,
                    "GET /api/v1/admin/auditoria", "GET /api/v1/admin/auditoria.csv"),

            // ---- Demonstração ----
            linha("Demonstração", "Criar dados de demonstração", com("só se ligado no servidor e com a conta vazia"), NAO, NAO,
                    "POST /api/v1/admin/demo"));

    public static final List<Excecao> EXCECOES = List.of(
            publico("GET /api/v1/auth/config", "a tela de login precisa saber se o cadastro está aberto"),
            publico("POST /api/v1/auth/register", "criar conta; desligado por padrão"),
            publico("POST /api/v1/auth/login", "entrar; com limite de tentativas"),
            publico("POST /api/v1/auth/mfa/verify", "segunda etapa do login; exige o token da primeira"),
            publico("POST /api/v1/auth/refresh", "renovar a sessão; exige o cookie HttpOnly"),
            publico("POST /api/v1/auth/logout", "sair, mesmo com a sessão já expirada"),
            publico("POST /api/v1/auth/verify-email", "confirmar o e-mail; exige o link de uso único"),
            publico("POST /api/v1/auth/resend-verification", "pedir outro link; a resposta não revela se a conta existe"),
            publico("POST /api/v1/auth/forgot-password", "esqueci a senha; a resposta não revela se a conta existe"),
            publico("POST /api/v1/auth/reset-password", "criar senha nova; exige o link de uso único"),
            publico("GET /api/v1/atendimento/webhook/{canal}", "verificação do provedor de WhatsApp; exige o token de verificação"),
            publico("POST /api/v1/atendimento/webhook/{canal}", "mensagens do WhatsApp; exige token ou assinatura do provedor"),
            publico("POST /api/v1/cobrancas/webhook/asaas/{conta}", "avisos de pagamento do Asaas; exige o token secreto da conta"),
            propria("GET /api/v1/auth/me", "os próprios dados"),
            propria("POST /api/v1/auth/logout-all", "sair de todos os próprios aparelhos"),
            propria("POST /api/v1/auth/change-password", "trocar a própria senha; exige a senha atual"),
            propria("POST /api/v1/auth/mfa/setup", "ligar a própria verificação em duas etapas"),
            propria("POST /api/v1/auth/mfa/enable", "ligar a própria verificação em duas etapas"),
            propria("POST /api/v1/auth/mfa/disable", "desligar a própria verificação; exige senha e código"),
            propria("GET /api/v1/notificacoes", "os próprios avisos do sino"),
            propria("POST /api/v1/notificacoes/lidas", "marcar os próprios avisos como lidos"));

    private MatrizDeAcesso() {
    }

    public static String rotulo(Papel papel) {
        return PERFIS.stream().filter(p -> p.papel() == papel).findFirst().orElseThrow().rotulo();
    }

    /** Trecho gerado de docs/seguranca/MATRIZ-DE-ACESSO.md. Um teste compara o documento com este texto. */
    static String markdown() {
        StringBuilder s = new StringBuilder("## O que cada perfil faz e não faz\n");
        for (Perfil p : PERFIS) {
            s.append("\n### ").append(p.rotulo()).append(" (`").append(p.papel()).append("`)\n\n").append(p.resumo()).append("\n\n**Faz:**\n\n");
            p.faz().forEach(f -> s.append("- ").append(f).append('\n'));
            s.append("\n**Não faz:**\n\n");
            p.naoFaz().forEach(f -> s.append("- ").append(f).append('\n'));
        }
        s.append("\n## Matriz completa\n\n| Módulo | Ação | Administrador | Financeiro | Operador |\n|---|---|---|---|---|\n");
        for (Linha l : LINHAS) {
            s.append("| ").append(l.modulo()).append(" | ").append(l.acao()).append(" | ").append(texto(l.administrador()))
                    .append(" | ").append(texto(l.financeiro())).append(" | ").append(texto(l.operador())).append(" |\n");
        }
        s.append("\n## Fora da matriz\n\nEndpoints que não dependem do papel.\n\n| Endpoint | Quem acessa | Motivo |\n|---|---|---|\n");
        for (Excecao e : EXCECOES) {
            s.append("| `").append(e.endpoint()).append("` | ").append(e.tipo() == TipoExcecao.PUBLICO ? "Sem login" : "Qualquer pessoa logada, só os próprios dados")
                    .append(" | ").append(e.motivo()).append(" |\n");
        }
        return s.toString();
    }

    private static String texto(Acesso a) {
        return !a.permitido() ? "Não" : a.restricao() == null ? "Sim" : "Sim: " + a.restricao();
    }

    private static Linha linha(String modulo, String acao, Acesso administrador, Acesso financeiro, Acesso operador, String... endpoints) {
        return new Linha(modulo, acao, administrador, financeiro, operador, List.of(endpoints));
    }

    private static Acesso com(String restricao) {
        return new Acesso(true, restricao);
    }

    private static Excecao publico(String endpoint, String motivo) {
        return new Excecao(endpoint, TipoExcecao.PUBLICO, motivo);
    }

    private static Excecao propria(String endpoint, String motivo) {
        return new Excecao(endpoint, TipoExcecao.PROPRIA_CONTA, motivo);
    }
}
