package com.jaasielsilva.parkingpro.atendimento;

import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/** API do atendimento para a equipe: configuracao do canal (so ADMIN) e pedidos abertos pelo bot. */
@RestController
@RequestMapping("/api/v1/atendimento")
public class AtendimentoController {

    public record ConfigRequest(
            @NotBlank @Size(max = 20) String canal,
            @NotBlank @Size(max = 60) String instancia,
            boolean ativo,
            @Size(max = 500) String numerosTeste) {
    }

    public record PedidoResponse(Long id, String nome, String telefone, String motivo, StatusPedido status,
                                 String observacao, Long clienteId, Instant criadoEm) {
        static PedidoResponse of(Pedido p) {
            return new PedidoResponse(p.getId(), p.getNome(), p.getTelefone(), p.getMotivo(), p.getStatus(),
                    p.getObservacao(), p.getClienteId(), p.getCriadoEm());
        }
    }

    public record PedidosResponse(List<PedidoResponse> itens, long total, int pagina, int paginas) {
    }

    public record PedidoUpdate(@NotNull StatusPedido status, @Size(max = 1000) String observacao) {
    }

    private final AtendimentoService service;

    public AtendimentoController(AtendimentoService service) {
        this.service = service;
    }

    @GetMapping("/config")
    @PreAuthorize("hasRole('ADMIN')")
    public AtendimentoService.ConfigView config() {
        return service.config();
    }

    @PutMapping("/config")
    @PreAuthorize("hasRole('ADMIN')")
    public AtendimentoService.ConfigView atualizar(@Valid @RequestBody ConfigRequest req,
                                                   @AuthenticationPrincipal AuthPrincipal user) {
        return service.atualizar(req.canal().trim(), req.instancia().trim(), req.ativo(), req.numerosTeste(), user);
    }

    @PostMapping("/config/token")
    @PreAuthorize("hasRole('ADMIN')")
    public AtendimentoService.TokenGerado gerarToken(@AuthenticationPrincipal AuthPrincipal user) {
        return service.gerarToken(user);
    }

    @GetMapping("/pedidos")
    public PedidosResponse pedidos(@RequestParam(required = false) StatusPedido status,
                                   @RequestParam(defaultValue = "0") int pagina,
                                   @RequestParam(defaultValue = "20") int tamanho) {
        var page = service.pedidos(status, pagina, tamanho);
        return new PedidosResponse(page.getContent().stream().map(PedidoResponse::of).toList(),
                page.getTotalElements(), page.getNumber(), page.getTotalPages());
    }

    @PatchMapping("/pedidos/{id}")
    public PedidoResponse atualizarPedido(@PathVariable Long id, @Valid @RequestBody PedidoUpdate req) {
        return PedidoResponse.of(service.atualizarPedido(id, req.status(), req.observacao()));
    }
}
