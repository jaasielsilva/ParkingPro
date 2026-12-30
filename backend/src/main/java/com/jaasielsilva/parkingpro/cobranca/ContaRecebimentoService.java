package com.jaasielsilva.parkingpro.cobranca;

import com.jaasielsilva.parkingpro.audit.AuditService;
import com.jaasielsilva.parkingpro.audit.TipoEvento;
import com.jaasielsilva.parkingpro.auth.mfa.MfaService;
import com.jaasielsilva.parkingpro.cobranca.asaas.Ambiente;
import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasClient;
import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasClient.Acesso;
import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasClient.DadosDaConta;
import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasClient.Webhook;
import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasFalha;
import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasProperties;
import com.jaasielsilva.parkingpro.cobranca.asaas.CofreDeChaves;
import com.jaasielsilva.parkingpro.config.AppProperties;
import com.jaasielsilva.parkingpro.empresa.EmpresaRepository;
import com.jaasielsilva.parkingpro.notificacao.NotificacaoService;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import com.jaasielsilva.parkingpro.shared.Hashing;
import com.jaasielsilva.parkingpro.user.Papel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.net.URI;
import java.util.Optional;
import java.util.Set;

/**
 * Conta do Asaas que recebe os pagamentos: conectar, trocar a chave, opcoes, verificar e desconectar. As chamadas ao Asaas ficam
 * fora das transacoes, para uma resposta lenta nao segurar conexao do banco.
 */
@Service
public class ContaRecebimentoService {

    static final String CAMINHO_AVISOS = "/api/v1/cobrancas/webhook/asaas/";
    private static final String LINK = "/configuracoes/recebimento";
    private static final Logger log = LoggerFactory.getLogger(ContaRecebimentoService.class);

    private final ContaRecebimentoRepository contas;
    private final CobrancaRepository cobrancas;
    private final EmpresaRepository empresas;
    private final AsaasClient asaas;
    private final AsaasProperties props;
    private final CofreDeChaves cofre;
    private final MfaService mfa;
    private final NotificacaoService notificacoes;
    private final AuditService audit;
    private final TransactionTemplate tx;
    private final String baseUrl;

    public ContaRecebimentoService(ContaRecebimentoRepository contas, CobrancaRepository cobrancas, EmpresaRepository empresas,
                                   AsaasClient asaas, AsaasProperties props, CofreDeChaves cofre, MfaService mfa,
                                   NotificacaoService notificacoes, AuditService audit, PlatformTransactionManager tm,
                                   AppProperties app) {
        this.contas = contas;
        this.cobrancas = cobrancas;
        this.empresas = empresas;
        this.asaas = asaas;
        this.props = props;
        this.cofre = cofre;
        this.mfa = mfa;
        this.notificacoes = notificacoes;
        this.audit = audit;
        this.tx = new TransactionTemplate(tm);
        this.baseUrl = app.baseUrl().replaceAll("/+$", "");
    }

    public boolean disponivel() {
        return cofre.disponivel();
    }

    public boolean producaoLiberada() {
        return props.producaoLiberada();
    }

    /** O Asaas so consegue avisar um endereco publico com HTTPS. Sem isso, vale a verificacao periodica. */
    public boolean recebeAvisos() {
        String host = URI.create(baseUrl).getHost();
        return baseUrl.startsWith("https://") && host != null && host.contains(".") && !host.endsWith(".local")
                && !host.matches("[0-9.]+");
    }

    public Optional<ContaRecebimento> emUso() {
        return contas.emUso();
    }

    public ContaRecebimento exigirConectada() {
        exigirDisponivel();
        ContaRecebimento conta = contas.emUso().orElseThrow(() -> BusinessException.conflict("Conecte a conta do Asaas em Configurações › Recebimento"));
        if (conta.getSituacao() != SituacaoConta.CONECTADA) {
            throw BusinessException.conflict("O Asaas recusou a chave da conta. Cole uma chave nova em Configurações › Recebimento");
        }
        return conta;
    }

    public Acesso acesso(ContaRecebimento conta) {
        return new Acesso(conta.getAmbiente(), cofre.decifrar(conta.getChaveCifrada(), conta.getTenantId()));
    }

    /** Conecta a conta ou troca a chave. A chave em uso so sai depois que o Asaas aceita a nova. */
    public ContaRecebimento conectar(String chaveInformada, String codigoMfa, AuthPrincipal user) {
        exigirDisponivel();
        String chave = chaveInformada.trim();
        Ambiente ambiente = Ambiente.daChave(chave).orElseThrow(() -> BusinessException.badRequest(
                "Esta não parece uma chave do Asaas. Copie de novo, inteira, na área de integrações da sua conta"));
        if (ambiente == Ambiente.PRODUCAO && !props.producaoLiberada()) {
            throw BusinessException.conflict("Esta chave é da conta real. Por enquanto só o ambiente de testes (sandbox) do Asaas está liberado");
        }
        mfa.exigirCodigo(user.userId(), codigoMfa);
        DadosDaConta dados = asaas.conta(new Acesso(ambiente, chave));
        ContaRecebimento conta = tx.execute(s -> guardar(ambiente, chave, dados, user));
        return cuidarDosAvisos(conta.getId(), dados.email());
    }

