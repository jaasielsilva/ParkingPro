package com.jaasielsilva.parkingpro.mensalidade;

import com.jaasielsilva.parkingpro.tenant.TenantScopedRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

public interface MensalidadeRepository extends TenantScopedRepository<Mensalidade> {

    List<Mensalidade> findByCompetenciaOrderByVencimentoAscIdAsc(LocalDate competencia);

    /**
     * Pagina das cobrancas. Parametro nulo (ou texto vazio) = sem aquele filtro. vencidasAte: vencem antes da data;
     * aVencerDe: vencem na data ou depois.
     */
    @Query("select m from Mensalidade m where (:competencia is null or m.competencia = :competencia) "
            + "and (:status is null or m.status = :status) and (:vencidasAte is null or m.vencimento < :vencidasAte) "
            + "and (:aVencerDe is null or m.vencimento >= :aVencerDe) and (:empresaId is null or m.empresaId = :empresaId) "
            + "and (:texto = '' or m.clienteId in (select c.id from Cliente c where lower(c.nome) like :texto escape '!' "
            + "or lower(c.placa) like :texto escape '!' or (:documento <> '' and c.documento like :documento))) "
            + "order by m.vencimento, m.id")
    Page<Mensalidade> pagina(@Param("competencia") LocalDate competencia, @Param("status") StatusMensalidade status,
                             @Param("vencidasAte") LocalDate vencidasAte, @Param("aVencerDe") LocalDate aVencerDe,
                             @Param("empresaId") Long empresaId, @Param("texto") String texto,
                             @Param("documento") String documento, Pageable pageable);

    @Query("select m.clienteId from Mensalidade m where m.competencia = :competencia")
    List<Long> clientesDaCompetencia(@Param("competencia") LocalDate competencia);

    List<Mensalidade> findByClienteIdOrderByCompetenciaDesc(Long clienteId);

    @Query("select m.clienteId, count(m) from Mensalidade m where m.clienteId in :clientes and m.vencimento < :hoje "
            + "and m.status = com.jaasielsilva.parkingpro.mensalidade.StatusMensalidade.ABERTA group by m.clienteId")
    List<Object[]> contarVencidas(@Param("clientes") Collection<Long> clientes, @Param("hoje") LocalDate hoje);

    long countByStatusAndVencimento(StatusMensalidade status, LocalDate vencimento);

    /** Em aberto de um cliente, mais antigas primeiro: a baixa por planilha quita sempre a mais antiga que bate o valor. */
    List<Mensalidade> findByClienteIdAndStatusOrderByCompetenciaAsc(Long clienteId, StatusMensalidade status);

    @Query("select m.vencimento, m.valor from Mensalidade m "
            + "where m.status = com.jaasielsilva.parkingpro.mensalidade.StatusMensalidade.ABERTA and m.vencimento >= :de and m.vencimento < :ate")
    List<Object[]> abertasPorVencimento(@Param("de") LocalDate de, @Param("ate") LocalDate ate);
}
