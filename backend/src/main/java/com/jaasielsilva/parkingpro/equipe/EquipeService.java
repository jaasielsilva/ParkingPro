package com.jaasielsilva.parkingpro.equipe;

import com.jaasielsilva.parkingpro.audit.AuditService;
import com.jaasielsilva.parkingpro.audit.TipoEvento;
import com.jaasielsilva.parkingpro.auth.session.SessionService;
import com.jaasielsilva.parkingpro.auth.token.TipoToken;
import com.jaasielsilva.parkingpro.auth.token.TokenAcaoService;
import com.jaasielsilva.parkingpro.mail.AccountMailer;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import com.jaasielsilva.parkingpro.shared.Hashing;
import com.jaasielsilva.parkingpro.user.Papel;
import com.jaasielsilva.parkingpro.user.Usuario;
import com.jaasielsilva.parkingpro.user.UsuarioRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.List;
import java.util.Locale;

/**
 * Pessoas da conta e seus papeis. Usuario nao e entidade filtrada por tenant (o login o busca antes de conhecer o tenant),
 * entao TODA consulta daqui leva o tenant do administrador autenticado.
 */
@Service
public class EquipeService {

    private static final Duration VALIDADE_CONVITE = Duration.ofHours(48);

    private final UsuarioRepository usuarios;
    private final PasswordEncoder encoder;
    private final TokenAcaoService tokens;
    private final SessionService sessions;
    private final AccountMailer mailer;
    private final AuditService audit;

    public EquipeService(UsuarioRepository usuarios, PasswordEncoder encoder, TokenAcaoService tokens,
                         SessionService sessions, AccountMailer mailer, AuditService audit) {
        this.usuarios = usuarios;
        this.encoder = encoder;
        this.tokens = tokens;
        this.sessions = sessions;
        this.mailer = mailer;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<Usuario> listar(AuthPrincipal admin) {
        return usuarios.findByTenantIdOrderByNomeAsc(admin.tenantId());
    }

    /** Cria a pessoa sem senha utilizavel e envia o link para ela definir a propria: o administrador nunca conhece a senha. */
    @Transactional
    public Usuario convidar(String nome, String rawEmail, Papel papel, AuthPrincipal admin) {
        String email = rawEmail.trim().toLowerCase(Locale.ROOT);
        if (usuarios.existsByEmail(email)) {
            throw BusinessException.conflict("Nao foi possivel usar este e-mail. Tente outro endereco");
        }
        Usuario u = usuarios.save(new Usuario(admin.tenantId(), nome.trim(), email, encoder.encode(Hashing.randomToken(32)), papel));
        enviarConvite(u);
        audit.sucesso(TipoEvento.EQUIPE_CONVITE, admin.userId(), admin.tenantId(), "usuario=" + u.getId() + " papel=" + papel);
        return u;
    }

    @Transactional
    public void reenviarConvite(Long id, AuthPrincipal admin) {
        Usuario u = exigir(id, admin);
        if (u.isEmailVerificado() || !u.isAtivo()) {
            throw BusinessException.conflict("Esta pessoa ja entrou ou esta desativada");
        }
        enviarConvite(u);
        audit.sucesso(TipoEvento.EQUIPE_CONVITE, admin.userId(), admin.tenantId(), "reenvio usuario=" + id);
    }

    /** Mudar o papel ou desativar encerra as sessoes da pessoa na hora (o papel antigo viaja no token de acesso). */
    @Transactional
    public Usuario alterar(Long id, Papel papel, boolean ativo, AuthPrincipal admin) {
        if (admin.userId().equals(id)) {
            throw BusinessException.badRequest("Voce nao pode alterar o proprio acesso. Peca a outro administrador");
        }
        Usuario u = exigir(id, admin);
        if (u.getPapel() != papel || u.isAtivo() != ativo) {
            if ((papel != Papel.ADMIN || !ativo) && usuarios.travarAdministradores(admin.tenantId()).stream()
                    .allMatch(a -> a.getId().equals(id))) {
                throw BusinessException.conflict("A conta precisa de pelo menos um administrador ativo");
            }
            u.definirAcesso(papel, ativo);
            sessions.revokeAll(id);
            audit.sucesso(TipoEvento.EQUIPE_ALTERADA, admin.userId(), admin.tenantId(),
                    "usuario=" + id + " papel=" + papel + " ativo=" + ativo);
        }
        return u;
    }

    private Usuario exigir(Long id, AuthPrincipal admin) {
        return usuarios.findByIdAndTenantId(id, admin.tenantId())
                .orElseThrow(() -> BusinessException.notFound("Usuario nao encontrado"));
    }

    private void enviarConvite(Usuario u) {
        mailer.sendInvite(u.getEmail(), u.getNome(), tokens.emitir(u.getId(), TipoToken.RESET_SENHA, VALIDADE_CONVITE));
    }
}
