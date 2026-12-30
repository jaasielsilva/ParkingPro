package com.jaasielsilva.parkingpro.audit;

import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.PageResponse;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;

/** Consulta da trilha de auditoria. Restrito a ADMIN (SecurityConfig) e ao tenant do proprio administrador. */
@RestController
@RequestMapping("/api/v1/admin")
public class AdminAuditController {

    private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final ConsultaAuditoriaService service;

    public AdminAuditController(ConsultaAuditoriaService service) {
        this.service = service;
    }

    public record EventoResponse(Long id, Instant ocorridoEm, TipoEvento tipo, String rotulo, Modulo modulo,
                                 String moduloRotulo, Resultado resultado, Long usuarioId, String usuarioNome,
                                 String emailInformado, String ip, String correlationId, String detalhe) {
        static EventoResponse of(ConsultaAuditoriaService.Linha l) {
            EventoAuditoria e = l.evento();
            CatalogoEventos.Descricao d = CatalogoEventos.de(e.getTipo());
            return new EventoResponse(e.getId(), e.getOcorridoEm(), e.getTipo(), d.rotulo(), d.modulo(),
                    d.modulo().getRotulo(), e.getResultado(), e.getUsuarioId(), l.pessoaNome(), e.getEmailInformado(),
                    e.getIp(), e.getCorrelationId(), e.getDetalhe());
        }
    }

    @GetMapping("/auditoria")
    public PageResponse<EventoResponse> listar(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate de,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate ate,
            @RequestParam(required = false) Modulo modulo, @RequestParam(required = false) Long pessoa,
            @RequestParam(required = false) Resultado resultado, @RequestParam(required = false) Long ateId,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal AuthPrincipal admin) {
        var pagina = service.consultar(new ConsultaAuditoriaService.Filtro(de, ate, modulo, pessoa, resultado, ateId),
                PageResponse.pageable(page, size), admin);
        return PageResponse.of(pagina, pagina.map(EventoResponse::of).getContent());
    }

    @GetMapping("/auditoria.csv")
    public ResponseEntity<byte[]> exportar(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate de,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate ate,
            @RequestParam(required = false) Modulo modulo, @RequestParam(required = false) Long pessoa,
            @RequestParam(required = false) Resultado resultado, @AuthenticationPrincipal AuthPrincipal admin) {
        String csv = service.csv(new ConsultaAuditoriaService.Filtro(de, ate, modulo, pessoa, resultado, null), admin);
        return ResponseEntity.ok().contentType(CSV).header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }
}
