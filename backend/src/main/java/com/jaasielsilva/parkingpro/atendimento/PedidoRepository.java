package com.jaasielsilva.parkingpro.atendimento;

import com.jaasielsilva.parkingpro.tenant.TenantScopedRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

public interface PedidoRepository extends TenantScopedRepository<Pedido> {

    Page<Pedido> findByStatus(StatusPedido status, Pageable pageable);

    boolean existsByConversaIdAndStatus(Long conversaId, StatusPedido status);
}
