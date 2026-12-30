package com.jaasielsilva.parkingpro.cobranca;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** Um Asaas de mentira, com memoria: aceita as mesmas chamadas e deixa o teste mudar a situacao das cobrancas. */
final class AsaasFalso {

    private static final ObjectMapper JSON = new ObjectMapper();

    final Map<String, ObjectNode> cobrancas = new ConcurrentHashMap<>();
    final Map<String, ObjectNode> clientes = new ConcurrentHashMap<>();
    final Map<String, ObjectNode> webhooks = new ConcurrentHashMap<>();
    final Set<String> chavesRecusadas = ConcurrentHashMap.newKeySet();
    final AtomicInteger criadas = new AtomicInteger();
    /** Responde 503 a tudo. */
    volatile boolean foraDoAr;
    /** Cria a cobranca, mas a resposta se perde. */
    volatile boolean perderResposta;
    /** Mensagem de recusa (400) para criar cobranca ou estornar. */
    volatile String recusar;
    private final AtomicInteger seq = new AtomicInteger();
    private final HttpServer servidor;

    AsaasFalso() {
        try {
            servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        servidor.createContext("/", this::tratar);
        servidor.start();
    }

    String url() {
        return "http://127.0.0.1:" + servidor.getAddress().getPort();
    }

    /** A conta e o trecho entre o prefixo da chave e o ultimo "_". */
    private static String carteira(String chave) {
        return chave.substring("$aact_hmlg_".length(), chave.lastIndexOf('_'));
    }

    void situacao(String id, String status, String forma) {
        ObjectNode c = cobrancas.get(id);
        c.put("status", status).put("paymentDate", "2026-12-20");
        if (forma != null) {
            c.put("billingType", forma);
        }
    }

    private void tratar(HttpExchange x) throws IOException {
        String chave = x.getRequestHeaders().getFirst("access_token");
        byte[] corpo = x.getRequestBody().readAllBytes();
        int status = 200;
        String resposta;
        try {
            if (foraDoAr) {
                throw new Recusa(503, "fora do ar");
            }
            if (chave == null || chavesRecusadas.contains(chave)) {
                throw new Recusa(401, "chave");
            }
            if (corpo.length > 0 && x.getRequestHeaders().getFirst("Content-Length") == null) {
                throw new Recusa(411, "tamanho");
            }
            resposta = rota(x.getRequestMethod(), x.getRequestURI().getPath(), x.getRequestURI().getRawQuery(), carteira(chave),
                    corpo.length == 0 ? JSON.createObjectNode() : JSON.readTree(corpo)).toString();
        } catch (Recusa r) {
            status = r.status;
            resposta = JSON.createObjectNode().set("errors", JSON.createArrayNode().add(JSON.createObjectNode()
                    .put("description", r.getMessage()))).toString();
        }
        byte[] b = resposta.getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().add("Content-Type", "application/json");
        x.sendResponseHeaders(status, b.length);
        x.getResponseBody().write(b);
        x.close();
    }

    private JsonNode rota(String metodo, String caminho, String query, String carteira, JsonNode corpo) {
        String[] p = caminho.split("/");
        return switch (p[1]) {
            case "wallets" -> lista(JSON.createObjectNode().put("id", carteira));
            case "myAccount" -> JSON.createObjectNode().put("companyName", "Empresa de Teste").put("email", "conta@teste.com");
            case "webhooks" -> webhooks(metodo, p, corpo);
            case "customers" -> clientes(metodo, p, query, corpo);
            case "payments" -> cobrancas(metodo, p, query, corpo);
            default -> throw new Recusa(404, "rota");
        };
    }

    private JsonNode clientes(String metodo, String[] p, String query, JsonNode corpo) {
        if (metodo.equals("PUT")) {
            return exigir(clientes, p[2]).setAll((ObjectNode) corpo);
        }
        return metodo.equals("GET") ? procurar(clientes, query) : guardar(clientes, "cus_", corpo);
    }

    private JsonNode webhooks(String metodo, String[] p, JsonNode corpo) {
        if (metodo.equals("POST")) {
            return guardar(webhooks, "wh_", corpo);
        }
        ObjectNode w = exigir(webhooks, p[2]);
        if (metodo.equals("PUT")) {
            w.setAll((ObjectNode) corpo);
        } else if (metodo.equals("DELETE")) {
            webhooks.remove(p[2]);
        }
        return w;
    }

    private JsonNode cobrancas(String metodo, String[] p, String query, JsonNode corpo) {
        if (p.length == 2) {
            if (metodo.equals("GET")) {
                return procurar(cobrancas, query);
            }
            if (recusar != null) {
                throw new Recusa(400, recusar);
            }
            ObjectNode c = guardar(cobrancas, "pay_", corpo);
            c.put("status", "PENDING").put("invoiceUrl", "https://sandbox.asaas.com/i/" + c.path("id").asText());
            criadas.incrementAndGet();
            if (perderResposta) {
                throw new Recusa(504, "tempo esgotado");
            }
            return c;
        }
        ObjectNode c = exigir(cobrancas, p[2]);
        String acao = p.length == 3 ? metodo : p[p.length - 1];
        boolean paga = !Set.of("PENDING", "OVERDUE").contains(c.path("status").asText());
        switch (acao) {
            case "DELETE" -> {
                if (paga) {
                    throw new Recusa(400, "Cobrança já recebida não pode ser removida.");
                }
                c.put("deleted", true);
            }
            case "receiveInCash" -> {
                if (paga) {
                    throw new Recusa(400, "Cobrança já recebida.");
                }
                c.put("status", "RECEIVED_IN_CASH");
            }
            case "refund" -> {
                if (recusar != null) {
                    throw new Recusa(400, recusar);
                }
                if (p.length == 5) {
                    // Como o Asaas de verdade: confere um dado por vez.
                    ObjectNode cliente = exigir(clientes, c.path("customer").asText());
                    if (!cliente.has("mobilePhone")) {
                        throw new Recusa(400, "Não é possível efetuar o estorno pois o seu cliente não possui um celular válido.");
                    }
                    if (!cliente.has("email")) {
                        throw new Recusa(400, "Não é possível efetuar o estorno pois o seu cliente não possui um e-mail válido.");
                    }
                    c.putArray("refunds").addObject().put("status", "AWAITING_CUSTOMER_EXTERNAL_AUTHORIZATION");
                    return JSON.createObjectNode().put("requestUrl", "https://sandbox.asaas.com/estorno/1");
                }
                c.put("status", "REFUNDED");
            }
            case "pixQrCode" -> {
                return JSON.createObjectNode().put("encodedImage", "QUJD").put("payload", "000201pix");
            }
            default -> {
            }
        }
        return c;
    }

    private ObjectNode guardar(Map<String, ObjectNode> onde, String prefixo, JsonNode corpo) {
        ObjectNode n = ((ObjectNode) corpo).deepCopy();
        String id = prefixo + seq.incrementAndGet();
        n.put("id", id);
        onde.put(id, n);
        return n;
    }

    private static JsonNode procurar(Map<String, ObjectNode> onde, String query) {
        String ref = URLDecoder.decode(query.replaceAll(".*externalReference=([^&]*).*", "$1"), StandardCharsets.UTF_8);
        return onde.values().stream().filter(n -> ref.equals(n.path("externalReference").asText())).findFirst()
                .map(AsaasFalso::lista).orElseGet(() -> lista(null));
    }

    private static JsonNode lista(ObjectNode n) {
        ObjectNode r = JSON.createObjectNode();
        var data = r.putArray("data");
        if (n != null) {
            data.add(n);
        }
        return r;
    }

    private static ObjectNode exigir(Map<String, ObjectNode> onde, String id) {
        ObjectNode n = onde.get(id);
        if (n == null) {
            throw new Recusa(404, "nao encontrado");
        }
        return n;
    }

    private static final class Recusa extends RuntimeException {
        private final int status;

        Recusa(int status, String mensagem) {
            super(mensagem);
            this.status = status;
        }
    }
}
