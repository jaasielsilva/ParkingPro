package com.jaasielsilva.parkingpro.acesso;

import com.jaasielsilva.parkingpro.audit.AuditService;
import com.jaasielsilva.parkingpro.audit.TipoEvento;
import com.jaasielsilva.parkingpro.config.AppProperties;
import com.jaasielsilva.parkingpro.equipe.EquipeService;
import com.jaasielsilva.parkingpro.relatorio.Csv;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import com.jaasielsilva.parkingpro.shared.Fuso;
import com.jaasielsilva.parkingpro.shared.PageResponse;
import com.jaasielsilva.parkingpro.tenant.TenantRepository;
import com.jaasielsilva.parkingpro.user.Papel;
import com.jaasielsilva.parkingpro.user.Usuario;
import com.jaasielsilva.parkingpro.user.UsuarioRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Revisao periodica de acesso (ADR 0010). Mudar o papel ou remover o acesso passa pelo {@link EquipeService}: vale na hora,
 * encerra as sessoes da pessoa e respeita as mesmas travas da tela Equipe.
 */
@Service
public class RevisaoAcessoService {

    private static final DateTimeFormatter DATA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(Fuso.BR);

    /** {@code proximaEm}: quando a revisao vence; sem nenhuma concluida, conta da criacao da conta. */
    public record Situacao(Long abertaId, Instant ultimaConclusaoEm, Instant proximaEm, boolean vencida) {
    }

    public record Resumo(Long id, StatusRevisao status, Instant abertaEm, String abertaPor, Instant concluidaEm, String concluidaPor,
                         Instant proximaEm, int pessoas, int pendentes, int papeisAlterados, int acessosRemovidos,
                         int semSegundoRevisor) {
    }

    /** {@code exigeOutroAdministrador}: e o acesso de quem consulta, e ha outro administrador para decidir. */
    public record Item(Long id, Long usuarioId, String nome, String email, Papel papel, boolean ativo, boolean convitePendente,
                       boolean mfaAtivo, Instant ultimoAcesso, DecisaoRevisao decisao, Papel novoPapel, String justificativa, String decididoPor,
                       Instant decididoEm, boolean semSegundoRevisor, boolean proprio, boolean exigeOutroAdministrador) {
    }

    public record Detalhe(Resumo revisao, List<Item> itens) {
    }

    private final RevisaoAcessoRepository revisoes;
    private final RevisaoAcessoItemRepository itens;
    private final UsuarioRepository usuarios;
    private final TenantRepository tenants;
    private final EquipeService equipe;
    private final AuditService audit;
    private final TransactionTemplate tx;
    private final Duration validadeDaSessao;

    public RevisaoAcessoService(RevisaoAcessoRepository revisoes, RevisaoAcessoItemRepository itens, UsuarioRepository usuarios,
                                TenantRepository tenants, EquipeService equipe, AuditService audit,
                                PlatformTransactionManager tm, AppProperties props) {
        this.revisoes = revisoes;
        this.itens = itens;
        this.usuarios = usuarios;
        this.tenants = tenants;
        this.equipe = equipe;
        this.audit = audit;
        this.tx = new TransactionTemplate(tm);
        this.validadeDaSessao = Duration.ofDays(props.refresh().days());
    }

    /** Usa a conta do TenantContext, que precisa ser a mesma de {@code tenantId} (requisicao ou job). */
    @Transactional(readOnly = true)
    public Situacao situacao(Long tenantId) {
        RevisaoAcesso ultima = revisoes.findFirstByStatusOrderByIdDesc(StatusRevisao.CONCLUIDA).orElse(null);
        Instant proxima = ultima != null ? ultima.getProximaEm()
                : tenants.findById(tenantId).orElseThrow().getCriadoEm().plus(RevisaoAcesso.INTERVALO);
        return new Situacao(revisoes.findFirstByStatusOrderByIdDesc(StatusRevisao.ABERTA).map(RevisaoAcesso::getId).orElse(null),
                ultima == null ? null : ultima.getConcluidaEm(), proxima, !proxima.isAfter(Instant.now()));
    }

    @Transactional(readOnly = true)
    public PageResponse<Resumo> historico(Pageable pageable) {
        var pagina = revisoes.findByStatusOrderByIdDesc(StatusRevisao.CONCLUIDA, pageable);
        Map<Long, List<RevisaoAcessoItem>> porRevisao = itens.findByRevisaoIdInOrderByNomeAscIdAsc(
                pagina.map(RevisaoAcesso::getId).getContent()).stream().collect(Collectors.groupingBy(RevisaoAcessoItem::getRevisaoId));
        return PageResponse.of(pagina, pagina.map(r -> resumo(r, porRevisao.getOrDefault(r.getId(), List.of()))).getContent());
    }

