package com.jaasielsilva.parkingpro.notificacao;

import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.tenant.TenantContext;
import com.jaasielsilva.parkingpro.user.Papel;
import com.jaasielsilva.parkingpro.user.UsuarioRepository;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/** Avisos do sino: cada destinatario tem a sua copia, lida e expirada de forma independente. */
@Service
public class NotificacaoService {

    private static final Duration VALIDADE = Duration.ofDays(7);
    private static final Limit MAXIMO = Limit.of(50);

    private final NotificacaoRepository notificacoes;
    private final UsuarioRepository usuarios;

    public NotificacaoService(NotificacaoRepository notificacoes, UsuarioRepository usuarios) {
        this.notificacoes = notificacoes;
        this.usuarios = usuarios;
    }

    /**
     * Avisa os usuarios ativos da conta atual (TenantContext) com um dos papeis, menos "exceto" (quem causou o evento; pode ser
     * nulo). Participa da transacao de quem chama. Nunca coloque dado pessoal no texto.
     */
    @Transactional
    public void avisar(Set<Papel> papeis, Long exceto, String titulo, String mensagem, String link) {
        Instant expiraEm = Instant.now().plus(VALIDADE);
        notificacoes.saveAll(usuarios.findByTenantIdAndAtivoTrueAndPapelIn(TenantContext.currentOrNone(), papeis).stream()
                .filter(u -> !u.getId().equals(exceto))
                .map(u -> new Notificacao(u.getId(), titulo, mensagem, link, expiraEm)).toList());
    }

    @Transactional(readOnly = true)
    public List<Notificacao> pendentes(AuthPrincipal user) {
        return notificacoes.pendentes(user.userId(), Instant.now(), MAXIMO);
    }

    /** So marca avisos do proprio usuario; ids de outros sao ignorados. */
    @Transactional
    public void marcarLidas(List<Long> ids, AuthPrincipal user) {
        notificacoes.marcarLidas(user.userId(), ids);
    }
}
