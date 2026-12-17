package com.jaasielsilva.parkingpro.mensalidade;

import com.jaasielsilva.parkingpro.tenant.TenantScopedRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface MensalidadeRepository extends TenantScopedRepository<Mensalidade> {

    List<Mensalidade> findByCompetenciaOrderByVencimentoAscIdAsc(LocalDate competencia);

    /** Pagina da competencia. status nulo = todas; vencidasAte preenchido = so as que vencem antes dessa data. */
    @Query("select m from Mensalidade m where m.competencia = :competencia "
            + "and (:status is null or m.status = :status) and (:vencidasAte is null or m.vencimento < :vencidasAte) "
            + "order by m.vencimento, m.id")
    Page<Mensalidade> pagina(@Param("competencia") LocalDate competencia, @Param("status") StatusMensalidade status,
                             @Param("vencidasAte") LocalDate vencidasAte, Pageable pageable);

    List<Mensalidade> findByStatusOrderByCompetenciaAscVencimentoAscIdAsc(StatusMensalidade status);

    boolean existsByClienteIdAndCompetencia(Long clienteId, LocalDate competencia);

    /** Em aberto de um cliente, mais antigas primeiro: a baixa por planilha quita sempre a mais antiga que bate o valor. */
    List<Mensalidade> findByClienteIdAndStatusOrderByCompetenciaAsc(Long clienteId, StatusMensalidade status);

    @Query("select m.vencimento, m.valor from Mensalidade m "
            + "where m.status = com.jaasielsilva.parkingpro.mensalidade.StatusMensalidade.ABERTA and m.vencimento >= :de and m.vencimento < :ate")
    List<Object[]> abertasPorVencimento(@Param("de") LocalDate de, @Param("ate") LocalDate ate);
}
