package com.jaasielsilva.parkingpro.audit;

import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import com.jaasielsilva.parkingpro.user.Papel;
import com.jaasielsilva.parkingpro.user.UsuarioRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class CatalogoEventosTest {

    @Test
    void todoTipoDeEventoTemModuloERotulo() {
        assertThat(Arrays.stream(TipoEvento.values()).filter(t -> !CatalogoEventos.classificado(t)))
                .as("tipos sem entrada no CatalogoEventos (modulo e rotulo em portugues)").isEmpty();
        assertThat(Arrays.stream(TipoEvento.values()).map(t -> CatalogoEventos.de(t).rotulo())).doesNotHaveDuplicates();
        assertThat(Arrays.stream(Modulo.values()).filter(m -> CatalogoEventos.doModulo(m).isEmpty())).isEmpty();
    }

    @Test
    void arquivoAcimaDoLimiteERecusadoEmVezDeCortado() {
        EventoAuditoriaRepository repo = mock(EventoAuditoriaRepository.class);
        AuditService audit = mock(AuditService.class);
        when(repo.count(any(Specification.class))).thenReturn(ConsultaAuditoriaService.MAX_LINHAS_CSV + 1L);
        var service = new ConsultaAuditoriaService(repo, mock(UsuarioRepository.class), audit);
        var filtro = new ConsultaAuditoriaService.Filtro(null, null, null, null, null, null);
        assertThatThrownBy(() -> service.csv(filtro, new AuthPrincipal(1L, "a@a.com", Papel.ADMIN, 7L, UUID.randomUUID())))
                .isInstanceOf(BusinessException.class).hasMessageContaining("periodo menor");
        verifyNoInteractions(audit);
    }

    @Test
    void periodoInvertidoOuForaDoCalendarioERecusado() {
        LocalDate dia = LocalDate.of(2026, 12, 10);
        assertThatThrownBy(() -> new ConsultaAuditoriaService.Filtro(dia, dia.minusDays(1), null, null, null, null))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> new ConsultaAuditoriaService.Filtro(null, LocalDate.of(9999, 12, 31), null, null, null, null))
                .isInstanceOf(BusinessException.class);
    }
}
