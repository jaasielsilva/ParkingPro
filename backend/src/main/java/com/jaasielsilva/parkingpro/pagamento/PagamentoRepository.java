package com.jaasielsilva.parkingpro.pagamento;

import com.jaasielsilva.parkingpro.tenant.TenantScopedRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface PagamentoRepository extends TenantScopedRepository<Pagamento> {

    Page<Pagamento> findAllByOrderByPagoEmDescIdDesc(Pageable pageable);

    Page<Pagamento> findByStatusOrderByPagoEmDescIdDesc(StatusPagamento status, Pageable pageable);

    List<Pagamento> findTop4ByStatusOrderByPagoEmDescIdDesc(StatusPagamento status);

    Optional<Pagamento> findFirstByMensalidadeIdAndStatusOrderByIdDesc(Long mensalidadeId, StatusPagamento status);

    long countByStatus(StatusPagamento status);

    List<Pagamento> findByMensalidadeIdOrderByIdDesc(Long mensalidadeId);

    List<Pagamento> findByClienteIdOrderByPagoEmDescIdDesc(Long clienteId);

    /** Dinheiro recebido pelas cobrancas de uma competencia, em qualquer data. */
    @Query("select coalesce(sum(p.valor), 0) from Pagamento p "
            + "where p.status = com.jaasielsilva.parkingpro.pagamento.StatusPagamento.CONFIRMADO "
            + "and p.mensalidadeId in (select m.id from Mensalidade m where m.competencia = :competencia)")
    BigDecimal somaDaCompetencia(@Param("competencia") LocalDate competencia);

    @Query("select p from Pagamento p "
            + "where p.status = com.jaasielsilva.parkingpro.pagamento.StatusPagamento.CONFIRMADO "
            + "and p.mensalidadeId in (select m.id from Mensalidade m where m.competencia = :competencia)")
    List<Pagamento> confirmadosDaCompetencia(@Param("competencia") LocalDate competencia);

    boolean existsByChaveExterna(String chaveExterna);

    /** Entrada ja registrada a mao com o mesmo valor em data proxima: sinal de que a planilha traz o mesmo dinheiro. */
    boolean existsByClienteIdAndValorAndOrigemAndStatusAndPagoEmBetween(Long clienteId, BigDecimal valor,
            OrigemPagamento origem, StatusPagamento status, Instant de, Instant ate);

    List<Pagamento> findByPagoEmGreaterThanEqualAndPagoEmLessThanOrderByPagoEmAscIdAsc(Instant de, Instant ate);

    /** Linha de planilha importada antes da chave externa (script 016): sem chave, so da para reconhecer pelos dados. */
    boolean existsByDocumentoInformadoAndValorAndPagoEmAndOrigemAndChaveExternaIsNull(String documento, BigDecimal valor,
                                                                                    Instant pagoEm, OrigemPagamento origem);

    @Query("select coalesce(sum(p.valor), 0) from Pagamento p "
            + "where p.status = com.jaasielsilva.parkingpro.pagamento.StatusPagamento.CONFIRMADO and p.pagoEm >= :de and p.pagoEm < :ate")
    BigDecimal somaConfirmados(@Param("de") Instant de, @Param("ate") Instant ate);

    @Query("select count(p) from Pagamento p where p.status = com.jaasielsilva.parkingpro.pagamento.StatusPagamento.CONFIRMADO and p.pagoEm >= :de and p.pagoEm < :ate")
    long contarConfirmados(@Param("de") Instant de, @Param("ate") Instant ate);

    @Query("select p.empresaId, sum(p.valor) from Pagamento p "
            + "where p.status = com.jaasielsilva.parkingpro.pagamento.StatusPagamento.CONFIRMADO and p.pagoEm >= :de and p.pagoEm < :ate group by p.empresaId")
    List<Object[]> somaPorEmpresa(@Param("de") Instant de, @Param("ate") Instant ate);

    @Query("select p.pagoEm, p.valor from Pagamento p "
            + "where p.status = com.jaasielsilva.parkingpro.pagamento.StatusPagamento.CONFIRMADO and p.pagoEm >= :de and p.pagoEm < :ate")
    List<Object[]> confirmadosNoPeriodo(@Param("de") Instant de, @Param("ate") Instant ate);
}
