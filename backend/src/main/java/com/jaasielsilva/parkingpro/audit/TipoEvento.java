package com.jaasielsilva.parkingpro.audit;

/** Eventos registrados na trilha de auditoria. Tipo novo: classifique tambem em {@link CatalogoEventos} (modulo e rotulo). */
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
    EMAIL_VERIFICACAO_REENVIADA,
    SENHA_RESET_SOLICITADO,
    SENHA_REDEFINIDA,
    SENHA_ALTERADA,
    MFA_CONFIGURACAO_INICIADA,
    MFA_HABILITADO,
    MFA_DESABILITADO,
    MFA_FALHA,
    MFA_CODIGO_RECUPERACAO_USADO,
    /** 403 por papel. Detalhe: metodo e rota, sem query string. */
    ACESSO_NEGADO,
    AUDITORIA_CONSULTADA,
    AUDITORIA_EXPORTADA,
    DADOS_DEMONSTRACAO_CRIADOS,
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
    /** Atendimento: so ids. O texto da conversa, o telefone e a observacao do pedido nunca entram. */
    ATENDIMENTO_CONVERSA_ASSUMIDA,
    ATENDIMENTO_CONVERSA_FINALIZADA,
    ATENDIMENTO_MENSAGEM_ENVIADA,
    ATENDIMENTO_PEDIDO_ALTERADO,
    COMPROVANTE_REENVIADO,
    /** Cobranca pelo Asaas (ADR 0011). A chave, o token do aviso e os dados do pagador nunca entram. */
    ASAAS_CONTA_CONECTADA,
    ASAAS_CONTA_ALTERADA,
    ASAAS_CONTA_DESCONECTADA,
    ASAAS_CHAVE_RECUSADA,
    ASAAS_AVISO_REJEITADO,
    COBRANCA_EMITIDA,
    COBRANCA_CANCELADA,
    COBRANCA_SITUACAO,
    COBRANCA_ESTORNO,
    /** Baixa, liberacao ou estorno que veio do Asaas, sem usuario. */
    PAGAMENTO_ASAAS,
    /** Cadastro de mensalista: registrar so o id e os NOMES dos campos alterados, nunca os valores. */
    CLIENTE_CADASTRADO,
    CLIENTE_ALTERADO,
    /** Alguem abriu a ficha com documento e contato completos (nas listas eles saem mascarados). */
    CLIENTE_DADOS_CONSULTADOS,
    /** Pedido do titular: placa, telefone e e-mail apagados. */
    CLIENTE_CONTATOS_ELIMINADOS,
    /** Exclusao logica (cadastros): o motivo fica no proprio registro, nao aqui. */
    CLIENTE_EXCLUIDO,
    CLIENTE_RESTAURADO,
    ESTACIONAMENTO_CADASTRADO,
    ESTACIONAMENTO_ALTERADO,
    ESTACIONAMENTO_EXCLUIDO,
    ESTACIONAMENTO_RESTAURADO,
    VAGAS_GERADAS,
    VAGA_ALTERADA,
    VAGA_EXCLUIDA,
    VAGA_RESTAURADA,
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
