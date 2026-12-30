package com.jaasielsilva.parkingpro.mensalidade;

import com.jaasielsilva.parkingpro.cliente.Cliente;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.cobranca.Cobranca;
import com.jaasielsilva.parkingpro.cobranca.CobrancaRepository;
import com.jaasielsilva.parkingpro.cobranca.StatusCobranca;
import com.jaasielsilva.parkingpro.empresa.Empresa;
import com.jaasielsilva.parkingpro.empresa.EmpresaRepository;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.Documento;
import com.jaasielsilva.parkingpro.shared.Fuso;
import com.jaasielsilva.parkingpro.shared.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Cobrancas mensais: so ADMIN e FINANCEIRO. Emitir em lote e cancelar, so ADMIN. */
@RestController
@RequestMapping("/api/v1/mensalidades")
@PreAuthorize("hasAnyRole('ADMIN', 'FINANCEIRO')")
public class MensalidadeController {

    /** Valor de "mes" que lista todas as competencias (ex.: tudo que esta vencido). */
    static final String TODOS_OS_MESES = "todos";

    /** "cobranca": situacao da cobranca mais recente no Asaas; nulo se nunca foi emitida la. */
    public record MensalidadeResponse(Long id, Long empresaId, String empresaNome, Long clienteId, String clienteNome, String documento,
                                      String competencia, BigDecimal valor, LocalDate vencimento,
                                      StatusMensalidade status, boolean vencida, boolean podeReenviar,
                                      String cancelamentoMotivo, StatusCobranca cobranca) {
    }

    public record CancelarRequest(@NotBlank(message = "Informe o motivo do cancelamento") @Size(max = 200) String motivo) {
    }

    private final MensalidadeService service;
    private final MensalidadeRepository mensalidades;
    private final ClienteRepository clientes;
    private final EmpresaRepository empresas;
    private final CobrancaRepository cobrancas;

    public MensalidadeController(MensalidadeService service, MensalidadeRepository mensalidades, ClienteRepository clientes,
                                 EmpresaRepository empresas, CobrancaRepository cobrancas) {
        this.service = service;
        this.mensalidades = mensalidades;
        this.clientes = clientes;
        this.empresas = empresas;
        this.cobrancas = cobrancas;
    }

    /** Pagina as cobrancas da competencia (yyyy-MM; padrao: mes atual; "todos" = qualquer mes). */
    @GetMapping
    public PageResponse<MensalidadeResponse> listar(@RequestParam(required = false) String mes,
                                                    @RequestParam(defaultValue = "TODAS") MensalidadeService.Situacao situacao,
                                                    @RequestParam(required = false) Long empresaId,
                                                    @RequestParam(defaultValue = "") String busca,
                                                    @RequestParam(defaultValue = "0") int page,
                                                    @RequestParam(defaultValue = "20") int size) {
        var pagina = service.pagina(TODOS_OS_MESES.equals(mes) ? null : Fuso.mes(mes), situacao, empresaId, busca,
                PageResponse.pageable(page, size));
        return PageResponse.of(pagina, responder(pagina.getContent()));
    }

    @GetMapping("/{id}")
    public MensalidadeResponse detalhe(@PathVariable Long id) {
        return um(service.exigir(id));
    }

    /** Em aberto, sem paginar: de um cliente em qualquer mes (conferencia de pagamento) ou de uma competencia inteira. */
    @GetMapping("/abertas")
    public List<MensalidadeResponse> abertas(@RequestParam(required = false) String mes,
                                             @RequestParam(required = false) Long clienteId) {
        return responder(clienteId != null
                ? mensalidades.findByClienteIdAndStatusOrderByCompetenciaAsc(clienteId, StatusMensalidade.ABERTA)
                : mensalidades.findByCompetenciaOrderByVencimentoAscIdAsc(Fuso.mes(mes).atDay(1)).stream()
                        .filter(m -> m.getStatus() == StatusMensalidade.ABERTA).toList());
    }

    /** Historico financeiro de um cliente, da mais nova para a mais antiga. */
    @GetMapping("/cliente/{clienteId}")
    public List<MensalidadeResponse> historico(@PathVariable Long clienteId) {
        return responder(mensalidades.findByClienteIdOrderByCompetenciaDesc(clienteId));
    }

    /** Totais do mes inteiro, independentes da pagina e do filtro escolhidos. */
    @GetMapping("/resumo")
    public MensalidadeService.Resumo resumo(@RequestParam(required = false) String mes) {
        return service.resumo(Fuso.mes(mes));
    }

    @GetMapping("/previa")
    @PreAuthorize("hasRole('ADMIN')")
    public MensalidadeService.Previa previa(@RequestParam(required = false) String mes) {
        return service.previa(Fuso.mes(mes));
    }

    @PostMapping("/gerar")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public MensalidadeService.Geracao gerar(@RequestParam(required = false) String mes,
                                            @AuthenticationPrincipal AuthPrincipal user) {
        return service.gerar(Fuso.mes(mes), user);
    }

    @PostMapping("/{id}/cancelar")
    @PreAuthorize("hasRole('ADMIN')")
    public MensalidadeResponse cancelar(@PathVariable Long id, @Valid @RequestBody CancelarRequest req,
                                        @AuthenticationPrincipal AuthPrincipal user) {
        return um(service.cancelar(id, req.motivo(), user));
    }

    private MensalidadeResponse um(Mensalidade m) {
        return responder(List.of(m)).get(0);
    }

    private List<MensalidadeResponse> responder(List<Mensalidade> lista) {
        Map<Long, Cliente> porId = clientes.findByIdIn(lista.stream().map(Mensalidade::getClienteId).distinct().toList())
                .stream().collect(Collectors.toMap(Cliente::getId, Function.identity()));
        Map<Long, String> unidades = empresas.findByIdIn(lista.stream().map(Mensalidade::getEmpresaId).distinct().toList())
                .stream().collect(Collectors.toMap(Empresa::getId, Empresa::getNome));
        Map<Long, StatusCobranca> noAsaas = cobrancas.findByMensalidadeIdInOrderByIdAsc(lista.stream().map(Mensalidade::getId).toList())
                .stream().collect(Collectors.toMap(Cobranca::getMensalidadeId, Cobranca::getStatus, (antiga, nova) -> nova));
        LocalDate hoje = Fuso.hoje();
        return lista.stream().map(m -> {
            Cliente c = porId.get(m.getClienteId());
            return new MensalidadeResponse(m.getId(), m.getEmpresaId(), unidades.get(m.getEmpresaId()), m.getClienteId(),
                    c == null ? null : c.getNome(), c == null ? null : Documento.mascarar(c.getDocumento()),
                    YearMonth.from(m.getCompetencia()).toString(), m.getValor(), m.getVencimento(), m.getStatus(),
                    m.vencida(hoje), m.getStatus() == StatusMensalidade.PAGA && c != null && c.getEmail() != null,
                    m.getCancelamentoMotivo(), noAsaas.get(m.getId()));
        }).toList();
    }
}
