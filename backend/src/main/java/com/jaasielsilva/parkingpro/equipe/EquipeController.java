package com.jaasielsilva.parkingpro.equipe;

import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.user.Papel;
import com.jaasielsilva.parkingpro.user.Usuario;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Equipe da conta. A rota fica sob /admin: so ADMIN (SecurityConfig). */
@RestController
@RequestMapping("/api/v1/admin/equipe")
public class EquipeController {

    public record ConviteRequest(@NotBlank @Size(max = 150) String nome,
                                 @NotBlank @Email(message = "E-mail invalido") @Size(max = 255) String email,
                                 @NotNull Papel papel) {
    }

    public record AcessoRequest(@NotNull Papel papel, @NotNull Boolean ativo) {
    }

    public record PessoaResponse(Long id, String nome, String email, Papel papel, boolean ativo, boolean convitePendente,
                                 boolean mfaAtivo) {
        static PessoaResponse of(Usuario u) {
            return new PessoaResponse(u.getId(), u.getNome(), u.getEmail(), u.getPapel(), u.isAtivo(),
                    !u.isEmailVerificado(), u.isMfaAtivo());
        }
    }

    private final EquipeService service;

    public EquipeController(EquipeService service) {
        this.service = service;
    }

    @GetMapping
    public List<PessoaResponse> listar(@AuthenticationPrincipal AuthPrincipal admin) {
        return service.listar(admin).stream().map(PessoaResponse::of).toList();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PessoaResponse convidar(@Valid @RequestBody ConviteRequest req, @AuthenticationPrincipal AuthPrincipal admin) {
        return PessoaResponse.of(service.convidar(req.nome(), req.email(), req.papel(), admin));
    }

    @PutMapping("/{id}")
    public PessoaResponse alterar(@PathVariable Long id, @Valid @RequestBody AcessoRequest req,
                                  @AuthenticationPrincipal AuthPrincipal admin) {
        return PessoaResponse.of(service.alterar(id, req.papel(), req.ativo(), admin));
    }

    @PostMapping("/{id}/convite")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void reenviar(@PathVariable Long id, @AuthenticationPrincipal AuthPrincipal admin) {
        service.reenviarConvite(id, admin);
    }
}
