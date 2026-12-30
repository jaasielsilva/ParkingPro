package com.jaasielsilva.parkingpro.acesso;

import com.jaasielsilva.parkingpro.tenant.TenantScopedEntity;
import com.jaasielsilva.parkingpro.user.Papel;
import com.jaasielsilva.parkingpro.user.Usuario;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

/** Fotografia do acesso de uma pessoa e a decisao sobre ele. */
@Entity
@Table(name = "revisao_acesso_item")
public class RevisaoAcessoItem extends TenantScopedEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "revisao_id", nullable = false, updatable = false)
    private Long revisaoId;

    @Column(name = "usuario_id", nullable = false, updatable = false)
    private Long usuarioId;

    @Column(nullable = false, length = 150)
    private String nome;

    @Column(nullable = false, length = 255)
    private String email;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Papel papel;

    @Column(nullable = false)
    private boolean ativo;

    @Column(name = "convite_pendente", nullable = false)
    private boolean convitePendente;

    @Column(name = "mfa_ativo", nullable = false)
    private boolean mfaAtivo;

    /** Nulo se nao ha registro de entrada. */
    @Column(name = "ultimo_acesso")
    private Instant ultimoAcesso;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private DecisaoRevisao decisao;

    @Enumerated(EnumType.STRING)
    @Column(name = "novo_papel", length = 30)
    private Papel novoPapel;

    @Column(length = 300)
    private String justificativa;

    @Column(name = "decidido_por")
    private Long decididoPor;

    @Column(name = "decidido_por_nome", length = 150)
    private String decididoPorNome;

    @Column(name = "decidido_em")
    private Instant decididoEm;

    /** A pessoa confirmou o proprio acesso por ser a unica administradora. */
    @Column(name = "sem_segundo_revisor", nullable = false)
    private boolean semSegundoRevisor;

    protected RevisaoAcessoItem() {
    }

    public RevisaoAcessoItem(Long revisaoId, Usuario u, Instant ultimoAcesso) {
        this.revisaoId = revisaoId;
        this.usuarioId = u.getId();
        fotografar(u, ultimoAcesso);
    }

    /** Copia o acesso de agora e volta o item para pendente. */
    public final void fotografar(Usuario u, Instant acessou) {
        this.nome = u.getNome();
        this.email = u.getEmail();
        this.papel = u.getPapel();
        this.ativo = u.isAtivo();
        this.convitePendente = !u.isEmailVerificado();
        this.mfaAtivo = u.isMfaAtivo();
        this.ultimoAcesso = acessou;
        this.decisao = null;
        this.novoPapel = null;
        this.justificativa = null;
        this.decididoPor = null;
        this.decididoPorNome = null;
        this.decididoEm = null;
        this.semSegundoRevisor = false;
    }

    public void decidir(DecisaoRevisao decisao, Papel novoPapel, String justificativa, Long porId, String porNome,
                        boolean semSegundoRevisor) {
        this.decisao = decisao;
        this.novoPapel = novoPapel;
        this.justificativa = justificativa;
        this.decididoPor = porId;
        this.decididoPorNome = porNome;
        this.decididoEm = Instant.now();
        this.semSegundoRevisor = semSegundoRevisor;
    }

    /** O acesso de agora e o que este item diz? Depois da decisao, vale o resultado dela. */
    public boolean confereCom(Usuario u) {
        Papel esperado = decisao == DecisaoRevisao.ALTERAR_PAPEL ? novoPapel : papel;
        boolean ativoEsperado = decisao != DecisaoRevisao.REMOVER_ACESSO && ativo;
        return u.getPapel() == esperado && u.isAtivo() == ativoEsperado;
    }

    public Long getId() { return id; }
    public Long getRevisaoId() { return revisaoId; }
    public Long getUsuarioId() { return usuarioId; }
    public String getNome() { return nome; }
    public String getEmail() { return email; }
    public Papel getPapel() { return papel; }
    public boolean isAtivo() { return ativo; }
    public boolean isConvitePendente() { return convitePendente; }
    public boolean isMfaAtivo() { return mfaAtivo; }
    public Instant getUltimoAcesso() { return ultimoAcesso; }
    public DecisaoRevisao getDecisao() { return decisao; }
    public Papel getNovoPapel() { return novoPapel; }
    public String getJustificativa() { return justificativa; }
    public Long getDecididoPor() { return decididoPor; }
    public String getDecididoPorNome() { return decididoPorNome; }
    public Instant getDecididoEm() { return decididoEm; }
    public boolean isSemSegundoRevisor() { return semSegundoRevisor; }
}
