package com.jaasielsilva.parkingpro.acesso;

import com.jaasielsilva.parkingpro.tenant.TenantScopedRepository;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface RevisaoAcessoRepository extends TenantScopedRepository<RevisaoAcesso> {

    Optional<RevisaoAcesso> findFirstByStatusOrderByIdDesc(StatusRevisao status);

    Page<RevisaoAcesso> findByStatusOrderByIdDesc(StatusRevisao status, Pageable pageable);

    /** Decidir e concluir disputam esta trava: nada muda em uma revisao que esta sendo concluida. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from RevisaoAcesso r where r.id = :id")
    Optional<RevisaoAcesso> travar(@Param("id") Long id);
}
