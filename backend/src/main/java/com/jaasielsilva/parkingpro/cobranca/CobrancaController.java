package com.jaasielsilva.parkingpro.cobranca;

import com.jaasielsilva.parkingpro.cobranca.asaas.Ambiente;
import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasClient.Pix;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.Fuso;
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
import java.time.Instant;
import java.time.LocalDate;

/** Cobrancas pelo Asaas. Ver, copiar e atualizar: ADMIN e FINANCEIRO. Emitir, cancelar e estornar: so ADMIN. */
@RestController
@RequestMapping("/api/v1/cobrancas")
@PreAuthorize("hasAnyRole('ADMIN', 'FINANCEIRO')")
public class CobrancaController {

    public record CobrancaResponse(Long id, Long mensalidadeId, StatusCobranca status, String numeroNoAsaas, String forma,
                                   BigDecimal valor, BigDecimal valorPago, BigDecimal valorLiquido, LocalDate vencimento, String link,
                                   String linkEstorno, String estornoMotivo, String erro, Instant atualizadaEm) {
        static CobrancaResponse de(Cobranca c) {
            return new CobrancaResponse(c.getId(), c.getMensalidadeId(), c.getStatus(), c.getAsaasId(), c.getForma(), c.getValor(),
                    c.getValorPago(), c.getValorLiquido(), c.getVencimento(), c.getLinkPagamento(), c.getLinkEstorno(),
                    c.getEstornoMotivo(), c.getUltimoErro(), c.getSincronizadaEm());
        }
    }

    public record PainelResponse(boolean podeEmitir, Ambiente ambiente, CobrancaResponse cobranca) {
    }

    public record EmissaoResponse(String competencia, int emitidas) {
    }

    public record EstornoRequest(@NotBlank(message = "Informe o motivo do estorno") @Size(max = 200) String motivo,
                                 @NotBlank(message = "Informe o código das duas etapas") @Size(max = 20) String codigo) {
    }

    private final CobrancaService service;

    public CobrancaController(CobrancaService service) {
        this.service = service;
    }

    /** A cobranca mais recente de uma mensalidade, ou a informacao de que da para emitir. */
    @GetMapping("/mensalidade/{mensalidadeId}")
    public PainelResponse painel(@PathVariable Long mensalidadeId) {
        CobrancaService.Painel p = service.painel(mensalidadeId);
        return new PainelResponse(p.podeEmitir(), p.ambiente(), p.cobranca() == null ? null : CobrancaResponse.de(p.cobranca()));
    }

    @PostMapping("/mensalidade/{mensalidadeId}")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public CobrancaResponse emitir(@PathVariable Long mensalidadeId, @AuthenticationPrincipal AuthPrincipal user) {
        return CobrancaResponse.de(service.emitir(mensalidadeId, user));
    }

    @GetMapping("/previa")
    @PreAuthorize("hasRole('ADMIN')")
    public CobrancaService.Previa previa(@RequestParam(required = false) String mes) {
        return service.previa(Fuso.mes(mes));
    }

    @PostMapping("/emitir")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('ADMIN')")
    public EmissaoResponse emitirMes(@RequestParam(required = false) String mes, @AuthenticationPrincipal AuthPrincipal user) {
        var competencia = Fuso.mes(mes);
        return new EmissaoResponse(competencia.toString(), service.emitirMes(competencia, user));
    }

    @GetMapping("/{id}/pix")
    public Pix pix(@PathVariable Long id) {
        return service.pix(id);
    }

    @PostMapping("/{id}/atualizar")
    public CobrancaResponse atualizar(@PathVariable Long id) {
        return CobrancaResponse.de(service.atualizar(id));
    }

    @PostMapping("/{id}/tentar-de-novo")
    @PreAuthorize("hasRole('ADMIN')")
    public CobrancaResponse tentarDeNovo(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal user) {
        return CobrancaResponse.de(service.tentarDeNovo(id, user));
    }

    @PostMapping("/{id}/cancelar")
    @PreAuthorize("hasRole('ADMIN')")
    public CobrancaResponse cancelar(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal user) {
        return CobrancaResponse.de(service.cancelar(id, user));
    }

    @PostMapping("/{id}/estornar")
    @PreAuthorize("hasRole('ADMIN')")
    public CobrancaResponse estornar(@PathVariable Long id, @Valid @RequestBody EstornoRequest req,
                                     @AuthenticationPrincipal AuthPrincipal user) {
        return CobrancaResponse.de(service.estornar(id, req.motivo(), req.codigo(), user));
    }
}
