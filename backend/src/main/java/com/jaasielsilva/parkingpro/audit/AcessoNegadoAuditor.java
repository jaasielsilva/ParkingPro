package com.jaasielsilva.parkingpro.audit;

import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Registra quem tentou usar algo que o papel nao permite (403). */
@Component
public class AcessoNegadoAuditor {

    private final AuditService audit;

    public AcessoNegadoAuditor(AuditService audit) {
        this.audit = audit;
    }

    /** So metodo e rota: a query string pode trazer o que a pessoa digitou em uma busca. */
    public void registrar(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        AuthPrincipal p = auth != null && auth.getPrincipal() instanceof AuthPrincipal a ? a : null;
        audit.falha(TipoEvento.ACESSO_NEGADO, p == null ? null : p.userId(), p == null ? null : p.tenantId(), null,
                request.getMethod() + " " + request.getRequestURI());
    }
}
