package com.jaasielsilva.parkingpro.atendimento;

import com.jaasielsilva.parkingpro.tenant.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;

/** Historico da conversa. {@code externalId} (id da mensagem no WhatsApp) garante processamento unico. */
@Entity
@Table(name = "atendimento_mensagem")
public class Mensagem extends TenantScopedEntity {

    public static final String ENTRADA = "ENTRADA";
    public static final String SAIDA = "SAIDA";
    public static final String CONTATO = "CONTATO";
    public static final String BOT = "BOT";
    public static final String ATENDENTE = "ATENDENTE";

    private static final int MAX = 4000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "conversa_id", nullable = false, updatable = false)
    private Long conversaId;

    @Column(nullable = false, length = 10, updatable = false)
    private String direcao;

    @Column(nullable = false, length = 10, updatable = false)
    private String origem;

    @Column(nullable = false, length = MAX, updatable = false)
    private String conteudo;

    @Column(name = "external_id", length = 150, updatable = false)
    private String externalId;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private Instant criadoEm;

    protected Mensagem() {
    }

    public Mensagem(Long conversaId, String direcao, String origem, String conteudo, String externalId) {
        this.conversaId = conversaId;
        this.direcao = direcao;
        this.origem = origem;
        this.conteudo = conteudo.length() > MAX ? conteudo.substring(0, MAX) : conteudo;
        this.externalId = externalId;
    }

    @PrePersist
    void aoCriar() {
        criadoEm = Instant.now();
    }

    public Long getId() { return id; }
    public Long getConversaId() { return conversaId; }
    public String getDirecao() { return direcao; }
    public String getOrigem() { return origem; }
    public String getConteudo() { return conteudo; }
    public String getExternalId() { return externalId; }
    public Instant getCriadoEm() { return criadoEm; }
}