    private ContaRecebimento guardar(Ambiente ambiente, String chave, DadosDaConta dados, AuthPrincipal user) {
        ContaRecebimento atual = contas.emUso().orElse(null);
        BigDecimal multa = BigDecimal.ZERO;
        BigDecimal juros = BigDecimal.ZERO;
        Long empresaId = null;
        if (atual != null && !atual.mesmaConta(ambiente, dados.carteira())) {
            exigirSemPendencias(atual, "Esta chave é de outra conta do Asaas");
            multa = atual.getMultaPercentual();
            juros = atual.getJurosPercentual();
            empresaId = atual.getEmpresaId();
            atual.desconectar();
            contas.saveAndFlush(atual); // o banco so aceita uma conta em uso
            atual = null;
        }
        boolean troca = atual != null;
        ContaRecebimento conta = troca ? atual : new ContaRecebimento(ambiente, dados.carteira());
        if (!troca) {
            conta.definirOpcoes(empresaId, multa, juros);
        }
        String nome = dados.nome() == null || dados.nome().length() <= 150 ? dados.nome() : dados.nome().substring(0, 150);
        conta.usarChave(cofre.cifrar(chave, user.tenantId()), chave.substring(chave.length() - 4), nome);
        contas.saveAndFlush(conta);
        audit.sucesso(TipoEvento.ASAAS_CONTA_CONECTADA, user.userId(), user.tenantId(),
                "conta=" + conta.getId() + " ambiente=" + ambiente + (troca ? " troca de chave" : ""));
        return conta;
    }

    public ContaRecebimento definirOpcoes(Long empresaId, BigDecimal multa, BigDecimal juros, AuthPrincipal user) {
        return tx.execute(s -> {
            ContaRecebimento conta = exigirEmUso();
            if (empresaId != null && !empresaId.equals(conta.getEmpresaId()) && empresas.findVigente(empresaId).isEmpty()) {
                throw BusinessException.badRequest("Estacionamento inválido");
            }
            conta.definirOpcoes(empresaId, multa, juros);
            audit.sucesso(TipoEvento.ASAAS_CONTA_ALTERADA, user.userId(), user.tenantId(), "conta=" + conta.getId()
                    + " empresa=" + (empresaId == null ? "todas" : empresaId) + " multa=" + multa + " juros=" + juros);
            return conta;
        });
    }

    /** Confere a chave e os avisos agora, a pedido de quem administra. */
    public ContaRecebimento verificar(AuthPrincipal user) {
        ContaRecebimento conta = exigirEmUso();
        try {
            DadosDaConta dados = asaas.conta(acesso(conta));
            conta = cuidarDosAvisos(conta.getId(), dados.email());
        } catch (AsaasFalha f) {
            if (f.getTipo() == AsaasFalha.Tipo.CHAVE_RECUSADA) {
                chaveRecusada(conta);
            }
            throw f;
        }
        Long id = conta.getId();
        return tx.execute(s -> {
            ContaRecebimento c = contas.findById(id).orElseThrow();
            c.marcarVerificada(c.isWebhookPausado());
            audit.sucesso(TipoEvento.ASAAS_CONTA_ALTERADA, user.userId(), user.tenantId(), "conta=" + id + " verificada");
            return c;
        });
    }

    public void desconectar(AuthPrincipal user) {
        ContaRecebimento conta = exigirEmUso();
        exigirSemPendencias(conta, "Não dá para desconectar agora");
        if (conta.getWebhookId() != null && conta.getSituacao() == SituacaoConta.CONECTADA && cofre.disponivel()) {
            try {
                asaas.removerWebhook(acesso(conta), conta.getWebhookId());
            } catch (AsaasFalha f) {
                // Sem o hash do token, qualquer aviso que ainda chegue e recusado.
                log.warn("Aviso do Asaas nao foi removido ao desconectar: {}", f.getTipo());
            }
        }
        tx.executeWithoutResult(s -> {
            ContaRecebimento c = exigirEmUso();
            exigirSemPendencias(c, "Não dá para desconectar agora");
            c.desconectar();
            audit.sucesso(TipoEvento.ASAAS_CONTA_DESCONECTADA, user.userId(), user.tenantId(), "conta=" + c.getId());
        });
    }

