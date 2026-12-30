package com.jaasielsilva.parkingpro.atendimento;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TelefoneTest {

    @Test
    void chatIdIndividualViraDigitos() {
        assertThat(Telefone.deChatId("5511988887777@c.us")).isEqualTo("5511988887777");
    }

    @Test
    void grupoStatusEIdOpacoViramNull() {
        assertThat(Telefone.deChatId("120363025246125486@g.us")).isNull();
        assertThat(Telefone.deChatId("status@broadcast")).isNull();
        assertThat(Telefone.deChatId("123456789012345@lid")).isNull();
        assertThat(Telefone.deChatId("123@c.us")).isNull();
        assertThat(Telefone.deChatId(null)).isNull();
    }

    @Test
    void candidatosCobremDdiENonoDigito() {
        assertThat(Telefone.candidatos("5511988887777")).contains("11988887777", "1188887777", "5511988887777", "551188887777");
        // WhatsApp antigo entrega celular sem o 9: tambem procura a forma com o 9.
        assertThat(Telefone.candidatos("551188887777")).contains("1188887777", "11988887777", "5511988887777");
    }

    @Test
    void celularTiraODdiERecusaFixoOuIncompleto() {
        assertThat(Telefone.celular("(11) 98888-7777")).isEqualTo("11988887777");
        assertThat(Telefone.celular("+55 11 98888-7777")).isEqualTo("11988887777");
        assertThat(Telefone.celular("(11) 3888-7777")).isNull();
        assertThat(Telefone.celular("98888-7777")).isNull();
        assertThat(Telefone.celular(null)).isNull();
    }

    @Test
    void digitosIgnoraFormatacao() {
        assertThat(Telefone.digitos("(11) 98888-7777")).isEqualTo("11988887777");
        assertThat(Telefone.digitos("abc")).isNull();
        assertThat(Telefone.digitos(null)).isNull();
    }
}
