package com.jaasielsilva.parkingpro.cobranca.asaas;

import com.jaasielsilva.parkingpro.shared.BusinessException;
import org.springframework.http.HttpStatus;

/**
 * Resposta ruim (ou nenhuma) do Asaas. O tipo decide o que fazer; a mensagem vai para a tela. O 401 do Asaas nunca sai daqui
 * como 401: para o navegador isso significaria sessao vencida.
 */
public class AsaasFalha extends BusinessException {

    public enum Tipo {
        /** 401: chave errada, expirada ou desativada. */
        CHAVE_RECUSADA,
        /** Outro 4xx: o pedido nao pode ser atendido assim; repetir nao resolve. */
        RECUSADA,
        NAO_ENCONTRADA,
        /** Sem resposta, 429 ou 5xx: nao da para saber se o pedido valeu. Consultar antes de repetir. */
        INDISPONIVEL
    }

    private final Tipo tipo;

    public AsaasFalha(Tipo tipo, String mensagem) {
        super(tipo == Tipo.INDISPONIVEL ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.CONFLICT, mensagem);
        this.tipo = tipo;
    }

    public Tipo getTipo() {
        return tipo;
    }
}
