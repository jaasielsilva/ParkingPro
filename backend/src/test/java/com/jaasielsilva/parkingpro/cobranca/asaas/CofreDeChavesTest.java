package com.jaasielsilva.parkingpro.cobranca.asaas;

import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CofreDeChavesTest {

    private static final String A = Base64.getEncoder().encodeToString("a".repeat(32).getBytes());
    private static final String B = Base64.getEncoder().encodeToString("b".repeat(32).getBytes());
    private static final String CHAVE = "$aact_hmlg_exemplo";

    private static CofreDeChaves cofre(String atual, String anterior) {
        return new CofreDeChaves(new AsaasProperties("http://s", "http://p", false, atual, anterior, 1, 1));
    }

    @Test
    void cifraEDecifraSemRepetirOTexto() {
        CofreDeChaves c = cofre(A, "");
        String um = c.cifrar(CHAVE, 7);
        assertThat(um).doesNotContain("aact").isNotEqualTo(c.cifrar(CHAVE, 7));
        assertThat(c.decifrar(um, 7)).isEqualTo(CHAVE);
    }

    @Test
    void valorCopiadoParaOutraContaNaoAbre() {
        CofreDeChaves c = cofre(A, "");
        String um = c.cifrar(CHAVE, 7);
        assertThatThrownBy(() -> c.decifrar(um, 8)).isInstanceOf(IllegalStateException.class).hasMessageNotContaining("aact");
    }

    @Test
    void trocaDaChaveDeCifraAindaLeOQueJaEstavaGravado() {
        String antigo = cofre(A, "").cifrar(CHAVE, 7);
        CofreDeChaves trocado = cofre(B, A);
        assertThat(trocado.decifrar(antigo, 7)).isEqualTo(CHAVE);
        assertThat(cofre(B, "").decifrar(trocado.cifrar(CHAVE, 7), 7)).isEqualTo(CHAVE);
        assertThatThrownBy(() -> cofre(B, "").decifrar(antigo, 7)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void semChaveFicaDesligadoEChaveErradaImpedeAPartida() {
        assertThat(cofre("", "").disponivel()).isFalse();
        assertThatThrownBy(() -> cofre("Y3VydGE=", "")).hasMessageContaining("32 bytes");
        assertThatThrownBy(() -> cofre("não é base64", "")).hasMessageContaining("base64");
    }

    @Test
    void configuracaoEAcessoNuncaMostramAsChavesEmLog() {
        assertThat(new AsaasProperties("s", "p", false, A, B, 1, 1).toString()).doesNotContain(A, B);
        assertThat(new AsaasClient.Acesso(Ambiente.SANDBOX, CHAVE).toString()).doesNotContain("aact");
    }

    @Test
    void oPrefixoDaChaveDizOAmbiente() {
        assertThat(Ambiente.daChave("$aact_hmlg_abc")).contains(Ambiente.SANDBOX);
        assertThat(Ambiente.daChave("$aact_prod_abc")).contains(Ambiente.PRODUCAO);
        assertThat(Ambiente.daChave("$aact_hmlg_")).isEmpty();
        assertThat(Ambiente.daChave("qualquer")).isEmpty();
    }
}
