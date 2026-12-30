package com.jaasielsilva.parkingpro.pagamento;

public enum OrigemPagamento {
    MANUAL,
    PLANILHA,
    /** Pago pela cobranca do Asaas: entra sozinho, sem usuario. */
    ASAAS
}
