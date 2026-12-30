package com.jaasielsilva.parkingpro.cobranca;

import com.jaasielsilva.parkingpro.audit.AuditService;
import com.jaasielsilva.parkingpro.audit.TipoEvento;
import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasClient;
import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasClient.Dados;
import com.jaasielsilva.parkingpro.mensalidade.Mensalidade;
import com.jaasielsilva.parkingpro.mensalidade.MensalidadeRepository;
import com.jaasielsilva.parkingpro.mensalidade.StatusMensalidade;
import com.jaasielsilva.parkingpro.notificacao.NotificacaoService;
import com.jaasielsilva.parkingpro.pagamento.PagamentoService;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import com.jaasielsilva.parkingpro.user.Papel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Set;

/**
 * Traz a situacao da cobranca do Asaas para ca e aplica o efeito no dinheiro (baixa, liberacao, estorno). A verdade e sempre a
 * consulta a API: o aviso so diz que algo mudou, e avisos repetidos ou fora de ordem nao fazem diferenca.
 */
@Component
public class SincronizadorCobranca {

    static final String ESTORNO_NEGADO = "PAYMENT_REFUND_DENIED";
    static final String ESTORNO_PARCIAL = "PAYMENT_PARTIALLY_REFUNDED";
    private static final int CONSULTAS = 3;
    private static final Logger log = LoggerFactory.getLogger(SincronizadorCobranca.class);

    private final CobrancaRepository cobrancas;
    private final ContaRecebimentoRepository contas;
    private final ContaRecebimentoService contaService;
    private final MensalidadeRepository mensalidades;
    private final PagamentoService pagamentos;
    private final EncerramentoCobranca encerramento;
    private final AsaasClient asaas;
    private final NotificacaoService notificacoes;
    private final AuditService audit;
    private final TransactionTemplate tx;

    public SincronizadorCobranca(CobrancaRepository cobrancas, ContaRecebimentoRepository contas,
                                 ContaRecebimentoService contaService, MensalidadeRepository mensalidades,
                                 PagamentoService pagamentos, EncerramentoCobranca encerramento, AsaasClient asaas,
                                 NotificacaoService notificacoes, AuditService audit, PlatformTransactionManager tm) {
        this.cobrancas = cobrancas;
        this.contas = contas;
        this.contaService = contaService;
        this.mensalidades = mensalidades;
        this.pagamentos = pagamentos;
        this.encerramento = encerramento;
        this.asaas = asaas;
        this.notificacoes = notificacoes;
        this.audit = audit;
        this.tx = new TransactionTemplate(tm);
    }

    /** {@code evento}: tipo do aviso que motivou a consulta, ou nulo. Consulta de novo se a cobranca mudou aqui no meio do caminho. */
    public void sincronizar(Long cobrancaId, String evento) {
        for (int i = 0; i < CONSULTAS; i++) {
            Cobranca c = cobrancas.findById(cobrancaId).orElseThrow(() -> BusinessException.notFound("Cobrança não encontrada"));
            if (c.getAsaasId() == null) {
                return; // ainda na fila: a emissao procura pela referencia
            }
            ContaRecebimento conta = contas.findById(c.getContaId()).orElseThrow();
            Dados d = asaas.cobranca(contaService.acesso(conta), c.getAsaasId());
            if (Boolean.TRUE.equals(tx.execute(s -> aplicar(cobrancaId, c.getVersao(), d, evento)))) {
                return;
            }
        }
        throw new IllegalStateException("Cobranca mudou durante a consulta");
    }

    /** Aplica o que o Asaas informou. Deve rodar numa transacao. Falso = a cobranca mudou desde {@code versao}. */
    boolean aplicar(Long cobrancaId, long versao, Dados d, String evento) {
        Cobranca c = cobrancas.findById(cobrancaId).orElseThrow();
        if (c.getVersao() != versao) {
            return false;
        }
        if (!c.getReferencia().equals(d.referencia())) {
            throw new IllegalStateException("Cobranca do Asaas nao corresponde a referencia");
        }
        StatusCobranca antes = c.getStatus();
        StatusCobranca novo = destino(c, d, evento);
        boolean disponivel = remoto(d) == StatusCobranca.RECEBIDA;
        c.sincronizar(d, novo);
        switch (novo) {
            case A_LIBERAR, RECEBIDA, ESTORNANDO, CONTESTADA -> {
                pagamentos.receberDoAsaas(new PagamentoService.EntradaDoAsaas(c.chaveDoPagamento(), c.getMensalidadeId(), d.valor(),
                        d.valorOriginal(), d.pagaEm(), disponivel), c.getTenantId());
                if (mensalidade(c).getStatus() == StatusMensalidade.PAGA) {
                    encerramento.mensalidadeCancelada(c.getMensalidadeId()); // outra cobranca da mesma mensalidade, se houver
                }
            }
            case ESTORNADA -> pagamentos.estornarDoAsaas(c.chaveDoPagamento(), c.getTenantId());
            default -> {
            }
        }
        avisar(c, antes, novo, evento);
        if (novo != antes) {
            audit.sucesso(TipoEvento.COBRANCA_SITUACAO, null, c.getTenantId(),
                    "cobranca=" + c.getId() + " mensalidade=" + c.getMensalidadeId() + " " + antes + ">" + novo);
        }
        return true;
    }

