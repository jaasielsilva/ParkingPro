package com.jaasielsilva.parkingpro.pagamento;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class PlanilhaParserTest {

    @Test
    void leCabecalhoSeparadorPontoEVirgulaEDataBrasileira() {
        var r = PlanilhaParser.ler("documento;valor;data\n123.456.789-09;R$ 1.500,50;10/12/2026\n");

        assertThat(r.erros()).isEmpty();
        assertThat(r.linhas()).singleElement().satisfies(l -> {
            assertThat(l.documento()).isEqualTo("12345678909");
            assertThat(l.valor()).isEqualByComparingTo("1500.50");
            assertThat(l.data()).isEqualTo(LocalDate.of(2026, 12, 10));
            assertThat(l.numero()).isEqualTo(2);
        });
    }

    @Test
    void aceitaVirgulaComoSeparadorDataIsoEBom() {
        var r = PlanilhaParser.ler("﻿12345678909,150.00,2026-12-01");

        assertThat(r.linhas()).singleElement().satisfies(l -> {
            assertThat(l.valor()).isEqualByComparingTo("150.00");
            assertThat(l.data()).isEqualTo(LocalDate.of(2026, 12, 1));
        });
    }

    @Test
    void linhasInvalidasViramErroSemInterromperALeitura() {
        var r = PlanilhaParser.ler("123;150,00;01/01/2026\n12345678909;abc;01/01/2026\n12345678909;0;01/01/2026\n"
                + "12345678909;10,00;31/02/2026\n12345678909;10,00;01/01/2026\nsolto");

        assertThat(r.linhas()).hasSize(1);
        assertThat(r.erros()).extracting(PlanilhaParser.Erro::linha).containsExactly(1, 2, 3, 4, 6);
    }

    @Test
    void valorComMaisDeDuasCasasOuMilharAmbiguoEhTratadoComCuidado() {
        assertThat(PlanilhaParser.valor("1.500")).isEqualByComparingTo(new BigDecimal("1500"));
        assertThat(PlanilhaParser.valor("150.5")).isEqualByComparingTo(new BigDecimal("150.50"));
        assertThat(PlanilhaParser.valor("10,123")).isNull();
        assertThat(PlanilhaParser.valor("")).isNull();
    }

    @Test
    void limitaAQuantidadeDeLinhas() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < PlanilhaParser.MAX_LINHAS + 10; i++) {
            sb.append("12345678909;10,00;01/01/2026\n");
        }
        var r = PlanilhaParser.ler(sb.toString());

        assertThat(r.linhas()).hasSize(PlanilhaParser.MAX_LINHAS);
        assertThat(r.erros()).hasSize(1);
    }

    @Test
    void linhaSemDataViraErroEmVezDeAssumirHoje() {
        var r = PlanilhaParser.ler("52998224725;150,00\n52998224725;150,00;\n");
        assertThat(r.linhas()).isEmpty();
        assertThat(r.erros()).extracting(PlanilhaParser.Erro::motivo).containsOnly("Informe a data do pagamento (dd/MM/aaaa)");
    }
}
