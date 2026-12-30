package com.jaasielsilva.parkingpro.audit;

import com.jaasielsilva.parkingpro.relatorio.Csv;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import com.jaasielsilva.parkingpro.shared.Fuso;
import com.jaasielsilva.parkingpro.user.Usuario;
import com.jaasielsilva.parkingpro.user.UsuarioRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Consulta e exportacao da trilha, sempre do tenant do administrador. Quem olha a auditoria tambem fica na auditoria. */
@Service
public class ConsultaAuditoriaService {

    static final int MAX_LINHAS_CSV = 10_000;
    private static final Sort MAIS_NOVOS = Sort.by(Sort.Direction.DESC, "ocorridoEm", "id");
    private static final DateTimeFormatter QUANDO = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss").withZone(Fuso.BR);

    /**
     * Campo nulo = sem aquele filtro; de/ate sao dias inteiros no fuso do negocio. ateId fixa o ponto de partida da
     * paginacao: a propria consulta gera evento, e sem ele as linhas escorregariam de uma pagina para a outra.
     */
    public record Filtro(LocalDate de, LocalDate ate, Modulo modulo, Long pessoa, Resultado resultado, Long ateId) {

        public Filtro {
            if (foraDoCalendario(de) || foraDoCalendario(ate) || (de != null && ate != null && de.isAfter(ate))) {
                throw BusinessException.badRequest("Periodo invalido");
            }
        }

        private static boolean foraDoCalendario(LocalDate d) {
            return d != null && (d.getYear() < 2000 || d.getYear() > 2100);
        }

        private String resumo() {
            return Stream.of(campo("de", de), campo("ate", ate), campo("modulo", modulo), campo("pessoa", pessoa),
                    campo("resultado", resultado)).filter(Objects::nonNull).collect(Collectors.joining(" "));
        }

        private static String campo(String nome, Object valor) {
            return valor == null ? null : nome + "=" + valor;
        }
    }

    /** Evento e o nome de quem agiu (nulo se nao houve pessoa ou se ela nao e desta conta). */
    public record Linha(EventoAuditoria evento, String pessoaNome) {
    }

    private final EventoAuditoriaRepository repo;
    private final UsuarioRepository usuarios;
    private final AuditService audit;

    public ConsultaAuditoriaService(EventoAuditoriaRepository repo, UsuarioRepository usuarios, AuditService audit) {
        this.repo = repo;
        this.usuarios = usuarios;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public Page<Linha> consultar(Filtro filtro, Pageable pagina, AuthPrincipal admin) {
        Map<Long, String> nomes = nomes(admin);
        Page<Linha> linhas = repo.findAll(onde(filtro, admin),
                PageRequest.of(pagina.getPageNumber(), pagina.getPageSize(), MAIS_NOVOS)).map(e -> linha(e, nomes));
        registrar(TipoEvento.AUDITORIA_CONSULTADA, admin, "pagina=" + pagina.getPageNumber() + " " + filtro.resumo());
        return linhas;
    }

    /** Recusa em vez de cortar: um arquivo incompleto sem aviso nao serve de evidencia. */
    @Transactional(readOnly = true)
    public String csv(Filtro filtro, AuthPrincipal admin) {
        Specification<EventoAuditoria> onde = onde(filtro, admin);
        long total = repo.count(onde);
        if (total > MAX_LINHAS_CSV) {
            throw BusinessException.badRequest("Sao " + total + " eventos e o limite do arquivo e " + MAX_LINHAS_CSV
                    + ". Escolha um periodo menor");
        }
        Map<Long, String> nomes = nomes(admin);
        List<List<String>> linhas = new ArrayList<>();
        linhas.add(List.of("Data e hora", "Modulo", "Evento", "Codigo", "Resultado", "Pessoa", "Id da pessoa",
                "E-mail informado", "IP", "Detalhe", "Protocolo"));
        for (EventoAuditoria e : repo.findAll(onde, MAIS_NOVOS)) {
            CatalogoEventos.Descricao d = CatalogoEventos.de(e.getTipo());
            linhas.add(Stream.of(QUANDO.format(e.getOcorridoEm()), d.modulo().getRotulo(), d.rotulo(), e.getTipo(),
                    e.getResultado(), e.getUsuarioId() == null ? null : nomes.get(e.getUsuarioId()), e.getUsuarioId(),
                    e.getEmailInformado(), e.getIp(), e.getDetalhe(), e.getCorrelationId())
                    .map(v -> v == null ? "" : v.toString()).toList());
        }
        registrar(TipoEvento.AUDITORIA_EXPORTADA, admin, "linhas=" + (linhas.size() - 1) + " " + filtro.resumo());
        return Csv.montar(linhas);
    }

    /** O tenant vem do token do administrador, nunca de parametro da requisicao. */
    private static Specification<EventoAuditoria> onde(Filtro f, AuthPrincipal admin) {
        return (e, query, cb) -> {
            List<Predicate> p = new ArrayList<>();
            p.add(cb.equal(e.get("tenantId"), admin.tenantId()));
            if (f.de() != null) {
                p.add(cb.greaterThanOrEqualTo(e.get("ocorridoEm"), Fuso.inicioDoDia(f.de())));
            }
            if (f.ate() != null) {
                p.add(cb.lessThan(e.get("ocorridoEm"), Fuso.inicioDoDia(f.ate().plusDays(1))));
            }
            if (f.modulo() != null) {
                p.add(e.get("tipo").in(CatalogoEventos.doModulo(f.modulo())));
            }
            if (f.pessoa() != null) {
                p.add(cb.equal(e.get("usuarioId"), f.pessoa()));
            }
            if (f.resultado() != null) {
                p.add(cb.equal(e.get("resultado"), f.resultado()));
            }
            if (f.ateId() != null) {
                p.add(cb.lessThanOrEqualTo(e.get("id"), f.ateId()));
            }
            return cb.and(p.toArray(Predicate[]::new));
        };
    }

    private Map<Long, String> nomes(AuthPrincipal admin) {
        return usuarios.findByTenantIdOrderByNomeAsc(admin.tenantId()).stream()
                .collect(Collectors.toMap(Usuario::getId, Usuario::getNome));
    }

    private static Linha linha(EventoAuditoria e, Map<Long, String> nomes) {
        return new Linha(e, e.getUsuarioId() == null ? null : nomes.get(e.getUsuarioId()));
    }

    private void registrar(TipoEvento tipo, AuthPrincipal admin, String detalhe) {
        audit.sucesso(tipo, admin.userId(), admin.tenantId(), detalhe.trim());
    }
}
