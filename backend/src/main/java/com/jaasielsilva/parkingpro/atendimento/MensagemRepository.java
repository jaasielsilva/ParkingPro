package com.jaasielsilva.parkingpro.atendimento;

import com.jaasielsilva.parkingpro.tenant.TenantScopedRepository;

public interface MensagemRepository extends TenantScopedRepository<Mensagem> {

    boolean existsByExternalId(String externalId);
}
