package com.jaasielsilva.parkingpro.shared;

import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.user.Papel;
import org.springframework.security.access.AccessDeniedException;

/** Filtro das listas com exclusao logica: o normal e ver os vigentes; os excluidos sao so do ADMIN, para restaurar. */
public enum SituacaoRegistro {
    VIGENTES,
    EXCLUIDOS;

    /** true = listar excluidos. Quem nao e ADMIN recebe 403 (e fica na auditoria). */
    public boolean excluidos(AuthPrincipal user) {
        if (this == EXCLUIDOS && user.papel() != Papel.ADMIN) {
            throw new AccessDeniedException("Registros excluidos sao restritos ao administrador");
        }
        return this == EXCLUIDOS;
    }
}
