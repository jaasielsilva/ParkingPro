package com.jaasielsilva.parkingpro.audit;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Modulo e rotulo em portugues de cada tipo de evento. Um teste falha se um tipo novo ficar de fora. */
public final class CatalogoEventos {

    public record Descricao(Modulo modulo, String rotulo) {
    }

    private static final Map<TipoEvento, Descricao> CATALOGO = new EnumMap<>(TipoEvento.class);

    static {
        por(Modulo.ACESSO, TipoEvento.CADASTRO, "Conta criada");
        por(Modulo.ACESSO, TipoEvento.LOGIN_SUCESSO, "Entrou no sistema");
        por(Modulo.ACESSO, TipoEvento.LOGIN_FALHA, "Falha ao entrar");
        por(Modulo.ACESSO, TipoEvento.LOGIN_MFA_PENDENTE, "Senha correta, aguardando a segunda etapa");
        por(Modulo.ACESSO, TipoEvento.LOGOUT, "Saiu do sistema");
        por(Modulo.ACESSO, TipoEvento.LOGOUT_TODOS, "Saiu de todos os aparelhos");
        por(Modulo.ACESSO, TipoEvento.REFRESH_REUSO, "Sessão reutilizada: possível roubo, sessão encerrada");
        por(Modulo.ACESSO, TipoEvento.REFRESH_REUSO_GRACE, "Sessão renovada duas vezes seguidas");
        por(Modulo.ACESSO, TipoEvento.EMAIL_VERIFICADO, "E-mail confirmado");
        por(Modulo.ACESSO, TipoEvento.EMAIL_VERIFICACAO_REENVIADA, "Link de confirmação reenviado");
        por(Modulo.ACESSO, TipoEvento.SENHA_RESET_SOLICITADO, "Pediu para redefinir a senha");
        por(Modulo.ACESSO, TipoEvento.SENHA_REDEFINIDA, "Senha redefinida pelo link");
        por(Modulo.ACESSO, TipoEvento.SENHA_ALTERADA, "Senha alterada");
        por(Modulo.ACESSO, TipoEvento.MFA_CONFIGURACAO_INICIADA, "Começou a configurar as duas etapas");
        por(Modulo.ACESSO, TipoEvento.MFA_HABILITADO, "Duas etapas ativadas");
        por(Modulo.ACESSO, TipoEvento.MFA_DESABILITADO, "Duas etapas desativadas");
        por(Modulo.ACESSO, TipoEvento.MFA_FALHA, "Código das duas etapas inválido");
        por(Modulo.ACESSO, TipoEvento.MFA_CODIGO_RECUPERACAO_USADO, "Código de recuperação usado");
        por(Modulo.ACESSO, TipoEvento.ACESSO_NEGADO, "Acesso negado");
        por(Modulo.EQUIPE, TipoEvento.EQUIPE_CONVITE, "Convite enviado");
        por(Modulo.EQUIPE, TipoEvento.EQUIPE_ALTERADA, "Acesso de uma pessoa alterado");
        por(Modulo.EQUIPE, TipoEvento.REVISAO_ACESSO_ABERTA, "Revisão de acessos aberta");
        por(Modulo.EQUIPE, TipoEvento.REVISAO_ACESSO_DECISAO, "Decisão na revisão de acessos");
        por(Modulo.EQUIPE, TipoEvento.REVISAO_ACESSO_CONCLUIDA, "Revisão de acessos concluída");
        por(Modulo.EQUIPE, TipoEvento.REVISAO_ACESSO_EXPORTADA, "Evidência da revisão exportada");
        por(Modulo.CLIENTES, TipoEvento.CLIENTE_CADASTRADO, "Cliente cadastrado");
        por(Modulo.CLIENTES, TipoEvento.CLIENTE_ALTERADO, "Cliente alterado");
        por(Modulo.CLIENTES, TipoEvento.CLIENTE_DADOS_CONSULTADOS, "Ficha completa consultada");
        por(Modulo.CLIENTES, TipoEvento.CLIENTE_CONTATOS_ELIMINADOS, "Contatos eliminados (LGPD)");
        por(Modulo.CLIENTES, TipoEvento.CLIENTE_EXCLUIDO, "Cliente excluído");
        por(Modulo.CLIENTES, TipoEvento.CLIENTE_RESTAURADO, "Cliente restaurado");
        por(Modulo.ESTACIONAMENTOS, TipoEvento.ESTACIONAMENTO_CADASTRADO, "Estacionamento cadastrado");
        por(Modulo.ESTACIONAMENTOS, TipoEvento.ESTACIONAMENTO_ALTERADO, "Estacionamento alterado");
        por(Modulo.ESTACIONAMENTOS, TipoEvento.ESTACIONAMENTO_EXCLUIDO, "Estacionamento excluído");
        por(Modulo.ESTACIONAMENTOS, TipoEvento.ESTACIONAMENTO_RESTAURADO, "Estacionamento restaurado");
        por(Modulo.ESTACIONAMENTOS, TipoEvento.VAGAS_GERADAS, "Vagas criadas");
        por(Modulo.ESTACIONAMENTOS, TipoEvento.VAGA_ALTERADA, "Vaga alterada");
        por(Modulo.ESTACIONAMENTOS, TipoEvento.VAGA_EXCLUIDA, "Vaga excluída");
        por(Modulo.ESTACIONAMENTOS, TipoEvento.VAGA_RESTAURADA, "Vaga restaurada");
        por(Modulo.COBRANCAS, TipoEvento.MENSALIDADES_GERADAS, "Cobranças do mês emitidas");
        por(Modulo.COBRANCAS, TipoEvento.MENSALIDADE_CANCELADA, "Cobrança cancelada");
        por(Modulo.COBRANCAS, TipoEvento.ASAAS_CONTA_CONECTADA, "Conta do Asaas conectada");
        por(Modulo.COBRANCAS, TipoEvento.ASAAS_CONTA_ALTERADA, "Opções da conta do Asaas alteradas");
        por(Modulo.COBRANCAS, TipoEvento.ASAAS_CONTA_DESCONECTADA, "Conta do Asaas desconectada");
        por(Modulo.COBRANCAS, TipoEvento.ASAAS_CHAVE_RECUSADA, "Chave recusada pelo Asaas");
        por(Modulo.COBRANCAS, TipoEvento.ASAAS_AVISO_REJEITADO, "Aviso do Asaas recusado (autenticação)");
        por(Modulo.COBRANCAS, TipoEvento.COBRANCA_EMITIDA, "Cobrança emitida pelo Asaas");
        por(Modulo.COBRANCAS, TipoEvento.COBRANCA_CANCELADA, "Cobrança do Asaas cancelada");
        por(Modulo.COBRANCAS, TipoEvento.COBRANCA_SITUACAO, "Cobrança do Asaas mudou de situação");
        por(Modulo.COBRANCAS, TipoEvento.COBRANCA_ESTORNO, "Estorno pedido ao Asaas");
        por(Modulo.PAGAMENTOS, TipoEvento.PAGAMENTO_ASAAS, "Pagamento pelo Asaas");
        por(Modulo.PAGAMENTOS, TipoEvento.PAGAMENTO_BAIXA, "Baixa manual");
        por(Modulo.PAGAMENTOS, TipoEvento.PAGAMENTO_CONFERIDO, "Pagamento conferido");
        por(Modulo.PAGAMENTOS, TipoEvento.CONCILIACAO_IMPORTADA, "Planilha de pagamentos importada");
        por(Modulo.PAGAMENTOS, TipoEvento.COMPROVANTE_REENVIADO, "Comprovante reenviado");
        por(Modulo.ATENDIMENTO, TipoEvento.ATENDIMENTO_WEBHOOK_REJEITADO, "Mensagem do WhatsApp recusada (autenticação)");
        por(Modulo.ATENDIMENTO, TipoEvento.ATENDIMENTO_CONFIG_ALTERADA, "Configuração do WhatsApp alterada");
        por(Modulo.ATENDIMENTO, TipoEvento.ATENDIMENTO_TOKEN_GERADO, "Token do WhatsApp gerado");
        por(Modulo.ATENDIMENTO, TipoEvento.ATENDIMENTO_WHATSAPP_CONECTADO, "WhatsApp conectado");
        por(Modulo.ATENDIMENTO, TipoEvento.ATENDIMENTO_WHATSAPP_DESCONECTADO, "WhatsApp desconectado");
        por(Modulo.ATENDIMENTO, TipoEvento.ATENDIMENTO_CONVERSA_ASSUMIDA, "Conversa assumida");
        por(Modulo.ATENDIMENTO, TipoEvento.ATENDIMENTO_CONVERSA_FINALIZADA, "Conversa finalizada");
        por(Modulo.ATENDIMENTO, TipoEvento.ATENDIMENTO_MENSAGEM_ENVIADA, "Mensagem enviada pela equipe");
        por(Modulo.ATENDIMENTO, TipoEvento.ATENDIMENTO_PEDIDO_ALTERADO, "Pedido de atendimento alterado");
        por(Modulo.RELATORIOS, TipoEvento.DADOS_EXPORTADOS, "Dados exportados");
        por(Modulo.AUDITORIA, TipoEvento.AUDITORIA_CONSULTADA, "Auditoria consultada");
        por(Modulo.AUDITORIA, TipoEvento.AUDITORIA_EXPORTADA, "Auditoria exportada");
        por(Modulo.SISTEMA, TipoEvento.DADOS_DEMONSTRACAO_CRIADOS, "Dados de demonstração criados");
    }

    private CatalogoEventos() {
    }

    /** Tipo ainda sem classificacao nao derruba a consulta: aparece em "Sistema", com o codigo no lugar do rotulo. */
    public static Descricao de(TipoEvento tipo) {
        return CATALOGO.getOrDefault(tipo, new Descricao(Modulo.SISTEMA, tipo.name()));
    }

    static boolean classificado(TipoEvento tipo) {
        return CATALOGO.containsKey(tipo);
    }

    static List<TipoEvento> doModulo(Modulo modulo) {
        return Arrays.stream(TipoEvento.values()).filter(t -> de(t).modulo() == modulo).toList();
    }

    private static void por(Modulo modulo, TipoEvento tipo, String rotulo) {
        CATALOGO.put(tipo, new Descricao(modulo, rotulo));
    }
}
