package com.jaasielsilva.parkingpro.atendimento;

import com.jaasielsilva.parkingpro.cliente.Cliente;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.notificacao.NotificacaoService;
import com.jaasielsilva.parkingpro.user.Papel;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Bot receptivo: so responde a quem escreveu primeiro. Fluxo simples: menu com poucas opcoes; "falar com a equipe" pede o motivo
 * em uma frase e abre um pedido para a equipe. Identifica o cliente pelo telefone e nunca devolve dado do cadastro (so o primeiro
 * nome). Roda dentro do tenant ja definido pelo webhook autenticado; a resposta vai para a outbox na mesma transacao.
 */
@Service
public class AssistenteService {

    static final Duration TIMEOUT_SESSAO = Duration.ofMinutes(30);
    private static final Set<String> REINICIAR = Set.of("#", "menu", "voltar", "inicio", "início");
    private static final int MOTIVO_MIN = 3;
    private static final int MOTIVO_MAX = 1000;

    /** Opcoes do menu, na ordem exibida. Uma opcao nova (ex.: enviar comprovante) entra aqui e no switch de {@link #noMenu}. */
    enum Opcao {
        EQUIPE("Falar com a equipe", Set.of("equipe", "atendente", "humano", "falar"));

        final String rotulo;
        final Set<String> palavras;

        Opcao(String rotulo, Set<String> palavras) {
            this.rotulo = rotulo;
            this.palavras = palavras;
        }
    }

    private static final List<Opcao> OPCOES = List.of(Opcao.EQUIPE);

    private final AtendimentoConfigRepository configs;
    private final ConversaRepository conversas;
    private final MensagemRepository mensagens;
    private final PedidoRepository pedidos;
    private final ClienteRepository clientes;
    private final FilaEnvio fila;
    private final TravaContato trava;
    private final NotificacaoService notificacoes;

    public AssistenteService(AtendimentoConfigRepository configs, ConversaRepository conversas, MensagemRepository mensagens,
                             PedidoRepository pedidos, ClienteRepository clientes, FilaEnvio fila, TravaContato trava,
                             NotificacaoService notificacoes) {
        this.configs = configs;
        this.conversas = conversas;
        this.mensagens = mensagens;
        this.pedidos = pedidos;
        this.clientes = clientes;
        this.fila = fila;
        this.trava = trava;
        this.notificacoes = notificacoes;
    }

    /**
     * Registra a mensagem recebida e decide a resposta. true = ha resposta na outbox (chamar {@code fila.acordar()} depois do commit).
     * false = nao responder (duplicada, bot desligado). A mensagem e sempre guardada no historico.
     */
    @Transactional
    public boolean receber(String telefone, String nomeContato, String texto, String externalId) {
        trava.travar(telefone);
        if (externalId != null && mensagens.existsByExternalId(externalId)) {
            return false;
        }
        AtendimentoConfig config = configs.findFirstByOrderByIdAsc().orElse(null);
        if (config == null) {
            return false;
        }
        Conversa conversa = conversas.findByTelefone(telefone).orElseGet(() -> conversas.save(new Conversa(telefone)));
        if (nomeContato != null && !nomeContato.isBlank() && conversa.getNomeContato() == null) {
            conversa.setNomeContato(limitar(nomeContato.trim(), 200));
        }
        Optional<Cliente> cliente = clienteDe(conversa, telefone);

        Mensagem entrada = mensagens.save(new Mensagem(conversa.getId(), Mensagem.ENTRADA, Mensagem.CONTATO, texto, externalId));
        boolean expirou = Duration.between(conversa.getUltimaInteracao(), Instant.now()).compareTo(TIMEOUT_SESSAO) > 0;
        conversa.registrar(entrada);
        if (conversa.getSituacao() == SituacaoConversa.EM_ATENDIMENTO) {
            // Um atendente assumiu: o assistente se cala e a mensagem fica para ele (nao lida).
            return false;
        }
        if (conversa.getSituacao() == SituacaoConversa.FINALIZADA) {
            conversa.reabrirParaAssistente();
        }
        if (!config.isAtivo()) {
            return false;
        }
        if (expirou) {
            conversa.setEstado(EstadoConversa.MENU);
        }

        String cmd = texto.trim().toLowerCase(Locale.ROOT);
        if (REINICIAR.contains(cmd)) {
            conversa.setEstado(EstadoConversa.MENU);
            return responder(config, conversa, menu(cliente.orElse(null)));
        }
        String resposta = switch (conversa.getEstado()) {
            case MENU -> noMenu(conversa, cliente.orElse(null), cmd);
            case AGUARDANDO_MOTIVO -> abrirPedido(conversa, cliente.orElse(null), texto);
            case AGUARDANDO_COMPROVANTE, FINALIZADO -> {
                conversa.setEstado(EstadoConversa.MENU);
                yield noMenu(conversa, cliente.orElse(null), cmd);
            }
        };
        return responder(config, conversa, resposta);
    }

