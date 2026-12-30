package com.jaasielsilva.parkingpro.acesso;

import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.PageResponse;
import com.jaasielsilva.parkingpro.user.Papel;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

/** Revisao periodica de acesso. A rota fica sob /admin: so ADMIN (SecurityConfig). */
@RestController
@RequestMapping("/api/v1/admin/revisoes-acesso")
public class RevisaoAcessoController {

    private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    public record DecisaoRequest(@NotNull DecisaoRevisao decisao, Papel novoPapel, @Size(max = 300) String justificativa) {
    }

    private final RevisaoAcessoService service;

    public RevisaoAcessoController(RevisaoAcessoService service) {
        this.service = service;
    }

    @GetMapping("/situacao")
    public RevisaoAcessoService.Situacao situacao(@AuthenticationPrincipal AuthPrincipal admin) {
        return service.situacao(admin.tenantId());
    }

    /** Historico: so as concluidas, da mais nova para a mais antiga. */
    @GetMapping
    public PageResponse<RevisaoAcessoService.Resumo> historico(@RequestParam(defaultValue = "0") int page,
                                                               @RequestParam(defaultValue = "20") int size) {
        return service.historico(PageResponse.pageable(page, size));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RevisaoAcessoService.Detalhe abrir(@AuthenticationPrincipal AuthPrincipal admin) {
        return service.abrir(admin);
    }

    @GetMapping("/{id}")
    public RevisaoAcessoService.Detalhe detalhe(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal admin) {
        return service.detalhe(id, admin);
    }

    @PutMapping("/{id}/itens/{itemId}")
    public RevisaoAcessoService.Detalhe decidir(@PathVariable Long id, @PathVariable Long itemId,
                                                @Valid @RequestBody DecisaoRequest req, @AuthenticationPrincipal AuthPrincipal admin) {
        return service.decidir(id, itemId, req.decisao(), req.novoPapel(), req.justificativa(), admin);
    }

    @PostMapping("/{id}/concluir")
    public RevisaoAcessoService.Detalhe concluir(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal admin) {
        return service.concluir(id, admin);
    }

    @GetMapping("/{id}/evidencia.csv")
    public ResponseEntity<byte[]> evidencia(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal admin) {
        return ResponseEntity.ok().contentType(CSV).header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(service.evidenciaCsv(id, admin).getBytes(StandardCharsets.UTF_8));
    }
}
