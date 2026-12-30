package com.jaasielsilva.parkingpro.cliente;

import com.jaasielsilva.parkingpro.tenant.ExcluivelRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Consultas com "Vigente" (ou que dizem isso no comentario) ignoram os excluidos; as demais servem ao historico. */
public interface ClienteRepository extends ExcluivelRepository<Cliente> {

    String FILTRO = "(:empresaId is null or c.empresaId = :empresaId) and (:texto = '' or lower(c.nome) like :texto escape '!' "
            + "or lower(c.placa) like :texto escape '!' or (:documento <> '' and c.documento like :documento)) "
            + "order by c.nome, c.id";

    /** Vigentes, por nome, placa ou digitos do documento. Os padroes ja chegam escapados (escape '!'). */
    @Query("select c from Cliente c where c.excluidoEm is null and " + FILTRO)
    Page<Cliente> buscar(@Param("texto") String texto, @Param("documento") String documento,
                         @Param("empresaId") Long empresaId, Pageable pageable);

    @Query("select c from Cliente c where c.excluidoEm is not null and " + FILTRO)
    Page<Cliente> buscarExcluidos(@Param("texto") String texto, @Param("documento") String documento,
                                  @Param("empresaId") Long empresaId, Pageable pageable);

    List<Cliente> findAllByAtivoTrueAndExcluidoEmIsNull();

    boolean existsByEmpresaIdAndAtivoTrueAndExcluidoEmIsNull(Long empresaId);

    /** Inclui excluidos: da nome a cobrancas e pagamentos antigos. */
    List<Cliente> findByIdIn(Collection<Long> ids);

    @Query("select c.empresaId, count(c) from Cliente c where c.ativo = true and c.excluidoEm is null group by c.empresaId")
    List<Object[]> contarAtivosPorEmpresa();

    Optional<Cliente> findByDocumentoAndExcluidoEmIsNull(String documento);

    boolean existsByDocumentoAndExcluidoEmIsNull(String documento);

    /** Clientes ativos e vigentes cujo telefone (ignorando espacos, parenteses e hifen) e um dos informados. Usado pelo bot do atendimento. */
    @Query("select c from Cliente c where c.ativo = true and c.excluidoEm is null and replace(replace(replace(replace(c.telefone, ' ', ''), '(', ''), ')', ''), '-', '') in :telefones")
    List<Cliente> findAtivosPorTelefones(@Param("telefones") Collection<String> telefones);

    List<Cliente> findByDocumentoInAndExcluidoEmIsNull(Collection<String> documentos);
}
