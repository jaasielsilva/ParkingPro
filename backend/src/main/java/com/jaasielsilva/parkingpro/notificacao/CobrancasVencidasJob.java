package com.jaasielsilva.parkingpro.notificacao;

import com.jaasielsilva.parkingpro.mensalidade.MensalidadeRepository;
import com.jaasielsilva.parkingpro.mensalidade.StatusMensalidade;
import com.jaasielsilva.parkingpro.shared.Fuso;
import com.jaasielsilva.parkingpro.tenant.Tenant;
import com.jaasielsilva.parkingpro.tenant.TenantContext;
import com.jaasielsilva.parkingpro.tenant.TenantRepository;
import com.jaasielsilva.parkingpro.user.Papel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Set;

/** Aviso diario das cobrancas em aberto que venceram ontem, conta por conta. */
@Component
public class CobrancasVencidasJob {

    static final String LINK = "/cobrancas?mes=todos&situacao=VENCIDAS";
    private static final Logger log = LoggerFactory.getLogger(CobrancasVencidasJob.class);

    private final TenantRepository tenants;
    private final MensalidadeRepository mensalidades;
    private final NotificacaoRepository notificacoes;
    private final NotificacaoService service;

    public CobrancasVencidasJob(TenantRepository tenants, MensalidadeRepository mensalidades,
                                NotificacaoRepository notificacoes, NotificacaoService service) {
        this.tenants = tenants;
        this.mensalidades = mensalidades;
        this.notificacoes = notificacoes;
        this.service = service;
    }

    // Sem @Transactional aqui: o Hibernate fixa o tenant ao abrir a sessao, entao cada conta precisa das suas.
    @Scheduled(cron = "0 0 8 * * *", zone = "America/Sao_Paulo")
    public void avisar() {
        LocalDate hoje = Fuso.hoje();
        for (Tenant t : tenants.findAll()) {
            if (!t.isAtivo()) {
                continue;
            }
            TenantContext.set(t.getId());
            try {
                avisarConta(hoje);
            } catch (RuntimeException e) {
                log.error("Falha ao avisar cobrancas vencidas do tenant {}", t.getId(), e);
            } finally {
                TenantContext.clear();
            }
        }
    }

    private void avisarConta(LocalDate hoje) {
        // O link identifica este aviso: se ja saiu hoje (reinicio, segunda execucao), nao repete.
        if (notificacoes.existsByLinkAndCriadoEmGreaterThanEqual(LINK, Fuso.inicioDoDia(hoje))) {
            return;
        }
        long n = mensalidades.countByStatusAndVencimento(StatusMensalidade.ABERTA, hoje.minusDays(1));
        if (n > 0) {
            service.avisar(Set.of(Papel.ADMIN, Papel.FINANCEIRO), null,
                    n == 1 ? "1 cobrança venceu ontem" : n + " cobranças venceram ontem",
                    "Veja as cobranças vencidas que continuam em aberto.", LINK);
        }
    }
}
