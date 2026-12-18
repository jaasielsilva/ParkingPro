package com.jaasielsilva.parkingpro.atendimento.canal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Catalogo dos canais de WhatsApp instalados. Cada tenant escolhe um pelo id; o resto do modulo nunca cita um provedor. */
@Component
public class CanaisWhatsApp {

    private static final Logger log = LoggerFactory.getLogger(CanaisWhatsApp.class);

    private final Map<String, CanalWhatsApp> porId = new LinkedHashMap<>();

    public CanaisWhatsApp(List<CanalWhatsApp> canais) {
        for (CanalWhatsApp c : canais) {
            if (porId.putIfAbsent(c.id(), c) != null) {
                throw new IllegalStateException("Canal de WhatsApp duplicado: " + c.id());
            }
        }
    }

    public Optional<CanalWhatsApp> porId(String id) {
        return id == null ? Optional.empty() : Optional.ofNullable(porId.get(id));
    }

    public List<String> ids() {
        return List.copyOf(porId.keySet());
    }

    /** Envia pelo canal do tenant. Canal desconhecido = false (sem excecao), como qualquer falha de envio. */
    public boolean enviarTexto(String canal, String instancia, String telefone, String texto) {
        Optional<CanalWhatsApp> c = porId(canal);
        if (c.isEmpty()) {
            log.warn("Canal de WhatsApp desconhecido na configuracao: resposta nao enviada");
            return false;
        }
        return c.get().enviarTexto(instancia, telefone, texto);
    }
}
