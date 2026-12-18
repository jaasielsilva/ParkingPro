package com.jaasielsilva.parkingpro.atendimento;

import com.jaasielsilva.parkingpro.tenant.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;

/** Pedido de contato aberto pelo bot ("falar com a equipe"). A equipe liga/responde e muda o status. */
@Entity
@Table(name = "atendimento_pedido")
public class Pedido extends TenantScopedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "conversa_id", nullable = false, updatable = false)
    private Long conversaId;

    @Column(name = "cliente_id", updatable = false)
    private Long clienteId;

    @Column(nullable = false, length = 200, updatable = false)
    private String nome;

    @Column(nullable = false, length = 20, updatable = false)
    private String telefone;

    @Column(nullable = false, length = 1000, updatable = false)
    private String motivo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private StatusPedido status = StatusPedido.NOVO;

    @Column(length = 1000)
    private String observacao;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private Instant criadoEm;

    @Column(name = "atualizado_em", nullable = false)
    private Instant atualizadoEm;

    protected Pedido() {
    }

    public Pedido(Long conversaId, Long clienteId, String nome, String telefone, String motivo) {
        this.conversaId = conversaId;
        this.clienteId = clienteId;
        this.nome = nome;
        this.telefone = telefone;
        this.motivo = motivo;
    }

    @PrePersist
    void aoCriar() {
        criadoEm = Instant.now();
        atualizadoEm = criadoEm;
    }

    @PreUpdate
    void aoAtualizar() {
        atualizadoEm = Instant.now();
    }

    public void atualizar(StatusPedido status, String observacao) {
        this.status = status;
        this.observacao = observacao;
    }

    public Long getId() { return id; }
    public Long getConversaId() { return conversaId; }
    public Long getClienteId() { return clienteId; }
    public String getNome() { return nome; }
    public String getTelefone() { return telefone; }
    public String getMotivo() { return motivo; }
    public StatusPedido getStatus() { return status; }
    public String getObservacao() { return observacao; }
    public Instant getCriadoEm() { return criadoEm; }
}
