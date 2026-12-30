package com.jaasielsilva.parkingpro.cobranca;

import com.jaasielsilva.parkingpro.cliente.Cliente;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.cobranca.asaas.Ambiente;
import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasClient;
import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasClient.Acesso;
import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasClient.Dados;
import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasClient.NovaCobranca;
import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasFalha;
import com.jaasielsilva.parkingpro.cobranca.asaas.AsaasFalha.Tipo;
import com.jaasielsilva.parkingpro.empresa.Empresa;
import com.jaasielsilva.parkingpro.empresa.EmpresaRepository;
import com.jaasielsilva.parkingpro.mensalidade.Mensalidade;
import com.jaasielsilva.parkingpro.mensalidade.MensalidadeRepository;
import com.jaasielsilva.parkingpro.shared.Documento;
import com.jaasielsilva.parkingpro.shared.Fuso;
import com.jaasielsilva.parkingpro.tenant.TenantContext;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Conversa com o Asaas em segundo plano: trata os avisos recebidos, cria e encerra cobrancas e confere de tempos em tempos o que
 * esta em andamento (rede de seguranca para aviso perdido). As filas estao no banco; cada item e reservado num UPDATE com
 * READPAST, um por vez, entao duas instancias nao pegam o mesmo. Se a API cair no meio, a reserva vence e o item volta.
 */
@Component
public class CobrancaWorker {

