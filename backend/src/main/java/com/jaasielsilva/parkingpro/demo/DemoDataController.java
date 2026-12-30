package com.jaasielsilva.parkingpro.demo;

import com.jaasielsilva.parkingpro.audit.AuditService;
import com.jaasielsilva.parkingpro.audit.TipoEvento;
import com.jaasielsilva.parkingpro.cliente.Cliente;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.empresa.Empresa;
import com.jaasielsilva.parkingpro.empresa.EmpresaRepository;
import com.jaasielsilva.parkingpro.mensalidade.Mensalidade;
import com.jaasielsilva.parkingpro.mensalidade.MensalidadeRepository;
import com.jaasielsilva.parkingpro.pagamento.OrigemPagamento;
import com.jaasielsilva.parkingpro.pagamento.Pagamento;
import com.jaasielsilva.parkingpro.pagamento.PagamentoRepository;
import com.jaasielsilva.parkingpro.pagamento.StatusPagamento;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import com.jaasielsilva.parkingpro.shared.Documento;
import com.jaasielsilva.parkingpro.shared.Fuso;
import com.jaasielsilva.parkingpro.vaga.StatusVaga;
import com.jaasielsilva.parkingpro.vaga.Vaga;
import com.jaasielsilva.parkingpro.vaga.VagaRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Popula o tenant do administrador com dados de demonstracao (3 estacionamentos, 200 vagas, mensalistas, pagamentos).
 * Desligado por padrao (APP_DEMO_ENABLED=false): so para apresentar o produto. Rota sob /admin => so ADMIN.
 */
@RestController
@RequestMapping("/api/v1/admin/demo")
@ConditionalOnProperty(name = "app.demo.enabled", havingValue = "true")
public class DemoDataController {

    private static final String[] NOMES = {"Maria Silva", "Joao Souza", "Ana Oliveira", "Carlos Ferreira", "Paula Lima",
            "Rafael Costa", "Juliana Alves", "Pedro Santos", "Fernanda Rocha", "Lucas Martins", "Camila Ribeiro",
            "Bruno Carvalho", "Aline Gomes", "Diego Barbosa", "Larissa Pinto", "Thiago Araujo", "Patricia Dias",
            "Gustavo Moura", "Renata Teixeira", "Felipe Cardoso", "Sabrina Nunes", "Vinicius Lopes", "Tatiana Melo",
            "Eduardo Freitas"};

    /** nome da empresa, vagas, ocupadas, valor da mensalidade. Soma: 200 vagas, 156 ocupadas. */
    private record Perfil(String nome, int vagas, int ocupadas, BigDecimal mensalidade) {
    }

    private static final List<Perfil> PERFIS = List.of(
            new Perfil("Estacionamento Centro", 80, 62, new BigDecimal("150.00")),
            new Perfil("Estacionamento Shopping", 70, 55, new BigDecimal("180.00")),
            new Perfil("Estacionamento Aeroporto", 50, 39, new BigDecimal("250.00")));

    private final EmpresaRepository empresas;
    private final ClienteRepository clientes;
    private final VagaRepository vagas;
    private final MensalidadeRepository mensalidades;
    private final PagamentoRepository pagamentos;
    private final AuditService audit;

    public DemoDataController(EmpresaRepository empresas, ClienteRepository clientes, VagaRepository vagas,
                              MensalidadeRepository mensalidades, PagamentoRepository pagamentos, AuditService audit) {
        this.empresas = empresas;
        this.clientes = clientes;
        this.vagas = vagas;
        this.mensalidades = mensalidades;
        this.pagamentos = pagamentos;
        this.audit = audit;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public Map<String, Object> popular(@AuthenticationPrincipal AuthPrincipal user) {
        if (!empresas.findAllByOrderByNomeAsc().isEmpty()) {
            throw BusinessException.conflict("Esta conta ja possui dados; a demonstracao so popula contas vazias");
        }
        LocalDate hoje = Fuso.hoje();
        YearMonth mes = YearMonth.from(hoje);
        int seq = 0;
        int totalClientes = 0;
        for (Perfil perfil : PERFIS) {
            Empresa empresa = empresas.save(new Empresa(perfil.nome(), null));
            List<Vaga> novas = new ArrayList<>();
            for (int i = 1; i <= perfil.vagas(); i++) {
                Vaga v = new Vaga(empresa.getId(), String.format("V%03d", i));
                if (i <= perfil.ocupadas()) {
                    v.definir(StatusVaga.OCUPADA, null);
                }
                novas.add(v);
            }
            vagas.saveAll(novas);
            for (int i = 0; i < 8; i++, seq++) {
                String documento = Documento.cpfFicticio(100_000_000L + seq * 7_919L);
                Cliente c = clientes.save(new Cliente(empresa.getId(), NOMES[seq % NOMES.length], documento,
                        String.format("DEM%d%02d%d", seq % 10, seq, (seq * 3) % 10), null, perfil.mensalidade(),
                        1 + (seq % 28)));
                totalClientes++;
                Mensalidade m = mensalidades.save(new Mensalidade(empresa.getId(), c.getId(), mes.atDay(1),
                        c.getValorMensalidade(), mes.atDay(Math.min(c.getDiaVencimento(), 28))));
                vagas.save(novas.get(i).comCliente(c.getId()));
                if (i < 6) { // 6 de 8 pagaram, em dias recentes
                    Instant pagoEm = Fuso.inicioDoDia(hoje.minusDays(seq % 5)).plusSeconds(36_000L + seq * 600L);
                    m.baixar(pagoEm);
                    Pagamento p = new Pagamento(m.getValor(), pagoEm, OrigemPagamento.MANUAL, StatusPagamento.CONFIRMADO,
                            documento, null, user.userId());
                    p.vincular(empresa.getId(), c.getId(), m.getId());
                    pagamentos.save(p);
                }
            }
        }
        // Dois pagamentos de planilha que nao bateram: aparecem em "aguardando conferencia".
        pagamentos.save(new Pagamento(new BigDecimal("150.00"), Fuso.inicioDoDia(hoje), OrigemPagamento.PLANILHA,
                StatusPagamento.EM_CONFERENCIA, Documento.cpfFicticio(987_654_321L), "Documento nao cadastrado", user.userId()));
        Cliente devedor = clientes.findByDocumentoAndExcluidoEmIsNull(Documento.cpfFicticio(100_000_000L + 14 * 7_919L)).orElseThrow();
        Pagamento diferente = new Pagamento(new BigDecimal("175.50"), Fuso.inicioDoDia(hoje), OrigemPagamento.PLANILHA,
                StatusPagamento.EM_CONFERENCIA, devedor.getDocumento(), "Sem mensalidade em aberto no valor de R$ 175.50",
                user.userId());
        diferente.vincular(devedor.getEmpresaId(), devedor.getId(), null);
        pagamentos.save(diferente);
        audit.sucesso(TipoEvento.DADOS_DEMONSTRACAO_CRIADOS, user.userId(), user.tenantId(), "clientes=" + totalClientes);
        return Map.of("empresas", PERFIS.size(), "vagas", 200, "clientes", totalClientes);
    }
}
