package com.jaasielsilva.parkingpro.cliente;

import com.jaasielsilva.parkingpro.tenant.TenantScopedRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ClienteRepository extends TenantScopedRepository<Cliente> {

    /** Busca por nome, placa ou digitos do documento. Os padroes ja chegam escapados (escape '!'). */
    @Query("select c from Cliente c where (:empresaId is null or c.empresaId = :empresaId) and (:texto = '' or lower(c.nome) like :texto escape '!' "
            + "or lower(c.placa) like :texto escape '!' or (:documento <> '' and c.documento like :documento)) "
            + "order by c.nome, c.id")
    Page<Cliente> buscar(@Param("texto") String texto, @Param("documento") String documento,
                         @Param("empresaId") Long empresaId, Pageable pageable);

    List<Cliente> findAllByAtivoTrue();

    List<Cliente> findByIdIn(Collection<Long> ids);

    @Query("select c.empresaId, count(c) from Cliente c where c.ativo = true group by c.empresaId")
    List<Object[]> contarAtivosPorEmpresa();

    Optional<Cliente> findByDocumento(String documento);

    boolean existsByDocumento(String documento);

    /** Clientes ativos cujo telefone (ignorando espacos, parenteses e hifen) e um dos informados. Usado pelo bot do atendimento. */
    @Query("select c from Cliente c where c.ativo = true and replace(replace(replace(replace(c.telefone, ' ', ''), '(', ''), ')', ''), '-', '') in :telefones")
    List<Cliente> findAtivosPorTelefones(@Param("telefones") Collection<String> telefones);

    List<Cliente> findByDocumentoIn(Collection<String> documentos);
}
