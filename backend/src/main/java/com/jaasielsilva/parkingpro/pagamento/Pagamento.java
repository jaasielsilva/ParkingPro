package com.jaasielsilva.parkingpro.pagamento;

import com.jaasielsilva.parkingpro.shared.BusinessException;
import com.jaasielsilva.parkingpro.tenant.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;
import java.time.Instant;

/** Dinheiro que entrou. Nasce CONFIRMADO (baixa feita) ou EM_CONFERENCIA (nao reconhecido automaticamente). */
@Entity
@Table(name = "pagamento")
public class Pagamento extends TenantScopedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "empresa_id")
    private Long empresaId;

    @Column(name = "cliente_id")
    private Long clienteId;

    @Column(name = "mensalidade_id")
    private Long mensalidadeId;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal valor;

    @Column(name = "pago_em", nullable = false)
    private Instant pagoEm;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 10)
    private OrigemPagamento origem;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private StatusPagamento status;

    @Column(name = "documento_informado", length = 14)
    private String documentoInformado;

    @Column(length = 200)
    private String observacao;

    /** Valor pago menos o valor da mensalidade, quando a diferenca foi aceita na conferencia. Nulo = valores iguais. */
    @Column(precision = 12, scale = 2)
    private BigDecimal ajuste;

    /** Identificador unico na origem (linha da planilha, cobranca no provedor). O banco recusa repeticao. */
    @Column(name = "chave_externa", length = 80, updatable = false)
    private String chaveExterna;

    /** Evita que duas conferencias simultaneas usem o mesmo pagamento. */
    @Version
    private long versao;

    /** Nulo quando a entrada veio sozinha do Asaas. */
    @Column(name = "criado_por", updatable = false)
    private Long criadoPor;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private Instant criadoEm;

    protected Pagamento() {
    }

    public Pagamento(BigDecimal valor, Instant pagoEm, OrigemPagamento origem, StatusPagamento status,
                     String documentoInformado, String observacao, Long criadoPor) {
        this.valor = valor;
        this.pagoEm = pagoEm;
        this.origem = origem;
        this.status = status;
        this.documentoInformado = documentoInformado;
        this.observacao = observacao;
        this.criadoPor = criadoPor;
    }

    /** Pagamento vindo de fora do sistema: a chave impede que a mesma entrada seja registrada duas vezes. */
    public Pagamento comChave(String chaveExterna) {
        this.chaveExterna = chaveExterna;
        return this;
    }

    @PrePersist
    void aoCriar() {
        this.criadoEm = Instant.now();
    }

    public void vincular(Long empresaId, Long clienteId, Long mensalidadeId) {
        this.empresaId = empresaId;
        this.clienteId = clienteId;
        this.mensalidadeId = mensalidadeId;
    }

    public void confirmar(String observacao, BigDecimal ajuste) {
        exigirEmConferencia();
        this.status = StatusPagamento.CONFIRMADO;
        this.observacao = observacao;
        this.ajuste = ajuste == null || ajuste.signum() == 0 ? null : ajuste;
    }

    public void rejeitar(String observacao) {
        exigirEmConferencia();
        if (origem == OrigemPagamento.ASAAS) {
            throw BusinessException.conflict("Este dinheiro entrou pelo Asaas. Para devolver, use o estorno na cobrança");
        }
        this.status = StatusPagamento.REJEITADO;
        this.observacao = observacao;
    }

    /** O dinheiro do cartao ficou disponivel. */
    void liberar() {
        this.status = StatusPagamento.CONFIRMADO;
    }

    /** Devolvido ao pagador. Diz se este pagamento quitava uma mensalidade, que entao volta a ficar em aberto. */
    boolean estornar() {
        boolean quitava = mensalidadeId != null && (status == StatusPagamento.CONFIRMADO || status == StatusPagamento.A_LIBERAR);
        this.status = StatusPagamento.ESTORNADO;
        return quitava;
    }

    void comDiferenca(BigDecimal ajuste) {
        this.ajuste = ajuste.signum() == 0 ? null : ajuste;
    }

    private void exigirEmConferencia() {
        if (status != StatusPagamento.EM_CONFERENCIA) {
            throw BusinessException.conflict("Este pagamento nao esta aguardando conferencia");
        }
    }

    public Long getId() { return id; }
    public Long getEmpresaId() { return empresaId; }
    public Long getClienteId() { return clienteId; }
    public Long getMensalidadeId() { return mensalidadeId; }
    public BigDecimal getValor() { return valor; }
    public Instant getPagoEm() { return pagoEm; }
    public OrigemPagamento getOrigem() { return origem; }
    public StatusPagamento getStatus() { return status; }
    public String getDocumentoInformado() { return documentoInformado; }
    public String getObservacao() { return observacao; }
    public BigDecimal getAjuste() { return ajuste; }
    public String getChaveExterna() { return chaveExterna; }
    public Instant getCriadoEm() { return criadoEm; }
}
