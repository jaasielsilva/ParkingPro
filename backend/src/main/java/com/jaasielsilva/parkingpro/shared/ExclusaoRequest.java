package com.jaasielsilva.parkingpro.shared;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Corpo do DELETE de um cadastro. O motivo vai no corpo, e nao na URL, para nao cair no log de acesso. */
public record ExclusaoRequest(@NotBlank(message = "Informe o motivo da exclusao") @Size(max = 200) String motivo) {
}
