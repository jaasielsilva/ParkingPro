package com.jaasielsilva.parkingpro.tenant;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

/** Repositorio de entidades com exclusao logica. findById enxerga os excluidos (historico); findVigente, nao. */
@NoRepositoryBean
public interface ExcluivelRepository<T extends RegistroExcluivel> extends TenantScopedRepository<T> {

    @Query("select e from #{#entityName} e where e.id = :id and e.excluidoEm is null")
    Optional<T> findVigente(@Param("id") Long id);
}
