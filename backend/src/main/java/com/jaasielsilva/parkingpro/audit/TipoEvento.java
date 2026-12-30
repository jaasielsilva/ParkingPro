package com.jaasielsilva.parkingpro.audit;

/** Eventos de seguranca registrados na trilha de auditoria. */
public enum TipoEvento {
    CADASTRO,
    LOGIN_SUCESSO,
    LOGIN_FALHA,
    LOGIN_MFA_PENDENTE,
    LOGOUT,
    LOGOUT_TODOS,
    REFRESH_REUSO,
    /** Reuso de refresh token dentro do grace period (abas concorrentes ou potencial roubo de cookie). */
    REFRESH_REUSO_GRACE,
    EMAIL_VERIFICADO,
    SENHA_RESET_SOLICITADO,
    SENHA_REDEFINIDA,
    SENHA_ALTERADA,
    MFA_HABILITADO,
    MFA_DESABILITADO,
    MFA_FALHA,
    MFA_CODIGO_RECUPERACAO_USADO,
    /** Baixa (manual ou por planilha) de mensalidade: trilha financeira. Nunca registrar dados sensiveis alem de ids e valor. */
    PAGAMENTO_BAIXA,
    PAGAMENTO_CONFERIDO,
    CONCILIACAO_IMPORTADA,
    /** Webhook do WhatsApp recusado (token/assinatura invalidos). Nunca registrar o valor informado. */
    ATENDIMENTO_WEBHOOK_REJEITADO,
    ATENDIMENTO_CONFIG_ALTERADA,
    ATENDIMENTO_TOKEN_GERADO,
    ATENDIMENTO_WHATSAPP_CONECTADO,
    ATENDIMENTO_WHATSAPP_DESCONECTADO,
    COMPROVANTE_REENVIADO,
    /** Cadastro de mensalista: registrar so o id e os NOMES dos campos alterados, nunca os valores. */
    CLIENTE_CADASTRADO,
    CLIENTE_ALTERADO,
    /** Alguem abriu a ficha com documento e contato completos (nas listas eles saem mascarados). */
    CLIENTE_DADOS_CONSULTADOS,
    /** Pedido do titular: placa, telefone e e-mail apagados. */
    CLIENTE_CONTATOS_ELIMINADOS,
    MENSALIDADES_GERADAS,
    MENSALIDADE_CANCELADA,
    /** Revisao periodica de acesso (ADR 0010): so ids e a decisao; a justificativa fica na propria revisao. */
    REVISAO_ACESSO_ABERTA,
    REVISAO_ACESSO_DECISAO,
    REVISAO_ACESSO_CONCLUIDA,
    REVISAO_ACESSO_EXPORTADA,
    DADOS_EXPORTADOS,
    EQUIPE_CONVITE,
    EQUIPE_ALTERADA
}
