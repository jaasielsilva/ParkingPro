package com.jaasielsilva.parkingpro.dashboard;

import com.jaasielsilva.parkingpro.empresa.Empresa;
import com.jaasielsilva.parkingpro.empresa.EmpresaRepository;
import com.jaasielsilva.parkingpro.mensalidade.MensalidadeRepository;
import com.jaasielsilva.parkingpro.mensalidade.MensalidadeService;
import com.jaasielsilva.parkingpro.pagamento.Pagamento;
import com.jaasielsilva.parkingpro.pagamento.PagamentoRepository;
import com.jaasielsilva.parkingpro.pagamento.StatusPagamento;
import com.jaasielsilva.parkingpro.cliente.Cliente;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.shared.Fuso;
import com.jaasielsilva.parkingpro.vaga.StatusVaga;
import com.jaasielsilva.parkingpro.vaga.VagaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Numeros do painel inicial. Todas as consultas passam pelo filtro de tenant do Hibernate. */
@Service
public class DashboardService {

    private static final int DIAS_NO_GRAFICO = 7;

    public record Vagas(long total, long ocupadas, long livres, long reservadas, int ocupacaoPercentual) {
    }

    public record Recebido(BigDecimal valor, BigDecimal mesAnterior, Double variacaoPercentual) {
    }

    public record ReconciliacaoHoje(long baixadosHoje, BigDecimal valorBaixadoHoje, long aguardandoConferencia) {
    }

    public record UltimoPagamento(Long id, Instant pagoEm, String clienteNome, BigDecimal valor, StatusPagamento status) {
    }

    public record PontoDia(LocalDate dia, BigDecimal recebido, BigDecimal pendente) {
    }

    public record ResumoEmpresa(Long empresaId, String nome, BigDecimal recebido, int percentual) {
    }

    /** Os campos financeiros vem nulos (ou vazios) para quem nao e ADMIN nem FINANCEIRO. */
    public record Dashboard(String mes, Vagas vagas, MensalidadeService.Resumo cobrancas, Recebido recebido, ReconciliacaoHoje reconciliacao,
                            List<UltimoPagamento> ultimosPagamentos, List<PontoDia> recebimentoDiario,
                            List<ResumoEmpresa> porEmpresa) {
    }

    private final VagaRepository vagas;
    private final PagamentoRepository pagamentos;
    private final MensalidadeRepository mensalidades;
    private final EmpresaRepository empresas;
    private final ClienteRepository clientes;
    private final MensalidadeService mensalidadeService;

    public DashboardService(VagaRepository vagas, PagamentoRepository pagamentos, MensalidadeRepository mensalidades,
                            EmpresaRepository empresas, ClienteRepository clientes, MensalidadeService mensalidadeService) {
        this.vagas = vagas;
        this.pagamentos = pagamentos;
        this.mensalidades = mensalidades;
        this.empresas = empresas;
        this.clientes = clientes;
        this.mensalidadeService = mensalidadeService;
    }

    @Transactional(readOnly = true)
    public Dashboard montar(YearMonth mes, boolean comValores) {
        if (!comValores) {
            return new Dashboard(mes.toString(), resumoVagas(), null, null, null, List.of(), List.of(), List.of());
        }
        Instant ini = Fuso.inicioDoMes(mes);
        Instant fim = Fuso.inicioDoMes(mes.plusMonths(1));
        BigDecimal recebido = pagamentos.somaConfirmados(ini, fim);
        BigDecimal anterior = pagamentos.somaConfirmados(Fuso.inicioDoMes(mes.minusMonths(1)), ini);
        Double variacao = anterior.signum() == 0 ? null
                : recebido.subtract(anterior).multiply(BigDecimal.valueOf(100))
                .divide(anterior, 1, RoundingMode.HALF_UP).doubleValue();

        LocalDate hoje = Fuso.hoje();
        Instant hojeIni = Fuso.inicioDoDia(hoje);
        Instant hojeFim = Fuso.inicioDoDia(hoje.plusDays(1));

        return new Dashboard(mes.toString(), resumoVagas(), mensalidadeService.resumo(mes), new Recebido(recebido, anterior, variacao),
                new ReconciliacaoHoje(pagamentos.contarConfirmados(hojeIni, hojeFim),
                        pagamentos.somaConfirmados(hojeIni, hojeFim),
                        pagamentos.countByStatus(StatusPagamento.EM_CONFERENCIA)),
                ultimos(), grafico(mes), porEmpresa(ini, fim, recebido));
    }

