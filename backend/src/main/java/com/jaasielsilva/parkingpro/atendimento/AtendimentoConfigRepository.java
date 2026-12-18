package com.jaasielsilva.parkingpro.atendimento;

import com.jaasielsilva.parkingpro.tenant.TenantScopedRepository;

import java.util.Optional;

public interface AtendimentoConfigRepository extends TenantScopedRepository<AtendimentoConfig> {

    /** Uma linha por tenant; o filtro de tenant do Hibernate garante que e a do tenant atual. */
    Optional<AtendimentoConfig> findFirstByOrderByIdAsc();
}
