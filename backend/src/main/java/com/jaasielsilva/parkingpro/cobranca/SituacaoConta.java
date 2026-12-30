package com.jaasielsilva.parkingpro.cobranca;

public enum SituacaoConta {
    CONECTADA,
    /** O Asaas devolveu 401: nada e enviado ate alguem colar uma chave valida. */
    CHAVE_RECUSADA,
    DESCONECTADA
}
