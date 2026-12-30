package com.jaasielsilva.parkingpro.pagamento;

public enum StatusPagamento {
    CONFIRMADO,
    EM_CONFERENCIA,
    REJEITADO,
    /** Cartao aprovado no Asaas: quita a mensalidade, mas so conta como recebido quando o dinheiro fica disponivel. */
    A_LIBERAR,
    ESTORNADO
}
