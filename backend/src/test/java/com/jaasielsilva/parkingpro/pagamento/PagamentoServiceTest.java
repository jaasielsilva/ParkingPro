package com.jaasielsilva.parkingpro.pagamento;

import com.jaasielsilva.parkingpro.audit.AuditService;
import com.jaasielsilva.parkingpro.cliente.Cliente;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.empresa.EmpresaRepository;
import com.jaasielsilva.parkingpro.mail.ComprovanteMailer;
import com.jaasielsilva.parkingpro.mensalidade.Mensalidade;
import com.jaasielsilva.parkingpro.mensalidade.MensalidadeRepository;
import com.jaasielsilva.parkingpro.mensalidade.StatusMensalidade;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import com.jaasielsilva.parkingpro.user.Papel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PagamentoServiceTest {

    private final PagamentoRepository pagamentos = mock(PagamentoRepository.class);
    private final MensalidadeRepository mensalidades = mock(MensalidadeRepository.class);
    private final ClienteRepository clientes = mock(ClienteRepository.class);
    private final AuditService audit = mock(AuditService.class);
    private final EmpresaRepository empresas = mock(EmpresaRepository.class);
    private final ComprovanteMailer comprovantes = mock(ComprovanteMailer.class);
    private final PagamentoService service =
            new PagamentoService(pagamentos, mensalidades, clientes, audit, empresas, comprovantes);
    private final AuthPrincipal user = new AuthPrincipal(1L, "a@a.com", Papel.USER, 7L, UUID.randomUUID());

    private Cliente cliente;
    private Mensalidade mensalidade;

    @BeforeEach
    void setUp() {
        cliente = new Cliente(10L, "Maria", "12345678909", null, null, new BigDecimal("150.00"), 5);
        mensalidade = new Mensalidade(10L, 1L, LocalDate.of(2026, 12, 1), new BigDecimal("150.00"), LocalDate.of(2026, 12, 5));
        when(clientes.findByDocumento("12345678909")).thenReturn(Optional.of(cliente));
        when(mensalidades.findByClienteIdAndStatusOrderByCompetenciaAsc(any(), eq(StatusMensalidade.ABERTA)))
                .thenReturn(List.of(mensalidade));
        when(pagamentos.save(any(Pagamento.class))).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void documentoEValorConferemBaixaAMensalidade() {
        var r = service.conciliar("12345678909;150,00;10/12/2026", user);

        assertThat(r.baixados()).isEqualTo(1);
        assertThat(r.valorBaixado()).isEqualByComparingTo("150.00");
        assertThat(mensalidade.getStatus()).isEqualTo(StatusMensalidade.PAGA);
        ArgumentCaptor<Pagamento> p = ArgumentCaptor.forClass(Pagamento.class);
        verify(pagamentos).save(p.capture());
        assertThat(p.getValue().getStatus()).isEqualTo(StatusPagamento.CONFIRMADO);
        assertThat(p.getValue().getOrigem()).isEqualTo(OrigemPagamento.PLANILHA);
    }

    @Test
    void valorDiferenteVaiParaConferenciaSemBaixar() {
        var r = service.conciliar("12345678909;149,00;10/12/2026", user);

        assertThat(r.baixados()).isZero();
        assertThat(r.emConferencia()).isEqualTo(1);
        assertThat(mensalidade.getStatus()).isEqualTo(StatusMensalidade.ABERTA);
    }

    @Test
    void documentoDesconhecidoVaiParaConferencia() {
        var r = service.conciliar("99999999999;150,00;10/12/2026", user);

        assertThat(r.emConferencia()).isEqualTo(1);
        ArgumentCaptor<Pagamento> p = ArgumentCaptor.forClass(Pagamento.class);
        verify(pagamentos).save(p.capture());
        assertThat(p.getValue().getStatus()).isEqualTo(StatusPagamento.EM_CONFERENCIA);
        assertThat(p.getValue().getObservacao()).contains("nao cadastrado");
    }

    @Test
    void clienteInativoNaoRecebeBaixaAutomatica() {
        cliente.atualizar(10L, "Maria", null, null, new BigDecimal("150.00"), 5, false);

        var r = service.conciliar("12345678909;150,00;10/12/2026", user);

        assertThat(r.baixados()).isZero();
        assertThat(mensalidade.getStatus()).isEqualTo(StatusMensalidade.ABERTA);
    }

    @Test
    void linhaRepetidaNaoGeraNovoPagamento() {
        when(pagamentos.countByDocumentoInformadoAndValorAndPagoEmAndStatusNot(eq("12345678909"), any(), any(),
                eq(StatusPagamento.REJEITADO))).thenReturn(1L);

        var r = service.conciliar("12345678909;150,00;10/12/2026", user);

        assertThat(r.duplicados()).isEqualTo(1);
        assertThat(r.baixados()).isZero();
        assertThat(mensalidade.getStatus()).isEqualTo(StatusMensalidade.ABERTA);
    }

    @Test
    void doisPagamentosIguaisNoMesmoDiaEntramOsDois() {
        Mensalidade novembro = new Mensalidade(10L, 1L, LocalDate.of(2026, 11, 1), new BigDecimal("150.00"), LocalDate.of(2026, 11, 5));
        when(mensalidades.findByClienteIdAndStatusOrderByCompetenciaAsc(any(), eq(StatusMensalidade.ABERTA)))
                .thenReturn(List.of(novembro, mensalidade))
                .thenReturn(List.of(mensalidade));

        var r = service.conciliar("12345678909;150,00;10/12/2026\n12345678909;150,00;10/12/2026", user);

        assertThat(r.baixados()).isEqualTo(2);
        assertThat(r.duplicados()).isZero();
        assertThat(novembro.getStatus()).isEqualTo(StatusMensalidade.PAGA);
        assertThat(mensalidade.getStatus()).isEqualTo(StatusMensalidade.PAGA);
    }

    @Test
    void reenviarOArquivoNaoDuplicaMesmoComDuasLinhasIguais() {
        when(pagamentos.countByDocumentoInformadoAndValorAndPagoEmAndStatusNot(eq("12345678909"), any(), any(),
                eq(StatusPagamento.REJEITADO))).thenReturn(2L);

        var r = service.conciliar("12345678909;150,00;10/12/2026\n12345678909;150,00;10/12/2026", user);

        assertThat(r.duplicados()).isEqualTo(2);
        assertThat(r.baixados()).isZero();
        verify(pagamentos, never()).save(any());
    }

    @Test
    void pagamentoRejeitadoNaoBloqueiaANovaImportacao() {
        // A contagem ignora os REJEITADOS: sem outro pagamento valido, a linha e processada de novo.
        var r = service.conciliar("12345678909;150,00;10/12/2026", user);

        verify(pagamentos).countByDocumentoInformadoAndValorAndPagoEmAndStatusNot(eq("12345678909"), any(), any(),
                eq(StatusPagamento.REJEITADO));
        assertThat(r.baixados()).isEqualTo(1);
    }

    @Test
    void confirmarBaixaAMensalidadeDoMesmoCliente() {
        Pagamento p = emConferencia("150.00", 1L);
        when(pagamentos.findById(5L)).thenReturn(Optional.of(p));
        when(mensalidades.findById(9L)).thenReturn(Optional.of(mensalidade));

        service.confirmar(5L, 9L, user);

        assertThat(p.getStatus()).isEqualTo(StatusPagamento.CONFIRMADO);
        assertThat(mensalidade.getStatus()).isEqualTo(StatusMensalidade.PAGA);
    }

    @Test
    void confirmarRecusaMensalidadeDeOutroCliente() {
        Pagamento p = emConferencia("150.00", 2L);
        when(pagamentos.findById(5L)).thenReturn(Optional.of(p));
        when(mensalidades.findById(9L)).thenReturn(Optional.of(mensalidade));

        assertThatThrownBy(() -> service.confirmar(5L, 9L, user)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("outro cliente");
        assertThat(p.getStatus()).isEqualTo(StatusPagamento.EM_CONFERENCIA);
        assertThat(mensalidade.getStatus()).isEqualTo(StatusMensalidade.ABERTA);
    }

    @Test
    void confirmarRecusaValorMenorQueOCobrado() {
        Pagamento p = emConferencia("50.00", null);
        when(pagamentos.findById(5L)).thenReturn(Optional.of(p));
        when(mensalidades.findById(9L)).thenReturn(Optional.of(mensalidade));

        assertThatThrownBy(() -> service.confirmar(5L, 9L, user)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("menor");
        assertThat(mensalidade.getStatus()).isEqualTo(StatusMensalidade.ABERTA);
    }

    @Test
    void confirmarPagamentoDeDocumentoDesconhecidoVinculaOCliente() {
        Pagamento p = emConferencia("150.00", null);
        when(pagamentos.findById(5L)).thenReturn(Optional.of(p));
        when(mensalidades.findById(9L)).thenReturn(Optional.of(mensalidade));

        service.confirmar(5L, 9L, user);

        assertThat(p.getClienteId()).isEqualTo(1L);
        assertThat(mensalidade.getStatus()).isEqualTo(StatusMensalidade.PAGA);
    }

    private static Pagamento emConferencia(String valor, Long clienteId) {
        Pagamento p = new Pagamento(new BigDecimal(valor), java.time.Instant.now(), OrigemPagamento.PLANILHA,
                StatusPagamento.EM_CONFERENCIA, "12345678909", "x", 1L);
        if (clienteId != null) {
            p.vincular(10L, clienteId, null);
        }
        return p;
    }

    @Test
    void linhasInvalidasSaoReportadasENaoViramPagamento() {
        var r = service.conciliar("documento;valor;data\nabc;150,00;10/12/2026\n12345678909;x;10/12/2026", user);

        assertThat(r.erros()).hasSize(2);
        assertThat(r.lidas()).isZero();
    }

    @Test
    void mensalidadeJaPagaNaoPodeSerBaixadaDeNovo() {
        mensalidade.baixar(java.time.Instant.now());

        assertThatThrownBy(() -> mensalidade.baixar(java.time.Instant.now())).isInstanceOf(BusinessException.class);
    }

    @Test
    void pagamentoJaConferidoNaoPodeSerConfirmadoDeNovo() {
        Pagamento p = new Pagamento(new BigDecimal("10.00"), java.time.Instant.now(), OrigemPagamento.PLANILHA,
                StatusPagamento.CONFIRMADO, null, null, 1L);

        assertThatThrownBy(() -> p.confirmar("x")).isInstanceOf(BusinessException.class);
    }
}
