package com.jaasielsilva.parkingpro.atendimento;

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

import java.time.Instant;

/** Uma conversa por telefone e tenant: estado do bot e vinculo com o cliente da base (se houver). */
@Entity
@Table(name = "atendimento_conversa")
public class Conversa extends TenantScopedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 20, updatable = false)
    private String telefone;

    @Column(name = "nome_contato", length = 200)
    private String nomeContato;

    @Column(name = "cliente_id")
    private Long clienteId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private EstadoConversa estado = EstadoConversa.MENU;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SituacaoConversa situacao = SituacaoConversa.ASSISTENTE;

    @Column(name = "nao_lidas", nullable = false)
    private int naoLidas;

    @Column(name = "atendente_id")
    private Long atendenteId;

    @Column(name = "atendente_nome", length = 150)
    private String atendenteNome;

    /** Inicio da ultima mensagem, para a lista de conversas. */
    @Column(length = 200)
    private String previa;

    @Column(name = "ultima_interacao", nullable = false)
    private Instant ultimaInteracao;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private Instant criadoEm;

    protected Conversa() {
    }

    public Conversa(String telefone) {
        this.telefone = telefone;
    }

    @PrePersist
    void aoCriar() {
        criadoEm = Instant.now();
        if (ultimaInteracao == null) {
            ultimaInteracao = criadoEm;
        }
    }

    public Long getId() { return id; }
    public String getTelefone() { return telefone; }
    public String getNomeContato() { return nomeContato; }
    public void setNomeContato(String nomeContato) { this.nomeContato = nomeContato; }
    public Long getClienteId() { return clienteId; }
    public void setClienteId(Long clienteId) { this.clienteId = clienteId; }
    public EstadoConversa getEstado() { return estado; }
    public void setEstado(EstadoConversa estado) { this.estado = estado; }
    public SituacaoConversa getSituacao() { return situacao; }
    public int getNaoLidas() { return naoLidas; }
    public Long getAtendenteId() { return atendenteId; }
    public String getAtendenteNome() { return atendenteNome; }
    public String getPrevia() { return previa; }

    /** Guarda o inicio da mensagem e a hora; mensagem do contato conta como nao lida. */
    public void registrar(Mensagem m) {
        previa = m.getConteudo().length() > 200 ? m.getConteudo().substring(0, 200) : m.getConteudo();
        ultimaInteracao = Instant.now();
        if (Mensagem.ENTRADA.equals(m.getDirecao())) {
            naoLidas++;
        }
    }

    public void marcarLida() { naoLidas = 0; }

    public void assumir(Long usuarioId, String nome) {
        situacao = SituacaoConversa.EM_ATENDIMENTO;
        atendenteId = usuarioId;
        atendenteNome = nome;
    }

    public void finalizar() {
        situacao = SituacaoConversa.FINALIZADA;
        estado = EstadoConversa.MENU;
        atendenteId = null;
        atendenteNome = null;
    }

    /** Contato escreveu depois do encerramento: volta para o assistente. */
    public void reabrirParaAssistente() {
        situacao = SituacaoConversa.ASSISTENTE;
        estado = EstadoConversa.MENU;
    }

    public Instant getUltimaInteracao() { return ultimaInteracao; }
    public void setUltimaInteracao(Instant ultimaInteracao) { this.ultimaInteracao = ultimaInteracao; }
}
