package com.jaasielsilva.parkingpro.acesso;

import com.jaasielsilva.parkingpro.tenant.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;

/** Uma rodada de revisao de acesso da conta. Depois de concluida nao muda mais: e a evidencia. */
@Entity
@Table(name = "revisao_acesso")
public class RevisaoAcesso extends TenantScopedEntity {

    /** Prazo ate a proxima revisao. */
    public static final Duration INTERVALO = Duration.ofDays(90);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private StatusRevisao status = StatusRevisao.ABERTA;

    @Column(name = "aberta_por", nullable = false, updatable = false)
    private Long abertaPor;

    @Column(name = "aberta_por_nome", nullable = false, updatable = false, length = 150)
    private String abertaPorNome;

    @Column(name = "aberta_em", nullable = false, updatable = false)
    private Instant abertaEm;

    @Column(name = "concluida_por")
    private Long concluidaPor;

    @Column(name = "concluida_por_nome", length = 150)
    private String concluidaPorNome;

    @Column(name = "concluida_em")
    private Instant concluidaEm;

    @Column(name = "proxima_em")
    private Instant proximaEm;

    protected RevisaoAcesso() {
    }

    public RevisaoAcesso(Long abertaPor, String abertaPorNome) {
        this.abertaPor = abertaPor;
        this.abertaPorNome = abertaPorNome;
        this.abertaEm = Instant.now();
    }

    public void concluir(Long usuarioId, String nome) {
        if (status != StatusRevisao.ABERTA) {
            throw new IllegalStateException("Revisao ja concluida");
        }
        this.status = StatusRevisao.CONCLUIDA;
        this.concluidaPor = usuarioId;
        this.concluidaPorNome = nome;
        this.concluidaEm = Instant.now();
        this.proximaEm = concluidaEm.plus(INTERVALO);
    }

    public Long getId() { return id; }
    public StatusRevisao getStatus() { return status; }
    public Long getAbertaPor() { return abertaPor; }
    public String getAbertaPorNome() { return abertaPorNome; }
    public Instant getAbertaEm() { return abertaEm; }
    public Long getConcluidaPor() { return concluidaPor; }
    public String getConcluidaPorNome() { return concluidaPorNome; }
    public Instant getConcluidaEm() { return concluidaEm; }
    public Instant getProximaEm() { return proximaEm; }
}
