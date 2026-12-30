package com.jaasielsilva.parkingpro.atendimento;

import com.jaasielsilva.parkingpro.atendimento.canal.CanaisWhatsApp;
import com.jaasielsilva.parkingpro.tenant.TenantContext;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Outbox das mensagens de saida. {@link #enfileirar} roda dentro da transacao de quem gravou a mensagem; depois do commit,
 * {@link #acordar} dispara o envio. A entrega e "pelo menos uma vez": se a API cair entre o envio e a marcacao, a mensagem
 * e enviada de novo. Varias instancias podem rodar juntas: cada linha e reservada por uma so (UPDLOCK + READPAST).
 * O texto nunca vai para log.
 */
@Component
public class FilaEnvio {

    private static final Logger log = LoggerFactory.getLogger(FilaEnvio.class);
    private static final int LOTE = 8;
    /** Reserva de uma linha em envio; maior que os tempos limite do provedor. Vencida, outra instancia retoma. */
    private static final Duration RESERVA = Duration.ofMinutes(1);
    /** Espera antes de cada nova tentativa; esgotadas, a mensagem fica como FALHOU. */
    static final List<Duration> ESPERAS = List.of(Duration.ofSeconds(5), Duration.ofSeconds(30), Duration.ofMinutes(2),
            Duration.ofMinutes(10), Duration.ofMinutes(30));

    private record Item(long id, long tenantId, long mensagemId, String canal, String instancia, String telefone, int tentativas) {
    }

    private final JdbcTemplate jdbc;
    private final CanaisWhatsApp canais;
    private final boolean naPropriaThread;
    private final AtomicBoolean agendado = new AtomicBoolean();
    private final ExecutorService despachante = Executors.newSingleThreadExecutor(r -> new Thread(r, "envio-despachante"));
    private final ExecutorService envios = Executors.newFixedThreadPool(LOTE, r -> new Thread(r, "envio-whatsapp"));

    public FilaEnvio(JdbcTemplate jdbc, CanaisWhatsApp canais,
                     @Value("${app.atendimento.envio.na-propria-thread:false}") boolean naPropriaThread) {
        this.jdbc = jdbc;
        this.canais = canais;
        this.naPropriaThread = naPropriaThread;
    }

    /** Tira da fila e do historico os envios de uma conversa que vai ser apagada. */
    public void esquecer(long conversaId) {
        long tenant = TenantContext.currentOrNone();
        jdbc.update("DELETE FROM atendimento_envio WHERE tenant_id = ? AND mensagem_id IN "
                + "(SELECT id FROM atendimento_mensagem WHERE tenant_id = ? AND conversa_id = ?)", tenant, tenant, conversaId);
    }

    /** Grava o envio pendente. Chamar dentro da transacao que gravou a mensagem, com o tenant no TenantContext. */
    public void enfileirar(long mensagemId, String canal, String instancia, String telefone) {
        jdbc.update("INSERT INTO atendimento_envio (tenant_id, mensagem_id, canal, instancia, telefone, proximo_envio_em) "
                        + "VALUES (?, ?, ?, ?, ?, ?)",
                TenantContext.currentOrNone(), mensagemId, canal, instancia, telefone, utc(Instant.now()));
    }

    /** Envia o que houver sem segurar quem chamou. Chamar somente depois do commit. */
    public void acordar() {
        if (naPropriaThread) {
            processar(Instant.now());
        } else if (agendado.compareAndSet(false, true)) {
            despachante.execute(() -> {
                agendado.set(false);
                processar(Instant.now());
            });
        }
    }

    /** Varredura periodica: pega as novas tentativas e o que sobrou de uma instancia que caiu. */
    @Scheduled(fixedDelayString = "${app.atendimento.envio.varredura-ms:2000}",
            initialDelayString = "${app.atendimento.envio.varredura-ms:2000}")
    public void varrer() {
        acordar();
    }

    /** Envia tudo o que venceu ate {@code agora}. Devolve quantas tentativas foram feitas. */
    int processar(Instant agora) {
        int total = 0;
        try {
            List<Item> lote;
            while (!(lote = reservar(agora)).isEmpty()) {
                total += lote.size();
                if (naPropriaThread) {
                    lote.forEach(this::enviar);
                } else {
                    List<Callable<Object>> tarefas = lote.stream()
                            .<Callable<Object>>map(i -> () -> {
                                enviar(i);
                                return null;
                            }).toList();
                    envios.invokeAll(tarefas);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            log.warn("Falha ao processar a fila de envio: {}", e.getClass().getSimpleName());
        }
        return total;
    }

    /** Reserva ate LOTE linhas vencidas, no maximo a mais antiga de cada contato (mantem a ordem da conversa). */
    private List<Item> reservar(Instant agora) {
        return jdbc.query("SET NOCOUNT ON; WITH prox AS (SELECT TOP (" + LOTE + ") e.* FROM dbo.atendimento_envio e "
                        + "WITH (UPDLOCK, READPAST, ROWLOCK) WHERE e.status IN ('PENDENTE', 'ENVIANDO') AND e.proximo_envio_em <= ? "
                        + "AND NOT EXISTS (SELECT 1 FROM dbo.atendimento_envio a WHERE a.tenant_id = e.tenant_id "
                        + "AND a.telefone = e.telefone AND a.id < e.id AND a.status IN ('PENDENTE', 'ENVIANDO')) "
                        + "ORDER BY e.proximo_envio_em, e.id) "
                        + "UPDATE prox SET status = 'ENVIANDO', tentativas = tentativas + 1, proximo_envio_em = ? "
                        + "OUTPUT inserted.id, inserted.tenant_id, inserted.mensagem_id, inserted.canal, inserted.instancia, "
                        + "inserted.telefone, inserted.tentativas;",
                (rs, n) -> new Item(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getString(4), rs.getString(5),
                        rs.getString(6), rs.getInt(7)),
                utc(agora), utc(agora.plus(RESERVA)));
    }

    private void enviar(Item i) {
        try {
            String texto = jdbc.queryForObject("SELECT conteudo FROM atendimento_mensagem WHERE tenant_id = ? AND id = ?",
                    String.class, i.tenantId(), i.mensagemId());
            if (canais.enviarTexto(i.canal(), i.instancia(), i.telefone(), texto)) {
                jdbc.update("UPDATE atendimento_envio SET status = 'ENVIADO', enviado_em = ? WHERE id = ?", utc(Instant.now()), i.id());
            } else if (i.tentativas() <= ESPERAS.size()) {
                jdbc.update("UPDATE atendimento_envio SET status = 'PENDENTE', proximo_envio_em = ? WHERE id = ?",
                        utc(Instant.now().plus(ESPERAS.get(i.tentativas() - 1))), i.id());
            } else {
                jdbc.update("UPDATE atendimento_envio SET status = 'FALHOU' WHERE id = ?", i.id());
                log.warn("Mensagem nao entregue ao WhatsApp apos {} tentativas (tenant {})", i.tentativas(), i.tenantId());
            }
        } catch (RuntimeException e) {
            // A linha fica ENVIANDO e volta sozinha quando a reserva vencer.
            log.warn("Falha ao enviar item da fila: {}", e.getClass().getSimpleName());
        }
    }

    /** Colunas DATETIME2 guardam UTC sem fuso. */
    private static Timestamp utc(Instant i) {
        return Timestamp.valueOf(LocalDateTime.ofInstant(i, ZoneOffset.UTC));
    }

    @PreDestroy
    void encerrar() {
        despachante.shutdown();
        envios.shutdown();
    }
}
