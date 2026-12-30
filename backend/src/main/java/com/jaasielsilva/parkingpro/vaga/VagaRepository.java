package com.jaasielsilva.parkingpro.vaga;

import com.jaasielsilva.parkingpro.tenant.ExcluivelRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface VagaRepository extends ExcluivelRepository<Vaga> {

    /** Vaga de estacionamento excluido some junto, sem precisar ser marcada: restaurar o estacionamento a traz de volta. */
    String VIGENTE = "v.excluidoEm is null and v.empresaId in (select e.id from Empresa e where e.excluidoEm is null) ";

    /** empresaId nulo = todos os estacionamentos. */
    @Query("select v from Vaga v where " + VIGENTE + "and (:empresaId is null or v.empresaId = :empresaId) order by v.empresaId, v.codigo")
    List<Vaga> vigentes(@Param("empresaId") Long empresaId);

    @Query("select v from Vaga v where v.excluidoEm is not null and (:empresaId is null or v.empresaId = :empresaId) order by v.empresaId, v.codigo")
    List<Vaga> excluidas(@Param("empresaId") Long empresaId);

    List<Vaga> findByClienteId(Long clienteId);

    @Query("select v.empresaId, v.status, count(v) from Vaga v where " + VIGENTE + "group by v.empresaId, v.status")
    List<Object[]> contarPorEmpresaEStatus();

    /** Inclui as excluidas: a numeracao das vagas novas nunca reaproveita um codigo ja usado. */
    long countByEmpresaId(Long empresaId);

    boolean existsByEmpresaIdAndStatusAndExcluidoEmIsNull(Long empresaId, StatusVaga status);

    boolean existsByEmpresaIdAndCodigoAndExcluidoEmIsNull(Long empresaId, String codigo);

    @Query("select v.status, count(v) from Vaga v where " + VIGENTE + "and (:empresaId is null or v.empresaId = :empresaId) group by v.status")
    List<Object[]> contarPorStatus(@Param("empresaId") Long empresaId);
}
