package com.jaasielsilva.parkingpro.security;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * As excecoes CVE-2026-47884 e CVE-2026-47890 (.trivyignore.yaml) valem porque a API nao usa XSLT, views nem Server-Sent
 * Events. Se alguem passar a usar, este teste falha e a excecao precisa sair.
 */
class ExcecoesDeVulnerabilidadeTest {

    private static final Pattern PROIBIDO = Pattern.compile(
            "XsltView|ModelAndView|FragmentsRendering|SseEmitter|ServerSentEvent|TEXT_EVENT_STREAM|text/event-stream|ViewResolver");

    @Test
    void codigoNaoUsaOsRecursosAfetados() throws IOException {
        try (var arquivos = Files.walk(Path.of("src/main/java"))) {
            assertThat(arquivos.filter(p -> p.toString().endsWith(".java")).filter(ExcecoesDeVulnerabilidadeTest::usa)).isEmpty();
        }
    }

    private static boolean usa(Path arquivo) {
        try {
            return PROIBIDO.matcher(Files.readString(arquivo)).find();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
