package com.jaasielsilva.parkingpro.pagamento;

import com.jaasielsilva.parkingpro.audit.AuditService;
import com.jaasielsilva.parkingpro.audit.TipoEvento;
import com.jaasielsilva.parkingpro.cliente.Cliente;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.cobranca.EncerramentoCobranca;
import com.jaasielsilva.parkingpro.empresa.Empresa;
import com.jaasielsilva.parkingpro.empresa.EmpresaRepository;
import com.jaasielsilva.parkingpro.mail.ComprovanteEmitido;
import com.jaasielsilva.parkingpro.mail.ComprovanteMailer;
import com.jaasielsilva.parkingpro.mensalidade.Mensalidade;
import com.jaasielsilva.parkingpro.mensalidade.MensalidadeRepository;
import com.jaasielsilva.parkingpro.mensalidade.StatusMensalidade;
import com.jaasielsilva.parkingpro.notificacao.NotificacaoService;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import com.jaasielsilva.parkingpro.shared.Fuso;
import com.jaasielsilva.parkingpro.shared.Hashing;
import com.jaasielsilva.parkingpro.user.Papel;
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
import java.util.Set;

/** Regras de baixa de pagamento: manual, por planilha (reconhecimento automatico) e conferencia dos nao reconhecidos. */
@Service
public class PagamentoService {

    public record ErroLinha(int linha, String motivo) {
    }

    public record Conciliacao(int lidas, int baixados, int emConferencia, int duplicados,
                              BigDecimal valorBaixado, List<ErroLinha> erros) {
    }

    /** O que o Asaas informou de uma cobranca paga. {@code original}: valor sem multa e juros. */
    public record EntradaDoAsaas(String chave, Long mensalidadeId, BigDecimal pago, BigDecimal original, LocalDate data,
                                 boolean disponivel) {
    }

    private static final int DIAS_POSSIVEL_REPETICAO = 5;
    private static final Set<StatusPagamento> QUITAM = Set.of(StatusPagamento.CONFIRMADO, StatusPagamento.A_LIBERAR);

    private final PagamentoRepository pagamentos;
    private final MensalidadeRepository mensalidades;
    private final ClienteRepository clientes;
    private final AuditService audit;
    private final EmpresaRepository empresas;
    private final ComprovanteMailer comprovantes;
    private final NotificacaoService notificacoes;
    private final EncerramentoCobranca encerramento;

    public PagamentoService(PagamentoRepository pagamentos, MensalidadeRepository mensalidades,
                            ClienteRepository clientes, AuditService audit, EmpresaRepository empresas,
                            ComprovanteMailer comprovantes, NotificacaoService notificacoes,
                            EncerramentoCobranca encerramento) {
        this.pagamentos = pagamentos;
        this.mensalidades = mensalidades;
        this.clientes = clientes;
        this.audit = audit;
        this.empresas = empresas;
        this.comprovantes = comprovantes;
        this.notificacoes = notificacoes;
        this.encerramento = encerramento;
    }

    /** Baixa manual de uma mensalidade em aberto, pelo valor cobrado. */
    @Transactional
    public Pagamento baixaManual(Long mensalidadeId, LocalDate data, AuthPrincipal user) {
        Mensalidade m = mensalidades.findById(mensalidadeId)
                .orElseThrow(() -> BusinessException.notFound("Mensalidade nao encontrada"));
        Cliente c = clientes.findById(m.getClienteId()).orElseThrow(() -> BusinessException.notFound("Cliente nao encontrado"));
        if (data != null && data.isAfter(Fuso.hoje())) {
            throw BusinessException.badRequest("A data do pagamento nao pode ser futura");
        }
        Instant pagoEm = data == null ? Instant.now() : Fuso.inicioDoDia(data);
        m.baixar(pagoEm);
        Pagamento p = new Pagamento(m.getValor(), pagoEm, OrigemPagamento.MANUAL, StatusPagamento.CONFIRMADO,
                c.getDocumento(), null, user.userId());
        p.vincular(m.getEmpresaId(), c.getId(), m.getId());
        pagamentos.save(p);
        encerramento.pagaPorFora(m.getId());
        registrar(TipoEvento.PAGAMENTO_BAIXA, user, "manual pagamento=" + p.getId() + " mensalidade=" + m.getId());
        emitirComprovante(user.tenantId(), c, m, p);
        return p;
    }

    /** Pagamentos ja gravados com o mesmo documento, valor e dia de uma linha da planilha. */
    private record Iguais(long total, long rejeitados) {
        long validos() {
            return total - rejeitados;
        }
    }

