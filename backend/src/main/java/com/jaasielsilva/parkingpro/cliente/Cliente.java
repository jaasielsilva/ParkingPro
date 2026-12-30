package com.jaasielsilva.parkingpro.cliente;

import com.jaasielsilva.parkingpro.tenant.RegistroExcluivel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import org.hibernate.annotations.DynamicUpdate;

import java.math.BigDecimal;
import java.time.Instant;

/** Cliente mensalista de uma empresa. O documento (CPF/CNPJ, so digitos) e a chave de reconhecimento do pagamento. */
@Entity
@Table(name = "cliente")
@DynamicUpdate
public class Cliente extends RegistroExcluivel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "empresa_id", nullable = false)
    private Long empresaId;

    @Column(nullable = false, length = 150)
    private String nome;

    @Column(nullable = false, length = 14)
    private String documento;

    @Column(length = 8)
    private String placa;

    @Column(length = 20)
    private String telefone;

    @Column(length = 254)
    private String email;

    @Column(name = "valor_mensalidade", nullable = false, precision = 12, scale = 2)
    private BigDecimal valorMensalidade;

    @Column(name = "dia_vencimento", nullable = false)
    private int diaVencimento;

    @Column(nullable = false)
    private boolean ativo = true;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private Instant criadoEm;

    protected Cliente() {
    }

    public Cliente(Long empresaId, String nome, String documento, String placa, String telefone,
                   BigDecimal valorMensalidade, int diaVencimento) {
        this.empresaId = empresaId;
        this.nome = nome;
        this.documento = documento;
        this.placa = placa;
        this.telefone = telefone;
        this.valorMensalidade = valorMensalidade;
        this.diaVencimento = diaVencimento;
    }

    @PrePersist
    void aoCriar() {
        this.criadoEm = Instant.now();
    }

    public void atualizar(Long empresaId, String nome, String placa, String telefone,
                          BigDecimal valorMensalidade, int diaVencimento, boolean ativo) {
        this.empresaId = empresaId;
        this.nome = nome;
        this.placa = placa;
        this.telefone = telefone;
        this.valorMensalidade = valorMensalidade;
        this.diaVencimento = diaVencimento;
        this.ativo = ativo;
    }

    /** Correcao pedida pelo titular ou erro de digitacao. Quem chama valida e confere a unicidade. */
    public void corrigirDocumento(String documento) {
        this.documento = documento;
    }

    public void eliminarContatos() {
        this.placa = null;
        this.telefone = null;
        this.email = null;
        this.ativo = false;
    }

    public void definirEmail(String email) {
        this.email = email;
    }

    public String getEmail() { return email; }
    public Long getId() { return id; }
    public Long getEmpresaId() { return empresaId; }
    public String getNome() { return nome; }
    public String getDocumento() { return documento; }
    public String getPlaca() { return placa; }
    public String getTelefone() { return telefone; }
    public BigDecimal getValorMensalidade() { return valorMensalidade; }
    public int getDiaVencimento() { return diaVencimento; }
    public boolean isAtivo() { return ativo; }
}
