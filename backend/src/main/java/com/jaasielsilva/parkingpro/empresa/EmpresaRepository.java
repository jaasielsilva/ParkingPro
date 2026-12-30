package com.jaasielsilva.parkingpro.empresa;

import com.jaasielsilva.parkingpro.tenant.ExcluivelRepository;

import java.util.Collection;
import java.util.List;

public interface EmpresaRepository extends ExcluivelRepository<Empresa> {

    /** Todas, inclusive as excluidas: da nome a cobrancas, pagamentos e relatorios antigos. */
    List<Empresa> findAllByOrderByNomeAsc();

    List<Empresa> findByIdIn(Collection<Long> ids);

    List<Empresa> findByExcluidoEmIsNullOrderByNomeAsc();

    List<Empresa> findByExcluidoEmIsNotNullOrderByNomeAsc();

    boolean existsByNomeIgnoreCaseAndExcluidoEmIsNull(String nome);

    boolean existsByNomeIgnoreCaseAndIdNotAndExcluidoEmIsNull(String nome, Long id);
}
