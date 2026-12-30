package com.jaasielsilva.parkingpro.cobranca;

import com.jaasielsilva.parkingpro.tenant.TenantScopedRepository;

import java.util.Optional;

public interface ContaRecebimentoClienteRepository extends TenantScopedRepository<ContaRecebimentoCliente> {

    Optional<ContaRecebimentoCliente> findByContaIdAndClienteId(Long contaId, Long clienteId);
}
