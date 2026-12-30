package com.jaasielsilva.parkingpro.security;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * As excecoes do .trivyignore.yaml valem porque a API nao usa os recursos afetados: XSLT, views, Server-Sent Events, API
 * funcional, WebFlux, ligacao de formulario em objeto, EndpointRequest/PathRequest e JWE. Se alguem passar a usar, este
 * teste falha e a excecao correspondente precisa sair.
 */
class ExcecoesDeVulnerabilidadeTest {

    private static final Pattern PROIBIDO = Pattern.compile(
            "XsltView|ModelAndView|FragmentsRendering|SseEmitter|ServerSentEvent|TEXT_EVENT_STREAM|text/event-stream|ViewResolver"
                    + "|RouterFunction|ServerResponse|web\\.reactive|DataBinder|BeanWrapper|DirectFieldAccessor|@ModelAttribute"
                    + "|EndpointRequest|PathRequest|decryptWith|Jwe");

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
