package com.jaasielsilva.parkingpro.atendimento;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.jaasielsilva.parkingpro.atendimento.canal.CanaisWhatsApp;
import com.jaasielsilva.parkingpro.atendimento.canal.CanalWhatsApp;
import com.jaasielsilva.parkingpro.atendimento.canal.RequisicaoWebhook;
import com.jaasielsilva.parkingpro.audit.AuditService;
import com.jaasielsilva.parkingpro.audit.TipoEvento;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Webhook publico dos provedores de WhatsApp: {@code /webhook/{canal}}. Nunca usa JWT. A autenticacao depende do canal:
 * token secreto por tenant (WAHA) ou assinatura do corpo + numero que recebeu (Meta). So e aceito se o tenant dono do
 * token/numero tiver escolhido exatamente este canal.
 */
@RestController
@RequestMapping("/api/v1/atendimento/webhook")
public class WebhookController {

    private final WebhookService service;
    private final CanaisWhatsApp canais;
    private final AuditService audit;
    private final ObjectMapper json;

    public WebhookController(WebhookService service, CanaisWhatsApp canais, AuditService audit, ObjectMapper json) {
        this.service = service;
        this.canais = canais;
        this.audit = audit;
        this.json = json;
    }

    /** Verificacao do webhook pelo provedor (Meta: hub.mode/hub.verify_token/hub.challenge). */
    @GetMapping("/{canal}")
    public ResponseEntity<String> verificar(@PathVariable String canal, @RequestParam Map<String, String> parametros) {
        CanalWhatsApp c = canal(canal);
        String resposta = c.verificar(parametros::get).orElseThrow(() -> {
            audit.falha(TipoEvento.ATENDIMENTO_WEBHOOK_REJEITADO, null, null, null, "Verificacao de webhook recusada");
            return BusinessException.forbidden("Verificacao recusada");
        });
        return ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).body(resposta);
    }

    @PostMapping("/{canal}")
    public ResponseEntity<Void> receber(@PathVariable String canal, @RequestHeader HttpHeaders cabecalhos,
                                        @RequestBody byte[] corpo) {
        CanalWhatsApp c = canal(canal);
        if (!c.autentico(new RequisicaoWebhook(corpo, cabecalhos::getFirst))) {
            throw rejeitar();
        }
        if (c.identificacao() == CanalWhatsApp.Identificacao.INSTANCIA) {
            service.receberPorInstancia(c, c.interpretar(ler(corpo)));
        } else {
            long tenantId = service.origemDoToken(c.token(cabecalhos::getFirst))
                    .filter(o -> o.canal().equals(c.id())).map(WebhookService.Origem::tenantId)
                    .orElseThrow(this::rejeitar);
            service.receber(tenantId, c.interpretar(ler(corpo)));
        }
        return ResponseEntity.ok().build();
    }

    private CanalWhatsApp canal(String id) {
        return canais.porId(id).orElseThrow(() -> BusinessException.notFound("Canal nao encontrado"));
    }

    private JsonNode ler(byte[] corpo) {
        try {
            return json.readTree(corpo);
        } catch (JacksonException e) {
            throw BusinessException.badRequest("Corpo invalido");
        }
    }

    private BusinessException rejeitar() {
        // Nunca registrar token/assinatura informados: so o fato da rejeicao (e IP/correlationId, que o AuditService anexa).
        audit.falha(TipoEvento.ATENDIMENTO_WEBHOOK_REJEITADO, null, null, null, "Autenticacao do webhook invalida ou ausente");
        return BusinessException.unauthorized("Nao autorizado");
    }
}
