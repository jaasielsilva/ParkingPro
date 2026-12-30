package com.jaasielsilva.parkingpro.mensalidade;

import com.jaasielsilva.parkingpro.shared.BusinessException;
import com.jaasielsilva.parkingpro.tenant.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

/** Cobranca mensal de um cliente. "competencia" e sempre o dia 1 do mes de referencia. */
@Entity
@Table(name = "mensalidade")
public class Mensalidade extends TenantScopedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "empresa_id", nullable = false, updatable = false)
    private Long empresaId;

    @Column(name = "cliente_id", nullable = false, updatable = false)
    private Long clienteId;

    @Column(nullable = false, updatable = false)
    private LocalDate competencia;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal valor;

    @Column(nullable = false)
    private LocalDate vencimento;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private StatusMensalidade status = StatusMensalidade.ABERTA;

    @Column(name = "pago_em")
    private Instant pagoEm;

    @Column(name = "cancelamento_motivo", length = 200)
    private String cancelamentoMotivo;

    /** Evita baixa dupla concorrente da mesma mensalidade. */
    @Version
    private long versao;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private Instant criadoEm;

    protected Mensalidade() {
    }

    public Mensalidade(Long empresaId, Long clienteId, LocalDate competencia, BigDecimal valor, LocalDate vencimento) {
        this.empresaId = empresaId;
        this.clienteId = clienteId;
        this.competencia = competencia;
        this.valor = valor;
        this.vencimento = vencimento;
    }

    @PrePersist
    void aoCriar() {
        this.criadoEm = Instant.now();
    }

    public void baixar(Instant pagoEm) {
        if (status != StatusMensalidade.ABERTA) {
            throw BusinessException.conflict("Esta mensalidade nao esta em aberto");
        }
        this.status = StatusMensalidade.PAGA;
        this.pagoEm = pagoEm;
    }

    /** O pagamento que a quitava foi devolvido: volta a dever. */
    public void reabrir() {
        if (status == StatusMensalidade.PAGA) {
            this.status = StatusMensalidade.ABERTA;
            this.pagoEm = null;
        }
    }

    public boolean vencida(LocalDate hoje) {
        return status == StatusMensalidade.ABERTA && vencimento.isBefore(hoje);
    }

    public void cancelar(String motivo) {
        if (status != StatusMensalidade.ABERTA) {
            throw BusinessException.conflict("Somente mensalidades em aberto podem ser canceladas");
        }
        this.status = StatusMensalidade.CANCELADA;
        this.cancelamentoMotivo = motivo;
    }

    public Long getId() { return id; }
    public Long getEmpresaId() { return empresaId; }
    public Long getClienteId() { return clienteId; }
    public LocalDate getCompetencia() { return competencia; }
    public BigDecimal getValor() { return valor; }
    public LocalDate getVencimento() { return vencimento; }
    public StatusMensalidade getStatus() { return status; }
    public Instant getPagoEm() { return pagoEm; }
    public String getCancelamentoMotivo() { return cancelamentoMotivo; }
}
