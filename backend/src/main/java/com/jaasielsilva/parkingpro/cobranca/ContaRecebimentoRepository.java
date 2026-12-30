package com.jaasielsilva.parkingpro.cobranca;

import com.jaasielsilva.parkingpro.tenant.TenantScopedRepository;

import java.util.Optional;

public interface ContaRecebimentoRepository extends TenantScopedRepository<ContaRecebimento> {

    /** A conta em uso: o banco garante no maximo uma fora de DESCONECTADA. */
    Optional<ContaRecebimento> findFirstBySituacaoNot(SituacaoConta situacao);

    default Optional<ContaRecebimento> emUso() {
        return findFirstBySituacaoNot(SituacaoConta.DESCONECTADA);
    }
}
