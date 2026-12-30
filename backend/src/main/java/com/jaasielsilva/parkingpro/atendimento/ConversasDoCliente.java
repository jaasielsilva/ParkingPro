package com.jaasielsilva.parkingpro.atendimento;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/** Conversas do WhatsApp de um mensalista, para os pedidos do titular (LGPD, art. 18): exportar e eliminar. */
@Service
public class ConversasDoCliente {

    public record Fala(Instant em, String autor, String texto) {
    }

    public record Conversado(String telefone, String nomeContato, List<Fala> mensagens, List<String> pedidos) {
    }

    private final ConversaRepository conversas;
    private final MensagemRepository mensagens;
    private final PedidoRepository pedidos;
    private final FilaEnvio fila;

    public ConversasDoCliente(ConversaRepository conversas, MensagemRepository mensagens, PedidoRepository pedidos,
                              FilaEnvio fila) {
        this.conversas = conversas;
        this.mensagens = mensagens;
        this.pedidos = pedidos;
        this.fila = fila;
    }

    @Transactional(readOnly = true)
    public List<Conversado> exportar(Long clienteId, String telefone) {
        return doCliente(clienteId, telefone).stream().map(c -> new Conversado(c.getTelefone(), c.getNomeContato(),
                mensagens.findByConversaIdOrderByIdAsc(c.getId()).stream()
                        .map(m -> new Fala(m.getCriadoEm(), m.getOrigem(), m.getConteudo())).toList(),
                pedidos.findByConversaIdOrderByIdDesc(c.getId()).stream().map(Pedido::getMotivo).toList())).toList();
    }

    @Transactional
    public void apagarDoCliente(Long clienteId, String telefone) {
        for (Conversa c : doCliente(clienteId, telefone)) {
            fila.esquecer(c.getId());
            pedidos.deleteAll(pedidos.findByConversaIdOrderByIdDesc(c.getId()));
            mensagens.deleteAll(mensagens.findByConversaIdOrderByIdAsc(c.getId()));
            conversas.delete(c);
        }
    }

    /** Pelo vinculo ou pelo numero: a conversa pode ter comecado antes de o telefone entrar no cadastro. */
    private List<Conversa> doCliente(Long clienteId, String telefone) {
        String digitos = Telefone.digitos(telefone);
        return conversas.findByClienteIdOrTelefoneIn(clienteId, digitos == null ? List.of() : Telefone.candidatos(digitos));
    }
}