    /**
     * Importa a planilha: reconhece cada linha pelo documento + valor e da baixa; o resto vai para conferencia.
     * Repeticao e por contagem: a N-esima linha igual so e ignorada se ja houver N pagamentos iguais nao rejeitados. Assim
     * reenviar o arquivo nao duplica, e dois Pix iguais no mesmo dia entram os dois. O segundo igual e a linha que volta
     * depois de rejeitada nunca dao baixa sozinhos: podem ser engano da planilha.
     */
    @Transactional
    public Conciliacao conciliar(String csv, AuthPrincipal user) {
        PlanilhaParser.Resultado lida = PlanilhaParser.ler(csv);
        int baixados = 0;
        int conferencia = 0;
        int duplicados = 0;
        BigDecimal total = BigDecimal.ZERO;
        Map<String, Iguais> gravados = new HashMap<>();
        Map<String, Integer> vistas = new HashMap<>();
        for (PlanilhaParser.Linha l : lida.linhas()) {
            Instant pagoEm = Fuso.inicioDoDia(l.data());
            String linha = l.documento() + ":" + l.valor().toPlainString() + ":" + l.data();
            Iguais iguais = gravados.computeIfAbsent(linha, k -> new Iguais(
                    pagamentos.countByDocumentoInformadoAndValorAndPagoEm(l.documento(), l.valor(), pagoEm),
                    pagamentos.countByDocumentoInformadoAndValorAndPagoEmAndStatus(l.documento(), l.valor(), pagoEm,
                            StatusPagamento.REJEITADO)));
            int vista = vistas.merge(linha, 1, Integer::sum);
            if (vista <= iguais.validos()) {
                duplicados++;
                continue;
            }
            // Resumo (hash) da linha: a chave nao pode espalhar o documento por mais uma coluna. O numero de ordem
            // distingue pagamentos iguais; duas importacoes simultaneas geram a mesma chave e o banco recusa a segunda.
            long ordem = iguais.rejeitados() + vista;
            String chave = "planilha:" + Hashing.sha256Hex(ordem == 1 ? linha : linha + ":" + ordem);
            Optional<Cliente> cliente = clientes.findByDocumentoAndExcluidoEmIsNull(l.documento());
            Optional<Mensalidade> alvo = cliente.filter(Cliente::isAtivo).flatMap(c -> mensalidades
                    .findByClienteIdAndStatusOrderByCompetenciaAsc(c.getId(), StatusMensalidade.ABERTA).stream()
                    .filter(m -> m.getValor().compareTo(l.valor()) == 0).findFirst());
            String duvida = duvida(cliente, l, iguais, vista);
            if (alvo.isPresent() && duvida == null) {
                Mensalidade m = alvo.get();
                m.baixar(pagoEm);
                Pagamento p = new Pagamento(l.valor(), pagoEm, OrigemPagamento.PLANILHA, StatusPagamento.CONFIRMADO,
                        l.documento(), null, user.userId()).comChave(chave);
                p.vincular(m.getEmpresaId(), m.getClienteId(), m.getId());
                pagamentos.save(p);
                encerramento.pagaPorFora(m.getId());
                emitirComprovante(user.tenantId(), cliente.get(), m, p);
                baixados++;
                total = total.add(l.valor());
            } else {
                Pagamento p = new Pagamento(l.valor(), pagoEm, OrigemPagamento.PLANILHA, StatusPagamento.EM_CONFERENCIA,
                        l.documento(), duvida != null ? duvida : motivo(cliente, l.valor()), user.userId()).comChave(chave);
                cliente.ifPresent(c -> p.vincular(c.getEmpresaId(), c.getId(), null));
                pagamentos.save(p);
                conferencia++;
            }
        }
        registrar(TipoEvento.CONCILIACAO_IMPORTADA, user, "linhas=" + lida.linhas().size() + " baixados=" + baixados
                + " conferencia=" + conferencia + " duplicados=" + duplicados + " erros=" + lida.erros().size());
        if (conferencia > 0) {
            notificacoes.avisar(Set.of(Papel.ADMIN, Papel.FINANCEIRO), user.userId(),
                    conferencia == 1 ? "1 pagamento para conferir" : conferencia + " pagamentos para conferir",
                    "A importação da planilha deixou pagamentos sem baixa automática.", "/cobrancas/pagamentos");
        }
        return new Conciliacao(lida.linhas().size(), baixados, conferencia, duplicados, total,
                lida.erros().stream().map(e -> new ErroLinha(e.linha(), e.motivo())).toList());
    }

