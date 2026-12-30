package com.jaasielsilva.parkingpro.cobranca;

import java.util.Set;

/** Situacao da cobranca no Asaas, vista por aqui. */
public enum StatusCobranca {
    /** Na fila para ser criada no Asaas. */
    PENDENTE,
    /** Criada: o cliente ja pode pagar (vencida ou nao). */
    ABERTA,
    /** Cartao aprovado; o dinheiro ainda nao esta disponivel. */
    A_LIBERAR,
    RECEBIDA,
    /** Encerrada no Asaas porque o pagamento entrou por outro meio. */
    RECEBIDA_FORA,
    /** Na fila para ser encerrada no Asaas (mensalidade cancelada ou paga por fora). */
    ENCERRANDO,
    CANCELADA,
    ESTORNANDO,
    ESTORNADA,
    /** O pagador contestou a compra no cartao. */
    CONTESTADA,
    /** O Asaas recusou a emissao: alguem precisa corrigir e tentar de novo. */
    ERRO;

    /** Ainda nao paga: precisa ser encerrada se a mensalidade for quitada por outro meio. O banco so aceita uma por mensalidade. */
    public static final Set<StatusCobranca> A_PAGAR = Set.of(PENDENTE, ABERTA, ENCERRANDO, ERRO);
    /** Com uma destas, a mensalidade nao recebe outra cobranca. */
    public static final Set<StatusCobranca> VIVAS = Set.of(PENDENTE, ABERTA, ENCERRANDO, ERRO, A_LIBERAR, RECEBIDA, ESTORNANDO, CONTESTADA);
    /** Ainda depende do Asaas: a conta nao pode ser desconectada nem trocada por outra. */
    public static final Set<StatusCobranca> EM_ANDAMENTO = Set.of(PENDENTE, ABERTA, ENCERRANDO, A_LIBERAR, ESTORNANDO, CONTESTADA);
}