    private Vagas resumoVagas() {
        Map<StatusVaga, Long> por = new EnumMap<>(StatusVaga.class);
        for (Object[] l : vagas.contarPorStatus(null)) {
            por.put((StatusVaga) l[0], (Long) l[1]);
        }
        long livres = por.getOrDefault(StatusVaga.LIVRE, 0L);
        long ocupadas = por.getOrDefault(StatusVaga.OCUPADA, 0L);
        long reservadas = por.getOrDefault(StatusVaga.RESERVADA, 0L);
        long total = livres + ocupadas + reservadas;
        int pct = total == 0 ? 0 : (int) Math.round(ocupadas * 100.0 / total);
        return new Vagas(total, ocupadas, livres, reservadas, pct);
    }

    private List<UltimoPagamento> ultimos() {
        List<Pagamento> ultimos = pagamentos.findTop4ByStatusOrderByPagoEmDescIdDesc(StatusPagamento.CONFIRMADO);
        Map<Long, Cliente> porId = clientes.findByIdIn(ultimos.stream().map(Pagamento::getClienteId).filter(Objects::nonNull)
                .distinct().toList()).stream().collect(Collectors.toMap(Cliente::getId, Function.identity()));
        return ultimos.stream().map(p -> new UltimoPagamento(p.getId(), p.getPagoEm(),
                p.getClienteId() == null || porId.get(p.getClienteId()) == null ? "-" : porId.get(p.getClienteId()).getNome(),
                p.getValor(), p.getStatus())).toList();
    }

    /** Ultimos 7 dias do mes (ate hoje, se for o mes corrente): recebido no dia x mensalidades abertas vencendo no dia. */
    private List<PontoDia> grafico(YearMonth mes) {
        LocalDate hoje = Fuso.hoje();
        LocalDate ultimo = YearMonth.from(hoje).equals(mes) ? hoje : mes.atEndOfMonth();
        LocalDate primeiro = ultimo.minusDays(DIAS_NO_GRAFICO - 1L);
        if (primeiro.isBefore(mes.atDay(1))) {
            primeiro = mes.atDay(1);
        }
        Map<LocalDate, BigDecimal> recebido = new HashMap<>();
        for (Object[] l : pagamentos.confirmadosNoPeriodo(Fuso.inicioDoDia(primeiro), Fuso.inicioDoDia(ultimo.plusDays(1)))) {
            LocalDate dia = ((Instant) l[0]).atZone(Fuso.BR).toLocalDate();
            recebido.merge(dia, (BigDecimal) l[1], BigDecimal::add);
        }
        Map<LocalDate, BigDecimal> pendente = new HashMap<>();
        for (Object[] l : mensalidades.abertasPorVencimento(primeiro, ultimo.plusDays(1))) {
            pendente.merge((LocalDate) l[0], (BigDecimal) l[1], BigDecimal::add);
        }
        List<PontoDia> pontos = new ArrayList<>();
        for (LocalDate d = primeiro; !d.isAfter(ultimo); d = d.plusDays(1)) {
            pontos.add(new PontoDia(d, recebido.getOrDefault(d, BigDecimal.ZERO), pendente.getOrDefault(d, BigDecimal.ZERO)));
        }
        return pontos;
    }

    private List<ResumoEmpresa> porEmpresa(Instant ini, Instant fim, BigDecimal total) {
        Map<Long, BigDecimal> soma = new HashMap<>();
        for (Object[] l : pagamentos.somaPorEmpresa(ini, fim)) {
            if (l[0] != null) {
                soma.put((Long) l[0], (BigDecimal) l[1]);
            }
        }
        List<ResumoEmpresa> lista = new ArrayList<>();
        for (Empresa e : empresas.findAllByOrderByNomeAsc()) {
            BigDecimal v = soma.getOrDefault(e.getId(), BigDecimal.ZERO);
            if (e.isExcluido() && v.signum() == 0) {
                continue; // excluido so aparece nos meses em que recebeu: o dinheiro ja esta no total
            }
            int pct = total.signum() == 0 ? 0 : v.multiply(BigDecimal.valueOf(100)).divide(total, 0, RoundingMode.HALF_UP).intValue();
            lista.add(new ResumoEmpresa(e.getId(), e.getNome(), v, pct));
        }
        lista.sort((a, b) -> b.recebido().compareTo(a.recebido()));
        return lista;
    }
}
