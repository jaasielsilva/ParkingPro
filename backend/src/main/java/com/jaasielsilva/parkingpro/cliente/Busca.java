package com.jaasielsilva.parkingpro.cliente;

import com.jaasielsilva.parkingpro.shared.Documento;
import com.jaasielsilva.parkingpro.shared.Fuso;

import java.util.Locale;

/** Transforma o texto digitado em padroes de LIKE (escape '!'). Vazio = sem filtro. */
public final class Busca {

    private Busca() {
    }

    public static String texto(String busca) {
        String q = busca == null ? "" : busca.trim().toLowerCase(Locale.ROOT);
        // %, _ e [ digitados na busca nao podem virar curingas.
        return q.isEmpty() ? "" : "%" + q.replace("!", "!!").replace("%", "!%").replace("_", "!_").replace("[", "![") + "%";
    }

    /** So trata como documento o que parece um: "ABC1234" (placa) nao pode casar com CPF que tenha "1234". */
    public static String documento(String busca) {
        String q = busca == null ? "" : busca.trim();
        String d = Documento.normalizar(q);
        if (d.length() != 14 || !Documento.temFormato(d)) {
            d = q.matches("[0-9./ -]+") ? Fuso.digitos(q) : "";
        }
        return d.isEmpty() ? "" : "%" + d + "%";
    }
}
