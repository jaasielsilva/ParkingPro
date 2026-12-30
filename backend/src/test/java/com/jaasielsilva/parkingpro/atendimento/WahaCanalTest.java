package com.jaasielsilva.parkingpro.atendimento;

import tools.jackson.databind.ObjectMapper;
import com.jaasielsilva.parkingpro.atendimento.canal.MensagemRecebida;
import com.jaasielsilva.parkingpro.atendimento.canal.WahaCanal;
import com.jaasielsilva.parkingpro.atendimento.canal.WahaClient;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class WahaCanalTest {

    private final ObjectMapper json = new ObjectMapper();
    private final WahaCanal canal = new WahaCanal(mock(WahaClient.class));

    private List<MensagemRecebida> ler(String payload) throws Exception {
        return canal.interpretar(json.readTree("{\"event\":\"message\",\"payload\":" + payload + "}"));
    }

    @Test
    void interpretaMensagemIndividual() throws Exception {
        var r = ler("{\"id\":\"false_5511988887777@c.us_ABC\",\"from\":\"5511988887777@c.us\",\"fromMe\":false,"
                + "\"body\":\"oi\",\"_data\":{\"notifyName\":\"Joao\"}}");
        assertThat(r).hasSize(1);
        assertThat(r.get(0).telefone()).isEqualTo("5511988887777");
        assertThat(r.get(0).texto()).isEqualTo("oi");
        assertThat(r.get(0).nome()).isEqualTo("Joao");
        assertThat(r.get(0).externalId()).isEqualTo("false_5511988887777@c.us_ABC");
    }

    @Test
    void ignoraMensagemPropriaGrupoSemTextoEIdOpaco() throws Exception {
        assertThat(ler("{\"from\":\"5511988887777@c.us\",\"fromMe\":true,\"body\":\"oi\"}")).isEmpty();
        assertThat(ler("{\"from\":\"120363025246125486@g.us\",\"fromMe\":false,\"body\":\"oi\"}")).isEmpty();
        assertThat(ler("{\"from\":\"5511988887777@c.us\",\"fromMe\":false,\"body\":\"\"}")).isEmpty();
        assertThat(ler("{\"from\":\"123456789012345@lid\",\"fromMe\":false,\"body\":\"oi\"}")).isEmpty();
    }

    @Test
    void ignoraOutrosEventos() throws Exception {
        assertThat(canal.interpretar(json.readTree("{\"event\":\"session.status\",\"payload\":{\"status\":\"WORKING\"}}"))).isEmpty();
    }

    @Test
    void campoComTipoInesperadoEIgnoradoSemLancar() throws Exception {
        assertThat(canal.interpretar(json.readTree("{\"event\":{\"a\":1}}"))).isEmpty();
        assertThat(ler("{\"from\":\"5511988887777@c.us\",\"fromMe\":false,\"body\":{\"a\":1}}")).isEmpty();
        assertThat(ler("{\"id\":{\"a\":1},\"from\":\"5511988887777@c.us\",\"fromMe\":false,\"body\":\"oi\"}"))
                .singleElement().satisfies(m -> assertThat(m.externalId()).isNull());
    }

    @Test
    void sessaoSoAceitaFormatoSeguro() {
        assertThat(canal.validarInstancia("default")).isEmpty();
        assertThat(canal.validarInstancia("loja_1-a")).isEmpty();
        assertThat(canal.validarInstancia("a b")).isPresent();
        assertThat(canal.validarInstancia("../x")).isPresent();
        assertThat(canal.validarInstancia("")).isPresent();
    }
}
