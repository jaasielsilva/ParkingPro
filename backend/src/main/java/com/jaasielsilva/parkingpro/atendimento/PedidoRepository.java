package com.jaasielsilva.parkingpro.atendimento;

import com.jaasielsilva.parkingpro.tenant.TenantScopedRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;

public interface PedidoRepository extends TenantScopedRepository<Pedido> {

    Page<Pedido> findByStatus(StatusPedido status, Pageable pageable);

    List<Pedido> findByConversaIdOrderByIdDesc(Long conversaId);

    List<Pedido> findByConversaIdAndStatusNot(Long conversaId, StatusPedido status);

    boolean existsByConversaIdAndStatus(Long conversaId, StatusPedido status);
}
