package com.jaasielsilva.parkingpro.pagamento;

import com.jaasielsilva.parkingpro.audit.AuditService;
import com.jaasielsilva.parkingpro.cliente.Cliente;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.empresa.EmpresaRepository;
import com.jaasielsilva.parkingpro.mail.ComprovanteMailer;
import com.jaasielsilva.parkingpro.mensalidade.Mensalidade;
import com.jaasielsilva.parkingpro.mensalidade.MensalidadeRepository;
import com.jaasielsilva.parkingpro.mensalidade.StatusMensalidade;
import com.jaasielsilva.parkingpro.notificacao.NotificacaoService;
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
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class PagamentoServiceTest {

    private final PagamentoRepository pagamentos = mock(PagamentoRepository.class);
    private final MensalidadeRepository mensalidades = mock(MensalidadeRepository.class);
    private final ClienteRepository clientes = mock(ClienteRepository.class);
    private final AuditService audit = mock(AuditService.class);
    private final EmpresaRepository empresas = mock(EmpresaRepository.class);
    private final ComprovanteMailer comprovantes = mock(ComprovanteMailer.class);
    private final NotificacaoService notificacoes = mock(NotificacaoService.class);
    private final PagamentoService service =
            new PagamentoService(pagamentos, mensalidades, clientes, audit, empresas, comprovantes, notificacoes);
    private final AuthPrincipal user = new AuthPrincipal(1L, "a@a.com", Papel.FINANCEIRO, 7L, UUID.randomUUID());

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
        verifyNoInteractions(notificacoes);
    }

    @Test
    void valorDiferenteVaiParaConferenciaSemBaixar() {
        var r = service.conciliar("12345678909;149,00;10/12/2026", user);

        assertThat(r.baixados()).isZero();
        assertThat(r.emConferencia()).isEqualTo(1);
        assertThat(mensalidade.getStatus()).isEqualTo(StatusMensalidade.ABERTA);
    }

    @Test
    void conferenciaAvisaFinanceiroEAdminMenosQuemImportou() {
        service.conciliar("12345678909;149,00;10/12/2026\n99999999999;150,00;10/12/2026", user);

        verify(notificacoes).avisar(eq(Set.of(Papel.ADMIN, Papel.FINANCEIRO)), eq(1L), eq("2 pagamentos para conferir"), any(),
                eq("/cobrancas/pagamentos"));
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
        when(pagamentos.existsByChaveExterna(any())).thenReturn(true);

        var r = service.conciliar("12345678909;150,00;10/12/2026", user);

        assertThat(r.duplicados()).isEqualTo(1);
        assertThat(r.baixados()).isZero();
        assertThat(mensalidade.getStatus()).isEqualTo(StatusMensalidade.ABERTA);
    }

    @Test
    void linhaImportadaAntesDaChaveExternaContinuaDuplicada() {
        when(pagamentos.existsByDocumentoInformadoAndValorAndPagoEmAndOrigemAndChaveExternaIsNull(eq("12345678909"),
                any(), any(), eq(OrigemPagamento.PLANILHA))).thenReturn(true);

        var r = service.conciliar("12345678909;150,00;10/12/2026", user);

        assertThat(r.duplicados()).isEqualTo(1);
        verify(pagamentos, never()).save(any());
    }

    @Test
    void doisPagamentosIguaisNoMesmoArquivoEntramOsDois() {
        Mensalidade novembro = new Mensalidade(10L, 1L, LocalDate.of(2026, 11, 1), new BigDecimal("150.00"), LocalDate.of(2026, 11, 5));
        when(mensalidades.findByClienteIdAndStatusOrderByCompetenciaAsc(any(), eq(StatusMensalidade.ABERTA)))
                .thenReturn(List.of(novembro, mensalidade))
                .thenReturn(List.of(mensalidade));

        var r = service.conciliar("12345678909;150,00;10/12/2026\n12345678909;150,00;10/12/2026", user);

        assertThat(r.baixados()).isEqualTo(2);
        assertThat(r.duplicados()).isZero();
        assertThat(novembro.getStatus()).isEqualTo(StatusMensalidade.PAGA);
        assertThat(mensalidade.getStatus()).isEqualTo(StatusMensalidade.PAGA);
        ArgumentCaptor<Pagamento> salvos = ArgumentCaptor.forClass(Pagamento.class);
        verify(pagamentos, times(2)).save(salvos.capture());
        assertThat(salvos.getAllValues()).extracting(Pagamento::getChaveExterna).doesNotHaveDuplicates();
    }

    @Test
    void reenviarArquivoComLinhasIguaisNaoDuplicaNenhuma() {
        when(pagamentos.existsByChaveExterna(any())).thenReturn(true);

        var r = service.conciliar("12345678909;150,00;10/12/2026\n12345678909;150,00;10/12/2026", user);

        assertThat(r.duplicados()).isEqualTo(2);
        verify(pagamentos, never()).save(any());
    }

    @Test
    void primeiraOcorrenciaMantemAChaveDosArquivosJaImportados() {
        service.conciliar("12345678909;150,00;10/12/2026", user);

        String esperada = "planilha:" + com.jaasielsilva.parkingpro.shared.Hashing.sha256Hex("12345678909:150.00:2026-12-10");
        verify(pagamentos).existsByChaveExterna(esperada);
    }

    @Test
    void rejeitadoVoltaParaAConferencia() {
        Pagamento p = emConferencia("150.00", "12345678909");
        service.rejeitar(5L, "engano", user);

        service.reabrir(5L, user);

        assertThat(p.getStatus()).isEqualTo(StatusPagamento.EM_CONFERENCIA);
        assertThat(p.getObservacao()).contains("Devolvido");
    }

    @Test
    void soRejeitadoPodeVoltarParaAConferencia() {
        emConferencia("150.00", "12345678909");

        assertThatThrownBy(() -> service.reabrir(5L, user)).isInstanceOf(BusinessException.class);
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

        assertThatThrownBy(() -> p.confirmar("x", null)).isInstanceOf(BusinessException.class);
    }

    private Pagamento emConferencia(String valor, String documento) {
        Pagamento p = new Pagamento(new BigDecimal(valor), java.time.Instant.now(), OrigemPagamento.PLANILHA,
                StatusPagamento.EM_CONFERENCIA, documento, null, 1L);
        when(pagamentos.findById(5L)).thenReturn(Optional.of(p));
        when(mensalidades.findById(9L)).thenReturn(Optional.of(mensalidade));
        when(clientes.findById(1L)).thenReturn(Optional.of(cliente));
        return p;
    }

    @Test
    void conferenciaComValorDiferenteExigeMotivoEGuardaADiferenca() {
        Pagamento p = emConferencia("145.50", "12345678909");

        assertThatThrownBy(() -> service.confirmar(5L, 9L, "  ", user)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("diferente");
        assertThat(mensalidade.getStatus()).isEqualTo(StatusMensalidade.ABERTA);
        assertThat(p.getStatus()).isEqualTo(StatusPagamento.EM_CONFERENCIA);

        service.confirmar(5L, 9L, "Desconto combinado", user);
        assertThat(mensalidade.getStatus()).isEqualTo(StatusMensalidade.PAGA);
        assertThat(p.getAjuste()).isEqualByComparingTo("-4.50");
        assertThat(p.getObservacao()).isEqualTo("Desconto combinado");
    }

    @Test
    void conferenciaDeOutroPagadorExigeMotivo() {
        emConferencia("150.00", "98765432100");

        assertThatThrownBy(() -> service.confirmar(5L, 9L, null, user)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("documento");
        assertThat(mensalidade.getStatus()).isEqualTo(StatusMensalidade.ABERTA);
    }

    @Test
    void conferenciaComValorEPagadorIguaisNaoPedeMotivo() {
        Pagamento p = emConferencia("150.00", "12345678909");

        service.confirmar(5L, 9L, null, user);

        assertThat(p.getStatus()).isEqualTo(StatusPagamento.CONFIRMADO);
        assertThat(p.getAjuste()).isNull();
    }

    @Test
    void planilhaComBaixaManualRecenteVaiParaConferenciaEmVezDeQuitarOutroMes() {
        when(pagamentos.existsByClienteIdAndValorAndOrigemAndStatusAndPagoEmBetween(any(), any(),
                eq(OrigemPagamento.MANUAL), eq(StatusPagamento.CONFIRMADO), any(), any())).thenReturn(true);

        var r = service.conciliar("12345678909;150,00;10/12/2026", user);

        assertThat(r.baixados()).isZero();
        assertThat(r.emConferencia()).isEqualTo(1);
        assertThat(mensalidade.getStatus()).isEqualTo(StatusMensalidade.ABERTA);
    }

    @Test
    void baixaManualComDataFuturaERecusada() {
        when(mensalidades.findById(9L)).thenReturn(Optional.of(mensalidade));
        when(clientes.findById(1L)).thenReturn(Optional.of(cliente));

        assertThatThrownBy(() -> service.baixaManual(9L, com.jaasielsilva.parkingpro.shared.Fuso.hoje().plusDays(1), user))
                .isInstanceOf(BusinessException.class);
        assertThat(mensalidade.getStatus()).isEqualTo(StatusMensalidade.ABERTA);
    }
}
