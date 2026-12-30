package com.jaasielsilva.parkingpro.cobranca;

import com.jaasielsilva.parkingpro.tenant.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Numero do nosso cliente dentro da conta do Asaas. */
@Entity
@Table(name = "conta_recebimento_cliente")
public class ContaRecebimentoCliente extends TenantScopedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "conta_id", nullable = false, updatable = false)
    private Long contaId;

    @Column(name = "cliente_id", nullable = false, updatable = false)
    private Long clienteId;

    @Column(name = "asaas_id", nullable = false, updatable = false, length = 40)
    private String asaasId;

    protected ContaRecebimentoCliente() {
    }

    public ContaRecebimentoCliente(Long contaId, Long clienteId, String asaasId) {
        this.contaId = contaId;
        this.clienteId = clienteId;
        this.asaasId = asaasId;
    }

    public String getAsaasId() { return asaasId; }
}
