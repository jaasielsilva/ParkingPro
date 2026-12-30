package com.jaasielsilva.parkingpro.shared;

import com.jaasielsilva.parkingpro.auth.session.RefreshTokenRepository;
import com.jaasielsilva.parkingpro.auth.session.SessaoRepository;
import com.jaasielsilva.parkingpro.auth.throttle.LoginTentativaRepository;
import com.jaasielsilva.parkingpro.auth.token.TokenAcaoRepository;
import com.jaasielsilva.parkingpro.notificacao.NotificacaoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;

/** Limpeza diaria de dados de seguranca ja expirados e de avisos antigos do sino. NAO mexe na auditoria (retencao e decisao do produto). */
@Component
public class HousekeepingJob {

    private static final Logger log = LoggerFactory.getLogger(HousekeepingJob.class);

    private final RefreshTokenRepository refreshTokens;
    private final SessaoRepository sessoes;
    private final TokenAcaoRepository tokens;
    private final LoginTentativaRepository tentativas;
    private final NotificacaoRepository notificacoes;

    public HousekeepingJob(RefreshTokenRepository refreshTokens, SessaoRepository sessoes,
                           TokenAcaoRepository tokens, LoginTentativaRepository tentativas,
                           NotificacaoRepository notificacoes) {
        this.refreshTokens = refreshTokens;
        this.sessoes = sessoes;
        this.tokens = tokens;
        this.tentativas = tentativas;
        this.notificacoes = notificacoes;
    }

    @Scheduled(cron = "0 30 3 * * *")
    @Transactional
    public void limpar() {
        Instant now = Instant.now();
        Instant limite = now.minus(Duration.ofDays(1));
        int rt = refreshTokens.apagarExpiradosAntesDe(limite);
        // Refresh tokens expirados saem antes; so entao as sessoes (FK refresh_token -> sessao).
        int ses = sessoes.apagarExpiradasAntesDe(now.minus(Duration.ofDays(30)));
        int tok = tokens.apagarExpiradosAntesDe(limite);
        int tent = tentativas.apagarAntigas(limite, now);
        // Lidas ha mais de 30 dias ou expiradas ha mais de 7, de todas as contas.
        int avisos = notificacoes.apagarAntigas();
        log.info("Limpeza: refresh_tokens={} sessoes={} tokens_acao={} tentativas={} notificacoes={}", rt, ses, tok, tent, avisos);
    }
}
