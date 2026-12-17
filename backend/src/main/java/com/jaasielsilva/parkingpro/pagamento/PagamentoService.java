package com.jaasielsilva.parkingpro.pagamento;

import com.jaasielsilva.parkingpro.audit.AuditService;
import com.jaasielsilva.parkingpro.audit.TipoEvento;
import com.jaasielsilva.parkingpro.cliente.Cliente;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.empresa.Empresa;
import com.jaasielsilva.parkingpro.empresa.EmpresaRepository;
import com.jaasielsilva.parkingpro.mail.ComprovanteEmitido;
import com.jaasielsilva.parkingpro.mail.ComprovanteMailer;
import com.jaasielsilva.parkingpro.mensalidade.Mensalidade;
import com.jaasielsilva.parkingpro.mensalidade.MensalidadeRepository;
import com.jaasielsilva.parkingpro.mensalidade.StatusMensalidade;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import com.jaasielsilva.parkingpro.shared.Fuso;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Regras de baixa de pagamento: manual, por planilha (reconhecimento automatico) e conferencia dos nao reconhecidos. */
@Service
public class PagamentoService {

    public record ErroLinha(int linha, String motivo) {
    }

    public record Conciliacao(int lidas, int baixados, int emConferencia, int duplicados,
                              BigDecimal valorBaixado, List<ErroLinha> erros) {
    }

    private final PagamentoRepository pagamentos;
    private final MensalidadeRepository mensalidades;
    private final ClienteRepository clientes;
    private final AuditService audit;
    private final EmpresaRepository empresas;
    private final ComprovanteMailer comprovantes;

    public PagamentoService(PagamentoRepository pagamentos, MensalidadeRepository mensalidades,
                            ClienteRepository clientes, AuditService audit, EmpresaRepository empresas,
                            ComprovanteMailer comprovantes) {
        this.pagamentos = pagamentos;
        this.mensalidades = mensalidades;
        this.clientes = clientes;
        this.audit = audit;
        this.empresas = empresas;
        this.comprovantes = comprovantes;
    }

    /** Baixa manual de uma mensalidade em aberto, pelo valor cobrado. */
    @Transactional
    public Pagamento baixaManual(Long mensalidadeId, LocalDate data, AuthPrincipal user) {
        Mensalidade m = mensalidades.findById(mensalidadeId)
                .orElseThrow(() -> BusinessException.notFound("Mensalidade nao encontrada"));
        Cliente c = clientes.findById(m.getClienteId()).orElseThrow(() -> BusinessException.notFound("Cliente nao encontrado"));
        Instant pagoEm = data == null ? Instant.now() : Fuso.inicioDoDia(data);
        m.baixar(pagoEm);
        Pagamento p = new Pagamento(m.getValor(), pagoEm, OrigemPagamento.MANUAL, StatusPagamento.CONFIRMADO,
                c.getDocumento(), null, user.userId());
        p.vincular(m.getEmpresaId(), c.getId(), m.getId());
        pagamentos.save(p);
        registrar(TipoEvento.PAGAMENTO_BAIXA, user, "manual pagamento=" + p.getId() + " mensalidade=" + m.getId());
        emitirComprovante(user, c, m, p);
        return p;
    }

    /** Importa a planilha: reconhece cada linha pelo documento + valor e da baixa; o resto vai para conferencia. */
    @Transactional
    public Conciliacao conciliar(String csv, AuthPrincipal user) {
        PlanilhaParser.Resultado lida = PlanilhaParser.ler(csv);
        int baixados = 0;
        int conferencia = 0;
        int duplicados = 0;
        BigDecimal total = BigDecimal.ZERO;
        // Idempotencia por contagem: a N-esima linha igual (documento + valor + data) so e duplicada se ja existirem
        // N pagamentos iguais. Assim reenviar o arquivo nao duplica, e dois Pix iguais no mesmo dia entram os dois.
        Map<String, Long> existentes = new HashMap<>();
        Map<String, Integer> vistas = new HashMap<>();
        for (PlanilhaParser.Linha l : lida.linhas()) {
            Instant pagoEm = Fuso.inicioDoDia(l.data());
            String chave = l.documento() + "|" + l.valor().toPlainString() + "|" + pagoEm;
            long jaImportadas = existentes.computeIfAbsent(chave, k -> pagamentos
                    .countByDocumentoInformadoAndValorAndPagoEmAndStatusNot(l.documento(), l.valor(), pagoEm,
                            StatusPagamento.REJEITADO));
            if (vistas.merge(chave, 1, Integer::sum) <= jaImportadas) {
                duplicados++;
                continue;
            }
            Optional<Cliente> cliente = clientes.findByDocumento(l.documento());
            Optional<Mensalidade> alvo = cliente.filter(Cliente::isAtivo).flatMap(c -> mensalidades
                    .findByClienteIdAndStatusOrderByCompetenciaAsc(c.getId(), StatusMensalidade.ABERTA).stream()
                    .filter(m -> m.getValor().compareTo(l.valor()) == 0).findFirst());
            if (alvo.isPresent()) {
                Mensalidade m = alvo.get();
                m.baixar(pagoEm);
                Pagamento p = new Pagamento(l.valor(), pagoEm, OrigemPagamento.PLANILHA, StatusPagamento.CONFIRMADO,
                        l.documento(), null, user.userId());
                p.vincular(m.getEmpresaId(), m.getClienteId(), m.getId());
                pagamentos.save(p);
                emitirComprovante(user, cliente.get(), m, p);
                baixados++;
                total = total.add(l.valor());
            } else {
                Pagamento p = new Pagamento(l.valor(), pagoEm, OrigemPagamento.PLANILHA, StatusPagamento.EM_CONFERENCIA,
                        l.documento(), motivo(cliente, l.valor()), user.userId());
                cliente.ifPresent(c -> p.vincular(c.getEmpresaId(), c.getId(), null));
                pagamentos.save(p);
                conferencia++;
            }
        }
        registrar(TipoEvento.CONCILIACAO_IMPORTADA, user, "linhas=" + lida.linhas().size() + " baixados=" + baixados
                + " conferencia=" + conferencia + " duplicados=" + duplicados + " erros=" + lida.erros().size());
        return new Conciliacao(lida.linhas().size(), baixados, conferencia, duplicados, total,
                lida.erros().stream().map(e -> new ErroLinha(e.linha(), e.motivo())).toList());
    }

