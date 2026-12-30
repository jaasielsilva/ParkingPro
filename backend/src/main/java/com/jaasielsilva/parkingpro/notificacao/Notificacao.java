package com.jaasielsilva.parkingpro.notificacao;

import com.jaasielsilva.parkingpro.tenant.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;

/** Aviso do sino para um usuario. O texto nao leva dado pessoal (CPF, telefone, nome de cliente). */
@Entity
@Table(name = "notificacao")
public class Notificacao extends TenantScopedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "usuario_id", nullable = false, updatable = false)
    private Long usuarioId;

    @Column(nullable = false, length = 120, updatable = false)
    private String titulo;

    @Column(nullable = false, length = 300, updatable = false)
    private String mensagem;

    @Column(length = 200, updatable = false)
    private String link;

    @Column(nullable = false)
    private boolean lida = false;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private Instant criadoEm;

    @Column(name = "expira_em", updatable = false)
    private Instant expiraEm;

    protected Notificacao() {
    }

    public Notificacao(Long usuarioId, String titulo, String mensagem, String link, Instant expiraEm) {
        this.usuarioId = usuarioId;
        this.titulo = titulo;
        this.mensagem = mensagem;
        this.link = link;
        this.expiraEm = expiraEm;
    }

    @PrePersist
    void aoCriar() {
        this.criadoEm = Instant.now();
    }

    public Long getId() { return id; }
    public Long getUsuarioId() { return usuarioId; }
    public String getTitulo() { return titulo; }
    public String getMensagem() { return mensagem; }
    public String getLink() { return link; }
    public boolean isLida() { return lida; }
    public Instant getCriadoEm() { return criadoEm; }
    public Instant getExpiraEm() { return expiraEm; }
}