    private static final Logger log = LoggerFactory.getLogger(CobrancaWorker.class);
    private static final int MAXIMO_POR_RODADA = 200;
    private static final int CONFERENCIAS_POR_RODADA = 50;
    private static final int TENTATIVAS_AVISO = 10;
    /** O DATETIME2(3) arredonda para cima: sem folga, o item recem-gravado fica no futuro e perde a rodada que o proprio aviso acordou. */
    private static final String AGORA = "DATEADD(SECOND, 1, SYSUTCDATETIME())";
    static final List<Duration> ESPERAS = List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(30),
            Duration.ofHours(2), Duration.ofHours(6));

    private record Item(long id, long tenantId, int tentativas) {
    }

    private record Aviso(long id, long tenantId, int tentativas, long contaId, String tipo, String asaasId, String referencia) {
    }

    // Nao use SET NOCOUNT ON nestas consultas: sem parametros, ele ficaria valendo na conexao devolvida ao pool.
    private static final RowMapper<Item> ITEM = (rs, i) -> new Item(rs.getLong(1), rs.getLong(2), rs.getInt(3));

    private final JdbcTemplate jdbc;
    private final CobrancaRepository cobrancas;
    private final ContaRecebimentoRepository contas;
    private final ContaRecebimentoClienteRepository clientesNaConta;
    private final ClienteRepository clientes;
    private final MensalidadeRepository mensalidades;
    private final EmpresaRepository empresas;
    private final ContaRecebimentoService contaService;
    private final SincronizadorCobranca sincronizador;
    private final AsaasClient asaas;
    private final TransactionTemplate tx;
    private final boolean automatico;
    private final AtomicBoolean agendado = new AtomicBoolean();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> new Thread(r, "asaas-worker"));

    public CobrancaWorker(JdbcTemplate jdbc, CobrancaRepository cobrancas, ContaRecebimentoRepository contas,
                          ContaRecebimentoClienteRepository clientesNaConta, ClienteRepository clientes,
                          MensalidadeRepository mensalidades, EmpresaRepository empresas, ContaRecebimentoService contaService,
                          SincronizadorCobranca sincronizador, AsaasClient asaas, PlatformTransactionManager tm,
                          @Value("${app.asaas.worker-automatico:true}") boolean automatico) {
        this.jdbc = jdbc;
        this.cobrancas = cobrancas;
        this.contas = contas;
        this.clientesNaConta = clientesNaConta;
        this.clientes = clientes;
        this.mensalidades = mensalidades;
        this.empresas = empresas;
        this.contaService = contaService;
        this.sincronizador = sincronizador;
        this.asaas = asaas;
        this.tx = new TransactionTemplate(tm);
        this.automatico = automatico;
    }

    /** Adianta a proxima rodada, sem segurar quem chamou. Chamar depois do commit. */
    @Scheduled(fixedDelayString = "${app.asaas.varredura-ms:15000}", initialDelayString = "${app.asaas.varredura-ms:15000}")
    public void acordar() {
        if (automatico && contaService.disponivel() && agendado.compareAndSet(false, true)) {
            executor.execute(() -> {
                agendado.set(false);
                rodar();
            });
        }
    }

    /** Uma rodada completa. O Asaas fora do ar interrompe a rodada: insistir item por item so faria fila. */
    void rodar() {
        try {
            if (tratarAvisos() && tratarFila() && conferirCobrancas()) {
                conferirContas();
            }
        } catch (RuntimeException e) {
            log.error("Falha na rodada de cobrancas do Asaas", e);
        }
    }

    // ---------- avisos (webhook) ----------

    private boolean tratarAvisos() {
        for (int i = 0; i < MAXIMO_POR_RODADA; i++) {
            List<Aviso> um = jdbc.query("WITH prox AS (SELECT TOP (1) e.* FROM dbo.cobranca_evento e WITH (UPDLOCK, READPAST, ROWLOCK) "
                            + "WHERE e.situacao = 'PENDENTE' AND e.proxima_tentativa_em <= " + AGORA + " AND EXISTS (SELECT 1 "
                            + "FROM dbo.conta_recebimento k WHERE k.id = e.conta_id AND k.situacao = 'CONECTADA') ORDER BY e.id) "
                            + "UPDATE prox SET tentativas = tentativas + 1, proxima_tentativa_em = DATEADD(MINUTE, 5, SYSUTCDATETIME()) "
                            + "OUTPUT inserted.id, inserted.tenant_id, inserted.tentativas, inserted.conta_id, inserted.tipo, "
                            + "inserted.asaas_id, inserted.referencia;",
                    (rs, n) -> new Aviso(rs.getLong(1), rs.getLong(2), rs.getInt(3), rs.getLong(4), rs.getString(5),
                            rs.getString(6), rs.getString(7)));
            if (um.isEmpty()) {
                return true;
            }
            if (!noTenant(um.get(0).tenantId(), () -> tratar(um.get(0)))) {
                return false;
            }
        }
        return true;
    }

    private boolean tratar(Aviso a) {
        Cobranca c = cobrancas.findByContaIdAndAsaasId(a.contaId(), a.asaasId())
                .or(() -> a.referencia() == null ? java.util.Optional.empty()
                        : cobrancas.findByContaIdAndReferencia(a.contaId(), a.referencia())).orElse(null);
        if (c == null) {
            concluir(a, "IGNORADO"); // cobranca criada direto no Asaas
            return true;
        }
        try {
            sincronizador.sincronizar(c.getId(), a.tipo());
            concluir(a, "PROCESSADO");
            return true;
        } catch (AsaasFalha f) {
            return adiar(a, f, c.getContaId());
        } catch (RuntimeException e) {
            // Baixa simultanea ou outro conflito: a proxima tentativa consulta tudo de novo.
            log.warn("Aviso {} do Asaas adiado: {}", a.id(), e.getClass().getSimpleName());
            return adiar(a, null, c.getContaId());
        }
    }

    private boolean adiar(Aviso a, AsaasFalha f, Long contaId) {
        boolean indisponivel = f != null && (f.getTipo() == Tipo.INDISPONIVEL || f.getTipo() == Tipo.CHAVE_RECUSADA);
        if (!indisponivel && a.tentativas() >= TENTATIVAS_AVISO) {
            log.error("Aviso {} do Asaas desistiu apos {} tentativas; a conferencia periodica continua", a.id(), a.tentativas());
            concluir(a, "FALHOU");
        } else {
            jdbc.update("UPDATE dbo.cobranca_evento SET proxima_tentativa_em = DATEADD(SECOND, ?, SYSUTCDATETIME()) WHERE id = ?",
                    espera(a.tentativas()).toSeconds(), a.id());
        }
        return f == null || reagir(f, contaId);
    }

    private void concluir(Aviso a, String situacao) {
        jdbc.update("UPDATE dbo.cobranca_evento SET situacao = ?, processado_em = SYSUTCDATETIME() WHERE id = ?", situacao, a.id());
    }

    // ---------- fila: criar e encerrar ----------

    private boolean tratarFila() {
        for (int i = 0; i < MAXIMO_POR_RODADA; i++) {
            List<Item> um = jdbc.query("WITH prox AS (SELECT TOP (1) c.* FROM dbo.cobranca c WITH (UPDLOCK, READPAST, ROWLOCK) "
                    + "WHERE c.status IN ('PENDENTE', 'ENCERRANDO') AND c.proxima_tentativa_em <= " + AGORA + " AND EXISTS (SELECT 1 "
                    + "FROM dbo.conta_recebimento k WHERE k.id = c.conta_id AND k.situacao = 'CONECTADA') ORDER BY c.proxima_tentativa_em, c.id) "
                    + "UPDATE prox SET tentativas = tentativas + 1, proxima_tentativa_em = DATEADD(MINUTE, 5, SYSUTCDATETIME()) "
                    + "OUTPUT inserted.id, inserted.tenant_id, inserted.tentativas;", ITEM);
            if (um.isEmpty()) {
                return true;
            }
            if (!noTenant(um.get(0).tenantId(), () -> tratar(um.get(0)))) {
                return false;
            }
        }
        return true;
    }

    private boolean tratar(Item i) {
        Cobranca c = cobrancas.findById(i.id()).orElseThrow();
        ContaRecebimento conta = contas.findById(c.getContaId()).orElseThrow();
        try {
            if (c.getStatus() == StatusCobranca.PENDENTE) {
                emitir(c, conta);
            } else if (c.getStatus() == StatusCobranca.ENCERRANDO) {
                encerrar(c, conta);
            }
            return true;
        } catch (AsaasFalha f) {
            if (f.getTipo() == Tipo.INDISPONIVEL || f.getTipo() == Tipo.CHAVE_RECUSADA) {
                adiar(i, f.getMessage());
            } else {
                recusada(i, c, f);
            }
            return reagir(f, conta.getId());
        } catch (RuntimeException e) {
            log.error("Falha na cobranca {}", i.id(), e);
            adiar(i, "Falha interna; vamos tentar de novo");
            return true;
        }
    }

    /** Procura pela referencia antes de criar: se uma tentativa anterior ficou sem resposta, a cobranca pode ja existir. */
    private void emitir(Cobranca c, ContaRecebimento conta) {
        Acesso acesso = contaService.acesso(conta);
        LocalDate vencimento = c.getVencimento().isBefore(Fuso.hoje()) ? Fuso.hoje() : c.getVencimento();
        Dados d = asaas.cobrancaPorReferencia(acesso, c.getReferencia()).orElseGet(() -> asaas.criarCobranca(acesso,
                new NovaCobranca(cliente(c, conta, acesso), c.getValor(), vencimento, descricao(c), c.getReferencia(),
                        conta.getMultaPercentual(), conta.getJurosPercentual())));
        tx.executeWithoutResult(s -> {
            Cobranca atual = cobrancas.findById(c.getId()).orElseThrow();
            atual.vencerEm(vencimento);
            if (atual.getStatus() == StatusCobranca.CANCELADA) {
                // Encerrada enquanto era criada: agora existe no Asaas e precisa sair de la.
                atual.reencerrar();
            }
            cobrancas.flush(); // gravar muda a versao: o aplicar precisa receber a versao ja gravada
            if (!sincronizador.aplicar(atual.getId(), atual.getVersao(), d, null)) {
                throw new IllegalStateException("Cobranca mudou durante a emissao");
            }
        });
    }

    /** Numero do cliente na conta do Asaas. No ambiente de testes vao nome e CPF ficticios: dado real nao sai para teste. */
    private String cliente(Cobranca c, ContaRecebimento conta, Acesso acesso) {
        var conhecido = clientesNaConta.findByContaIdAndClienteId(conta.getId(), c.getClienteId());
        if (conhecido.isPresent()) {
            return conhecido.get().getAsaasId();
        }
        Cliente cliente = clientes.findById(c.getClienteId()).orElseThrow();
        boolean teste = conta.getAmbiente() == Ambiente.SANDBOX;
        String id = asaas.cliente(acesso, conta.getCodigo() + "-" + cliente.getId(),
                teste ? "Cliente de teste " + cliente.getId() : cliente.getNome(),
                teste ? Documento.cpfFicticio(100_000_000L + cliente.getId()) : cliente.getDocumento());
        try {
            clientesNaConta.save(new ContaRecebimentoCliente(conta.getId(), cliente.getId(), id));
        } catch (DataIntegrityViolationException jaGravado) {
            log.debug("Cliente ja vinculado a conta de recebimento");
        }
        return id;
    }

    private String descricao(Cobranca c) {
        Mensalidade m = mensalidades.findById(c.getMensalidadeId()).orElseThrow();
        String unidade = empresas.findById(m.getEmpresaId()).map(Empresa::getNome).orElse("Estacionamento");
        return "Mensalidade " + m.getCompetencia().format(DateTimeFormatter.ofPattern("MM/yyyy")) + " - " + unidade;
    }

    private void encerrar(Cobranca c, ContaRecebimento conta) {
        Acesso acesso = contaService.acesso(conta);
        String id = c.getAsaasId() != null ? c.getAsaasId()
                : asaas.cobrancaPorReferencia(acesso, c.getReferencia()).map(Dados::id).orElse(null);
        if (id != null) {
            if (c.getEncerrarComo() == Cobranca.Encerramento.DINHEIRO) {
                Mensalidade m = mensalidades.findById(c.getMensalidadeId()).orElseThrow();
                LocalDate dia = m.getPagoEm() == null ? Fuso.hoje() : LocalDate.ofInstant(m.getPagoEm(), Fuso.BR);
                BigDecimal valor = c.getValor();
                asaas.receberEmDinheiro(acesso, id, dia, valor);
            } else {
                asaas.excluir(acesso, id);
            }
        }
        tx.executeWithoutResult(s -> cobrancas.findById(c.getId()).filter(x -> x.getStatus() == StatusCobranca.ENCERRANDO)
                .ifPresent(x -> x.concluirEncerramento(id != null)));
    }

    /** O Asaas disse nao. Ao criar, alguem precisa corrigir. Ao encerrar, quase sempre e porque o cliente ja pagou: consulta. */
    private void recusada(Item i, Cobranca c, AsaasFalha f) {
        if (c.getStatus() == StatusCobranca.PENDENTE) {
            tx.executeWithoutResult(s -> {
                cobrancas.findById(c.getId()).filter(x -> x.getStatus() == StatusCobranca.PENDENTE).ifPresent(x -> x.recusar(f.getMessage()));
                // O cadastro no Asaas pode ter sido apagado la: a proxima tentativa procura de novo.
                clientesNaConta.findByContaIdAndClienteId(c.getContaId(), c.getClienteId()).ifPresent(clientesNaConta::delete);
            });
            return;
        }
        adiar(i, f.getMessage());
        if (c.getAsaasId() != null) {
            sincronizador.sincronizar(c.getId(), null);
        }
    }

    private void adiar(Item i, String erro) {
        tx.executeWithoutResult(s -> cobrancas.findById(i.id()).ifPresent(c -> c.adiar(erro, Instant.now().plus(espera(i.tentativas())))));
    }

    // ---------- conferencia periodica ----------

    /** Com avisos funcionando, a cada 6 horas; sem eles, a cada 5 minutos. As recebidas, uma vez por dia (estorno, contestacao). */
    private boolean conferirCobrancas() {
        List<Item> devidas = jdbc.query("SELECT TOP (" + CONFERENCIAS_POR_RODADA + ") c.id, c.tenant_id, 0 FROM dbo.cobranca c "
                + "JOIN dbo.conta_recebimento k ON k.id = c.conta_id AND k.situacao = 'CONECTADA' WHERE c.asaas_id IS NOT NULL AND ("
                + "(c.status IN ('ABERTA', 'A_LIBERAR', 'ESTORNANDO', 'CONTESTADA') AND c.sincronizada_em < DATEADD(MINUTE, "
                + "CASE WHEN k.webhook_id IS NULL OR k.webhook_pausado = 1 THEN -5 ELSE -360 END, SYSUTCDATETIME())) "
                + "OR (c.status = 'RECEBIDA' AND c.criado_em > DATEADD(DAY, -120, SYSUTCDATETIME()) "
                + "AND c.sincronizada_em < DATEADD(DAY, -1, SYSUTCDATETIME()))) ORDER BY c.sincronizada_em", ITEM);
        for (Item i : devidas) {
            if (!noTenant(i.tenantId(), () -> conferir(i))) {
                return false;
            }
        }
        return true;
    }

    private boolean conferir(Item i) {
        try {
            sincronizador.sincronizar(i.id(), null);
            return true;
        } catch (AsaasFalha f) {
            return reagir(f, cobrancas.findById(i.id()).orElseThrow().getContaId());
        } catch (RuntimeException e) {
            log.warn("Conferencia da cobranca {} adiada: {}", i.id(), e.getClass().getSimpleName());
            return true;
        }
    }

    private void conferirContas() {
        for (Item i : jdbc.query("SELECT id, tenant_id, 0 FROM dbo.conta_recebimento WHERE situacao = 'CONECTADA' "
                + "AND (verificada_em IS NULL OR verificada_em < DATEADD(HOUR, -1, SYSUTCDATETIME()))", ITEM)) {
            noTenant(i.tenantId(), () -> {
                try {
                    contaService.verificarRotina(i.id());
                    return true;
                } catch (AsaasFalha f) {
                    return reagir(f, i.id());
                }
            });
        }
    }

    /** Avisos ja tratados nao servem mais: o Asaas guarda os seus por 14 dias e nao reenvia os antigos. */
    @Scheduled(cron = "0 40 3 * * *")
    public void limparAvisosAntigos() {
        jdbc.update("DELETE FROM dbo.cobranca_evento WHERE situacao <> 'PENDENTE' AND recebido_em < DATEADD(DAY, -90, SYSUTCDATETIME())");
    }

    // ---------- apoio ----------

    /** Falso = parar a rodada. */
    private boolean reagir(AsaasFalha f, Long contaId) {
        if (f.getTipo() == Tipo.CHAVE_RECUSADA) {
            contas.findById(contaId).ifPresent(contaService::chaveRecusada);
        }
        return f.getTipo() != Tipo.INDISPONIVEL;
    }

    private static Duration espera(int tentativas) {
        return ESPERAS.get(Math.min(Math.max(tentativas, 1), ESPERAS.size()) - 1);
    }

    private boolean noTenant(long tenantId, java.util.function.BooleanSupplier trabalho) {
        TenantContext.set(tenantId);
        try {
            return trabalho.getAsBoolean();
        } catch (RuntimeException e) {
            log.error("Falha ao tratar item do Asaas (tenant {})", tenantId, e);
            return true;
        } finally {
            TenantContext.clear();
        }
    }

    @PreDestroy
    void encerrarExecutor() {
        executor.shutdown();
    }
}
