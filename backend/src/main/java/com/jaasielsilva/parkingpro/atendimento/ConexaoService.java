package com.jaasielsilva.parkingpro.atendimento;

import com.jaasielsilva.parkingpro.atendimento.canal.WahaCanal;
import com.jaasielsilva.parkingpro.atendimento.canal.WahaClient;
import com.jaasielsilva.parkingpro.atendimento.canal.WahaProperties;
import com.jaasielsilva.parkingpro.audit.AuditService;
import com.jaasielsilva.parkingpro.audit.TipoEvento;
import com.jaasielsilva.parkingpro.security.AuthPrincipal;
import com.jaasielsilva.parkingpro.shared.BusinessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Conecta o numero do WhatsApp (canal WAHA) pela propria tela: cria a sessao, mostra o QR e acompanha o estado.
 * A sessao e SEMPRE a configurada para o escritorio logado (nunca um nome vindo da requisicao); o token do webhook
 * e gerado aqui e vai direto ao WAHA, sem passar pelo navegador.
 */
@Service
public class ConexaoService {

    public enum Estado { NAO_APLICAVEL, INDISPONIVEL, SEM_SESSAO, INICIANDO, AGUARDANDO_QR, CONECTADO, PARADA, FALHA }

    public record Conexao(Estado estado, String numero) {
    }

    public record QrCode(String imagem) {
    }

    private final AtendimentoService atendimento;
    private final WahaClient waha;
    private final WahaProperties props;
    private final AuditService audit;

    public ConexaoService(AtendimentoService atendimento, WahaClient waha, WahaProperties props, AuditService audit) {
        this.atendimento = atendimento;
        this.waha = waha;
        this.props = props;
        this.audit = audit;
    }

    public Conexao estado() {
        Optional<String> sessao = sessaoConfigurada();
        if (sessao.isEmpty()) {
            return new Conexao(Estado.NAO_APLICAVEL, null);
        }
        if (!waha.disponivel()) {
            return new Conexao(Estado.INDISPONIVEL, null);
        }
        try {
            return waha.sessao(sessao.get()).map(ConexaoService::traduzir).orElse(new Conexao(Estado.SEM_SESSAO, null));
        } catch (WahaClient.Falha e) {
            return new Conexao(Estado.INDISPONIVEL, null);
        }
    }

    public QrCode qr() {
        String sessao = sessaoConfigurada().orElseThrow(() -> BusinessException.badRequest("Configure o canal WAHA primeiro"));
        try {
            return waha.qr(sessao).map(q -> new QrCode("data:" + q.mimetype() + ";base64," + q.base64()))
                    .orElseThrow(() -> BusinessException.conflict("O QR code ainda nao esta disponivel"));
        } catch (WahaClient.Falha e) {
            throw indisponivel();
        }
    }

    /** Cria (ou recria) a sessao e liga o webhook. Recusa se o numero ja esta conectado: desconecte antes. */
    public Conexao conectar(AuthPrincipal user) {
        String sessao = sessaoConfigurada().orElseThrow(() ->
                BusinessException.badRequest("Salve o canal WAHA e o nome da sessao antes de conectar"));
        if (!waha.disponivel()) {
            throw BusinessException.badRequest("O WAHA nao esta ligado neste servidor");
        }
        try {
            if (waha.sessao(sessao).map(s -> "WORKING".equals(s.status())).orElse(false)) {
                throw BusinessException.conflict("Este numero ja esta conectado. Desconecte antes de conectar de novo");
            }
            String token = atendimento.gerarToken(user).token();
            waha.criarSessao(sessao, props.webhookUrl(), token);
        } catch (WahaClient.Falha e) {
            throw indisponivel();
        }
        audit.sucesso(TipoEvento.ATENDIMENTO_WHATSAPP_CONECTADO, user.userId(), user.tenantId(), "sessao iniciada");
        return estado();
    }

    public Conexao desconectar(AuthPrincipal user) {
        String sessao = sessaoConfigurada().orElseThrow(() -> BusinessException.badRequest("Configure o canal WAHA primeiro"));
        if (!waha.disponivel()) {
            throw BusinessException.badRequest("O WAHA nao esta ligado neste servidor");
        }
        try {
            waha.removerSessao(sessao);
        } catch (WahaClient.Falha e) {
            throw indisponivel();
        }
        audit.sucesso(TipoEvento.ATENDIMENTO_WHATSAPP_DESCONECTADO, user.userId(), user.tenantId(), "sessao removida");
        return estado();
    }

    /** Nome da sessao do escritorio, so se o canal salvo for o WAHA. */
    private Optional<String> sessaoConfigurada() {
        AtendimentoService.ConfigView c = atendimento.config();
        return WahaCanal.ID.equals(c.canal()) && c.instancia() != null && !c.instancia().isBlank()
                ? Optional.of(c.instancia()) : Optional.empty();
    }

    private static Conexao traduzir(WahaClient.Sessao s) {
        return switch (s.status()) {
            case "WORKING" -> new Conexao(Estado.CONECTADO, s.numero());
            case "SCAN_QR_CODE" -> new Conexao(Estado.AGUARDANDO_QR, null);
            case "STARTING" -> new Conexao(Estado.INICIANDO, null);
            case "STOPPED" -> new Conexao(Estado.PARADA, null);
            default -> new Conexao(Estado.FALHA, null);
        };
    }

    private static BusinessException indisponivel() {
        return new BusinessException(HttpStatus.BAD_GATEWAY, "Nao foi possivel falar com o WAHA. Tente de novo em instantes");
    }
}
