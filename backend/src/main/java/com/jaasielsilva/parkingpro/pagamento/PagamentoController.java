package com.jaasielsilva.parkingpro.pagamento;

import com.jaasielsilva.parkingpro.cliente.Cliente;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.Documento;
import com.jaasielsilva.parkingpro.shared.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Entradas de dinheiro e conferencia: so ADMIN e FINANCEIRO. */
@RestController
@RequestMapping("/api/v1/pagamentos")
@PreAuthorize("hasAnyRole('ADMIN', 'FINANCEIRO')")
public class PagamentoController {

    public record PagamentoResponse(Long id, Long clienteId, String clienteNome, Long mensalidadeId, BigDecimal valor,
                                    Instant pagoEm, OrigemPagamento origem, StatusPagamento status,
                                    String documentoInformado, String observacao, BigDecimal ajuste) {
    }

    public record BaixaRequest(@NotNull Long mensalidadeId, LocalDate data) {
    }

    public record ComprovanteRequest(@NotNull Long mensalidadeId) {
    }

    public record ConfirmarRequest(@NotNull Long mensalidadeId, @Size(max = 200) String motivo) {
    }

    public record RejeitarRequest(@Size(max = 200) String motivo) {
    }

    /** O CSV vai no corpo JSON (o frontend le o arquivo); limite de ~1 MB. */
    public record ConciliacaoRequest(@NotBlank @Size(max = 1_000_000) String csv) {
    }

    private final PagamentoRepository pagamentos;
    private final ClienteRepository clientes;
    private final PagamentoService service;

    public PagamentoController(PagamentoRepository pagamentos, ClienteRepository clientes, PagamentoService service) {
        this.pagamentos = pagamentos;
        this.clientes = clientes;
        this.service = service;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public PageResponse<PagamentoResponse> listar(@RequestParam(required = false) StatusPagamento status,
                                                  @RequestParam(defaultValue = "0") int page,
                                                  @RequestParam(defaultValue = "20") int size) {
        var pageable = PageResponse.pageable(page, size);
        var pagina = status == null ? pagamentos.findAllByOrderByPagoEmDescIdDesc(pageable)
                : pagamentos.findByStatusOrderByPagoEmDescIdDesc(status, pageable);
        return PageResponse.of(pagina, responder(pagina.getContent()));
    }

    /** Tentativas e pagamento de uma cobranca, do mais novo para o mais antigo. */
    @GetMapping("/mensalidade/{mensalidadeId}")
    @Transactional(readOnly = true)
    public List<PagamentoResponse> daMensalidade(@PathVariable Long mensalidadeId) {
        return responder(pagamentos.findByMensalidadeIdOrderByIdDesc(mensalidadeId));
    }

    @PostMapping("/baixa")
    @ResponseStatus(HttpStatus.CREATED)
    public PagamentoResponse baixa(@AuthenticationPrincipal AuthPrincipal user, @Valid @RequestBody BaixaRequest req) {
        return um(service.baixaManual(req.mensalidadeId(), req.data(), user));
    }

    @PostMapping("/comprovante")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void reenviarComprovante(@AuthenticationPrincipal AuthPrincipal user,
                                    @Valid @RequestBody ComprovanteRequest req) {
        service.reenviarComprovante(req.mensalidadeId(), user);
    }

    @PostMapping("/conciliacao")
    public PagamentoService.Conciliacao conciliar(@AuthenticationPrincipal AuthPrincipal user,
                                                  @Valid @RequestBody ConciliacaoRequest req) {
        return service.conciliar(req.csv(), user);
    }

    @PostMapping("/{id}/confirmar")
    public PagamentoResponse confirmar(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal user,
                                       @Valid @RequestBody ConfirmarRequest req) {
        return um(service.confirmar(id, req.mensalidadeId(), req.motivo(), user));
    }

    @PostMapping("/{id}/rejeitar")
    public PagamentoResponse rejeitar(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal user,
                                      @Valid @RequestBody RejeitarRequest req) {
        return um(service.rejeitar(id, req.motivo(), user));
    }

    @PostMapping("/{id}/reabrir")
    public PagamentoResponse reabrir(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal user) {
        return um(service.reabrir(id, user));
    }

    /** Mascarado, exceto na conferencia de pagador sem cadastro: ali o documento e a unica forma de saber quem pagou. */
    private static String documento(Pagamento p, Cliente c) {
        boolean semCadastro = p.getStatus() == StatusPagamento.EM_CONFERENCIA && c == null;
        return semCadastro ? Documento.formatar(p.getDocumentoInformado()) : Documento.mascarar(p.getDocumentoInformado());
    }

    private PagamentoResponse um(Pagamento p) {
        return responder(List.of(p)).get(0);
    }

    private List<PagamentoResponse> responder(List<Pagamento> lista) {
        Map<Long, Cliente> porId = clientes.findByIdIn(lista.stream().map(Pagamento::getClienteId)
                .filter(Objects::nonNull).distinct().toList()).stream().collect(Collectors.toMap(Cliente::getId, Function.identity()));
        // Pagador que so foi cadastrado depois da importacao: a conferencia ja o reconhece pelo documento.
        Map<String, Cliente> porDocumento = clientes.findByDocumentoIn(lista.stream()
                .filter(p -> p.getStatus() == StatusPagamento.EM_CONFERENCIA && p.getClienteId() == null)
                .map(Pagamento::getDocumentoInformado).filter(Objects::nonNull).distinct().toList())
                .stream().collect(Collectors.toMap(Cliente::getDocumento, Function.identity()));
        return lista.stream().map(p -> {
            Cliente c = p.getClienteId() == null ? porDocumento.get(p.getDocumentoInformado()) : porId.get(p.getClienteId());
            return new PagamentoResponse(p.getId(), c == null ? p.getClienteId() : c.getId(), c == null ? null : c.getNome(),
                    p.getMensalidadeId(), p.getValor(), p.getPagoEm(), p.getOrigem(), p.getStatus(),
                    documento(p, c), p.getObservacao(), p.getAjuste());
        }).toList();
    }
}
