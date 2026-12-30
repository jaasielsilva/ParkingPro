package com.jaasielsilva.parkingpro.cobranca;

import com.jaasielsilva.parkingpro.cobranca.asaas.Ambiente;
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
import java.util.UUID;

/** Conta do Asaas que recebe os pagamentos. A chave de API fica cifrada e nunca sai pela API. */
@Entity
@Table(name = "conta_recebimento")
public class ContaRecebimento extends TenantScopedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Estacionamento atendido; nulo = todos. */
    @Column(name = "empresa_id")
    private Long empresaId;

    /** Identificador publico, usado no endereco do webhook. Sozinho nao autentica nada. */
    @Column(nullable = false, updatable = false, length = 36)
    private String codigo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 10)
    private Ambiente ambiente;

    /** Identificador da conta no Asaas (walletId): diz se a chave nova e da mesma conta. */
    @Column(nullable = false, updatable = false, length = 60)
    private String carteira;

    @Column(length = 150)
    private String nome;

    @Column(name = "chave_cifrada", length = 2000)
    private String chaveCifrada;

    @Column(name = "chave_final", length = 4)
    private String chaveFinal;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private SituacaoConta situacao = SituacaoConta.CONECTADA;

    @Column(name = "multa_percentual", nullable = false, precision = 5, scale = 2)
    private BigDecimal multaPercentual = BigDecimal.ZERO;

    @Column(name = "juros_percentual", nullable = false, precision = 5, scale = 2)
    private BigDecimal jurosPercentual = BigDecimal.ZERO;

    @Column(name = "webhook_id", length = 60)
    private String webhookId;

    @Column(name = "webhook_token_hash", length = 64)
    private String webhookTokenHash;

    @Column(name = "webhook_pausado", nullable = false)
    private boolean webhookPausado;

    /** Gravado pelo recebimento do webhook, fora do Hibernate. */
    @Column(name = "ultimo_evento_em", insertable = false, updatable = false)
    private Instant ultimoEventoEm;

    @Column(name = "verificada_em")
    private Instant verificadaEm;

    @Version
    private long versao;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private Instant criadoEm;

    protected ContaRecebimento() {
    }

    public ContaRecebimento(Ambiente ambiente, String carteira) {
        this.ambiente = ambiente;
        this.carteira = carteira;
        this.codigo = UUID.randomUUID().toString();
    }

    @PrePersist
    void aoCriar() {
        this.criadoEm = Instant.now();
    }

    public void usarChave(String cifrada, String ultimosDigitos, String nomeDaConta) {
        this.chaveCifrada = cifrada;
        this.chaveFinal = ultimosDigitos;
        this.nome = nomeDaConta;
        this.situacao = SituacaoConta.CONECTADA;
        this.verificadaEm = Instant.now();
    }

    public void definirOpcoes(Long empresaId, BigDecimal multa, BigDecimal juros) {
        this.empresaId = empresaId;
        this.multaPercentual = multa;
        this.jurosPercentual = juros;
    }

    public void definirWebhook(String id, String tokenHash) {
        this.webhookId = id;
        this.webhookTokenHash = tokenHash;
        this.webhookPausado = false;
    }

    public void marcarVerificada(boolean webhookPausado) {
        this.verificadaEm = Instant.now();
        this.webhookPausado = webhookPausado;
    }

    public void marcarChaveRecusada() {
        this.situacao = SituacaoConta.CHAVE_RECUSADA;
    }

    /** A linha fica para o historico das cobrancas; a chave e o segredo do webhook saem do banco. */
    public void desconectar() {
        this.situacao = SituacaoConta.DESCONECTADA;
        this.chaveCifrada = null;
        this.webhookId = null;
        this.webhookTokenHash = null;
    }

    public boolean atende(Long empresaId) {
        return this.empresaId == null || this.empresaId.equals(empresaId);
    }

    public boolean mesmaConta(Ambiente ambiente, String carteira) {
        return this.ambiente == ambiente && this.carteira.equals(carteira);
    }

    public Long getId() { return id; }
    public Long getEmpresaId() { return empresaId; }
    public String getCodigo() { return codigo; }
    public Ambiente getAmbiente() { return ambiente; }
    public String getNome() { return nome; }
    public String getChaveCifrada() { return chaveCifrada; }
    public String getChaveFinal() { return chaveFinal; }
    public SituacaoConta getSituacao() { return situacao; }
    public BigDecimal getMultaPercentual() { return multaPercentual; }
    public BigDecimal getJurosPercentual() { return jurosPercentual; }
    public String getWebhookId() { return webhookId; }
    public boolean isWebhookPausado() { return webhookPausado; }
    public Instant getUltimoEventoEm() { return ultimoEventoEm; }
    public Instant getVerificadaEm() { return verificadaEm; }
}
