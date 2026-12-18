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
        when(pagamentos.existsByDocumentoInformadoAndValorAndPagoEm(eq("12345678909"), any(), any())).thenReturn(true);

        var r = service.conciliar("12345678909;150,00;10/12/2026", user);

        assertThat(r.duplicados()).isEqualTo(1);
        assertThat(r.baixados()).isZero();
        assertThat(mensalidade.getStatus()).isEqualTo(StatusMensalidade.ABERTA);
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
