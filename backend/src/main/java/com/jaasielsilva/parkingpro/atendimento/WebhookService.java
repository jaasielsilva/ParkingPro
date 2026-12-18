package com.jaasielsilva.parkingpro.atendimento;

import com.jaasielsilva.parkingpro.atendimento.canal.CanalWhatsApp;
import com.jaasielsilva.parkingpro.atendimento.canal.MensagemRecebida;
import com.jaasielsilva.parkingpro.shared.Hashing;
import com.jaasielsilva.parkingpro.tenant.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Entrada do WhatsApp (webhook do provedor, qualquer canal). A requisicao NAO tem usuario: o tenant e descoberto pelo token
 * secreto do webhook (guardado como hash) ou pelo numero que recebeu a mensagem (Meta, depois de validar a assinatura). So entao o
 * tenant e fixado no TenantContext, por esta thread. Nada de dados do corpo (telefone/texto) vai para log.
 */
@Service
public class WebhookService {

    private static final Logger log = LoggerFactory.getLogger(WebhookService.class);
    private static final int TOKEN_MAX = 200;

    /** Tenant dono do token/numero e o canal que ele escolheu. */
    public record Origem(long tenantId, String canal) {
    }

    private final JdbcTemplate jdbc;
    private final AssistenteService assistente;
    private final FilaEnvio fila;

    public WebhookService(JdbcTemplate jdbc, AssistenteService assistente, FilaEnvio fila) {
        this.jdbc = jdbc;
        this.assistente = assistente;
        this.fila = fila;
    }

    /** Tenant dono do token, se existir. A consulta e global de proposito (ainda nao ha tenant): so le tenant_id e canal. */
    public Optional<Origem> origemDoToken(String token) {
        if (token == null || token.isBlank() || token.length() > TOKEN_MAX) {
            return Optional.empty();
        }
        return jdbc.query("SELECT tenant_id, canal FROM atendimento_config WHERE webhook_token_hash = ?",
                (rs, i) -> new Origem(rs.getLong("tenant_id"), rs.getString("canal")), Hashing.sha256Hex(token))
                .stream().findFirst();
    }

    /**
     * Tenant dono do numero, para canais que identificam por ele (Meta). So acha tenant que escolheu ESTE canal; a unicidade
     * (canal, numero) e garantida pelo banco, senao o roteamento poderia entregar mensagens ao tenant errado.
     */
    public Optional<Origem> origemDaInstancia(String canal, String instancia) {
        if (instancia == null || instancia.isBlank()) {
            return Optional.empty();
        }
        return jdbc.query("SELECT tenant_id, canal FROM atendimento_config WHERE canal = ? AND instancia = ?",
                (rs, i) -> new Origem(rs.getLong("tenant_id"), rs.getString("canal")), canal, instancia)
                .stream().findFirst();
    }

    /** Processa as mensagens de um tenant ja autenticado (canal por token). */
    public void receber(long tenantId, List<MensagemRecebida> mensagens) {
        mensagens.forEach(m -> processar(tenantId, m));
    }

    /** Roteia cada mensagem ao tenant dono do numero que a recebeu; numero sem tenant e ignorado (a Meta nao deve reenviar). */
    public void receberPorInstancia(CanalWhatsApp canal, List<MensagemRecebida> mensagens) {
        Map<String, Optional<Origem>> cache = new HashMap<>();
        for (MensagemRecebida m : mensagens) {
            Optional<Origem> origem = cache.computeIfAbsent(String.valueOf(m.instancia()),
                    k -> origemDaInstancia(canal.id(), m.instancia()));
            origem.ifPresentOrElse(o -> processar(o.tenantId(), m),
                    () -> log.warn("Mensagem recebida em numero sem tenant configurado (canal {})", canal.id()));
        }
    }

    /** Modo de teste: com numeros informados, o resto e ignorado sem sequer ser gravado. */
    private boolean foraDoModoDeTeste(long tenantId, String telefone) {
        String lista = jdbc.queryForList("SELECT numeros_teste FROM atendimento_config WHERE tenant_id = ?", String.class, tenantId)
                .stream().filter(n -> n != null && !n.isBlank()).findFirst().orElse(null);
        if (lista == null) {
            return false;
        }
        List<String> remetente = Telefone.candidatos(telefone);
        return Arrays.stream(lista.split(","))
                .noneMatch(permitido -> Telefone.candidatos(permitido.trim()).stream().anyMatch(remetente::contains));
    }

    private void processar(long tenantId, MensagemRecebida m) {
        if (foraDoModoDeTeste(tenantId, m.telefone())) {
            return;
        }
        TenantContext.set(tenantId);
        try {
            // A resposta ja ficou na outbox junto com a conversa; o envio sai depois do commit.
            if (assistente.receber(m.telefone(), m.nome(), m.texto(), m.externalId())) {
                fila.acordar();
            }
        } finally {
            TenantContext.clear();
        }
    }
}
