package com.jaasielsilva.parkingpro.vaga;

import com.jaasielsilva.parkingpro.cliente.Cliente;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.empresa.EmpresaRepository;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/** Mapa de vagas. Leitura/alteracao de status para qualquer usuario logado; criacao em lote so para ADMIN. */
@RestController
@RequestMapping("/api/v1/vagas")
public class VagaController {

    public record VagaResponse(Long id, Long empresaId, String codigo, StatusVaga status, Long clienteId, String clienteNome) {
        static VagaResponse of(Vaga v, String clienteNome) {
            return new VagaResponse(v.getId(), v.getEmpresaId(), v.getCodigo(), v.getStatus(), v.getClienteId(),
                    clienteNome);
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

    private final VagaRepository vagas;
    private final EmpresaRepository empresas;
    private final ClienteRepository clientes;

    public VagaController(VagaRepository vagas, EmpresaRepository empresas, ClienteRepository clientes) {
        this.vagas = vagas;
        this.empresas = empresas;
        this.clientes = clientes;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public MapaResponse mapa(@RequestParam(required = false) Long empresaId) {
        List<Vaga> lista = empresaId == null
                ? vagas.findAllByOrderByEmpresaIdAscCodigoAsc()
                : vagas.findByEmpresaIdOrderByCodigoAsc(empresaId);
        Map<Long, String> nomes = clientes.findByIdIn(lista.stream().map(Vaga::getClienteId).filter(Objects::nonNull)
                .distinct().toList()).stream().collect(Collectors.toMap(Cliente::getId, Cliente::getNome));
        return new MapaResponse(resumo(empresaId), lista.stream()
                .map(v -> VagaResponse.of(v, v.getClienteId() == null ? null : nomes.get(v.getClienteId()))).toList());
    }

    /** Cria vagas V001, V002... continuando a numeracao existente da empresa. */
    @PostMapping("/gerar")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    @Transactional
    public ResumoVagas gerar(@Valid @RequestBody GerarVagasRequest req) {
        empresas.findById(req.empresaId()).orElseThrow(() -> BusinessException.badRequest("Empresa invalida"));
        long existentes = vagas.countByEmpresaId(req.empresaId());
        List<Vaga> novas = new ArrayList<>();
        for (int i = 1; i <= req.quantidade(); i++) {
            novas.add(new Vaga(req.empresaId(), String.format("V%03d", existentes + i)));
        }
        vagas.saveAll(novas);
        return resumo(req.empresaId());
    }

    @PatchMapping("/{id}/status")
    @Transactional
    public VagaResponse alterarStatus(@PathVariable Long id, @Valid @RequestBody StatusRequest req) {
        Vaga v = vagas.findById(id).orElseThrow(() -> BusinessException.notFound("Vaga nao encontrada"));
        Cliente c = null;
        if (req.clienteId() != null) {
            c = clientes.findById(req.clienteId()).filter(x -> x.isAtivo() && x.getEmpresaId().equals(v.getEmpresaId()))
                    .orElseThrow(() -> BusinessException.badRequest("Escolha um cliente ativo deste estacionamento"));
        }
        v.definir(req.status(), req.clienteId());
        return VagaResponse.of(v, c == null || v.getClienteId() == null ? null : c.getNome());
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
