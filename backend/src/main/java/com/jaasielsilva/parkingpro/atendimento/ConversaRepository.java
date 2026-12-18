package com.jaasielsilva.parkingpro.atendimento;

import com.jaasielsilva.parkingpro.tenant.TenantScopedRepository;

import java.util.Optional;

public interface ConversaRepository extends TenantScopedRepository<Conversa> {

    Optional<Conversa> findByTelefone(String telefone);
}
