package com.jaasielsilva.parkingpro.atendimento;

import com.jaasielsilva.parkingpro.tenant.TenantScopedRepository;

import java.util.List;

public interface MensagemRepository extends TenantScopedRepository<Mensagem> {

    boolean existsByExternalId(String externalId);

    /** As ultimas 200 da conversa, da mais nova para a mais antiga (a tela inverte). */
    List<Mensagem> findTop200ByConversaIdOrderByIdDesc(Long conversaId);

    List<Mensagem> findByConversaIdOrderByIdAsc(Long conversaId);

    List<Mensagem> findByConversaIdAndIdGreaterThanOrderByIdAsc(Long conversaId, Long depoisDe);
}