    private StatusCobranca destino(Cobranca c, Dados d, String evento) {
        StatusCobranca local = c.getStatus();
        StatusCobranca remoto = remoto(d);
        if (remoto == null) {
            log.warn("Situacao desconhecida no Asaas para a cobranca {}: {}", c.getId(), d.status());
            return local;
        }
        if (remoto == StatusCobranca.ABERTA) {
            return switch (local) {
                case ENCERRANDO -> local; // a fila ainda vai encerrar
                case CANCELADA, ESTORNADA, RECEBIDA_FORA -> restaurada(c) ? remoto : local;
                default -> remoto;
            };
        }
        if (remoto == StatusCobranca.RECEBIDA || remoto == StatusCobranca.A_LIBERAR) {
            if (d.estornoEmAndamento() || local == StatusCobranca.ESTORNANDO && !estornoNegado(c, d, evento)) {
                return StatusCobranca.ESTORNANDO;
            }
        }
        return remoto;
    }

    /** Reaberta no painel do Asaas: so volta se a mensalidade ainda e devida e nao ha outra cobranca dela. */
    private boolean restaurada(Cobranca c) {
        return mensalidade(c).getStatus() == StatusMensalidade.ABERTA
                && !cobrancas.existsByMensalidadeIdAndStatusIn(c.getMensalidadeId(), StatusCobranca.VIVAS);
    }

    /** Sem recusa explicita, espera o prazo: o pedido pode ter se perdido. No boleto, com link, quem falta agir e o pagador. */
    private static boolean estornoNegado(Cobranca c, Dados d, String evento) {
        return ESTORNO_NEGADO.equals(evento) || d.estornoRecusado()
                || c.getLinkEstorno() == null && c.getProximaTentativaEm().isBefore(Instant.now());
    }

    static StatusCobranca remoto(Dados d) {
        if ("RECEIVED_IN_CASH".equals(d.forma()) || "RECEIVED_IN_CASH".equals(d.status())) {
            return StatusCobranca.RECEBIDA_FORA;
        }
        StatusCobranca s = switch (d.status()) {
            case "PENDING", "OVERDUE", "AWAITING_RISK_ANALYSIS", "AUTHORIZED", "DUNNING_REQUESTED" -> StatusCobranca.ABERTA;
            case "CONFIRMED" -> StatusCobranca.A_LIBERAR;
            case "RECEIVED", "DUNNING_RECEIVED" -> StatusCobranca.RECEBIDA;
            case "REFUND_REQUESTED", "REFUND_IN_PROGRESS" -> StatusCobranca.ESTORNANDO;
            case "REFUNDED" -> StatusCobranca.ESTORNADA;
            case "CHARGEBACK_REQUESTED", "CHARGEBACK_DISPUTE", "AWAITING_CHARGEBACK_REVERSAL" -> StatusCobranca.CONTESTADA;
            default -> null;
        };
        // Cobranca paga nao e apagada no Asaas; se vier marcada assim, o dinheiro manda.
        return d.excluida() && (s == null || s == StatusCobranca.ABERTA) ? StatusCobranca.CANCELADA : s;
    }

    private void avisar(Cobranca c, StatusCobranca antes, StatusCobranca novo, String evento) {
        String link = "/cobrancas/" + c.getMensalidadeId();
        if (ESTORNO_PARCIAL.equals(evento)) {
            notificar("Estorno parcial feito no Asaas", "O ParkingPro só acompanha estorno total. Confira o valor desta cobrança.", link);
        }
        if (novo == antes) {
            return;
        }
        if (novo == StatusCobranca.CONTESTADA) {
            notificar("Pagamento contestado no cartão", "O cliente contestou a compra. Responda pelo painel do Asaas, dentro do prazo.", link);
        } else if (antes == StatusCobranca.ESTORNANDO && (novo == StatusCobranca.RECEBIDA || novo == StatusCobranca.A_LIBERAR)) {
            notificar("Estorno não concluído", "O Asaas não fez o estorno. O pagamento continua valendo.", link);
        } else if (novo == StatusCobranca.RECEBIDA_FORA && mensalidade(c).getStatus() == StatusMensalidade.ABERTA) {
            notificar("Cobrança marcada como paga em dinheiro no Asaas", "Se recebeu mesmo, registre o recebimento aqui também.", link);
        }
    }

    private void notificar(String titulo, String mensagem, String link) {
        notificacoes.avisar(Set.of(Papel.ADMIN, Papel.FINANCEIRO), null, titulo, mensagem, link);
    }

    private Mensalidade mensalidade(Cobranca c) {
        return mensalidades.findById(c.getMensalidadeId()).orElseThrow();
    }
}
