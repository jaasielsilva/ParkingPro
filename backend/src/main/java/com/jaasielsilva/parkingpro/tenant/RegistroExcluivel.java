package com.jaasielsilva.parkingpro.tenant;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;

import java.time.Instant;

/**
 * Entidade com exclusao logica: excluidoEm nulo = vigente. De proposito NAO usa @SQLRestriction/@SoftDelete, que esconderiam
 * o registro tambem das cobrancas e relatorios antigos. Cada consulta escolhe: {@link ExcluivelRepository#findVigente} para
 * operar, findById para historico. Use @DynamicUpdate na entidade: sem ele, uma edicao concorrente (que grava todas as
 * colunas) desfaria a exclusao.
 */
@MappedSuperclass
public abstract class RegistroExcluivel extends TenantScopedEntity {

    @Column(name = "excluido_em")
    private Instant excluidoEm;

    @Column(name = "excluido_por")
    private Long excluidoPor;

    @Column(name = "exclusao_motivo", length = 200)
    private String exclusaoMotivo;

    public void excluir(Long usuarioId, String motivo) {
        this.excluidoEm = Instant.now();
        this.excluidoPor = usuarioId;
        this.exclusaoMotivo = motivo.trim();
    }

    public void restaurar() {
        this.excluidoEm = null;
        this.excluidoPor = null;
        this.exclusaoMotivo = null;
    }

    public boolean isExcluido() { return excluidoEm != null; }

    public Instant getExcluidoEm() { return excluidoEm; }

    public Long getExcluidoPor() { return excluidoPor; }

    public String getExclusaoMotivo() { return exclusaoMotivo; }
}