    /** Por que esta linha nao pode dar baixa sozinha, mesmo com cliente e valor conferindo; null se nao ha duvida. */
    private String duvida(Optional<Cliente> cliente, PlanilhaParser.Linha l, Iguais iguais, int vista) {
        if (vista > 1) {
            return "Possivel repeticao: ha outro pagamento igual (documento, valor e dia)";
        }
        if (iguais.rejeitados() > 0) {
            return "Rejeitado antes e importado de novo";
        }
        return cliente.filter(c -> jaBaixadoAMao(c, l.valor(), l.data()))
                .map(c -> "Possivel repeticao: ja ha baixa manual deste valor em data proxima").orElse(null);
    }

    private boolean jaBaixadoAMao(Cliente c, BigDecimal valor, LocalDate data) {
        return pagamentos.existsByClienteIdAndValorAndOrigemAndStatusAndPagoEmBetween(c.getId(), valor,
                OrigemPagamento.MANUAL, StatusPagamento.CONFIRMADO, Fuso.inicioDoDia(data.minusDays(DIAS_POSSIVEL_REPETICAO)),
                Fuso.inicioDoDia(data.plusDays(DIAS_POSSIVEL_REPETICAO + 1L)));
    }

    /**
     * Confirma um pagamento em conferencia, escolhendo a mensalidade que ele quita. Valor ou pagador diferente da
     * mensalidade so passa com motivo, que fica gravado no pagamento e sinalizado na auditoria.
     */
    @Transactional
    public Pagamento confirmar(Long pagamentoId, Long mensalidadeId, String motivo, AuthPrincipal user) {
        Pagamento p = pagamentos.findById(pagamentoId).orElseThrow(() -> BusinessException.notFound("Pagamento nao encontrado"));
        Mensalidade m = mensalidades.findById(mensalidadeId)
                .orElseThrow(() -> BusinessException.badRequest("Mensalidade invalida"));
        Cliente c = clientes.findById(m.getClienteId()).orElseThrow(() -> BusinessException.notFound("Cliente nao encontrado"));
        BigDecimal ajuste = p.getValor().subtract(m.getValor());
        // Ja reconhecido na importacao continua sendo o pagador, mesmo que o documento do cadastro tenha sido corrigido depois.
        boolean reconhecido = p.getClienteId() != null && p.getClienteId().equals(m.getClienteId());
        boolean outroPagador = !reconhecido && p.getDocumentoInformado() != null
                && !p.getDocumentoInformado().equals(c.getDocumento());
        boolean semMotivo = motivo == null || motivo.isBlank();
        if (semMotivo && ajuste.signum() != 0) {
            throw BusinessException.badRequest("O valor pago (R$ " + p.getValor().toPlainString() + ") e diferente da mensalidade (R$ "
                    + m.getValor().toPlainString() + "). Informe o motivo para aceitar a diferenca");
        }
        if (semMotivo && outroPagador) {
            throw BusinessException.badRequest("O documento do pagamento nao e o do cliente. Informe o motivo para continuar");
        }
        p.confirmar(semMotivo ? "Conferido manualmente" : motivo.trim(), ajuste);
        m.baixar(p.getPagoEm());
        p.vincular(m.getEmpresaId(), m.getClienteId(), m.getId());
        encerramento.pagaPorFora(m.getId());
        emitirComprovante(user.tenantId(), c, m, p);
        registrar(TipoEvento.PAGAMENTO_CONFERIDO, user, "confirmado pagamento=" + p.getId() + " mensalidade=" + m.getId()
                + " ajuste=" + ajuste.toPlainString() + " outroPagador=" + outroPagador);
        return p;
    }

    @Transactional
    public Pagamento rejeitar(Long pagamentoId, String motivo, AuthPrincipal user) {
        Pagamento p = pagamentos.findById(pagamentoId).orElseThrow(() -> BusinessException.notFound("Pagamento nao encontrado"));
        p.rejeitar(motivo == null || motivo.isBlank() ? "Rejeitado na conferencia" : motivo.trim());
        registrar(TipoEvento.PAGAMENTO_CONFERIDO, user, "rejeitado pagamento=" + p.getId());
        return p;
    }

