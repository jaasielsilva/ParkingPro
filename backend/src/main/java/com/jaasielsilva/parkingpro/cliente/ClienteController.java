package com.jaasielsilva.parkingpro.cliente;

import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.Documento;
import com.jaasielsilva.parkingpro.shared.ExclusaoRequest;
import com.jaasielsilva.parkingpro.shared.Fuso;
import com.jaasielsilva.parkingpro.shared.PageResponse;
import com.jaasielsilva.parkingpro.shared.SituacaoRegistro;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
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

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Clientes mensalistas. A lista sai com documento e telefone mascarados e serve a qualquer usuario; a ficha completa e o
 * cadastro sao de ADMIN e FINANCEIRO. A empresa informada precisa ser do mesmo tenant (o repositorio ja filtra).
 */
@RestController
@RequestMapping("/api/v1/clientes")
public class ClienteController {

    private static final String GESTAO = "hasAnyRole('ADMIN', 'FINANCEIRO')";

    public record ClienteRequest(
            @NotNull Long empresaId,
            @NotBlank @Size(max = 150) String nome,
            @Size(max = 20) String documento,
            @Size(max = 8) String placa,
            @Size(max = 20) String telefone,
            @NotNull @DecimalMin("0.01") @DecimalMax("9999999.99") @Digits(integer = 7, fraction = 2) BigDecimal valorMensalidade,
            @NotNull @Min(1) @Max(28) Integer diaVencimento,
            Boolean ativo,
            @Email(message = "E-mail invalido") @Size(max = 254) String email) {

        ClienteService.Dados dados() {
            return new ClienteService.Dados(empresaId, nome, documento, placa, telefone, email, valorMensalidade,
                    diaVencimento, ativo == null || ativo);
        }
    }

    /** Linha da lista: dados pessoais mascarados. */
    public record ClienteResumo(Long id, Long empresaId, String nome, String documento, String placa, String telefone,
                                boolean temEmail, BigDecimal valorMensalidade, int diaVencimento, boolean ativo,
                                long vencidas, Instant excluidoEm, String exclusaoMotivo) {
        static ClienteResumo of(Cliente c, long vencidas) {
            return new ClienteResumo(c.getId(), c.getEmpresaId(), c.getNome(), Documento.mascarar(c.getDocumento()),
                    c.getPlaca(), telefoneMascarado(c.getTelefone()), c.getEmail() != null, c.getValorMensalidade(),
                    c.getDiaVencimento(), c.isAtivo(), vencidas, c.getExcluidoEm(), c.getExclusaoMotivo());
        }
    }

    /** Ficha completa: so por GET /{id} (auditado) ou como resposta de quem acabou de gravar. */
    public record ClienteFicha(Long id, Long empresaId, String nome, String documento, String placa, String telefone,
                               String email, BigDecimal valorMensalidade, int diaVencimento, boolean ativo,
                               Instant excluidoEm, String exclusaoMotivo) {
        static ClienteFicha of(Cliente c) {
            return new ClienteFicha(c.getId(), c.getEmpresaId(), c.getNome(), c.getDocumento(), c.getPlaca(),
                    c.getTelefone(), c.getEmail(), c.getValorMensalidade(), c.getDiaVencimento(), c.isAtivo(),
                    c.getExcluidoEm(), c.getExclusaoMotivo());
        }
    }

    private final ClienteService service;

    public ClienteController(ClienteService service) {
        this.service = service;
    }

    @GetMapping
    public PageResponse<ClienteResumo> listar(@RequestParam(defaultValue = "") String busca,
                                              @RequestParam(required = false) Long empresaId,
                                              @RequestParam(defaultValue = "VIGENTES") SituacaoRegistro situacao,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "20") int size,
                                              @AuthenticationPrincipal AuthPrincipal user) {
        var pagina = service.buscar(busca, empresaId, situacao, PageResponse.pageable(page, size), user);
        var vencidas = service.vencidasPorCliente(pagina.map(Cliente::getId).getContent());
        return PageResponse.of(pagina, pagina.map(c -> ClienteResumo.of(c, vencidas.getOrDefault(c.getId(), 0L))).getContent());
    }

    @GetMapping("/{id}")
    @PreAuthorize(GESTAO)
    public ClienteFicha ficha(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal user) {
        return ClienteFicha.of(service.abrirFicha(id, user));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(GESTAO)
    public ClienteFicha criar(@Valid @RequestBody ClienteRequest req, @AuthenticationPrincipal AuthPrincipal user) {
        return ClienteFicha.of(service.criar(req.dados(), user));
    }

    @PutMapping("/{id}")
    @PreAuthorize(GESTAO)
    public ClienteFicha atualizar(@PathVariable Long id, @Valid @RequestBody ClienteRequest req,
                                  @AuthenticationPrincipal AuthPrincipal user) {
        return ClienteFicha.of(service.atualizar(id, req.dados(), user));
    }

    @PostMapping("/{id}/eliminar-contatos")
    @PreAuthorize("hasRole('ADMIN')")
    public ClienteFicha eliminarContatos(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal user) {
        return ClienteFicha.of(service.eliminarContatos(id, user));
    }

    /** Exclusao logica: some das telas, e as cobrancas antigas continuam com o nome. Restaurar desfaz. */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasRole('ADMIN')")
    public void excluir(@PathVariable Long id, @Valid @RequestBody ExclusaoRequest req, @AuthenticationPrincipal AuthPrincipal user) {
        service.excluir(id, req.motivo(), user);
    }

    @PostMapping("/{id}/restaurar")
    @PreAuthorize("hasRole('ADMIN')")
    public ClienteFicha restaurar(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal user) {
        return ClienteFicha.of(service.restaurar(id, user));
    }

    private static String telefoneMascarado(String telefone) {
        String d = Fuso.digitos(telefone);
        return d.length() < 8 ? null : "*****-" + d.substring(d.length() - 4);
    }
}
