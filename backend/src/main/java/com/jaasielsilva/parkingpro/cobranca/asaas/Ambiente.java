package com.jaasielsilva.parkingpro.cobranca.asaas;

import java.util.Optional;

/** O prefixo da chave diz o ambiente: uma chave de testes nunca e enviada para producao, nem o contrario. */
public enum Ambiente {
    SANDBOX("$aact_hmlg_"),
    PRODUCAO("$aact_prod_");

    private final String prefixo;

    Ambiente(String prefixo) {
        this.prefixo = prefixo;
    }

    public static Optional<Ambiente> daChave(String chave) {
        for (Ambiente a : values()) {
            if (chave != null && chave.startsWith(a.prefixo) && chave.length() > a.prefixo.length()) {
                return Optional.of(a);
            }
        }
        return Optional.empty();
    }
}