    /**
     * Cobranca paga no Asaas. Repetir nao duplica: a chave e uma por cobranca. Com a mensalidade em aberto e o valor original
     * igual, da baixa (multa e juros ficam em "ajuste"); senao o dinheiro vai para conferencia.
     */
    @Transactional
    public void receberDoAsaas(EntradaDoAsaas e, Long tenantId) {
        Optional<Pagamento> existente = pagamentos.findByChaveExterna(e.chave());
        if (existente.isPresent()) {
            Pagamento p = existente.get();
            if (p.getStatus() == StatusPagamento.A_LIBERAR && e.disponivel()) {
                p.liberar();
                audit.sucesso(TipoEvento.PAGAMENTO_ASAAS, null, tenantId, "liberado pagamento=" + p.getId());
            }
            return;
        }
        Mensalidade m = mensalidades.findById(e.mensalidadeId())
                .orElseThrow(() -> BusinessException.notFound("Mensalidade nao encontrada"));
        Cliente c = clientes.findById(m.getClienteId()).orElseThrow(() -> BusinessException.notFound("Cliente nao encontrado"));
        BigDecimal original = e.original() == null ? e.pago() : e.original();
        BigDecimal diferenca = e.pago().subtract(m.getValor());
        boolean aberta = m.getStatus() == StatusMensalidade.ABERTA;
        boolean quita = aberta && original.compareTo(m.getValor()) == 0 && diferenca.signum() >= 0;
        String observacao = quita ? (diferenca.signum() > 0 ? "Inclui multa e juros por atraso" : null)
                : aberta ? "Valor pago no Asaas diferente da mensalidade"
                : "Pago no Asaas com a mensalidade já encerrada: possível pagamento em dobro";
        StatusPagamento status = !quita ? StatusPagamento.EM_CONFERENCIA
                : e.disponivel() ? StatusPagamento.CONFIRMADO : StatusPagamento.A_LIBERAR;
        Instant pagoEm = e.data() == null ? Instant.now() : Fuso.inicioDoDia(e.data());
        Pagamento p = new Pagamento(e.pago(), pagoEm, OrigemPagamento.ASAAS, status, c.getDocumento(), observacao, null)
                .comChave(e.chave());
        p.vincular(m.getEmpresaId(), m.getClienteId(), quita ? m.getId() : null);
        if (quita) {
            m.baixar(pagoEm);
            p.comDiferenca(diferenca);
        }
        pagamentos.save(p);
        if (quita) {
            emitirComprovante(tenantId, c, m, p);
        } else {
            notificacoes.avisar(Set.of(Papel.ADMIN, Papel.FINANCEIRO), null, "1 pagamento do Asaas para conferir", observacao + ".",
                    "/cobrancas/pagamentos");
        }
        audit.sucesso(TipoEvento.PAGAMENTO_ASAAS, null, tenantId, status + " pagamento=" + p.getId() + " mensalidade=" + m.getId());
    }

    /** Cobranca estornada no Asaas: o pagamento sai do recebido e a mensalidade que ele quitava volta a ficar em aberto. */
    @Transactional
    public void estornarDoAsaas(String chave, Long tenantId) {
        pagamentos.findByChaveExterna(chave).filter(p -> p.getStatus() != StatusPagamento.ESTORNADO).ifPresent(p -> {
            if (p.estornar()) {
                mensalidades.findById(p.getMensalidadeId()).ifPresent(Mensalidade::reabrir);
            }
            audit.sucesso(TipoEvento.PAGAMENTO_ASAAS, null, tenantId, "estornado pagamento=" + p.getId());
        });
    }

    /** Reenvia o comprovante de uma mensalidade ja paga, a pedido do operador. */
    @Transactional
    public void reenviarComprovante(Long mensalidadeId, AuthPrincipal user) {
        Mensalidade m = mensalidades.findById(mensalidadeId)
                .orElseThrow(() -> BusinessException.notFound("Mensalidade nao encontrada"));
        Pagamento p = pagamentos
                .findFirstByMensalidadeIdAndStatusInOrderByIdDesc(m.getId(), QUITAM)
                .orElseThrow(() -> BusinessException.conflict("Esta mensalidade ainda nao foi paga"));
        Cliente c = clientes.findById(m.getClienteId())
                .orElseThrow(() -> BusinessException.notFound("Cliente nao encontrado"));
        if (c.getEmail() == null) {
            throw BusinessException.badRequest("O cliente nao tem e-mail cadastrado");
        }
        emitirComprovante(user.tenantId(), c, m, p);
        registrar(TipoEvento.COMPROVANTE_REENVIADO, user, "pagamento=" + p.getId() + " mensalidade=" + m.getId());
    }

    private void emitirComprovante(Long tenantId, Cliente c, Mensalidade m, Pagamento p) {
        if (c.getEmail() == null) {
            return;
        }
        String estacionamento = empresas.findById(m.getEmpresaId()).map(Empresa::getNome).orElse("");
        comprovantes.enfileirar(tenantId, new ComprovanteEmitido(c.getEmail(), c.getNome(), estacionamento,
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
