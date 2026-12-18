package com.jaasielsilva.parkingpro.mail;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;

/** Dados de um pagamento de mensalidade que deve gerar comprovante. */
public record ComprovanteEmitido(String email, String cliente, String estacionamento, YearMonth competencia,
                                 BigDecimal valor, LocalDate pagoEm) {
}
