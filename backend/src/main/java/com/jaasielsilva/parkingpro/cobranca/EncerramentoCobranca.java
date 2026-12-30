package com.jaasielsilva.parkingpro.cobranca;

import com.jaasielsilva.parkingpro.cobranca.Cobranca.Encerramento;
import org.springframework.stereotype.Component;

/**
 * Tira do ar a cobranca do Asaas quando a mensalidade e quitada por outro meio ou cancelada, para o cliente nao pagar duas
 * vezes. Roda na transacao de quem chama; quem fala com o Asaas e o {@link CobrancaWorker}, depois do commit.
 */
@Component
public class EncerramentoCobranca {

    private final CobrancaRepository cobrancas;

    public EncerramentoCobranca(CobrancaRepository cobrancas) {
        this.cobrancas = cobrancas;
    }

    public void pagaPorFora(Long mensalidadeId) {
        encerrar(mensalidadeId, Encerramento.DINHEIRO);
    }

    public void mensalidadeCancelada(Long mensalidadeId) {
        encerrar(mensalidadeId, Encerramento.CANCELAR);
    }

    private void encerrar(Long mensalidadeId, Encerramento como) {
        cobrancas.findByMensalidadeIdAndStatusIn(mensalidadeId, StatusCobranca.A_PAGAR).forEach(c -> c.encerrar(como));
    }
}
