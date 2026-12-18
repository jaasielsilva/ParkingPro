package com.jaasielsilva.parkingpro.atendimento.canal;

import com.fasterxml.jackson.databind.JsonNode;
import com.jaasielsilva.parkingpro.atendimento.Telefone;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/** Canal WAHA (WhatsApp HTTP API auto-hospedada, nao oficial). O trafego HTTP fica em {@link WahaClient}; aqui so a traducao. */
@Component
public class WahaCanal implements CanalWhatsApp {

    public static final String ID = "waha";
    private static final int ID_MAX = 150;

    private final WahaClient client;

    public WahaCanal(WahaClient client) {
        this.client = client;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean disponivel() {
        return client.disponivel();
    }

    @Override
    public boolean enviarTexto(String instancia, String telefone, String texto) {
        return client.enviarTexto(instancia, telefone, texto);
    }

    /** Nome da sessao do WAHA: vai para o corpo da chamada, entao so um formato seguro. */
    @Override
    public Optional<String> validarInstancia(String instancia) {
        return instancia != null && instancia.matches("[A-Za-z0-9_-]{1,60}")
                ? Optional.empty()
                : Optional.of("Nome de sessao invalido: use letras, numeros, - e _ (ate 60 caracteres)");
    }

    @Override
    public List<MensagemRecebida> interpretar(JsonNode corpo) {
        if (!"message".equals(corpo.path("event").asText())) {
            return List.of();
        }
        JsonNode p = corpo.path("payload");
        if (p.path("fromMe").asBoolean(false)) {
            return List.of();
        }
        String texto = p.path("body").asText("");
        if (texto.isBlank()) {
            return List.of(); // midia sem texto (tratada na fase 2)
        }
        String telefone = Telefone.deChatId(p.path("from").asText(""));
        if (telefone == null) {
            return List.of(); // grupo, status ou id opaco (@lid) que este canal nao traduz
        }
        String externalId = p.path("id").asText(null);
        if (externalId != null && externalId.length() > ID_MAX) {
            externalId = externalId.substring(0, ID_MAX);
        }
        String nome = p.path("_data").path("notifyName").asText(null);
        return List.of(new MensagemRecebida(telefone, nome, texto, externalId));
    }
}
