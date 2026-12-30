package com.jaasielsilva.parkingpro.mensalidade;

import com.jaasielsilva.parkingpro.audit.AuditService;
import com.jaasielsilva.parkingpro.audit.TipoEvento;
import com.jaasielsilva.parkingpro.cliente.Busca;
import com.jaasielsilva.parkingpro.cliente.Cliente;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.cobranca.EncerramentoCobranca;
import com.jaasielsilva.parkingpro.pagamento.PagamentoRepository;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import com.jaasielsilva.parkingpro.shared.Documento;
import com.jaasielsilva.parkingpro.shared.Fuso;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Cobrancas do mes: consulta, totais, emissao em lote (com previa) e cancelamento. */
@Service
public class MensalidadeService {

    public enum Situacao { TODAS, ABERTA, A_VENCER, VENCIDAS, PAGA, CANCELADA }

    /**
     * Totais da competencia. "recebido" soma o que entrou de fato (inclui diferencas aceitas na conferencia);
     * aReceber = aVencer + vencido. aLiberar: cartao aprovado no Asaas cujo dinheiro ainda nao esta disponivel (fora de recebido).
     */
    public record Resumo(BigDecimal recebido, BigDecimal aLiberar, BigDecimal aReceber, BigDecimal aVencer, BigDecimal vencido, int quantidade,
                         int vencidas) {
    }

    public record Problema(Long clienteId, String nome, String motivo) {
    }

    /** O que a emissao vai fazer, para o operador conferir antes de confirmar. */
    public record Previa(String competencia, int novas, BigDecimal total, int jaExistentes, List<Problema> problemas) {
    }

    public record Geracao(String competencia, int geradas, int jaExistentes) {
    }

    private final MensalidadeRepository mensalidades;
    private final ClienteRepository clientes;
    private final PagamentoRepository pagamentos;
    private final AuditService audit;
    private final EncerramentoCobranca encerramento;

    public MensalidadeService(MensalidadeRepository mensalidades, ClienteRepository clientes,
                              PagamentoRepository pagamentos, AuditService audit, EncerramentoCobranca encerramento) {
        this.mensalidades = mensalidades;
        this.clientes = clientes;
        this.pagamentos = pagamentos;
        this.audit = audit;
        this.encerramento = encerramento;
    }

    /** mes nulo = todas as competencias. */
    @Transactional(readOnly = true)
    public Page<Mensalidade> pagina(YearMonth mes, Situacao situacao, Long empresaId, String busca, Pageable pageable) {
        StatusMensalidade status = switch (situacao) {
            case TODAS -> null;
            case ABERTA, A_VENCER, VENCIDAS -> StatusMensalidade.ABERTA;
            case PAGA -> StatusMensalidade.PAGA;
            case CANCELADA -> StatusMensalidade.CANCELADA;
        };
        return mensalidades.pagina(mes == null ? null : mes.atDay(1), status,
                situacao == Situacao.VENCIDAS ? Fuso.hoje() : null, situacao == Situacao.A_VENCER ? Fuso.hoje() : null,
                empresaId, Busca.texto(busca), Busca.documento(busca), pageable);
    }

    @Transactional(readOnly = true)
    public Resumo resumo(YearMonth mes) {
        LocalDate hoje = Fuso.hoje();
        BigDecimal aVencer = BigDecimal.ZERO;
        BigDecimal vencido = BigDecimal.ZERO;
        int quantidade = 0;
        int vencidas = 0;
        for (Mensalidade m : mensalidades.findByCompetenciaOrderByVencimentoAscIdAsc(mes.atDay(1))) {
            if (m.getStatus() != StatusMensalidade.CANCELADA) {
                quantidade++;
            }
            if (m.vencida(hoje)) {
                vencido = vencido.add(m.getValor());
                vencidas++;
            } else if (m.getStatus() == StatusMensalidade.ABERTA) {
                aVencer = aVencer.add(m.getValor());
            }
        }
        return new Resumo(pagamentos.somaDaCompetencia(mes.atDay(1)), pagamentos.somaALiberar(mes.atDay(1)),
                aVencer.add(vencido), aVencer, vencido, quantidade, vencidas);
    }

    @Transactional(readOnly = true)
    public Previa previa(YearMonth mes) {
        Set<Long> jaTem = jaCobrados(mes);
        BigDecimal total = BigDecimal.ZERO;
        int novas = 0;
        int existentes = 0;
        List<Problema> problemas = new ArrayList<>();
        for (Cliente c : clientes.findAllByAtivoTrueAndExcluidoEmIsNull()) {
            if (jaTem.contains(c.getId())) {
                existentes++;
                continue;
            }
            novas++;
            total = total.add(c.getValorMensalidade());
            if (!Documento.valido(c.getDocumento())) {
                problemas.add(new Problema(c.getId(), c.getNome(), "CPF ou CNPJ invalido"));
            } else if (c.getEmail() == null) {
                problemas.add(new Problema(c.getId(), c.getNome(), "Sem e-mail para receber o comprovante"));
            }
        }
        return new Previa(mes.toString(), novas, total, existentes, problemas);
    }

    /** Gera a cobranca do mes para todos os clientes ativos que ainda nao a tem (idempotente). */
    @Transactional
    public Geracao gerar(YearMonth mes, AuthPrincipal user) {
        Set<Long> jaTem = jaCobrados(mes);
        int geradas = 0;
        int existentes = 0;
        for (Cliente c : clientes.findAllByAtivoTrueAndExcluidoEmIsNull()) {
            if (jaTem.contains(c.getId())) {
                existentes++;
                continue;
            }
            mensalidades.save(new Mensalidade(c.getEmpresaId(), c.getId(), mes.atDay(1), c.getValorMensalidade(),
                    mes.atDay(c.getDiaVencimento())));
            geradas++;
        }
        registrar(TipoEvento.MENSALIDADES_GERADAS, user, "competencia=" + mes + " geradas=" + geradas);
        return new Geracao(mes.toString(), geradas, existentes);
    }

    @Transactional
    public Mensalidade cancelar(Long id, String motivo, AuthPrincipal user) {
        Mensalidade m = exigir(id);
        m.cancelar(motivo.trim());
        encerramento.mensalidadeCancelada(id);
        registrar(TipoEvento.MENSALIDADE_CANCELADA, user, "mensalidade=" + id);
        return m;
    }

    @Transactional(readOnly = true)
    public Mensalidade exigir(Long id) {
        return mensalidades.findById(id).orElseThrow(() -> BusinessException.notFound("Mensalidade nao encontrada"));
    }

    private Set<Long> jaCobrados(YearMonth mes) {
        return new HashSet<>(mensalidades.clientesDaCompetencia(mes.atDay(1)));
    }

    private void registrar(TipoEvento tipo, AuthPrincipal user, String detalhe) {
        audit.sucesso(tipo, user.userId(), user.tenantId(), detalhe);
    }
}
