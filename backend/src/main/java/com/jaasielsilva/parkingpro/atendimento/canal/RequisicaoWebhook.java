package com.jaasielsilva.parkingpro.atendimento.canal;

import java.util.function.UnaryOperator;

/** Requisicao de webhook como o canal precisa ve-la: corpo BRUTO (para assinaturas) e leitura de cabecalhos. */
public record RequisicaoWebhook(byte[] corpo, UnaryOperator<String> cabecalho) {
}
