package com.jaasielsilva.parkingpro.atendimento;

import com.jaasielsilva.parkingpro.atendimento.canal.CanaisWhatsApp;
import com.jaasielsilva.parkingpro.atendimento.canal.CanalWhatsApp;
import com.jaasielsilva.parkingpro.audit.AuditService;
import com.jaasielsilva.parkingpro.audit.TipoEvento;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import com.jaasielsilva.parkingpro.shared.Hashing;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Administracao do atendimento: configuracao do canal/token do tenant e fila de pedidos da equipe. */
@Service
public class AtendimentoService {

    public record ConfigView(boolean ativo, String canal, String instancia, String numerosTeste, boolean tokenConfigurado,
                             boolean canalDisponivel, String webhookPath, List<String> canaisInstalados) {
    }

    public record TokenGerado(String token, String cabecalho, String webhookPath) {
    }

    private static final int PAGINA_MAX = 100;

    private final AtendimentoConfigRepository configs;
    private final PedidoRepository pedidos;
    private final CanaisWhatsApp canais;
    private final AuditService audit;

    public AtendimentoService(AtendimentoConfigRepository configs, PedidoRepository pedidos, CanaisWhatsApp canais,
                              AuditService audit) {
        this.configs = configs;
        this.pedidos = pedidos;
        this.canais = canais;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public ConfigView config() {
        return visao(configs.findFirstByOrderByIdAsc().orElseGet(AtendimentoConfig::new));
    }

    @Transactional
    public ConfigView atualizar(String canalId, String instancia, boolean ativo, String numerosTeste, AuthPrincipal user) {
        CanalWhatsApp canal = canais.porId(canalId).orElseThrow(() -> BusinessException.badRequest("Canal desconhecido"));
        canal.validarInstancia(instancia).ifPresent(erro -> {
            throw BusinessException.badRequest(erro);
        });
        if (ativo && !canal.disponivel()) {
            throw BusinessException.badRequest("O canal " + canal.id() + " nao esta ligado neste servidor");
        }
        AtendimentoConfig c = configs.findFirstByOrderByIdAsc().orElseGet(AtendimentoConfig::new);
        c.setCanal(canal.id());
        c.setInstancia(instancia);
        c.setAtivo(ativo);
        c.setNumerosTeste(normalizarNumeros(numerosTeste));
        try {
            configs.saveAndFlush(c);
        } catch (DataIntegrityViolationException e) {
            throw BusinessException.conflict("Este numero ja esta em uso por outra conta");
        }
        audit.sucesso(TipoEvento.ATENDIMENTO_CONFIG_ALTERADA, user.userId(), user.tenantId(),
                "canal=" + canal.id() + " ativo=" + ativo);
        return visao(c);
    }

    /** Gera um token novo (o antigo deixa de valer). O valor so aparece nesta resposta: no banco fica o hash. */
    @Transactional
    public TokenGerado gerarToken(AuthPrincipal user) {
        AtendimentoConfig c = configs.findFirstByOrderByIdAsc().orElseGet(AtendimentoConfig::new);
        CanalWhatsApp canal = canais.porId(c.getCanal()).orElseThrow(() -> BusinessException.badRequest("Canal desconhecido"));
        if (canal.identificacao() != CanalWhatsApp.Identificacao.TOKEN) {
            throw BusinessException.badRequest("Este canal nao usa token de webhook");
        }
        String token = Hashing.randomToken(32);
        c.setWebhookTokenHash(Hashing.sha256Hex(token));
        configs.saveAndFlush(c);
        audit.sucesso(TipoEvento.ATENDIMENTO_TOKEN_GERADO, user.userId(), user.tenantId(), "canal=" + canal.id());
        return new TokenGerado(token, "X-Webhook-Token", canal.caminhoWebhook());
    }

    @Transactional(readOnly = true)
    public Page<Pedido> pedidos(StatusPedido status, int pagina, int tamanho) {
        PageRequest p = PageRequest.of(Math.max(pagina, 0), Math.min(Math.max(tamanho, 1), PAGINA_MAX),
                Sort.by(Sort.Direction.DESC, "criadoEm", "id"));
        return status == null ? pedidos.findAll(p) : pedidos.findByStatus(status, p);
    }

    @Transactional
    public Pedido atualizarPedido(Long id, StatusPedido status, String rawObservacao, AuthPrincipal user) {
        Pedido p = pedidos.findById(id).orElseThrow(() -> BusinessException.notFound("Pedido nao encontrado"));
        String observacao = rawObservacao == null || rawObservacao.isBlank() ? null : rawObservacao.trim();
        List<String> campos = new ArrayList<>();
        if (p.getStatus() != status) {
            campos.add("status");
        }
        if (!Objects.equals(p.getObservacao(), observacao)) {
            campos.add("observacao");
        }
        if (!campos.isEmpty()) {
            p.atualizar(status, observacao);
            audit.sucesso(TipoEvento.ATENDIMENTO_PEDIDO_ALTERADO, user.userId(), user.tenantId(),
                    "pedido=" + id + " status=" + status + " campos=" + String.join(",", campos));
        }
        return p;
    }

    private ConfigView visao(AtendimentoConfig c) {
        boolean disponivel = canais.porId(c.getCanal()).map(CanalWhatsApp::disponivel).orElse(false);
        String path = canais.porId(c.getCanal()).map(CanalWhatsApp::caminhoWebhook).orElse(null);
        return new ConfigView(c.isAtivo(), c.getCanal(), c.getInstancia(), c.getNumerosTeste(),
                c.getWebhookTokenHash() != null, disponivel, path, canais.ids());
    }

    /** Aceita separadores livres; guarda so digitos (10 a 15) separados por virgula. Vazio = sem modo de teste. */
    static String normalizarNumeros(String bruto) {
        if (bruto == null || bruto.isBlank()) {
            return null;
        }
        List<String> numeros = new ArrayList<>();
        for (String parte : bruto.split("[,;\\n]")) {
            String d = Telefone.digitos(parte);
            if (d == null) {
                continue;
            }
            if (!d.matches("\\d{10,15}")) {
                throw BusinessException.badRequest("Numero de teste invalido: informe DDD + numero (com ou sem 55)");
            }
            numeros.add(d);
        }
        String junto = String.join(",", numeros);
        if (junto.length() > 500) {
            throw BusinessException.badRequest("Numeros de teste demais");
        }
        return junto.isEmpty() ? null : junto;
    }
}
