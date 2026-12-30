package com.jaasielsilva.parkingpro.atendimento;

import com.jaasielsilva.parkingpro.atendimento.canal.CanaisWhatsApp;
import com.jaasielsilva.parkingpro.atendimento.canal.CanalWhatsApp;
import com.jaasielsilva.parkingpro.audit.AuditService;
import com.jaasielsilva.parkingpro.audit.TipoEvento;
import com.jaasielsilva.parkingpro.cliente.Cliente;
import com.jaasielsilva.parkingpro.cliente.ClienteRepository;
import com.jaasielsilva.parkingpro.mensalidade.Mensalidade;
import com.jaasielsilva.parkingpro.mensalidade.MensalidadeRepository;
import com.jaasielsilva.parkingpro.mensalidade.StatusMensalidade;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import com.jaasielsilva.parkingpro.shared.Documento;
import com.jaasielsilva.parkingpro.user.Papel;
import com.jaasielsilva.parkingpro.user.UsuarioRepository;
import jakarta.persistence.EntityManager;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;

/**
 * Caixa de conversas da equipe: lista por cliente, historico, assumir, responder e finalizar. As acoes que mudam a conversa
 * pegam a mesma trava do bot (por contato), entao um atendente que assume e uma mensagem que chega nao se atropelam.
 * Respostas vao para a outbox na mesma transacao; quem chama deve acordar a fila depois do commit.
 */
@Service
public class ConversaService {

    public static final String ENCERRAMENTO = "Atendimento encerrado. Quando precisar, é só escrever. 👋";
    private static final int PAGINA_MAX = 100;
    private static final int TEXTO_MAX = 2000;

    public enum Filtro { TODAS, NAO_LIDAS, EM_ATENDIMENTO, FINALIZADAS }

    public record Resumo(Long id, String nome, String telefone, Long clienteId, SituacaoConversa situacao, int naoLidas,
                         String previa, Long atendenteId, String atendenteNome, Instant ultimaInteracao) {
    }

    public record Contagens(long todas, long naoLidas, long emAtendimento, long finalizadas) {
    }

    public record Lista(List<Resumo> itens, long total, int pagina, int paginas, Contagens contagens) {
    }

    public record MensagemView(Long id, String direcao, String origem, String conteudo, Instant criadoEm) {
        static MensagemView of(Mensagem m) {
            return new MensagemView(m.getId(), m.getDirecao(), m.getOrigem(), m.getConteudo(), m.getCriadoEm());
        }
    }

    /** O que esta em aberto vai nulo para o operador: divida e assunto do financeiro. */
    public record ClienteView(Long id, String nome, String documento, String placa,
                              BigDecimal valorMensalidade, Integer mensalidadesAbertas, BigDecimal totalAberto) {
    }

    public record PedidoView(Long id, String motivo, StatusPedido status, String observacao, Instant criadoEm) {
    }

    public record Detalhe(Resumo conversa, ClienteView cliente, List<PedidoView> pedidos) {
    }

    /** Resultado de uma acao: o que mudou e se ha mensagem na outbox para enviar (acordar a fila). */
    public record Acao<T>(T resultado, boolean enviar) {
    }

    private final ConversaRepository conversas;
    private final MensagemRepository mensagens;
    private final PedidoRepository pedidos;
    private final ClienteRepository clientes;
    private final MensalidadeRepository mensalidades;
    private final AtendimentoConfigRepository configs;
    private final UsuarioRepository usuarios;
    private final CanaisWhatsApp canais;
    private final FilaEnvio fila;
    private final TravaContato trava;
    private final EntityManager em;
    private final AuditService audit;

