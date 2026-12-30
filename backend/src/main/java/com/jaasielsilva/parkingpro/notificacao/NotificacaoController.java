package com.jaasielsilva.parkingpro.notificacao;

import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/** Sino de notificacoes do usuario logado (qualquer papel). */
@RestController
@RequestMapping("/api/v1/notificacoes")
public class NotificacaoController {

    public record LidasRequest(@NotEmpty @Size(max = 100) List<@NotNull Long> ids) {
    }

    public record NotificacaoResponse(Long id, String titulo, String mensagem, String link, Instant criadoEm) {
        static NotificacaoResponse of(Notificacao n) {
            return new NotificacaoResponse(n.getId(), n.getTitulo(), n.getMensagem(), n.getLink(), n.getCriadoEm());
        }
    }

    private final NotificacaoService service;

    public NotificacaoController(NotificacaoService service) {
        this.service = service;
    }

    @GetMapping
    public List<NotificacaoResponse> pendentes(@AuthenticationPrincipal AuthPrincipal user) {
        return service.pendentes(user).stream().map(NotificacaoResponse::of).toList();
    }

    @PostMapping("/lidas")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void marcarLidas(@Valid @RequestBody LidasRequest req, @AuthenticationPrincipal AuthPrincipal user) {
        service.marcarLidas(req.ids(), user);
    }
}
