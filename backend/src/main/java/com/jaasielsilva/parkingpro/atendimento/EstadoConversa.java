package com.jaasielsilva.parkingpro.atendimento;

/** Estados do bot. AGUARDANDO_COMPROVANTE so e usado a partir da leitura de comprovantes (fase 3). */
public enum EstadoConversa {
    MENU, AGUARDANDO_MOTIVO, AGUARDANDO_COMPROVANTE, FINALIZADO
}
