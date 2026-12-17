package com.jaasielsilva.parkingpro.mensalidade;

import com.jaasielsilva.parkingpro.cliente.Cliente;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import com.jaasielsilva.parkingpro.shared.Fuso;
import com.jaasielsilva.parkingpro.shared.PageResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/mensalidades")
public class MensalidadeController {

    public record MensalidadeResponse(Long id, Long empresaId, Long clienteId, String clienteNome, String documento,
                                      String competencia, BigDecimal valor, LocalDate vencimento,
                                      StatusMensalidade status, boolean vencida, boolean podeReenviar) {
    }

    public enum Situacao { TODAS, ABERTA, VENCIDAS, PAGA, CANCELADA }

    /** Totais do mes inteiro, independentes da pagina e do filtro escolhidos. */
    public record ResumoResponse(BigDecimal recebido, BigDecimal aReceber) {
    }

    public record GeracaoResponse(String competencia, int geradas, int jaExistentes) {
    }

    private final MensalidadeRepository mensalidades;
    private final ClienteRepository clientes;

    public MensalidadeController(MensalidadeRepository mensalidades, ClienteRepository clientes) {
        this.mensalidades = mensalidades;
        this.clientes = clientes;
    }

    /** Pagina as mensalidades da competencia (padrao: mes atual), no formato yyyy-MM. */
    @GetMapping
    @Transactional(readOnly = true)
    public PageResponse<MensalidadeResponse> listar(@RequestParam(required = false) String mes,
                                                    @RequestParam(defaultValue = "TODAS") Situacao situacao,
                                                    @RequestParam(defaultValue = "0") int page,
                                                    @RequestParam(defaultValue = "20") int size) {
        YearMonth competencia = parse(mes);
        StatusMensalidade status = switch (situacao) {
            case TODAS -> null;
            case ABERTA, VENCIDAS -> StatusMensalidade.ABERTA;
            case PAGA -> StatusMensalidade.PAGA;
            case CANCELADA -> StatusMensalidade.CANCELADA;
        };
        var pagina = mensalidades.pagina(competencia.atDay(1), status,
                situacao == Situacao.VENCIDAS ? Fuso.hoje() : null, PageResponse.pageable(page, size));
        return PageResponse.of(pagina, responder(pagina.getContent()));
    }

    /** Mensalidades em aberto de um mes (padrao: mes atual). */
    @GetMapping("/abertas")
    @Transactional(readOnly = true)
    public List<MensalidadeResponse> abertas(@RequestParam(required = false) String mes) {
        YearMonth competencia = parse(mes);
        return responder(mensalidades.findByCompetenciaOrderByVencimentoAscIdAsc(competencia.atDay(1))
                .stream().filter(m -> m.getStatus() == StatusMensalidade.ABERTA).toList());
    }

    /** Todas as mensalidades em aberto, de qualquer mes: a conferencia precisa achar tambem as atrasadas. */
    @GetMapping("/em-aberto")
    @Transactional(readOnly = true)
    public List<MensalidadeResponse> emAberto() {
        return responder(mensalidades.findByStatusOrderByCompetenciaAscVencimentoAscIdAsc(StatusMensalidade.ABERTA));
    }

    @GetMapping("/resumo")
    @Transactional(readOnly = true)
    public ResumoResponse resumo(@RequestParam(required = false) String mes) {
        var doMes = mensalidades.findByCompetenciaOrderByVencimentoAscIdAsc(parse(mes).atDay(1));
        return new ResumoResponse(soma(doMes, StatusMensalidade.PAGA), soma(doMes, StatusMensalidade.ABERTA));
    }

    private static BigDecimal soma(List<Mensalidade> lista, StatusMensalidade status) {
        return lista.stream().filter(m -> m.getStatus() == status).map(Mensalidade::getValor)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private List<MensalidadeResponse> responder(List<Mensalidade> lista) {
        Map<Long, Cliente> porId = clientes.findAll().stream().collect(Collectors.toMap(Cliente::getId, Function.identity()));
        LocalDate hoje = Fuso.hoje();
        return lista.stream().map(m -> {
            Cliente c = porId.get(m.getClienteId());
            return new MensalidadeResponse(m.getId(), m.getEmpresaId(), m.getClienteId(),
                    c == null ? null : c.getNome(), c == null ? null : c.getDocumento(),
                    YearMonth.from(m.getCompetencia()).toString(),
                    m.getValor(), m.getVencimento(), m.getStatus(),
                    m.getStatus() == StatusMensalidade.ABERTA && m.getVencimento().isBefore(hoje),
                    m.getStatus() == StatusMensalidade.PAGA && c != null && c.getEmail() != null);
        }).toList();
    }

    /** Gera a cobranca do mes para todos os clientes ativos que ainda nao a tem (idempotente). */
    @PostMapping("/gerar")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public GeracaoResponse gerar(@RequestParam(required = false) String mes) {
        YearMonth competencia = parse(mes);
        int geradas = 0;
        int existentes = 0;
        for (Cliente c : clientes.findAllByAtivoTrue()) {
            if (mensalidades.existsByClienteIdAndCompetencia(c.getId(), competencia.atDay(1))) {
                existentes++;
                continue;
            }
            mensalidades.save(new Mensalidade(c.getEmpresaId(), c.getId(), competencia.atDay(1),
                    c.getValorMensalidade(), competencia.atDay(c.getDiaVencimento())));
            geradas++;
        }
        return new GeracaoResponse(competencia.toString(), geradas, existentes);
    }

    @PostMapping("/{id}/cancelar")
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public MensalidadeResponse cancelar(@PathVariable Long id) {
        Mensalidade m = mensalidades.findById(id).orElseThrow(() -> BusinessException.notFound("Mensalidade nao encontrada"));
        m.cancelar();
        Cliente c = clientes.findById(m.getClienteId()).orElse(null);
        return new MensalidadeResponse(m.getId(), m.getEmpresaId(), m.getClienteId(), c == null ? null : c.getNome(),
                c == null ? null : c.getDocumento(), YearMonth.from(m.getCompetencia()).toString(), m.getValor(),
                m.getVencimento(), m.getStatus(), false, false);
    }

    static YearMonth parse(String mes) {
        if (mes == null || mes.isBlank()) {
            return YearMonth.from(Fuso.hoje());
        }
        try {
            return YearMonth.parse(mes);
        } catch (DateTimeException e) {
            throw BusinessException.badRequest("Mes invalido (use yyyy-MM)");
        }
    }
}
