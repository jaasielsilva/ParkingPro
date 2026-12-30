package com.jaasielsilva.parkingpro.vaga;

import com.jaasielsilva.parkingpro.cliente.Cliente;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.ExclusaoRequest;
import com.jaasielsilva.parkingpro.shared.SituacaoRegistro;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** Mapa de vagas. Leitura/alteracao de status para qualquer usuario logado; criacao em lote, exclusao e excluidas so para ADMIN. */
@RestController
@RequestMapping("/api/v1/vagas")
public class VagaController {

    public record VagaResponse(Long id, Long empresaId, String codigo, StatusVaga status, Long clienteId, String clienteNome,
                               Instant excluidoEm, String exclusaoMotivo) {
        static VagaResponse of(Vaga v, String clienteNome) {
            return new VagaResponse(v.getId(), v.getEmpresaId(), v.getCodigo(), v.getStatus(), v.getClienteId(),
                    clienteNome, v.getExcluidoEm(), v.getExclusaoMotivo());
        }
    }

    public record ResumoVagas(long total, long livres, long ocupadas, long reservadas) {
    }

    public record MapaResponse(ResumoVagas resumo, List<VagaResponse> vagas) {
    }

    public record GerarVagasRequest(@NotNull Long empresaId, @NotNull @Min(1) @Max(1000) Integer quantidade) {
    }

    public record StatusRequest(@NotNull StatusVaga status, Long clienteId) {
    }

    private final VagaService service;
    private final VagaRepository vagas;
    private final ClienteRepository clientes;

    public VagaController(VagaService service, VagaRepository vagas, ClienteRepository clientes) {
        this.service = service;
        this.vagas = vagas;
        this.clientes = clientes;
    }

    /** empresaId nulo = todos. O resumo conta sempre as vigentes, tambem quando a lista e a das excluidas (so ADMIN). */
    @GetMapping
    @Transactional(readOnly = true)
    public MapaResponse mapa(@RequestParam(required = false) Long empresaId,
                             @RequestParam(defaultValue = "VIGENTES") SituacaoRegistro situacao,
                             @AuthenticationPrincipal AuthPrincipal user) {
        List<Vaga> lista = situacao.excluidos(user) ? vagas.excluidas(empresaId) : vagas.vigentes(empresaId);
        Map<Long, String> nomes = clientes.findByIdIn(lista.stream().map(Vaga::getClienteId).filter(Objects::nonNull)
                .distinct().toList()).stream().collect(Collectors.toMap(Cliente::getId, Cliente::getNome));
        return new MapaResponse(resumo(empresaId), lista.stream()
                .map(v -> VagaResponse.of(v, v.getClienteId() == null ? null : nomes.get(v.getClienteId()))).toList());
    }

    @PostMapping("/gerar")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public ResumoVagas gerar(@Valid @RequestBody GerarVagasRequest req, @AuthenticationPrincipal AuthPrincipal user) {
        service.gerar(req.empresaId(), req.quantidade(), user);
        return resumo(req.empresaId());
    }

    @PatchMapping("/{id}/status")
    public VagaResponse alterarStatus(@PathVariable Long id, @Valid @RequestBody StatusRequest req,
                                      @AuthenticationPrincipal AuthPrincipal user) {
        return responder(service.alterarStatus(id, req.status(), req.clienteId(), user));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    public void excluir(@PathVariable Long id, @Valid @RequestBody ExclusaoRequest req, @AuthenticationPrincipal AuthPrincipal user) {
        service.excluir(id, req.motivo(), user);
    }

    @PostMapping("/{id}/restaurar")
    @PreAuthorize("hasRole('ADMIN')")
    public VagaResponse restaurar(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal user) {
        return responder(service.restaurar(id, user));
    }

    private VagaResponse responder(Vaga v) {
        return VagaResponse.of(v, v.getClienteId() == null ? null
                : clientes.findById(v.getClienteId()).map(Cliente::getNome).orElse(null));
    }

    private ResumoVagas resumo(Long empresaId) {
        Map<StatusVaga, Long> por = new EnumMap<>(StatusVaga.class);
        for (Object[] linha : vagas.contarPorStatus(empresaId)) {
            por.put((StatusVaga) linha[0], (Long) linha[1]);
        }
        long livres = por.getOrDefault(StatusVaga.LIVRE, 0L);
        long ocupadas = por.getOrDefault(StatusVaga.OCUPADA, 0L);
        long reservadas = por.getOrDefault(StatusVaga.RESERVADA, 0L);
        return new ResumoVagas(livres + ocupadas + reservadas, livres, ocupadas, reservadas);
    }
}
