package com.jaasielsilva.parkingpro.notificacao;

import com.jaasielsilva.parkingpro.mensalidade.MensalidadeRepository;
import com.jaasielsilva.parkingpro.mensalidade.StatusMensalidade;
import com.jaasielsilva.parkingpro.shared.Fuso;
import com.jaasielsilva.parkingpro.tenant.Tenant;
import com.jaasielsilva.parkingpro.tenant.TenantContext;
import com.jaasielsilva.parkingpro.tenant.TenantRepository;
import com.jaasielsilva.parkingpro.user.Papel;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class CobrancasVencidasJobTest {

    private final TenantRepository tenants = mock(TenantRepository.class);
    private final MensalidadeRepository mensalidades = mock(MensalidadeRepository.class);
    private final NotificacaoRepository notificacoes = mock(NotificacaoRepository.class);
    private final NotificacaoService service = mock(NotificacaoService.class);
    private final CobrancasVencidasJob job = new CobrancasVencidasJob(tenants, mensalidades, notificacoes, service);

    @Test
    void contaComErroNaoImpedeAsOutrasEOTenantELimpo() {
        when(tenants.findAll()).thenReturn(List.of(new Tenant(1L, "A"), new Tenant(2L, "B"), new Tenant(3L, "C")));
        when(mensalidades.countByStatusAndVencimento(StatusMensalidade.ABERTA, Fuso.hoje().minusDays(1))).thenAnswer(i -> {
            long tenant = TenantContext.currentOrNone();
            if (tenant == 1L) {
                throw new IllegalStateException("falha da conta 1");
            }
            return tenant == 2L ? 3L : 0L;
        });

        job.avisar();

        // So a conta 2 tinha cobranca vencida ontem.
        verify(service).avisar(eq(Set.of(Papel.ADMIN, Papel.FINANCEIRO)), eq(null), eq("3 cobranças venceram ontem"), any(),
                eq("/cobrancas?mes=todos&situacao=VENCIDAS"));
        verifyNoMoreInteractions(service);
        assertThat(TenantContext.currentOrNone()).isEqualTo(TenantContext.NONE);
    }
}
