package com.jaasielsilva.parkingpro.user;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface UsuarioRepository extends JpaRepository<Usuario, Long> {

    Optional<Usuario> findByEmail(String email);

    boolean existsByEmail(String email);

    /** Usuario nao tem filtro automatico de tenant: consultas da equipe sempre informam o tenant. */
    List<Usuario> findByTenantIdOrderByNomeAsc(Long tenantId);

    List<Usuario> findByTenantIdAndAtivoTrueAndPapelIn(Long tenantId, Collection<Papel> papeis);

    /** Trava os administradores ativos: dois rebaixamentos ao mesmo tempo nao podem deixar a conta sem nenhum. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from Usuario u where u.tenantId = :tenantId and u.ativo = true "
            + "and u.papel = com.jaasielsilva.parkingpro.user.Papel.ADMIN order by u.id")
    List<Usuario> travarAdministradores(@Param("tenantId") Long tenantId);

    Optional<Usuario> findByIdAndTenantId(Long id, Long tenantId);
}
