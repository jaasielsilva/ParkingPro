package com.jaasielsilva.parkingpro.atendimento;

import com.jaasielsilva.parkingpro.tenant.TenantScopedRepository;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ConversaRepository extends TenantScopedRepository<Conversa> {

    Optional<Conversa> findByTelefone(String telefone);

    /** Uma conversa ligada a outro cliente (telefone compartilhado) nao entra pelo numero. */
    @Query("select c from Conversa c where c.clienteId = :clienteId or (c.clienteId is null and c.telefone in :telefones)")
    List<Conversa> findByClienteIdOrTelefoneIn(@Param("clienteId") Long clienteId, @Param("telefones") Collection<String> telefones);

    /**
     * Lista da caixa de conversas, da mais recente para a mais antiga. Busca por nome, telefone ou texto de qualquer mensagem
     * (os padroes ja chegam escapados, escape '!'). As subconsultas tambem recebem o filtro de tenant do Hibernate.
     */
    @Query("select c from Conversa c where c.situacao in :situacoes and (:soNaoLidas = false or c.naoLidas > 0) "
            + "and (:texto = '' or lower(coalesce(c.nomeContato, '')) like :texto escape '!' "
            + "or (:digitos <> '' and c.telefone like :digitos escape '!') "
            + "or exists (select 1 from Cliente k where k.id = c.clienteId and lower(k.nome) like :texto escape '!') "
            + "or exists (select 1 from Mensagem m where m.conversaId = c.id and lower(m.conteudo) like :texto escape '!')) "
            + "order by c.ultimaInteracao desc, c.id desc")
    Page<Conversa> listar(@Param("situacoes") Collection<SituacaoConversa> situacoes, @Param("soNaoLidas") boolean soNaoLidas,
                          @Param("texto") String texto, @Param("digitos") String digitos, Pageable pageable);

    long countBySituacao(SituacaoConversa situacao);

    long countByNaoLidasGreaterThan(int minimo);
}
