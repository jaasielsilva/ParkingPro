package com.jaasielsilva.parkingpro.atendimento.canal;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * Porta de um provedor de WhatsApp (WAHA, Meta Cloud API...). O bot so conhece esta interface: trocar de provedor e escrever
 * uma implementacao nova (um {@code @Component}) e escolher o canal na configuracao do tenant. Regras para quem implementa:
 * <ul>
 *   <li>URL e credenciais do provedor vem so de configuracao do servidor, nunca de dados recebidos;</li>
 *   <li>{@link #enviarTexto} nunca lanca excecao: registra aviso sem telefone/texto e devolve false;</li>
 *   <li>{@link #interpretar} nunca lanca para payload estranho: devolve lista vazia (sem texto, grupo, mensagem propria, status...);</li>
 *   <li>telefone sempre normalizado para digitos com DDI.</li>
 * </ul>
 */
public interface CanalWhatsApp {

    /** Como o webhook descobre de qual tenant e a mensagem. */
    enum Identificacao {
        /** Token secreto por tenant (hash no banco), enviado pelo provedor. */
        TOKEN,
        /** Numero que recebeu a mensagem ({@link MensagemRecebida#instancia()}); exige {@link #autentico}. */
        INSTANCIA
    }

    /** Identificador estavel (minusculo, [a-z0-9-]): vai na URL do webhook e na configuracao do tenant. */
    String id();

    /** Provedor ligado e configurado neste servidor. */
    boolean disponivel();

    /** Envia texto. {@code instancia} = sessao/numero do provedor configurado pelo tenant. true = o provedor aceitou. */
    boolean enviarTexto(String instancia, String telefone, String texto);

    /** Traduz o corpo do webhook do provedor (pode trazer varias mensagens); vazio quando nao houver texto de contato individual. */
    List<MensagemRecebida> interpretar(JsonNode corpo);

    default Identificacao identificacao() {
        return Identificacao.TOKEN;
    }

    /** O provedor realmente enviou esta requisicao (assinatura do corpo etc.). Padrao: true (a prova e o token). */
    default boolean autentico(RequisicaoWebhook requisicao) {
        return true;
    }

    /** Modo TOKEN: segredo do tenant enviado pelo provedor. Padrao: header {@code X-Webhook-Token}. */
    default String token(UnaryOperator<String> cabecalho) {
        return cabecalho.apply("X-Webhook-Token");
    }

    /** Handshake GET de verificacao do webhook (Meta). Devolve o corpo texto da resposta; vazio = recusar. */
    default Optional<String> verificar(UnaryOperator<String> parametro) {
        return Optional.empty();
    }

    /** Valida a sessao/numero informado na configuracao do tenant. Devolve a mensagem de erro, ou vazio se ok. */
    default Optional<String> validarInstancia(String instancia) {
        return Optional.empty();
    }

    default String caminhoWebhook() {
        return "/api/v1/atendimento/webhook/" + id();
    }
}
