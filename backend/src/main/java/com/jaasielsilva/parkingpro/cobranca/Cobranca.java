package com.jaasielsilva.parkingpro.cobranca;

import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasClient;
import com.jaasielsilva.parkingpro.mensalidade.Mensalidade;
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
import java.time.LocalDate;
import java.util.UUID;

/** Uma mensalidade cobrada pelo Asaas. O dinheiro em si e o {@code Pagamento}; aqui fica o caminho ate ele. */
@Entity
@Table(name = "cobranca")
public class Cobranca extends TenantScopedEntity {

    /** O que fazer no Asaas para encerrar: apagar (nada foi pago) ou marcar como recebida em dinheiro (pago por fora). */
    public enum Encerramento { CANCELAR, DINHEIRO }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "conta_id", nullable = false, updatable = false)
    private Long contaId;

    @Column(name = "mensalidade_id", nullable = false, updatable = false)
    private Long mensalidadeId;

    @Column(name = "cliente_id", nullable = false, updatable = false)
    private Long clienteId;

    /** Numero nosso, enviado ao Asaas: procurar por ele antes de criar evita cobrar em dobro. */
    @Column(nullable = false, updatable = false, length = 50)
    private String referencia;

    @Column(name = "asaas_id", length = 40)
    private String asaasId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private StatusCobranca status = StatusCobranca.PENDENTE;

    @Column(nullable = false, updatable = false, precision = 12, scale = 2)
    private BigDecimal valor;

    @Column(nullable = false)
    private LocalDate vencimento;

    @Column(length = 20)
    private String forma;

    @Column(name = "valor_pago", precision = 12, scale = 2)
    private BigDecimal valorPago;

    @Column(name = "valor_liquido", precision = 12, scale = 2)
    private BigDecimal valorLiquido;

    @Column(name = "link_pagamento", length = 500)
    private String linkPagamento;

    /** Boleto: endereco em que o pagador informa a conta para receber o estorno. */
    @Column(name = "link_estorno", length = 500)
    private String linkEstorno;

    @Enumerated(EnumType.STRING)
    @Column(name = "encerrar_como", length = 10)
    private Encerramento encerrarComo;

    @Column(name = "estorno_motivo", length = 200)
    private String estornoMotivo;

    @Column(nullable = false)
    private int tentativas;

    /** Fila (PENDENTE, ENCERRANDO): quando tentar. ESTORNANDO: ate quando esperar o Asaas confirmar que recebeu o pedido. */
    @Column(name = "proxima_tentativa_em", nullable = false)
    private Instant proximaTentativaEm = Instant.now();

    @Column(name = "ultimo_erro", length = 200)
    private String ultimoErro;

    @Column(name = "sincronizada_em")
    private Instant sincronizadaEm;

    /** Impede que uma consulta antiga ao Asaas sobrescreva uma situacao mais nova. */
    @Version
    private long versao;

    @Column(name = "criado_por", nullable = false, updatable = false)
    private Long criadoPor;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private Instant criadoEm;

    protected Cobranca() {
    }

    public Cobranca(ContaRecebimento conta, Mensalidade m, Long criadoPor) {
        this.contaId = conta.getId();
        this.mensalidadeId = m.getId();
        this.clienteId = m.getClienteId();
        this.valor = m.getValor();
        this.vencimento = m.getVencimento();
        this.criadoPor = criadoPor;
        this.referencia = "pp-cob-" + UUID.randomUUID();
    }

    @PrePersist
    void aoCriar() {
        this.criadoEm = Instant.now();
    }

    /** Guarda o que o Asaas informou. A situacao ja vem decidida pelo {@link SincronizadorCobranca}. */
    void sincronizar(AsaasClient.Dados d, StatusCobranca novo) {
        this.asaasId = d.id();
        this.forma = d.forma();
        this.valorPago = StatusCobranca.A_PAGAR.contains(novo) || novo == StatusCobranca.CANCELADA ? null : d.valor();
        this.valorLiquido = d.valorLiquido();
        if (d.link() != null) {
            this.linkPagamento = d.link();
        }
        mudar(novo);
        this.sincronizadaEm = Instant.now();
    }

    void vencerEm(LocalDate vencimento) {
        this.vencimento = vencimento;
    }

    /** O Asaas recusou: fica parada ate alguem corrigir. */
    void recusar(String erro) {
        this.status = StatusCobranca.ERRO;
        this.ultimoErro = erro;
    }

    void adiar(String erro, Instant quando) {
        this.ultimoErro = erro;
        this.proximaTentativaEm = quando;
    }

    void tentarDeNovo() {
        if (status != StatusCobranca.ERRO) {
            throw BusinessException.conflict("Esta cobrança não está com erro");
        }
        enfileirar(StatusCobranca.PENDENTE);
    }

    /** Tira a cobranca do ar. Sem efeito se ela ja foi paga ou encerrada. */
    void encerrar(Encerramento como) {
        if (status == StatusCobranca.ERRO && asaasId == null) {
            this.status = StatusCobranca.CANCELADA; // recusada: nunca existiu no Asaas
        } else if (StatusCobranca.A_PAGAR.contains(status) && status != StatusCobranca.ENCERRANDO) {
            this.encerrarComo = como;
            enfileirar(StatusCobranca.ENCERRANDO);
        }
    }

    /** Foi dada como cancelada, mas a criacao que estava em curso chegou ao Asaas: volta para a fila de encerramento. */
    void reencerrar() {
        enfileirar(StatusCobranca.ENCERRANDO);
    }

    /** Encerrada no Asaas a nosso pedido, ou nunca criada la. */
    void concluirEncerramento(boolean existiaNoAsaas) {
        mudar(existiaNoAsaas && encerrarComo == Encerramento.DINHEIRO ? StatusCobranca.RECEBIDA_FORA : StatusCobranca.CANCELADA);
        this.sincronizadaEm = Instant.now();
    }

    void exigirEstornavel() {
        if (status != StatusCobranca.RECEBIDA && status != StatusCobranca.A_LIBERAR) {
            throw BusinessException.conflict("Só dá para estornar uma cobrança paga pelo Asaas");
        }
    }

    void estornar(String motivo, Instant esperarAte) {
        exigirEstornavel();
        this.status = StatusCobranca.ESTORNANDO;
        this.estornoMotivo = motivo;
        this.linkEstorno = null;
        this.proximaTentativaEm = esperarAte;
    }

    void definirLinkEstorno(String link) {
        this.linkEstorno = link;
    }

    private void enfileirar(StatusCobranca novo) {
        this.status = novo;
        this.tentativas = 0;
        this.ultimoErro = null;
        this.proximaTentativaEm = Instant.now();
    }

    private void mudar(StatusCobranca novo) {
        if (novo != status) {
            this.ultimoErro = null;
        }
        this.status = novo;
    }

    /** Identifica a entrada desta cobranca em {@code pagamento.chave_externa}. */
    String chaveDoPagamento() {
        return "asaas:" + asaasId;
    }

    public Long getId() { return id; }
    public Long getContaId() { return contaId; }
    public Long getMensalidadeId() { return mensalidadeId; }
    public Long getClienteId() { return clienteId; }
    public String getReferencia() { return referencia; }
    public String getAsaasId() { return asaasId; }
    public StatusCobranca getStatus() { return status; }
    public BigDecimal getValor() { return valor; }
    public LocalDate getVencimento() { return vencimento; }
    public String getForma() { return forma; }
    public BigDecimal getValorPago() { return valorPago; }
    public BigDecimal getValorLiquido() { return valorLiquido; }
    public String getLinkPagamento() { return linkPagamento; }
    public String getLinkEstorno() { return linkEstorno; }
    public Encerramento getEncerrarComo() { return encerrarComo; }
    public String getEstornoMotivo() { return estornoMotivo; }
    public int getTentativas() { return tentativas; }
    public Instant getProximaTentativaEm() { return proximaTentativaEm; }
    public String getUltimoErro() { return ultimoErro; }
    public Instant getSincronizadaEm() { return sincronizadaEm; }
    public long getVersao() { return versao; }
    public Instant getCriadoEm() { return criadoEm; }
}
