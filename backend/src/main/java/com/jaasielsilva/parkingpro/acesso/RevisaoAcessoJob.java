package com.jaasielsilva.parkingpro.acesso;

import com.jaasielsilva.parkingpro.notificacao.NotificacaoRepository;
import com.jaasielsilva.parkingpro.notificacao.NotificacaoService;
import com.jaasielsilva.parkingpro.shared.Fuso;
import com.jaasielsilva.parkingpro.tenant.Tenant;
import com.jaasielsilva.parkingpro.tenant.TenantContext;
import com.jaasielsilva.parkingpro.tenant.TenantRepository;
import com.jaasielsilva.parkingpro.user.Papel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Set;

/** Lembra os administradores, no maximo uma vez por semana, enquanto a revisao de acesso da conta estiver vencida. */
@Component
public class RevisaoAcessoJob {

    static final String LINK = "/configuracoes/revisao-acessos";
    /** Igual a validade do aviso no sino: um sai quando o anterior expira. */
    private static final int DIAS_ENTRE_AVISOS = 7;
    private static final Logger log = LoggerFactory.getLogger(RevisaoAcessoJob.class);

    private final TenantRepository tenants;
    private final RevisaoAcessoService revisoes;
    private final NotificacaoRepository notificacoes;
    private final NotificacaoService service;

    public RevisaoAcessoJob(TenantRepository tenants, RevisaoAcessoService revisoes, NotificacaoRepository notificacoes,
                            NotificacaoService service) {
        this.tenants = tenants;
        this.revisoes = revisoes;
        this.notificacoes = notificacoes;
        this.service = service;
    }

    // Sem @Transactional aqui: o Hibernate fixa o tenant ao abrir a sessao, entao cada conta precisa das suas.
    @Scheduled(cron = "0 10 8 * * *", zone = "America/Sao_Paulo")
    public void avisar() {
        for (Tenant t : tenants.findAll()) {
            if (!t.isAtivo()) {
                continue;
            }
            TenantContext.set(t.getId());
            try {
                avisarConta(t.getId());
            } catch (RuntimeException e) {
                log.error("Falha ao lembrar a revisao de acesso do tenant {}", t.getId(), e);
            } finally {
                TenantContext.clear();
            }
        }
    }

    private void avisarConta(Long tenantId) {
        if (!revisoes.situacao(tenantId).vencida() || notificacoes.existsByLinkAndCriadoEmGreaterThanEqual(LINK,
                Fuso.inicioDoDia(Fuso.hoje().minusDays(DIAS_ENTRE_AVISOS - 1L)))) {
            return;
        }
        service.avisar(Set.of(Papel.ADMIN), null, "Revisão de acesso pendente", "Confira quem ainda precisa entrar na conta.", LINK);
    }
}
