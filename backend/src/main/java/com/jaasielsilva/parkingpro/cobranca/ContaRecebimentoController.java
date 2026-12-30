package com.jaasielsilva.parkingpro.cobranca;

import com.jaasielsilva.parkingpro.cobranca.asaas.Ambiente;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;

/** Conta do Asaas: so ADMIN. A chave entra e nunca mais sai: a resposta leva apenas os 4 ultimos caracteres. */
@RestController
@RequestMapping("/api/v1/recebimento/conta")
@PreAuthorize("hasRole('ADMIN')")
public class ContaRecebimentoController {

    public enum Avisos { LIGADOS, PAUSADOS, SEM_ENDERECO_PUBLICO, NAO_CONFIGURADOS }

    public record ContaResponse(Ambiente ambiente, SituacaoConta situacao, String nome, String chaveFinal, Long empresaId,
                                BigDecimal multa, BigDecimal juros, Avisos avisos, Instant ultimoAvisoEm, Instant verificadaEm) {
    }

    /** {@code conta} nula = nenhuma conectada. */
    public record RecebimentoResponse(boolean disponivel, boolean producaoLiberada, ContaResponse conta) {
    }

    public record ConectarRequest(@NotBlank(message = "Cole a chave de API") @Size(max = 500) String chave,
                                  @NotBlank(message = "Informe o código das duas etapas") @Size(max = 20) String codigo) {

        /** Nunca aparece em log com a chave. */
        @Override
        public String toString() {
            return "ConectarRequest[]";
        }
    }

    /** Tetos do Codigo de Defesa do Consumidor (multa de 2%) e do uso comum (juros de 1% ao mes). */
    public record OpcoesRequest(Long empresaId,
                                @NotNull @DecimalMin("0") @DecimalMax(value = "2", message = "A multa vai até 2%")
                                @Digits(integer = 1, fraction = 2) BigDecimal multa,
                                @NotNull @DecimalMin("0") @DecimalMax(value = "1", message = "Os juros vão até 1% ao mês")
                                @Digits(integer = 1, fraction = 2) BigDecimal juros) {
    }

    private final ContaRecebimentoService service;

    public ContaRecebimentoController(ContaRecebimentoService service) {
        this.service = service;
    }

    @GetMapping
    public RecebimentoResponse ver() {
        return responder(service.emUso().orElse(null));
    }

    @PutMapping
    public RecebimentoResponse conectar(@Valid @RequestBody ConectarRequest req, @AuthenticationPrincipal AuthPrincipal user) {
        return responder(service.conectar(req.chave(), req.codigo(), user));
    }

    @PutMapping("/opcoes")
    public RecebimentoResponse opcoes(@Valid @RequestBody OpcoesRequest req, @AuthenticationPrincipal AuthPrincipal user) {
        return responder(service.definirOpcoes(req.empresaId(), req.multa(), req.juros(), user));
    }

    @PostMapping("/verificar")
    public RecebimentoResponse verificar(@AuthenticationPrincipal AuthPrincipal user) {
        return responder(service.verificar(user));
    }

    @PostMapping("/desconectar")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void desconectar(@AuthenticationPrincipal AuthPrincipal user) {
        service.desconectar(user);
    }

    private RecebimentoResponse responder(ContaRecebimento c) {
        return new RecebimentoResponse(service.disponivel(), service.producaoLiberada(), c == null ? null
                : new ContaResponse(c.getAmbiente(), c.getSituacao(), c.getNome(), c.getChaveFinal(), c.getEmpresaId(),
                        c.getMultaPercentual(), c.getJurosPercentual(), avisos(c), c.getUltimoEventoEm(), c.getVerificadaEm()));
    }

    private Avisos avisos(ContaRecebimento c) {
        if (!service.recebeAvisos()) {
            return Avisos.SEM_ENDERECO_PUBLICO;
        }
        return c.getWebhookId() == null ? Avisos.NAO_CONFIGURADOS : c.isWebhookPausado() ? Avisos.PAUSADOS : Avisos.LIGADOS;
    }
}
