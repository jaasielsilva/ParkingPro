package com.jaasielsilva.parkingpro.atendimento;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Normalizacao de telefones do WhatsApp para casar com o cadastro de clientes (so digitos, com ou sem DDI 55). */
public final class Telefone {

    private static final String SUFIXO_CONTATO = "@c.us";

    private Telefone() {
    }

    /** "5511988887777@c.us" -> "5511988887777". Grupos, status, listas e ids opacos (@lid) viram null. */
    public static String deChatId(String chatId) {
        if (chatId == null || !chatId.endsWith(SUFIXO_CONTATO)) {
            return null;
        }
        String digitos = chatId.substring(0, chatId.length() - SUFIXO_CONTATO.length());
        return digitos.matches("\\d{10,15}") ? digitos : null;
    }

    public static String chatId(String telefone) {
        return telefone + SUFIXO_CONTATO;
    }

    /** Somente os digitos; null quando nao ha nenhum. */
    public static String digitos(String valor) {
        if (valor == null) {
            return null;
        }
        String d = valor.replaceAll("\\D", "");
        return d.isEmpty() ? null : d;
    }

    /** Celular brasileiro com DDD, sem o DDI ("11988887777"); null quando o numero nao e de celular. */
    public static String celular(String valor) {
        String d = digitos(valor);
        if (d != null && d.length() == 13 && d.startsWith("55")) {
            d = d.substring(2);
        }
        return d != null && d.matches("[1-9]\\d9\\d{8}") ? d : null;
    }

    /**
     * Formas pelas quais o mesmo numero pode estar cadastrado: com/sem DDI 55 e com/sem o nono digito
     * (o WhatsApp antigo entrega celulares sem o 9).
     */
    public static List<String> candidatos(String telefoneComDdi) {
        Set<String> locais = new LinkedHashSet<>();
        String local = telefoneComDdi.startsWith("55") && telefoneComDdi.length() >= 12
                ? telefoneComDdi.substring(2) : telefoneComDdi;
        locais.add(local);
        if (local.length() == 11 && local.charAt(2) == '9') {
            locais.add(local.substring(0, 2) + local.substring(3));
        } else if (local.length() == 10 && "6789".indexOf(local.charAt(2)) >= 0) {
            locais.add(local.substring(0, 2) + "9" + local.substring(2));
        }
        List<String> todos = new ArrayList<>(locais);
        for (String l : locais) {
            todos.add("55" + l);
        }
        return todos;
    }
}
