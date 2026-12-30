package com.jaasielsilva.parkingpro.notificacao;

import com.jaasielsilva.parkingpro.tenant.TenantScopedRepository;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface NotificacaoRepository extends TenantScopedRepository<Notificacao> {

    @Query("select n from Notificacao n where n.usuarioId = :usuarioId and n.lida = false "
            + "and (n.expiraEm is null or n.expiraEm > :agora) order by n.criadoEm desc, n.id desc")
    List<Notificacao> pendentes(@Param("usuarioId") Long usuarioId, @Param("agora") Instant agora, Limit limite);

    @Modifying
    @Query("update Notificacao n set n.lida = true where n.usuarioId = :usuarioId and n.id in :ids")
    int marcarLidas(@Param("usuarioId") Long usuarioId, @Param("ids") Collection<Long> ids);

    boolean existsByLinkAndCriadoEmGreaterThanEqual(String link, Instant desde);

    /** Limpeza global. SQL nativo de proposito: o filtro de tenant do Hibernate (sem tenant no job) nao apagaria nada. */
    @Modifying
    @Query(nativeQuery = true, value = "DELETE FROM notificacao WHERE (lida = 1 AND criado_em < DATEADD(DAY, -30, SYSUTCDATETIME())) "
            + "OR expira_em < DATEADD(DAY, -7, SYSUTCDATETIME())")
    int apagarAntigas();
}