    private String noMenu(Conversa conversa, Cliente cliente, String cmd) {
        Optional<Opcao> opcao = escolher(cmd);
        if (opcao.isEmpty()) {
            return menu(cliente);
        }
        return switch (opcao.get()) {
            case EQUIPE -> {
                conversa.setEstado(EstadoConversa.AGUARDANDO_MOTIVO);
                yield "Certo! Em poucas palavras, *qual o motivo do contato?* Assim nossa equipe ja chega com o assunto em maos.";
            }
        };
    }

    private String abrirPedido(Conversa conversa, Cliente cliente, String texto) {
        String motivo = texto.trim();
        if (motivo.length() < MOTIVO_MIN) {
            return "Pode contar um pouco mais? Descreva o motivo do contato em uma frase.";
        }
        conversa.setEstado(EstadoConversa.FINALIZADO);
        if (pedidos.existsByConversaIdAndStatus(conversa.getId(), StatusPedido.NOVO)) {
            return "Ja temos um pedido seu em aberto. Nossa equipe entra em contato em breve.";
        }
        String nome = cliente != null ? cliente.getNome()
                : conversa.getNomeContato() != null ? conversa.getNomeContato() : "Contato sem nome";
        pedidos.save(new Pedido(conversa.getId(), cliente == null ? null : cliente.getId(), limitar(nome, 200),
                conversa.getTelefone(), limitar(motivo, MOTIVO_MAX)));
        notificacoes.avisar(EnumSet.allOf(Papel.class), null, "Novo pedido no atendimento",
                "Um contato pediu para falar com a equipe pelo WhatsApp.", "/atendimento");
        return "Anotado! Nossa equipe entra em contato em breve. Para voltar ao menu, envie *menu*.";
    }

    private static Optional<Opcao> escolher(String cmd) {
        if (cmd.matches("\\d{1,2}")) {
            int n = Integer.parseInt(cmd);
            return n >= 1 && n <= OPCOES.size() ? Optional.of(OPCOES.get(n - 1)) : Optional.empty();
        }
        return OPCOES.stream().filter(o -> o.palavras.contains(cmd)).findFirst();
    }

    private String menu(Cliente cliente) {
        StringBuilder sb = new StringBuilder("Ola");
        if (cliente != null) {
            sb.append(", ").append(primeiroNome(cliente.getNome()));
        }
        sb.append("! Sou o assistente virtual do estacionamento. Como posso ajudar?\n");
        for (int i = 0; i < OPCOES.size(); i++) {
            sb.append("\n*").append(i + 1).append("* - ").append(OPCOES.get(i).rotulo);
        }
        return sb.append("\n\nResponda com o numero da opcao.").toString();
    }

    private boolean responder(AtendimentoConfig config, Conversa conversa, String texto) {
        Mensagem saida = mensagens.save(new Mensagem(conversa.getId(), Mensagem.SAIDA, Mensagem.BOT, texto, null));
        conversa.registrar(saida);
        fila.enfileirar(saida.getId(), config.getCanal(), config.getInstancia(), conversa.getTelefone());
        return true;
    }

    /** Cliente da conversa; sem vinculo, procura pelo telefone e so vincula se houver exatamente um cliente ativo com ele. */
    private Optional<Cliente> clienteDe(Conversa conversa, String telefone) {
        if (conversa.getClienteId() != null) {
            // Excluido nao conta: quem voltou a ser cliente e achado pelo telefone, no cadastro novo.
            Optional<Cliente> vinculado = clientes.findVigente(conversa.getClienteId());
            if (vinculado.isPresent()) {
                return vinculado;
            }
        }
        List<Cliente> achados = clientes.findAtivosPorTelefones(Telefone.candidatos(telefone));
        if (achados.size() != 1) {
            return Optional.empty();
        }
        conversa.setClienteId(achados.get(0).getId());
        return Optional.of(achados.get(0));
    }

    private static String primeiroNome(String nome) {
        String n = nome.trim();
        int espaco = n.indexOf(' ');
        return espaco > 0 ? n.substring(0, espaco) : n;
    }

    private static String limitar(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }
}