    /**
     * Operador confirma um pagamento em conferencia, escolhendo a mensalidade que ele quita. A mensalidade precisa ser
     * do mesmo cliente do pagamento (quando o documento foi reconhecido) e o valor pago nao pode ser menor que o cobrado.
     */
    @Transactional
    public Pagamento confirmar(Long pagamentoId, Long mensalidadeId, AuthPrincipal user) {
        Pagamento p = pagamentos.findById(pagamentoId).orElseThrow(() -> BusinessException.notFound("Pagamento nao encontrado"));
        Mensalidade m = mensalidades.findById(mensalidadeId)
                .orElseThrow(() -> BusinessException.badRequest("Mensalidade invalida"));
        if (p.getClienteId() != null && !p.getClienteId().equals(m.getClienteId())) {
            throw BusinessException.badRequest("A mensalidade escolhida e de outro cliente");
        }
        if (p.getValor().compareTo(m.getValor()) < 0) {
            throw BusinessException.badRequest("O valor pago e menor que o da mensalidade");
        }
        p.confirmar("Conferido manualmente");
        m.baixar(p.getPagoEm());
        p.vincular(m.getEmpresaId(), m.getClienteId(), m.getId());
        clientes.findById(m.getClienteId()).ifPresent(c -> emitirComprovante(user, c, m, p));
        registrar(TipoEvento.PAGAMENTO_CONFERIDO, user, "confirmado pagamento=" + p.getId() + " mensalidade=" + m.getId());
        return p;
    }

    @Transactional
    public Pagamento rejeitar(Long pagamentoId, String motivo, AuthPrincipal user) {
        Pagamento p = pagamentos.findById(pagamentoId).orElseThrow(() -> BusinessException.notFound("Pagamento nao encontrado"));
        p.rejeitar(motivo == null || motivo.isBlank() ? "Rejeitado na conferencia" : motivo.trim());
        registrar(TipoEvento.PAGAMENTO_CONFERIDO, user, "rejeitado pagamento=" + p.getId());
        return p;
    }

    /** Reenvia o comprovante de uma mensalidade ja paga, a pedido do operador. */
    @Transactional
    public void reenviarComprovante(Long mensalidadeId, AuthPrincipal user) {
        Mensalidade m = mensalidades.findById(mensalidadeId)
                .orElseThrow(() -> BusinessException.notFound("Mensalidade nao encontrada"));
        Pagamento p = pagamentos
                .findFirstByMensalidadeIdAndStatusOrderByIdDesc(m.getId(), StatusPagamento.CONFIRMADO)
                .orElseThrow(() -> BusinessException.conflict("Esta mensalidade ainda nao foi paga"));
        Cliente c = clientes.findById(m.getClienteId())
                .orElseThrow(() -> BusinessException.notFound("Cliente nao encontrado"));
        if (c.getEmail() == null) {
            throw BusinessException.badRequest("O cliente nao tem e-mail cadastrado");
        }
        emitirComprovante(user, c, m, p);
        registrar(TipoEvento.COMPROVANTE_REENVIADO, user, "pagamento=" + p.getId() + " mensalidade=" + m.getId());
    }

    private void emitirComprovante(AuthPrincipal user, Cliente c, Mensalidade m, Pagamento p) {
        if (c.getEmail() == null) {
            return;
        }
        String estacionamento = empresas.findById(m.getEmpresaId()).map(Empresa::getNome).orElse("");
        comprovantes.enfileirar(user.tenantId(), new ComprovanteEmitido(c.getEmail(), c.getNome(), estacionamento,
                YearMonth.from(m.getCompetencia()), p.getValor(), LocalDate.ofInstant(p.getPagoEm(), Fuso.BR)));
    }

    private static String motivo(Optional<Cliente> cliente, BigDecimal valor) {
        if (cliente.isEmpty()) {
            return "Documento nao cadastrado";
        }
        if (!cliente.get().isAtivo()) {
            return "Cliente inativo";
        }
        return "Sem mensalidade em aberto no valor de R$ " + valor.toPlainString();
    }

    private void registrar(TipoEvento tipo, AuthPrincipal user, String detalhe) {
        audit.sucesso(tipo, user.userId(), user.tenantId(), detalhe);
    }
}
