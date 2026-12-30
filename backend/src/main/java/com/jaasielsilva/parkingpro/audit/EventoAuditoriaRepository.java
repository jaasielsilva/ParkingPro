package com.jaasielsilva.parkingpro.audit;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

/** Sem filtro automatico de tenant: toda consulta passa por {@link ConsultaAuditoriaService}, que o informa. */
public interface EventoAuditoriaRepository extends JpaRepository<EventoAuditoria, Long>, JpaSpecificationExecutor<EventoAuditoria> {
}
