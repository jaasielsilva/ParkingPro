package com.jaasielsilva.parkingpro.empresa;

import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.ExclusaoRequest;
import com.jaasielsilva.parkingpro.shared.SituacaoRegistro;
import com.jaasielsilva.parkingpro.vaga.StatusVaga;
import com.jaasielsilva.parkingpro.vaga.VagaRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Empresas (estacionamentos) do tenant. Leitura para qualquer usuario logado; escrita e excluidos so para ADMIN. */
@RestController
@RequestMapping("/api/v1/empresas")
public class EmpresaController {

    public record EmpresaRequest(
            @NotBlank @Size(max = 150) String nome,
            @Size(max = 20) String cnpj,
            Boolean ativa) {
    }

    public record EmpresaResponse(Long id, String nome, String cnpj, boolean ativa, long vagas, long ocupadas,
                                  long mensalistas, Instant excluidoEm, String exclusaoMotivo) {
        static EmpresaResponse of(Empresa e, long vagas, long ocupadas, long mensalistas) {
            return new EmpresaResponse(e.getId(), e.getNome(), e.getCnpj(), e.isAtiva(), vagas, ocupadas, mensalistas,
                    e.getExcluidoEm(), e.getExclusaoMotivo());
        }

        static EmpresaResponse of(Empresa e) {
            return of(e, 0, 0, 0);
        }
    }

    private final EmpresaService service;
    private final EmpresaRepository empresas;
    private final VagaRepository vagas;
    private final ClienteRepository clientes;

    public EmpresaController(EmpresaService service, EmpresaRepository empresas, VagaRepository vagas,
                             ClienteRepository clientes) {
        this.service = service;
        this.empresas = empresas;
        this.vagas = vagas;
        this.clientes = clientes;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public List<EmpresaResponse> listar(@RequestParam(defaultValue = "VIGENTES") SituacaoRegistro situacao,
                                        @AuthenticationPrincipal AuthPrincipal user) {
        if (situacao.excluidos(user)) {
            return empresas.findByExcluidoEmIsNotNullOrderByNomeAsc().stream().map(EmpresaResponse::of).toList();
        }
        Map<Long, Long> total = new HashMap<>();
        Map<Long, Long> ocupadas = new HashMap<>();
        for (Object[] l : vagas.contarPorEmpresaEStatus()) {
            total.merge((Long) l[0], (Long) l[2], Long::sum);
            if (l[1] == StatusVaga.OCUPADA) {
                ocupadas.put((Long) l[0], (Long) l[2]);
            }
        }
        Map<Long, Long> mensalistas = new HashMap<>();
        for (Object[] l : clientes.contarAtivosPorEmpresa()) {
            mensalistas.put((Long) l[0], (Long) l[1]);
        }
        return empresas.findByExcluidoEmIsNullOrderByNomeAsc().stream().map(e -> EmpresaResponse.of(e,
                total.getOrDefault(e.getId(), 0L), ocupadas.getOrDefault(e.getId(), 0L),
                mensalistas.getOrDefault(e.getId(), 0L))).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public EmpresaResponse criar(@Valid @RequestBody EmpresaRequest req, @AuthenticationPrincipal AuthPrincipal user) {
        return EmpresaResponse.of(service.criar(req.nome(), req.cnpj(), user));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public EmpresaResponse atualizar(@PathVariable Long id, @Valid @RequestBody EmpresaRequest req,
                                     @AuthenticationPrincipal AuthPrincipal user) {
        return EmpresaResponse.of(service.atualizar(id, req.nome(), req.cnpj(), req.ativa() == null || req.ativa(), user));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    public void excluir(@PathVariable Long id, @Valid @RequestBody ExclusaoRequest req, @AuthenticationPrincipal AuthPrincipal user) {
        service.excluir(id, req.motivo(), user);
    }

    @PostMapping("/{id}/restaurar")
    @PreAuthorize("hasRole('ADMIN')")
    public EmpresaResponse restaurar(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal user) {
        return EmpresaResponse.of(service.restaurar(id, user));
    }
}
