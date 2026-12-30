package com.jaasielsilva.parkingpro.vaga;

import com.jaasielsilva.parkingpro.tenant.RegistroExcluivel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.DynamicUpdate;

@Entity
@Table(name = "vaga")
@DynamicUpdate
public class Vaga extends RegistroExcluivel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "empresa_id", nullable = false)
    private Long empresaId;

    @Column(nullable = false, length = 20)
    private String codigo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    private StatusVaga status = StatusVaga.LIVRE;

    @Column(name = "cliente_id")
    private Long clienteId;

    protected Vaga() {
    }

    public Vaga(Long empresaId, String codigo) {
        this.empresaId = empresaId;
        this.codigo = codigo;
    }

    public void definir(StatusVaga status, Long clienteId) {
        this.status = status;
        this.clienteId = status == StatusVaga.LIVRE ? null : clienteId;
    }

    /** Vaga ocupada pelo mensalista. */
    public Vaga comCliente(Long clienteId) {
        definir(StatusVaga.OCUPADA, clienteId);
        return this;
    }

    public Long getId() { return id; }
    public Long getEmpresaId() { return empresaId; }
    public String getCodigo() { return codigo; }
    public StatusVaga getStatus() { return status; }
    public Long getClienteId() { return clienteId; }
}
