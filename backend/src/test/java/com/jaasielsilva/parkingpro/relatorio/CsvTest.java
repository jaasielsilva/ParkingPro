package com.jaasielsilva.parkingpro.relatorio;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CsvTest {

    @Test
    void neutralizaFormulasEEscapaSeparadores() {
        assertThat(Csv.celula("=HYPERLINK(1)")).isEqualTo("'=HYPERLINK(1)");
        assertThat(Csv.celula("@cmd")).isEqualTo("'@cmd");
        assertThat(Csv.celula("-4,50")).isEqualTo("-4,50");
        assertThat(Csv.celula("a;\"b\"")).isEqualTo("\"a;\"\"b\"\"\"");
        assertThat(Csv.montar(List.of(List.of("A", "B"), List.of("1", "2")))).isEqualTo("\uFEFFA;B\r\n1;2");
    }
}
