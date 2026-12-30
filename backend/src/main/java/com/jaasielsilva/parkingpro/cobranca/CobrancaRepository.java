package com.jaasielsilva.parkingpro.cobranca;

import com.jaasielsilva.parkingpro.tenant.TenantScopedRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CobrancaRepository extends TenantScopedRepository<Cobranca> {

    /** Da mais antiga para a mais nova: a ultima de cada mensalidade e a que vale. */
    List<Cobranca> findByMensalidadeIdInOrderByIdAsc(Collection<Long> mensalidades);

    Optional<Cobranca> findFirstByMensalidadeIdOrderByIdDesc(Long mensalidadeId);

    List<Cobranca> findByMensalidadeIdAndStatusIn(Long mensalidadeId, Collection<StatusCobranca> status);

    boolean existsByMensalidadeIdAndStatusIn(Long mensalidadeId, Collection<StatusCobranca> status);

    long countByContaIdAndStatusIn(Long contaId, Collection<StatusCobranca> status);

    Optional<Cobranca> findByContaIdAndAsaasId(Long contaId, String asaasId);

    Optional<Cobranca> findByContaIdAndReferencia(Long contaId, String referencia);

    @Query("select c.mensalidadeId from Cobranca c where c.status in :status "
            + "and c.mensalidadeId in (select m.id from Mensalidade m where m.competencia = :competencia)")
    List<Long> mensalidadesComCobranca(@Param("competencia") LocalDate competencia, @Param("status") Collection<StatusCobranca> status);
}