    @Transactional(readOnly = true)
    public Detalhe detalhe(Long id, AuthPrincipal admin) {
        return montar(revisoes.findById(id).orElseThrow(RevisaoAcessoService::naoEncontrada), admin);
    }

    /** Fotografa todas as pessoas da conta, inclusive as desativadas. */
    @Transactional
    public Detalhe abrir(AuthPrincipal admin) {
        if (revisoes.findFirstByStatusOrderByIdDesc(StatusRevisao.ABERTA).isPresent()) {
            throw BusinessException.conflict("Já existe uma revisão aberta. Conclua antes de abrir outra");
        }
        RevisaoAcesso r = revisoes.saveAndFlush(new RevisaoAcesso(admin.userId(), nome(admin)));
        Map<Long, Instant> acessos = ultimosAcessos(admin.tenantId());
        List<Usuario> pessoas = usuarios.findByTenantIdOrderByNomeAsc(admin.tenantId());
        itens.saveAllAndFlush(pessoas.stream().map(u -> new RevisaoAcessoItem(r.getId(), u, acessos.get(u.getId()))).toList());
        registrar(TipoEvento.REVISAO_ACESSO_ABERTA, admin, "revisao=" + r.getId() + " pessoas=" + pessoas.size());
        return montar(r, admin);
    }

    /**
     * Decide sobre uma pessoa. Se o acesso dela mudou depois da fotografia, a fotografia e atualizada (e gravada) e a decisao e
     * recusada: ninguem aprova um acesso que nao viu. Por isso a transacao e manual: a recusa acontece depois do commit.
     */
    public Detalhe decidir(Long revisaoId, Long itemId, DecisaoRevisao decisao, Papel novoPapel, String justificativa,
                           AuthPrincipal admin) {
        String motivo = justificativa == null || justificativa.isBlank() ? null : justificativa.trim();
        if (decisao != DecisaoRevisao.MANTER && motivo == null) {
            throw BusinessException.badRequest("Informe a justificativa");
        }
        Detalhe resultado = tx.execute(s -> {
            RevisaoAcesso r = travarAberta(revisaoId);
            if (atualizarDivergentes(r, admin, i -> i.getId().equals(itemId)) > 0) {
                return null;
            }
            RevisaoAcessoItem item = itensDa(r).stream().filter(i -> i.getId().equals(itemId)).findFirst()
                    .orElseThrow(() -> BusinessException.notFound("Pessoa não encontrada nesta revisão"));
            aplicar(item, decisao, novoPapel, motivo, admin);
            return montar(r, admin);
        });
        if (resultado == null) {
            throw BusinessException.conflict("O acesso desta pessoa mudou depois da abertura da revisão. Confira os dados atuais e decida de novo");
        }
        Item decidido = resultado.itens().stream().filter(i -> i.id().equals(itemId)).findFirst().orElseThrow();
        registrar(TipoEvento.REVISAO_ACESSO_DECISAO, admin, "revisao=" + revisaoId + " usuario=" + decidido.usuarioId() + " decisao=" + decisao
                + (decisao == DecisaoRevisao.ALTERAR_PAPEL ? " novoPapel=" + novoPapel : "")
                + (decidido.semSegundoRevisor() ? " semSegundoRevisor=true" : ""));
        return resultado;
    }

    /** So conclui com todas decididas e com o acesso de cada pessoa igual ao que foi decidido. */
    public Detalhe concluir(Long revisaoId, AuthPrincipal admin) {
        Detalhe resultado = tx.execute(s -> {
            RevisaoAcesso r = travarAberta(revisaoId);
            if (atualizarDivergentes(r, admin, i -> true) > 0) {
                return null;
            }
            long pendentes = itensDa(r).stream().filter(i -> i.getDecisao() == null).count();
            if (pendentes > 0) {
                throw BusinessException.conflict(pendentes == 1 ? "Falta decidir sobre 1 pessoa" : "Falta decidir sobre " + pendentes + " pessoas");
            }
            r.concluir(admin.userId(), nome(admin));
            return montar(r, admin);
        });
        if (resultado == null) {
            throw BusinessException.conflict("O acesso de alguém mudou durante a revisão. Quem mudou voltou para pendente: confira e decida de novo");
        }
        registrar(TipoEvento.REVISAO_ACESSO_CONCLUIDA, admin, "revisao=" + revisaoId + " pessoas=" + resultado.revisao().pessoas()
                + " alterados=" + resultado.revisao().papeisAlterados() + " removidos=" + resultado.revisao().acessosRemovidos()
                + " semSegundoRevisor=" + resultado.revisao().semSegundoRevisor());
        return resultado;
    }

