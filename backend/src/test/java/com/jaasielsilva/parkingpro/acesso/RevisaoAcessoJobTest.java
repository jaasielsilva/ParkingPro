package com.jaasielsilva.parkingpro.acesso;

import com.jaasielsilva.parkingpro.notificacao.NotificacaoRepository;
import com.jaasielsilva.parkingpro.notificacao.NotificacaoService;
import com.jaasielsilva.parkingpro.shared.Fuso;
import com.jaasielsilva.parkingpro.tenant.Tenant;
import com.jaasielsilva.parkingpro.tenant.TenantContext;
import com.jaasielsilva.parkingpro.tenant.TenantRepository;
import com.jaasielsilva.parkingpro.user.Papel;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class RevisaoAcessoJobTest {

    private final TenantRepository tenants = mock(TenantRepository.class);
    private final RevisaoAcessoService revisoes = mock(RevisaoAcessoService.class);
    private final NotificacaoRepository notificacoes = mock(NotificacaoRepository.class);
    private final NotificacaoService service = mock(NotificacaoService.class);
    private final RevisaoAcessoJob job = new RevisaoAcessoJob(tenants, revisoes, notificacoes, service);

    @Test
    void lembraSoContaVencidaSemAvisoNaSemanaEUmaFalhaNaoParaAsOutras() {
        when(tenants.findAll()).thenReturn(List.of(new Tenant(1L, "falha"), new Tenant(2L, "em dia"), new Tenant(3L, "ja avisada"),
                new Tenant(4L, "vencida")));
        when(revisoes.situacao(1L)).thenThrow(new IllegalStateException("falha da conta 1"));
        when(revisoes.situacao(2L)).thenReturn(situacao(false));
        when(revisoes.situacao(3L)).thenReturn(situacao(true));
        when(revisoes.situacao(4L)).thenReturn(situacao(true));
        when(notificacoes.existsByLinkAndCriadoEmGreaterThanEqual(RevisaoAcessoJob.LINK, Fuso.inicioDoDia(Fuso.hoje().minusDays(6))))
                .thenAnswer(i -> TenantContext.currentOrNone() == 3L);

        job.avisar();

        verify(service).avisar(eq(Set.of(Papel.ADMIN)), eq(null), eq("Revisão de acesso pendente"), any(),
                eq("/configuracoes/revisao-acessos"));
        verifyNoMoreInteractions(service);
        assertThat(TenantContext.currentOrNone()).isEqualTo(TenantContext.NONE);
    }

    private static RevisaoAcessoService.Situacao situacao(boolean vencida) {
        return new RevisaoAcessoService.Situacao(null, null, Instant.now(), vencida);
    }
}
