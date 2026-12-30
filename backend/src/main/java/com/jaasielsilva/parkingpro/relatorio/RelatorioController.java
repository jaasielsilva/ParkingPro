package com.jaasielsilva.parkingpro.relatorio;

import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.Fuso;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/api/v1/relatorios")
@PreAuthorize("hasAnyRole('ADMIN', 'FINANCEIRO')")
public class RelatorioController {

    private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final RelatorioService service;

    public RelatorioController(RelatorioService service) {
        this.service = service;
    }

    @GetMapping("/cobrancas.csv")
    public ResponseEntity<byte[]> cobrancas(@RequestParam(required = false) String mes, @AuthenticationPrincipal AuthPrincipal user) {
        return arquivo(service.cobrancasCsv(Fuso.mes(mes), user));
    }

    @GetMapping("/pagamentos.csv")
    public ResponseEntity<byte[]> pagamentos(@RequestParam(required = false) String mes, @AuthenticationPrincipal AuthPrincipal user) {
        return arquivo(service.pagamentosCsv(Fuso.mes(mes), user));
    }

    @GetMapping("/titular/{clienteId}")
    @PreAuthorize("hasRole('ADMIN')")
    public RelatorioService.DadosDoTitular titular(@PathVariable Long clienteId, @AuthenticationPrincipal AuthPrincipal user) {
        return service.dadosDoTitular(clienteId, user);
    }

    private static ResponseEntity<byte[]> arquivo(String csv) {
        return ResponseEntity.ok().contentType(CSV).header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(csv.getBytes(StandardCharsets.UTF_8));
    }
}
