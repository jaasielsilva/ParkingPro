package com.jaasielsilva.parkingpro.relatorio;

import java.util.List;
import java.util.stream.Collectors;

/** CSV para o Excel brasileiro: separador ";", UTF-8 com BOM. Neutraliza celulas que o Excel leria como formula. */
public final class Csv {

    private static final String BOM = "\uFEFF";

    private Csv() {
    }

    public static String montar(List<List<String>> linhas) {
        return BOM + linhas.stream().map(l -> l.stream().map(Csv::celula).collect(Collectors.joining(";")))
                .collect(Collectors.joining("\r\n"));
    }

    static String celula(String v) {
        // Numero negativo (diferenca aceita) nao e formula; qualquer outro texto com esses inicios e.
        String t = v.matches("(?s)[=+\\-@\\t\\r].*") && !v.matches("-?\\d+(,\\d+)?") ? "'" + v : v;
        return t.matches("(?s).*[;\"\\n\\r].*") ? "\"" + t.replace("\"", "\"\"") + "\"" : t;
    }
}
