package com.jaasielsilva.parkingpro.cobranca;

import com.jaasielsilva.parkingpro.audit.AuditService;
import com.jaasielsilva.parkingpro.audit.TipoEvento;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import com.jaasielsilva.parkingpro.shared.Hashing;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Webhook publico do Asaas. Sem JWT: o endereco traz o codigo da conta e o cabecalho, um token que so o Asaas conhece (aqui fica
 * o hash). Guarda apenas os identificadores do aviso e responde na hora; quem trata e o {@link CobrancaWorker}, consultando a
 * API. Os dados do pagador que vem no corpo sao descartados e nunca vao para log.
 */
@RestController
public class AvisoAsaasController {

    private static final int CORPO_MAX = 256 * 1024;

    private record Destino(long id, long tenantId, String tokenHash) {
    }

    private final JdbcTemplate jdbc;
    private final AuditService audit;
    private final ObjectMapper json;
    private final CobrancaWorker worker;

    public AvisoAsaasController(JdbcTemplate jdbc, AuditService audit, ObjectMapper json, CobrancaWorker worker) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.json = json;
        this.worker = worker;
    }

    @PostMapping(ContaRecebimentoService.CAMINHO_AVISOS + "{conta}")
    public ResponseEntity<Void> receber(@PathVariable String conta,
                                        @RequestHeader(name = "asaas-access-token", required = false) String token,
                                        @RequestBody(required = false) byte[] corpo) {
        Destino destino = autenticar(conta, token);
        if (corpo == null || corpo.length > CORPO_MAX) {
            throw BusinessException.badRequest("Corpo invalido");
        }
        JsonNode aviso = ler(corpo);
        jdbc.update("UPDATE dbo.conta_recebimento SET ultimo_evento_em = SYSUTCDATETIME() WHERE id = ?", destino.id());
        String evento = identificador(aviso.path("id"), 100);
        String tipo = identificador(aviso.path("event"), 60);
        String cobranca = identificador(aviso.path("payment").path("id"), 40);
        if (evento != null && tipo != null && cobranca != null) {
            guardar(destino, evento, tipo, cobranca, identificador(aviso.path("payment").path("externalReference"), 50));
            worker.acordar();
        }
        return ResponseEntity.ok().build();
    }

    /** A consulta e global de proposito (ainda nao ha tenant): so le o necessario para conferir o token. */
    private Destino autenticar(String codigo, String token) {
        Destino d = jdbc.query("SELECT id, tenant_id, webhook_token_hash FROM dbo.conta_recebimento WHERE codigo = ? "
                        + "AND webhook_token_hash IS NOT NULL AND situacao <> 'DESCONECTADA'",
                (rs, i) -> new Destino(rs.getLong(1), rs.getLong(2), rs.getString(3)), codigo).stream().findFirst().orElse(null);
        boolean valido = d != null && token != null && token.length() <= 300 && MessageDigest.isEqual(
                Hashing.sha256Hex(token).getBytes(StandardCharsets.US_ASCII), d.tokenHash().getBytes(StandardCharsets.US_ASCII));
        if (!valido) {
            audit.falha(TipoEvento.ASAAS_AVISO_REJEITADO, null, d == null ? null : d.tenantId(), null, "Autenticacao do aviso invalida ou ausente");
            throw BusinessException.unauthorized("Nao autorizado");
        }
        return d;
    }

    /** O Asaas pode mandar o mesmo aviso mais de uma vez: a chave unica guarda so o primeiro. */
    private void guardar(Destino d, String evento, String tipo, String cobranca, String referencia) {
        try {
            jdbc.update("INSERT INTO dbo.cobranca_evento (tenant_id, conta_id, evento_id, tipo, asaas_id, referencia) "
                            + "SELECT ?, ?, ?, ?, ?, ? WHERE NOT EXISTS (SELECT 1 FROM dbo.cobranca_evento "
                            + "WHERE tenant_id = ? AND conta_id = ? AND evento_id = ?)",
                    d.tenantId(), d.id(), evento, tipo, cobranca, referencia, d.tenantId(), d.id(), evento);
        } catch (DuplicateKeyException repetido) {
            // Os dois chegaram juntos; um ja foi guardado.
        }
    }

    private JsonNode ler(byte[] corpo) {
        try {
            JsonNode n = json.readTree(corpo);
            if (n != null) {
                return n;
            }
        } catch (JacksonException e) {
            // cai no erro abaixo
        }
        throw BusinessException.badRequest("Corpo invalido");
    }

    private static String identificador(JsonNode n, int max) {
        String v = n.isString() ? n.asString() : null;
        return v != null && v.length() <= max && v.matches("[A-Za-z0-9_&:.-]+") ? v : null;
    }
}