    /** Evidencia da revisao, uma linha por pessoa. So de revisao concluida: antes disso ainda muda. */
    @Transactional(readOnly = true)
    public String evidenciaCsv(Long id, AuthPrincipal admin) {
        RevisaoAcesso r = revisoes.findById(id).orElseThrow(RevisaoAcessoService::naoEncontrada);
        if (r.getStatus() != StatusRevisao.CONCLUIDA) {
            throw BusinessException.conflict("Conclua a revisão antes de exportar");
        }
        List<List<String>> linhas = new ArrayList<>();
        linhas.add(List.of("Revisao", "Aberta em", "Aberta por", "Concluida em", "Concluida por", "Pessoa", "E-mail", "Papel",
                "Situacao", "Duas etapas", "Ultimo acesso", "Decisao", "Novo papel", "Justificativa", "Decidido por", "Decidido em",
                "Observacao"));
        for (RevisaoAcessoItem i : itensDa(r)) {
            linhas.add(List.of(r.getId().toString(), data(r.getAbertaEm()), r.getAbertaPorNome(), data(r.getConcluidaEm()),
                    r.getConcluidaPorNome(), i.getNome(), i.getEmail(), MatrizDeAcesso.rotulo(i.getPapel()),
                    !i.isAtivo() ? "Desativado" : i.isConvitePendente() ? "Convite pendente" : "Ativo", i.isMfaAtivo() ? "Ativa" : "Desativada",
                    data(i.getUltimoAcesso()), switch (i.getDecisao()) {
                        case MANTER -> "Manter";
                        case ALTERAR_PAPEL -> "Alterar papel";
                        case REMOVER_ACESSO -> "Remover acesso";
                    }, i.getNovoPapel() == null ? "" : MatrizDeAcesso.rotulo(i.getNovoPapel()),
                    i.getJustificativa() == null ? "" : i.getJustificativa(), i.getDecididoPorNome(), data(i.getDecididoEm()),
                    i.isSemSegundoRevisor() ? "Sem segundo revisor (unica pessoa administradora)" : ""));
        }
        registrar(TipoEvento.REVISAO_ACESSO_EXPORTADA, admin, "revisao=" + id + " linhas=" + (linhas.size() - 1));
        return Csv.montar(linhas);
    }

    private void aplicar(RevisaoAcessoItem item, DecisaoRevisao decisao, Papel novoPapel, String motivo, AuthPrincipal admin) {
        if (item.getDecisao() != null && item.getDecisao() != DecisaoRevisao.MANTER) {
            throw BusinessException.conflict("Esta decisão já mudou o acesso da pessoa. Para desfazer, use a tela Equipe");
        }
        boolean proprio = item.getUsuarioId().equals(admin.userId());
        if (proprio && temOutroAdministrador(admin)) {
            throw BusinessException.conflict("Ninguém aprova o próprio acesso. Peça a outro administrador");
        }
        if (proprio && decisao != DecisaoRevisao.MANTER) {
            throw BusinessException.badRequest("Você não pode alterar o próprio acesso");
        }
        if (decisao == DecisaoRevisao.ALTERAR_PAPEL && (novoPapel == null || novoPapel == item.getPapel())) {
            throw BusinessException.badRequest("Escolha um papel diferente do atual");
        }
        if (decisao == DecisaoRevisao.REMOVER_ACESSO && !item.isAtivo()) {
            throw BusinessException.badRequest("Esta pessoa já está desativada");
        }
        item.decidir(decisao, decisao == DecisaoRevisao.ALTERAR_PAPEL ? novoPapel : null, motivo, admin.userId(), nome(admin), proprio);
        switch (decisao) {
            case MANTER -> { }
            case ALTERAR_PAPEL -> equipe.alterar(item.getUsuarioId(), novoPapel, item.isAtivo(), admin);
            case REMOVER_ACESSO -> equipe.alterar(item.getUsuarioId(), item.getPapel(), false, admin);
        }
    }