    public ConversaService(ConversaRepository conversas, MensagemRepository mensagens, PedidoRepository pedidos,
                           ClienteRepository clientes, MensalidadeRepository mensalidades, AtendimentoConfigRepository configs,
                           UsuarioRepository usuarios, CanaisWhatsApp canais, FilaEnvio fila, TravaContato trava,
                           EntityManager em, AuditService audit) {
        this.conversas = conversas;
        this.mensagens = mensagens;
        this.pedidos = pedidos;
        this.clientes = clientes;
        this.mensalidades = mensalidades;
        this.configs = configs;
        this.usuarios = usuarios;
        this.canais = canais;
        this.fila = fila;
        this.trava = trava;
        this.em = em;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public Lista listar(Filtro filtro, String busca, int pagina, int tamanho) {
        var situacoes = switch (filtro) {
            case EM_ATENDIMENTO -> EnumSet.of(SituacaoConversa.EM_ATENDIMENTO);
            case FINALIZADAS -> EnumSet.of(SituacaoConversa.FINALIZADA);
            case TODAS, NAO_LIDAS -> EnumSet.allOf(SituacaoConversa.class);
        };
        String q = busca == null ? "" : busca.trim().toLowerCase(java.util.Locale.ROOT);
        if (q.length() > 100) {
            q = q.substring(0, 100);
        }
        String digitos = q.replaceAll("\\D", "");
        // Dois ou menos digitos casariam quase todo telefone: so vale a partir de 3.
        String padraoTel = digitos.length() >= 3 ? "%" + digitos + "%" : "";
        Page<Conversa> page = conversas.listar(situacoes, filtro == Filtro.NAO_LIDAS, q.isEmpty() ? "" : "%" + escapar(q) + "%",
                padraoTel, PageRequest.of(Math.max(pagina, 0), Math.min(Math.max(tamanho, 1), PAGINA_MAX)));
        List<Conversa> itens = page.getContent();
        var nomes = nomesDeClientes(itens);
        Contagens contagens = new Contagens(conversas.count(), conversas.countByNaoLidasGreaterThan(0),
                conversas.countBySituacao(SituacaoConversa.EM_ATENDIMENTO), conversas.countBySituacao(SituacaoConversa.FINALIZADA));
        return new Lista(itens.stream().map(c -> resumo(c, nomes.get(c.getClienteId()))).toList(), page.getTotalElements(),
                page.getNumber(), page.getTotalPages(), contagens);
    }

    @Transactional(readOnly = true)
    public Detalhe detalhe(Long id, AuthPrincipal user) {
        Conversa c = buscar(id);
        Cliente cliente = c.getClienteId() == null ? null : clientes.findById(c.getClienteId()).orElse(null);
        ClienteView cv = null;
        // Excluido: a conversa mantem o nome (historico), mas nao mostra o cadastro.
        if (cliente != null && !cliente.isExcluido()) {
            List<Mensalidade> abertas = mensalidades.findByClienteIdAndStatusOrderByCompetenciaAsc(cliente.getId(),
                    StatusMensalidade.ABERTA);
            BigDecimal total = abertas.stream().map(Mensalidade::getValor).reduce(BigDecimal.ZERO, BigDecimal::add);
            boolean gestao = user.papel() != Papel.USER;
            cv = new ClienteView(cliente.getId(), cliente.getNome(), Documento.mascarar(cliente.getDocumento()), cliente.getPlaca(),
                    cliente.getValorMensalidade(), gestao ? abertas.size() : null, gestao ? total : null);
        }
        List<PedidoView> ps = pedidos.findByConversaIdOrderByIdDesc(c.getId()).stream()
                .map(p -> new PedidoView(p.getId(), p.getMotivo(), p.getStatus(), p.getObservacao(), p.getCriadoEm())).toList();
        return new Detalhe(resumo(c, cliente == null ? null : cliente.getNome()), cv, ps);
    }

    /** Sem {@code depoisDe}: as ultimas 200, em ordem. Com ele: so as mais novas (a tela consulta de tempos em tempos). */
    @Transactional(readOnly = true)
    public List<MensagemView> mensagens(Long id, Long depoisDe) {
        buscar(id);
        List<Mensagem> lista;
        if (depoisDe == null) {
            lista = new ArrayList<>(mensagens.findTop200ByConversaIdOrderByIdDesc(id));
            Collections.reverse(lista);
        } else {
            lista = mensagens.findByConversaIdAndIdGreaterThanOrderByIdAsc(id, depoisDe);
        }
        return lista.stream().map(MensagemView::of).toList();
    }

    @Transactional
    public void marcarLida(Long id) {
        buscar(id).marcarLida();
    }

    @Transactional
    public Resumo assumir(Long id, AuthPrincipal user) {
        Conversa c = travada(id);
        if (c.getSituacao() == SituacaoConversa.FINALIZADA) {
            throw BusinessException.conflict("Conversa finalizada: ela volta para o assistente quando o contato escrever");
        }
        if (c.getSituacao() == SituacaoConversa.EM_ATENDIMENTO && !user.userId().equals(c.getAtendenteId())) {
            throw BusinessException.conflict("Conversa já assumida por " + c.getAtendenteNome());
        }
        if (c.getSituacao() != SituacaoConversa.EM_ATENDIMENTO) {
            String nome = usuarios.findById(user.userId()).map(u -> u.getNome()).orElse("Atendente");
            c.assumir(user.userId(), nome);
            pedidos.findByConversaIdAndStatusNot(c.getId(), StatusPedido.RESOLVIDO).stream()
                    .filter(p -> p.getStatus() == StatusPedido.NOVO)
                    .forEach(p -> p.atualizar(StatusPedido.EM_ATENDIMENTO, p.getObservacao()));
            registrar(TipoEvento.ATENDIMENTO_CONVERSA_ASSUMIDA, user, "conversa=" + id);
        }
        c.marcarLida();
        return resumo(c, nomeCliente(c));
    }

    @Transactional
    public Acao<MensagemView> responder(Long id, String texto, AuthPrincipal user) {
        String t = texto == null ? "" : texto.trim();
        if (t.isEmpty()) {
            throw BusinessException.badRequest("Escreva a mensagem");
        }
        if (t.length() > TEXTO_MAX) {
            throw BusinessException.badRequest("Mensagem longa demais (máximo " + TEXTO_MAX + " caracteres)");
        }
        Conversa c = travada(id);
        if (c.getSituacao() != SituacaoConversa.EM_ATENDIMENTO) {
            throw BusinessException.conflict("Assuma a conversa para responder");
        }
        if (!user.userId().equals(c.getAtendenteId()) && user.papel() != Papel.ADMIN) {
            throw BusinessException.conflict("Conversa assumida por " + c.getAtendenteNome());
        }
        AtendimentoConfig config = canalPronto();
        Mensagem m = mensagens.save(new Mensagem(c.getId(), Mensagem.SAIDA, Mensagem.ATENDENTE, t, null));
        c.registrar(m);
        c.marcarLida();
        fila.enfileirar(m.getId(), config.getCanal(), config.getInstancia(), c.getTelefone());
        registrar(TipoEvento.ATENDIMENTO_MENSAGEM_ENVIADA, user, "conversa=" + id + " mensagem=" + m.getId());
        return new Acao<>(MensagemView.of(m), true);
    }

    @Transactional
    public Acao<Resumo> finalizar(Long id, AuthPrincipal user) {
        Conversa c = travada(id);
        boolean enviar = false;
        if (c.getSituacao() != SituacaoConversa.FINALIZADA) {
            AtendimentoConfig config = configs.findFirstByOrderByIdAsc().orElse(null);
            // Sem canal funcionando ainda da para encerrar: so nao ha aviso ao contato.
            if (config != null && canais.porId(config.getCanal()).map(CanalWhatsApp::disponivel).orElse(false)) {
                Mensagem m = mensagens.save(new Mensagem(c.getId(), Mensagem.SAIDA, Mensagem.BOT, ENCERRAMENTO, null));
                c.registrar(m);
                fila.enfileirar(m.getId(), config.getCanal(), config.getInstancia(), c.getTelefone());
                enviar = true;
            }
            c.finalizar();
            pedidos.findByConversaIdAndStatusNot(c.getId(), StatusPedido.RESOLVIDO)
                    .forEach(p -> p.atualizar(StatusPedido.RESOLVIDO, p.getObservacao()));
            registrar(TipoEvento.ATENDIMENTO_CONVERSA_FINALIZADA, user, "conversa=" + id);
        }
        c.marcarLida();
        return new Acao<>(resumo(c, nomeCliente(c)), enviar);
    }

    /** So ids: o texto da conversa nunca vai para a auditoria. */
    private void registrar(TipoEvento tipo, AuthPrincipal user, String detalhe) {
        audit.sucesso(tipo, user.userId(), user.tenantId(), detalhe);
    }

    /** Acorda a fila de envio; chamar depois do commit. */
    public void acordarFila() {
        fila.acordar();
    }

    private AtendimentoConfig canalPronto() {
        AtendimentoConfig config = configs.findFirstByOrderByIdAsc()
                .orElseThrow(() -> BusinessException.conflict("Configure o canal do WhatsApp antes de responder"));
        if (!canais.porId(config.getCanal()).map(CanalWhatsApp::disponivel).orElse(false)) {
            throw BusinessException.conflict("O canal do WhatsApp não está disponível neste servidor");
        }
        return config;
    }

    private Conversa buscar(Long id) {
        return conversas.findById(id).orElseThrow(() -> BusinessException.notFound("Conversa não encontrada"));
    }

    /** Carrega a conversa, pega a trava do contato e le de novo (o bot pode ter mexido nela enquanto esperavamos). */
    private Conversa travada(Long id) {
        Conversa c = buscar(id);
        trava.travar(c.getTelefone());
        em.refresh(c);
        return c;
    }

    private String nomeCliente(Conversa c) {
        return c.getClienteId() == null ? null : clientes.findById(c.getClienteId()).map(Cliente::getNome).orElse(null);
    }

    private java.util.Map<Long, String> nomesDeClientes(List<Conversa> itens) {
        var ids = itens.stream().map(Conversa::getClienteId).filter(java.util.Objects::nonNull).distinct().toList();
        java.util.Map<Long, String> nomes = new java.util.HashMap<>();
        if (!ids.isEmpty()) {
            clientes.findAllById(ids).forEach(k -> nomes.put(k.getId(), k.getNome()));
        }
        return nomes;
    }

    private static Resumo resumo(Conversa c, String nomeCliente) {
        String nome = nomeCliente != null ? nomeCliente
                : c.getNomeContato() != null && !c.getNomeContato().isBlank() ? c.getNomeContato() : c.getTelefone();
        return new Resumo(c.getId(), nome, c.getTelefone(), c.getClienteId(), c.getSituacao(), c.getNaoLidas(), c.getPrevia(),
                c.getAtendenteId(), c.getAtendenteNome(), c.getUltimaInteracao());
    }

    private static String escapar(String s) {
        return s.replace("!", "!!").replace("%", "!%").replace("_", "!_").replace("[", "![");
    }
}
