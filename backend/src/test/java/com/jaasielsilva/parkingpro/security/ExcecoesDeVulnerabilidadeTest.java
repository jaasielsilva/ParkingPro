package com.jaasielsilva.parkingpro.security;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * As excecoes do .trivyignore.yaml valem porque a API nao usa os recursos afetados. Hoje resta uma: decifrar tokens JWE
 * (jjwt, CVE-2026-142242). Se alguem passar a usar, este teste falha e a excecao correspondente precisa sair.
 */
class ExcecoesDeVulnerabilidadeTest {

    private static final Pattern PROIBIDO = Pattern.compile("decryptWith|Jwe");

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
