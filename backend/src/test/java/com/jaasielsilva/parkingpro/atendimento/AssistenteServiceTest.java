package com.jaasielsilva.parkingpro.atendimento;

import com.jaasielsilva.parkingpro.cliente.Cliente;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.notificacao.NotificacaoService;
import com.jaasielsilva.parkingpro.user.Papel;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Fluxo do bot sem banco: o que responde, o que grava e quando fica quieto. */
class AssistenteServiceTest {

    private static final String TEL = "5511988887777";

    private final AtendimentoConfigRepository configs = mock(AtendimentoConfigRepository.class);
    private final ConversaRepository conversas = mock(ConversaRepository.class);
    private final MensagemRepository mensagens = mock(MensagemRepository.class);
    private final PedidoRepository pedidos = mock(PedidoRepository.class);
    private final ClienteRepository clientes = mock(ClienteRepository.class);
    private final FilaEnvio fila = mock(FilaEnvio.class);
    private final TravaContato trava = mock(TravaContato.class);
    private final NotificacaoService notificacoes = mock(NotificacaoService.class);
    private final AssistenteService bot =
            new AssistenteService(configs, conversas, mensagens, pedidos, clientes, fila, trava, notificacoes);

    private final List<Mensagem> gravadas = new ArrayList<>();
    private final AtomicLong ids = new AtomicLong(100);
    private AtendimentoConfig config;
    private Conversa conversa;

    @BeforeEach
    void setUp() {
        config = new AtendimentoConfig();
        config.setAtivo(true);
        config.setCanal("waha");
        config.setInstancia("sessao1");
        when(configs.findFirstByOrderByIdAsc()).thenReturn(Optional.of(config));
        when(conversas.findByTelefone(TEL)).thenAnswer(i -> Optional.ofNullable(conversa));
        when(conversas.save(any(Conversa.class))).thenAnswer(i -> {
            conversa = i.getArgument(0);
            ReflectionTestUtils.setField(conversa, "id", 7L);
            conversa.setUltimaInteracao(Instant.now());
            return conversa;
        });
        when(mensagens.save(any(Mensagem.class))).thenAnswer(i -> {
            Mensagem m = i.getArgument(0);
            ReflectionTestUtils.setField(m, "id", ids.incrementAndGet());
            gravadas.add(m);
            return m;
        });
        when(clientes.findAtivosPorTelefones(any())).thenReturn(List.of());
        when(pedidos.save(any(Pedido.class))).thenAnswer(i -> i.getArgument(0));
    }

    private String ultimaResposta() {
        return gravadas.stream().filter(m -> m.getDirecao().equals(Mensagem.SAIDA)).reduce((a, b) -> b).orElseThrow().getConteudo();
    }

    private boolean enviar(String texto) {
        return bot.receber(TEL, "Joao", texto, null);
    }

    @Test
    void primeiraMensagemMostraOMenuEEnfileiraAResposta() {
        assertThat(enviar("oi")).isTrue();

        assertThat(ultimaResposta()).contains("assistente virtual").contains("*1* - Falar com a equipe");
        assertThat(conversa.getEstado()).isEqualTo(EstadoConversa.MENU);
        verify(trava).travar(TEL);
        verify(fila).enfileirar(anyLong(), eq("waha"), eq("sessao1"), eq(TEL));
    }

    @Test
    void opcaoUmPedeOMotivoEOMotivoAbreOPedido() {
        enviar("oi");
        enviar("1");
        assertThat(conversa.getEstado()).isEqualTo(EstadoConversa.AGUARDANDO_MOTIVO);
        assertThat(ultimaResposta()).contains("motivo");

        enviar("Preciso da segunda via do boleto");

        ArgumentCaptor<Pedido> p = ArgumentCaptor.forClass(Pedido.class);
        verify(pedidos).save(p.capture());
        assertThat(p.getValue().getMotivo()).isEqualTo("Preciso da segunda via do boleto");
        assertThat(p.getValue().getTelefone()).isEqualTo(TEL);
        assertThat(p.getValue().getNome()).isEqualTo("Joao");
        assertThat(p.getValue().getStatus()).isEqualTo(StatusPedido.NOVO);
        assertThat(conversa.getEstado()).isEqualTo(EstadoConversa.FINALIZADO);
        assertThat(ultimaResposta()).contains("Anotado");
        verify(notificacoes).avisar(eq(Set.of(Papel.values())), eq(null), eq("Novo pedido no atendimento"), any(), eq("/atendimento"));
    }

    @Test
    void palavraChaveTambemEscolheAOpcao() {
        enviar("oi");
        enviar("Equipe");
        assertThat(conversa.getEstado()).isEqualTo(EstadoConversa.AGUARDANDO_MOTIVO);
    }

