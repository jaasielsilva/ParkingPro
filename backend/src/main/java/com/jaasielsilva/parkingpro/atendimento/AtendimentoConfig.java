package com.jaasielsilva.parkingpro.atendimento;

import com.jaasielsilva.parkingpro.tenant.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;

/** Configuracao do bot de um tenant. Uma linha por tenant. */
@Entity
@Table(name = "atendimento_config")
public class AtendimentoConfig extends TenantScopedEntity {

    public static final String CANAL_PADRAO = "waha";
    public static final String INSTANCIA_PADRAO = "default";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private boolean ativo = false;

    /** Id do canal de WhatsApp (ver CanaisWhatsApp). */
    @Column(nullable = false, length = 20)
    private String canal = CANAL_PADRAO;

    /** Sessao do WAHA ou "Phone number ID" da Meta. */
    @Column(nullable = false, length = 60)
    private String instancia = INSTANCIA_PADRAO;

    /** Modo de teste: telefones (digitos, separados por virgula) que o bot atende. Null = todos. */
    @Column(name = "numeros_teste", length = 500)
    private String numerosTeste;

    @Column(name = "webhook_token_hash", length = 64)
    private String webhookTokenHash;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private Instant criadoEm;

    @Column(name = "atualizado_em", nullable = false)
    private Instant atualizadoEm;

    public AtendimentoConfig() {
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

    public Long getId() { return id; }
    public boolean isAtivo() { return ativo; }
    public void setAtivo(boolean ativo) { this.ativo = ativo; }
    public String getCanal() { return canal; }
    public void setCanal(String canal) { this.canal = canal; }
    public String getInstancia() { return instancia; }
    public void setInstancia(String instancia) { this.instancia = instancia; }
    public String getNumerosTeste() { return numerosTeste; }
    public void setNumerosTeste(String numerosTeste) { this.numerosTeste = numerosTeste; }
    public String getWebhookTokenHash() { return webhookTokenHash; }
    public void setWebhookTokenHash(String webhookTokenHash) { this.webhookTokenHash = webhookTokenHash; }
}
