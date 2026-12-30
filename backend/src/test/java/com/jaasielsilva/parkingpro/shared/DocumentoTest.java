package com.jaasielsilva.parkingpro.shared;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocumentoTest {

    // O ultimo e o exemplo oficial da Receita Federal para o CNPJ alfanumerico.
    @ParameterizedTest
    @ValueSource(strings = {"123.456.789-09", "529.982.247-25", "11.222.333/0001-81", "12.ABC.345/01DE-35", "12.abc.345/01de-35"})
    void aceitaDocumentosComDigitoCorreto(String doc) {
        assertThat(Documento.valido(Documento.normalizar(doc))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "123", "123.456.789-08", "111.111.111-11", "11.222.333/0001-80", "00000000000000",
            "12.ABC.345/01DE-36", "ABCDEFGHIJK"})
    void recusaDocumentosInvalidos(String doc) {
        assertThat(Documento.valido(Documento.normalizar(doc))).isFalse();
        assertThatThrownBy(() -> Documento.exigirValido(doc)).isInstanceOf(BusinessException.class);
    }

    @Test
    void mascaraNaoRevelaODocumentoInteiro() {
        assertThat(Documento.mascarar("12345678909")).isEqualTo("***.456.789-**");
        assertThat(Documento.mascarar("11222333000181")).isEqualTo("**.222.333/****-**");
        assertThat(Documento.mascarar(null)).isNull();
    }

    @Test
    void cpfFicticioEValido() {
        for (long i = 0; i < 200; i++) {
            assertThat(Documento.valido(Documento.cpfFicticio(100_000_000L + i * 7_919L))).isTrue();
        }
    }
}
