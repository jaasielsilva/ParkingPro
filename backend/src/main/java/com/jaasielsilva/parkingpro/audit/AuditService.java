package com.jaasielsilva.parkingpro.audit;

import com.jaasielsilva.parkingpro.shared.RequestInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Grava eventos em transacao propria. Falhas (login errado, token reutilizado) sao gravadas na hora e ficam registradas mesmo
 * quando a requisicao termina em erro. Sucessos esperam o commit de quem chamou: se a operacao for desfeita, nao sobra
 * evento de algo que nao aconteceu. Uma falha ao auditar NAO derruba a operacao, mas e logada como erro.
 */
@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);

    private final EventoAuditoriaRepository repo;
    private final RequestInfo request;
    private final TransactionTemplate tx;

    public AuditService(EventoAuditoriaRepository repo, RequestInfo request, PlatformTransactionManager tm) {
        this.repo = repo;
        this.request = request;
        this.tx = new TransactionTemplate(tm);
        this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void sucesso(TipoEvento tipo, Long usuarioId, Long tenantId, String detalhe) {
        EventoAuditoria evento = evento(tipo, Resultado.SUCESSO, usuarioId, tenantId, null, detalhe);
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            gravar(evento);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                gravar(evento);
            }
        });
    }

    public void falha(TipoEvento tipo, Long usuarioId, Long tenantId, String emailInformado, String detalhe) {
        gravar(evento(tipo, Resultado.FALHA, usuarioId, tenantId, emailInformado, detalhe));
    }

    private EventoAuditoria evento(TipoEvento tipo, Resultado resultado, Long usuarioId, Long tenantId,
                                   String emailInformado, String detalhe) {
        return new EventoAuditoria(tipo, resultado, usuarioId, tenantId, emailInformado, request.ip(),
                request.correlationId(), detalhe);
    }

    private void gravar(EventoAuditoria evento) {
        try {
            tx.executeWithoutResult(s -> repo.save(evento));
        } catch (RuntimeException ex) {
            log.error("Falha ao gravar evento de auditoria {} ({})", evento.getTipo(), evento.getResultado(), ex);
        }
    }
}