    /**
     * Verificacao de rotina: a chave continua valida e os avisos continuam ligados? O Asaas desativa chave sem uso e pausa os
     * avisos depois de falhas seguidas.
     */
    void verificarRotina(Long contaId) {
        ContaRecebimento conta = contas.findById(contaId).orElseThrow();
        cuidarDosAvisos(contaId, null);
        if (conta.getWebhookId() == null) {
            asaas.conta(acesso(conta)); // sem avisos para consultar, esta chamada confere a chave
        }
        tx.executeWithoutResult(s -> contas.findById(contaId).ifPresent(c -> c.marcarVerificada(c.isWebhookPausado())));
    }

    /** Marca a conta e avisa uma unica vez. Ignora se a chave ja foi trocada enquanto a chamada antiga falhava. */
    void chaveRecusada(ContaRecebimento usada) {
        tx.executeWithoutResult(s -> contas.findById(usada.getId())
                .filter(c -> c.getSituacao() == SituacaoConta.CONECTADA && c.getChaveCifrada().equals(usada.getChaveCifrada()))
                .ifPresent(c -> {
                    c.marcarChaveRecusada();
                    notificacoes.avisar(Set.of(Papel.ADMIN), null, "O Asaas recusou a chave da conta",
                            "Nenhuma cobrança sai até você colar uma chave válida.", LINK);
                    audit.sucesso(TipoEvento.ASAAS_CHAVE_RECUSADA, null, c.getTenantId(), "conta=" + c.getId());
                }));
    }

    /** Cria os avisos se faltarem e religa se estiverem pausados. Falhar aqui nao desfaz a conexao: a verificacao periodica cobre. */
    private ContaRecebimento cuidarDosAvisos(Long contaId, String email) {
        ContaRecebimento conta = contas.findById(contaId).orElseThrow();
        if (!recebeAvisos()) {
            return conta;
        }
        Acesso acesso = acesso(conta);
        try {
            if (conta.getWebhookId() != null) {
                Webhook w = existente(acesso, conta.getWebhookId());
                if (w != null) {
                    boolean pausado = !w.funcionando() && !asaas.reativarWebhook(acesso, w.id()).funcionando();
                    return tx.execute(s -> {
                        ContaRecebimento c = contas.findById(contaId).orElseThrow();
                        if (pausado && !c.isWebhookPausado()) {
                            notificacoes.avisar(Set.of(Papel.ADMIN), null, "Os avisos do Asaas estão pausados",
                                    "Os pagamentos continuam sendo conferidos de tempos em tempos.", LINK);
                        }
                        c.marcarVerificada(pausado);
                        return c;
                    });
                }
            }
            String destino = email != null ? email : asaas.conta(acesso).email();
            if (destino == null) {
                return conta;
            }
            String token = "pp_" + Hashing.randomToken(32);
            // O token vale antes de existir no Asaas: o primeiro aviso pode chegar antes desta resposta.
            tx.executeWithoutResult(s -> contas.findById(contaId).orElseThrow().definirWebhook(null, Hashing.sha256Hex(token)));
            Webhook criado = asaas.criarWebhook(acesso, baseUrl + CAMINHO_AVISOS + conta.getCodigo(), token, destino);
            return tx.execute(s -> {
                ContaRecebimento c = contas.findById(contaId).orElseThrow();
                c.definirWebhook(criado.id(), Hashing.sha256Hex(token));
                return c;
            });
        } catch (AsaasFalha f) {
            if (f.getTipo() == AsaasFalha.Tipo.CHAVE_RECUSADA) {
                throw f;
            }
            log.warn("Avisos do Asaas nao configurados (conta {}): {}", contaId, f.getTipo());
            return contas.findById(contaId).orElseThrow();
        }
    }

    private Webhook existente(Acesso acesso, String id) {
        try {
            return asaas.webhook(acesso, id);
        } catch (AsaasFalha f) {
            if (f.getTipo() == AsaasFalha.Tipo.NAO_ENCONTRADA) {
                return null;
            }
            throw f;
        }
    }

    private void exigirDisponivel() {
        if (!cofre.disponivel()) {
            throw BusinessException.conflict("A cobrança pelo Asaas está desligada neste servidor (falta ASAAS_ENCRYPTION_KEY)");
        }
    }

    private ContaRecebimento exigirEmUso() {
        return contas.emUso().orElseThrow(() -> BusinessException.notFound("Nenhuma conta do Asaas conectada"));
    }

    private void exigirSemPendencias(ContaRecebimento conta, String inicio) {
        long n = cobrancas.countByContaIdAndStatusIn(conta.getId(), StatusCobranca.EM_ANDAMENTO);
        if (n > 0) {
            throw BusinessException.conflict(inicio + ": " + (n == 1 ? "há 1 cobrança em andamento" : "há " + n + " cobranças em andamento")
                    + " na conta atual. Espere terminar ou cancele antes");
        }
    }
}
