package com.jaasielsilva.parkingpro.pagamento;

import com.jaasielsilva.parkingpro.tenant.TenantScopedRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface PagamentoRepository extends TenantScopedRepository<Pagamento> {

    Page<Pagamento> findAllByOrderByPagoEmDescIdDesc(Pageable pageable);

    Page<Pagamento> findByStatusOrderByPagoEmDescIdDesc(StatusPagamento status, Pageable pageable);

    List<Pagamento> findTop4ByStatusOrderByPagoEmDescIdDesc(StatusPagamento status);

    Optional<Pagamento> findFirstByMensalidadeIdAndStatusOrderByIdDesc(Long mensalidadeId, StatusPagamento status);

    long countByStatus(StatusPagamento status);

    /** Quantos pagamentos ja entraram com este documento, valor e data (rejeitados nao contam: podem ser reimportados). */
    long countByDocumentoInformadoAndValorAndPagoEmAndStatusNot(String documento, BigDecimal valor, Instant pagoEm,
                                                                StatusPagamento status);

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