    @Test
    void opcaoInvalidaRepeteOMenu() {
        enviar("oi");
        enviar("9");
        assertThat(conversa.getEstado()).isEqualTo(EstadoConversa.MENU);
        assertThat(ultimaResposta()).contains("*1* - Falar com a equipe");
    }

    @Test
    void motivoCurtoPedeMaisDetalheSemAbrirPedido() {
        enviar("oi");
        enviar("1");
        enviar("ok");
        verify(pedidos, never()).save(any());
        assertThat(conversa.getEstado()).isEqualTo(EstadoConversa.AGUARDANDO_MOTIVO);
        assertThat(ultimaResposta()).contains("um pouco mais");
    }

    @Test
    void menuReiniciaEmQualquerPonto() {
        enviar("oi");
        enviar("1");
        enviar("menu");
        assertThat(conversa.getEstado()).isEqualTo(EstadoConversa.MENU);
        assertThat(ultimaResposta()).contains("*1* - Falar com a equipe");
    }

    @Test
    void depoisDeFinalizarUmNumeroJaEscolheAOpcao() {
        enviar("oi");
        conversa.setEstado(EstadoConversa.FINALIZADO);
        enviar("1");
        assertThat(conversa.getEstado()).isEqualTo(EstadoConversa.AGUARDANDO_MOTIVO);
    }

    @Test
    void naoAbreSegundoPedidoEnquantoHouverUmNovo() {
        enviar("oi");
        enviar("1");
        when(pedidos.existsByConversaIdAndStatus(7L, StatusPedido.NOVO)).thenReturn(true);
        enviar("De novo, quero falar sobre a vaga");
        verify(pedidos, never()).save(any());
        assertThat(ultimaResposta()).contains("pedido seu em aberto");
        verifyNoInteractions(notificacoes);
    }

    @Test
    void sessaoExpiradaVoltaAoMenu() {
        enviar("oi");
        enviar("1");
        conversa.setUltimaInteracao(Instant.now().minus(AssistenteService.TIMEOUT_SESSAO).minusSeconds(60));
        enviar("Quero cancelar meu contrato");
        verify(pedidos, never()).save(any());
        assertThat(conversa.getEstado()).isEqualTo(EstadoConversa.MENU);
    }

    @Test
    void mensagemDuplicadaNaoEProcessada() {
        when(mensagens.existsByExternalId("wamid.1")).thenReturn(true);
        assertThat(bot.receber(TEL, "Joao", "oi", "wamid.1")).isFalse();
        verify(mensagens, never()).save(any());
        verify(fila, never()).enfileirar(anyLong(), any(), any(), any());
    }

    @Test
    void botDesligadoGuardaAMensagemMasNaoResponde() {
        config.setAtivo(false);
        assertThat(enviar("oi")).isFalse();
        assertThat(gravadas).hasSize(1);
        assertThat(gravadas.get(0).getDirecao()).isEqualTo(Mensagem.ENTRADA);
        verify(fila, never()).enfileirar(anyLong(), any(), any(), any());
    }

    @Test
    void semConfiguracaoDoTenantNaoFazNada() {
        when(configs.findFirstByOrderByIdAsc()).thenReturn(Optional.empty());
        assertThat(enviar("oi")).isFalse();
        verify(mensagens, never()).save(any());
    }

    @Test
    void clienteConhecidoPeloTelefoneEChamadoPeloPrimeiroNomeEFicaVinculado() {
        Cliente maria = new Cliente(10L, "Maria da Silva", "12345678909", null, "(11) 98888-7777", new BigDecimal("150.00"), 5);
        ReflectionTestUtils.setField(maria, "id", 55L);
        when(clientes.findAtivosPorTelefones(any())).thenReturn(List.of(maria));

        enviar("oi");

        assertThat(ultimaResposta()).startsWith("Ola, Maria!");
        assertThat(conversa.getClienteId()).isEqualTo(55L);
        assertThat(ultimaResposta()).doesNotContain("12345678909").doesNotContain("Silva");
    }

    @Test
    void telefoneDeDoisClientesNaoVinculaNinguem() {
        Cliente a = new Cliente(10L, "Ana", "11111111111", null, null, BigDecimal.TEN, 5);
        Cliente b = new Cliente(10L, "Bia", "22222222222", null, null, BigDecimal.TEN, 5);
        when(clientes.findAtivosPorTelefones(any())).thenReturn(List.of(a, b));

        enviar("oi");

        assertThat(conversa.getClienteId()).isNull();
        assertThat(ultimaResposta()).startsWith("Ola!");
    }
}
