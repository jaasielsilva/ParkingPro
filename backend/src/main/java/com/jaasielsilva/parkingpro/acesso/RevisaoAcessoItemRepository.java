package com.jaasielsilva.parkingpro.acesso;

import com.jaasielsilva.parkingpro.tenant.TenantScopedRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface RevisaoAcessoItemRepository extends TenantScopedRepository<RevisaoAcessoItem> {

    List<RevisaoAcessoItem> findByRevisaoIdInOrderByNomeAscIdAsc(Collection<Long> revisoes);

    /** [usuarioId, ultimo login]. Auditoria e sessao nao tem filtro automatico de tenant: ele vai sempre na consulta. */
    @Query("select e.usuarioId, max(e.ocorridoEm) from EventoAuditoria e where e.tenantId = :tenantId and e.usuarioId is not null "
            + "and e.tipo = com.jaasielsilva.parkingpro.audit.TipoEvento.LOGIN_SUCESSO group by e.usuarioId")
    List<Object[]> ultimosLogins(@Param("tenantId") Long tenantId);

    /** [usuarioId, maior validade de sessao]. Cada renovacao empurra a validade: descontado o prazo, e o ultimo uso. */
    @Query("select s.usuarioId, max(s.expiraEm) from Sessao s, Usuario u where u.id = s.usuarioId and u.tenantId = :tenantId "
            + "group by s.usuarioId")
    List<Object[]> validadesDeSessao(@Param("tenantId") Long tenantId);
}
