package com.jaasielsilva.parkingpro.audit;

/** Assunto do evento, como aparece no filtro da tela de auditoria. */
public enum Modulo {
    ACESSO("Acesso e senha"),
    EQUIPE("Equipe e perfis"),
    CLIENTES("Clientes"),
    ESTACIONAMENTOS("Estacionamentos e vagas"),
    COBRANCAS("Cobranças"),
    PAGAMENTOS("Pagamentos"),
    ATENDIMENTO("Atendimento"),
    RELATORIOS("Relatórios"),
    AUDITORIA("Auditoria"),
    SISTEMA("Sistema");

    private final String rotulo;

    Modulo(String rotulo) {
        this.rotulo = rotulo;
    }

    public String getRotulo() {
        return rotulo;
    }
}