    private int atualizarDivergentes(RevisaoAcesso r, AuthPrincipal admin, Predicate<RevisaoAcessoItem> quais) {
        Map<Long, Usuario> atuais = usuarios.findByTenantIdOrderByNomeAsc(admin.tenantId()).stream()
                .collect(Collectors.toMap(Usuario::getId, Function.identity()));
        List<RevisaoAcessoItem> mudaram = itensDa(r).stream().filter(quais)
                .filter(i -> !i.confereCom(atuais.get(i.getUsuarioId()))).toList();
        if (!mudaram.isEmpty()) {
            Map<Long, Instant> acessos = ultimosAcessos(admin.tenantId());
            mudaram.forEach(i -> i.fotografar(atuais.get(i.getUsuarioId()), acessos.get(i.getUsuarioId())));
        }
        return mudaram.size();
    }

    private RevisaoAcesso travarAberta(Long id) {
        RevisaoAcesso r = revisoes.travar(id).orElseThrow(RevisaoAcessoService::naoEncontrada);
        if (r.getStatus() != StatusRevisao.ABERTA) {
            throw BusinessException.conflict("Esta revisão já foi concluída e não pode ser alterada");
        }
        return r;
    }

    /** O mais recente entre o ultimo login (auditoria) e a ultima renovacao de sessao. */
    private Map<Long, Instant> ultimosAcessos(Long tenantId) {
        Map<Long, Instant> acessos = new HashMap<>();
        for (Object[] l : itens.ultimosLogins(tenantId)) {
            acessos.put((Long) l[0], (Instant) l[1]);
        }
        for (Object[] l : itens.validadesDeSessao(tenantId)) {
            acessos.merge((Long) l[0], ((Instant) l[1]).minus(validadeDaSessao), (a, b) -> a.isAfter(b) ? a : b);
        }
        return acessos;
    }

    /** Convite pendente nao conta: quem nunca entrou nao pode revisar ninguem. */
    private boolean temOutroAdministrador(AuthPrincipal admin) {
        return usuarios.findByTenantIdAndAtivoTrueAndPapelIn(admin.tenantId(), Set.of(Papel.ADMIN)).stream()
                .anyMatch(u -> u.isEmailVerificado() && !u.getId().equals(admin.userId()));
    }

    private Detalhe montar(RevisaoAcesso r, AuthPrincipal admin) {
        List<RevisaoAcessoItem> lista = itensDa(r);
        boolean outro = temOutroAdministrador(admin);
        return new Detalhe(resumo(r, lista), lista.stream().map(i -> {
            boolean proprio = i.getUsuarioId().equals(admin.userId());
            return new Item(i.getId(), i.getUsuarioId(), i.getNome(), i.getEmail(), i.getPapel(), i.isAtivo(), i.isConvitePendente(), i.isMfaAtivo(),
                    i.getUltimoAcesso(), i.getDecisao(), i.getNovoPapel(), i.getJustificativa(), i.getDecididoPorNome(),
                    i.getDecididoEm(), i.isSemSegundoRevisor(), proprio, proprio && outro);
        }).toList());
    }

    private static Resumo resumo(RevisaoAcesso r, List<RevisaoAcessoItem> lista) {
        return new Resumo(r.getId(), r.getStatus(), r.getAbertaEm(), r.getAbertaPorNome(), r.getConcluidaEm(), r.getConcluidaPorNome(),
                r.getProximaEm(), lista.size(), contar(lista, i -> i.getDecisao() == null),
                contar(lista, i -> i.getDecisao() == DecisaoRevisao.ALTERAR_PAPEL),
                contar(lista, i -> i.getDecisao() == DecisaoRevisao.REMOVER_ACESSO), contar(lista, RevisaoAcessoItem::isSemSegundoRevisor));
    }

    private static int contar(List<RevisaoAcessoItem> lista, Predicate<RevisaoAcessoItem> quais) {
        return (int) lista.stream().filter(quais).count();
    }

    private List<RevisaoAcessoItem> itensDa(RevisaoAcesso r) {
        return itens.findByRevisaoIdInOrderByNomeAscIdAsc(List.of(r.getId()));
    }

    private String nome(AuthPrincipal admin) {
        return usuarios.findByIdAndTenantId(admin.userId(), admin.tenantId()).orElseThrow(RevisaoAcessoService::naoEncontrada).getNome();
    }

    private void registrar(TipoEvento tipo, AuthPrincipal admin, String detalhe) {
        audit.sucesso(tipo, admin.userId(), admin.tenantId(), detalhe);
    }

    private static String data(Instant i) {
        return i == null ? "" : DATA_HORA.format(i);
    }

    private static BusinessException naoEncontrada() {
        return BusinessException.notFound("Revisão não encontrada");
    }
}
