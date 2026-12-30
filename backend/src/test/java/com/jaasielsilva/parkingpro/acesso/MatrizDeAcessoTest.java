package com.jaasielsilva.parkingpro.acesso;

import com.jaasielsilva.parkingpro.acesso.MatrizDeAcesso.Linha;
import com.jaasielsilva.parkingpro.user.Papel;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class MatrizDeAcessoTest {

    private static final Path DOCUMENTO = Path.of("../docs/seguranca/MATRIZ-DE-ACESSO.md");
    private static final String INICIO = "<!-- matriz:inicio (gerado de MatrizDeAcesso.java; nao edite aqui) -->\n";
    private static final String FIM = "<!-- matriz:fim -->";

    /** Para regenerar o trecho: mvn test -Dtest=MatrizDeAcessoTest -Dmatriz.atualizar=true */
    @Test
    void documentoEhIgualAMatrizEmCodigo() throws IOException {
        String doc = Files.readString(DOCUMENTO).replace("\r\n", "\n");
        int ini = doc.indexOf(INICIO) + INICIO.length();
        int fim = doc.indexOf(FIM);
        assertThat(ini).as("marcador de inicio").isGreaterThanOrEqualTo(INICIO.length());
        assertThat(fim).as("marcador de fim").isGreaterThanOrEqualTo(ini);
        if (Boolean.getBoolean("matriz.atualizar")) {
            Files.writeString(DOCUMENTO, doc.substring(0, ini) + MatrizDeAcesso.markdown() + doc.substring(fim));
            return;
        }
        assertThat(doc.substring(ini, fim)).as("rode com -Dmatriz.atualizar=true").isEqualTo(MatrizDeAcesso.markdown());
    }

    @Test
    void cadaPapelEEndpointApareceUmaVezEOAdministradorPodeTudo() {
        assertThat(MatrizDeAcesso.PERFIS).extracting(MatrizDeAcesso.Perfil::papel).containsExactlyInAnyOrder(Papel.values());
        assertThat(Stream.concat(MatrizDeAcesso.LINHAS.stream().flatMap(l -> l.endpoints().stream()),
                MatrizDeAcesso.EXCECOES.stream().map(MatrizDeAcesso.Excecao::endpoint)).toList()).doesNotHaveDuplicates();
        assertThat(MatrizDeAcesso.LINHAS).allMatch(l -> l.administrador().permitido() && !l.endpoints().isEmpty());
        // Os papeis sao cumulativos: o que o operador pode, o financeiro tambem pode.
        assertThat(MatrizDeAcesso.LINHAS).noneMatch((Linha l) -> l.operador().permitido() && !l.financeiro().permitido());
    }
}
