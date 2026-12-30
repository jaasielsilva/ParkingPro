package com.jaasielsilva.parkingpro.relatorio;

import com.jaasielsilva.parkingpro.atendimento.ConversasDoCliente;
import com.jaasielsilva.parkingpro.audit.AuditService;
import com.jaasielsilva.parkingpro.audit.TipoEvento;
import com.jaasielsilva.parkingpro.cliente.Cliente;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.cliente.ClienteService;
import com.jaasielsilva.parkingpro.empresa.Empresa;
import com.jaasielsilva.parkingpro.empresa.EmpresaRepository;
import com.jaasielsilva.parkingpro.mensalidade.Mensalidade;
import com.jaasielsilva.parkingpro.mensalidade.MensalidadeRepository;
import com.jaasielsilva.parkingpro.pagamento.Pagamento;
import com.jaasielsilva.parkingpro.pagamento.PagamentoRepository;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.Documento;
import com.jaasielsilva.parkingpro.shared.Fuso;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Exportacoes para a contabilidade e para o titular dos dados. Levam documento completo, por isso toda saida e auditada. */
@Service
public class RelatorioService {

    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    public record Cobranca(String competencia, LocalDate vencimento, BigDecimal valor, String situacao) {
    }

    public record Entrada(LocalDate data, BigDecimal valor, String origem, String situacao, String observacao) {
    }

    /** Tudo que o sistema guarda sobre um mensalista (LGPD, art. 18: acesso e portabilidade). */
    public record DadosDoTitular(Instant geradoEm, String nome, String documento, String placa, String telefone, String email,
                                 String estacionamento, BigDecimal valorMensalidade, int diaVencimento, boolean ativo,
                                 List<Cobranca> cobrancas, List<Entrada> pagamentos,
                                 List<ConversasDoCliente.Conversado> conversas) {
    }

    private final MensalidadeRepository mensalidades;
    private final PagamentoRepository pagamentos;
    private final ClienteRepository clientes;
    private final ClienteService clienteService;
    private final EmpresaRepository empresas;
    private final ConversasDoCliente conversas;
    private final AuditService audit;

    public RelatorioService(MensalidadeRepository mensalidades, PagamentoRepository pagamentos, ClienteRepository clientes,
                            ClienteService clienteService, EmpresaRepository empresas, ConversasDoCliente conversas,
                            AuditService audit) {
        this.mensalidades = mensalidades;
        this.pagamentos = pagamentos;
        this.clientes = clientes;
        this.clienteService = clienteService;
        this.empresas = empresas;
        this.conversas = conversas;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public String cobrancasCsv(YearMonth mes, AuthPrincipal user) {
        Map<Long, Cliente> porId = clientesPorId();
        Map<Long, String> unidades = unidades();
        List<List<String>> linhas = new ArrayList<>();
        linhas.add(List.of("Cliente", "Documento", "Estacionamento", "Competencia", "Vencimento", "Valor", "Recebido", "Situacao"));
        Map<Long, BigDecimal> recebido = pagamentos.confirmadosDaCompetencia(mes.atDay(1)).stream()
                .collect(Collectors.toMap(Pagamento::getMensalidadeId, Pagamento::getValor));
        for (Mensalidade m : mensalidades.findByCompetenciaOrderByVencimentoAscIdAsc(mes.atDay(1))) {
            Cliente c = porId.get(m.getClienteId());
            linhas.add(List.of(c == null ? "" : c.getNome(), c == null ? "" : Documento.formatar(c.getDocumento()),
                    unidades.getOrDefault(m.getEmpresaId(), ""), mes.toString(), DIA.format(m.getVencimento()),
                    dinheiro(m.getValor()), recebido.containsKey(m.getId()) ? dinheiro(recebido.get(m.getId())) : "",
                    m.vencida(Fuso.hoje()) ? "VENCIDA" : m.getStatus().name()));
        }
        registrar(user, "cobrancas competencia=" + mes + " linhas=" + (linhas.size() - 1));
        return Csv.montar(linhas);
    }

    /** Entradas pela data do pagamento, no fuso do negocio. */
    @Transactional(readOnly = true)
    public String pagamentosCsv(YearMonth mes, AuthPrincipal user) {
        Map<Long, Cliente> porId = clientesPorId();
        Map<Long, String> unidades = unidades();
        List<List<String>> linhas = new ArrayList<>();
        linhas.add(List.of("Data", "Cliente", "Documento", "Estacionamento", "Valor", "Diferenca aceita", "Origem", "Situacao", "Observacao"));
        for (Pagamento p : pagamentos.findByPagoEmGreaterThanEqualAndPagoEmLessThanOrderByPagoEmAscIdAsc(
                Fuso.inicioDoMes(mes), Fuso.inicioDoMes(mes.plusMonths(1)))) {
            Cliente c = p.getClienteId() == null ? null : porId.get(p.getClienteId());
            linhas.add(List.of(DIA.format(dia(p)), c == null ? "" : c.getNome(), Documento.formatar(p.getDocumentoInformado()),
                    p.getEmpresaId() == null ? "" : unidades.getOrDefault(p.getEmpresaId(), ""), dinheiro(p.getValor()),
                    p.getAjuste() == null ? "" : dinheiro(p.getAjuste()), p.getOrigem().name(), p.getStatus().name(),
                    p.getObservacao() == null ? "" : p.getObservacao()));
        }
        registrar(user, "pagamentos mes=" + mes + " linhas=" + (linhas.size() - 1));
        return Csv.montar(linhas);
    }

    @Transactional(readOnly = true)
    public DadosDoTitular dadosDoTitular(Long clienteId, AuthPrincipal user) {
        Cliente c = clienteService.exigir(clienteId);
        registrar(user, "titular cliente=" + clienteId);
        return new DadosDoTitular(Instant.now(), c.getNome(), Documento.formatar(c.getDocumento()), c.getPlaca(),
                c.getTelefone(), c.getEmail(), unidades().get(c.getEmpresaId()), c.getValorMensalidade(),
                c.getDiaVencimento(), c.isAtivo(),
                mensalidades.findByClienteIdOrderByCompetenciaDesc(clienteId).stream()
                        .map(m -> new Cobranca(YearMonth.from(m.getCompetencia()).toString(), m.getVencimento(), m.getValor(),
                                m.getStatus().name())).toList(),
                pagamentos.findByClienteIdOrderByPagoEmDescIdDesc(clienteId).stream()
                        .map(p -> new Entrada(dia(p), p.getValor(), p.getOrigem().name(), p.getStatus().name(), p.getObservacao()))
                        .toList(),
                conversas.exportar(clienteId, c.getTelefone()));
    }

    private Map<Long, Cliente> clientesPorId() {
        return clientes.findAll().stream().collect(Collectors.toMap(Cliente::getId, Function.identity()));
    }

    private Map<Long, String> unidades() {
        return empresas.findAllByOrderByNomeAsc().stream().collect(Collectors.toMap(Empresa::getId, Empresa::getNome));
    }

    private static LocalDate dia(Pagamento p) {
        return LocalDate.ofInstant(p.getPagoEm(), Fuso.BR);
    }

    private static String dinheiro(BigDecimal v) {
        return v.setScale(2).toPlainString().replace('.', ',');
    }

    private void registrar(AuthPrincipal user, String detalhe) {
        audit.sucesso(TipoEvento.DADOS_EXPORTADOS, user.userId(), user.tenantId(), detalhe);
    }
}
