package com.jaasielsilva.parkingpro.atendimento;

import com.jaasielsilva.parkingpro.tenant.TenantContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Uma mensagem por vez para cada contato de cada tenant, ate o fim da transacao. Sem isso, mensagens seguidas (cada uma num
 * webhook) leem o mesmo estado e abrem pedidos em duplicidade, ou disputam a criacao da conversa. O bloqueio fica no banco
 * (sp_getapplock), entao vale tambem com mais de uma instancia da API. Precisa rodar dentro de uma transacao.
 */
@Component
public class TravaContato {

    private final JdbcTemplate jdbc;

    public TravaContato(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void travar(String telefone) {
        // A leitura de tabela antes do sp_getapplock abre a transacao (o bloqueio exige uma ja aberta).
        Integer resultado = jdbc.queryForObject("SET NOCOUNT ON; DECLARE @r INT; "
                        + "SELECT @r = id FROM dbo.atendimento_config WHERE 1 = 0; EXEC @r = sp_getapplock @Resource = ?, "
                        + "@LockMode = 'Exclusive', @LockOwner = 'Transaction', @LockTimeout = 10000; SELECT @r;",
                Integer.class, "atendimento:" + TenantContext.currentOrNone() + ":" + telefone);
        if (resultado == null || resultado < 0) {
            // 5xx de proposito: o provedor reenvia o webhook e a mensagem nao se perde.
            throw new IllegalStateException("Contato ocupado: mensagem nao processada");
        }
    }
}
