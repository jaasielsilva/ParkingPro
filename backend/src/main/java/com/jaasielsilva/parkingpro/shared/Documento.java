package com.jaasielsilva.parkingpro.shared;

import java.util.Locale;

/**
 * CPF e CNPJ. O CNPJ aceita o formato alfanumerico (Receita Federal, 2026): 12 posicoes com letras ou numeros e 2 digitos
 * verificadores. Cada caractere vale o codigo ASCII menos 48, conta que da o mesmo resultado nos CNPJs so com numeros.
 */
public final class Documento {

    private static final int[] PESOS_CNPJ = {6, 5, 4, 3, 2, 9, 8, 7, 6, 5, 4, 3, 2};

    private Documento() {
    }

    /** Sem mascara e em maiusculas. Nulo vira vazio. */
    public static String normalizar(String valor) {
        return valor == null ? "" : valor.toUpperCase(Locale.ROOT).replaceAll("[^0-9A-Z]", "");
    }

    /** So o formato (tamanho e tipo de caractere), sem conferir os digitos verificadores. */
    public static boolean temFormato(String d) {
        return d != null && d.matches("\\d{11}|[0-9A-Z]{12}\\d{2}");
    }

    public static boolean valido(String d) {
        if (!temFormato(d) || d.chars().distinct().count() == 1) {
            return false;
        }
        return d.length() == 11 ? cpfValido(d) : cnpjValido(d);
    }

    /** Normaliza e exige digitos verificadores corretos: cobrar o documento errado cobraria outra pessoa. */
    public static String exigirValido(String valor) {
        String d = normalizar(valor);
        if (!valido(d)) {
            throw BusinessException.badRequest("CPF ou CNPJ invalido: confira os numeros digitados");
        }
        return d;
    }

    /** Para listagens: mostra so o miolo, o bastante para conferir sem expor o documento inteiro. */
    public static String mascarar(String d) {
        if (d == null || d.isEmpty()) {
            return null;
        }
        return switch (d.length()) {
            case 11 -> "***." + d.substring(3, 6) + "." + d.substring(6, 9) + "-**";
            case 14 -> "**." + d.substring(2, 5) + "." + d.substring(5, 8) + "/****-**";
            default -> "***";
        };
    }

    public static String formatar(String d) {
        if (d == null) {
            return "";
        }
        return switch (d.length()) {
            case 11 -> d.substring(0, 3) + "." + d.substring(3, 6) + "." + d.substring(6, 9) + "-" + d.substring(9);
            case 14 -> d.substring(0, 2) + "." + d.substring(2, 5) + "." + d.substring(5, 8) + "/" + d.substring(8, 12)
                    + "-" + d.substring(12);
            default -> d;
        };
    }

    private static boolean cpfValido(String d) {
        return digitoCpf(d, 9) == d.charAt(9) - '0' && digitoCpf(d, 10) == d.charAt(10) - '0';
    }

    static int digitoCpf(String d, int ate) {
        int soma = 0;
        for (int i = 0; i < ate; i++) {
            soma += (d.charAt(i) - '0') * (ate + 1 - i);
        }
        int resto = soma * 10 % 11;
        return resto == 10 ? 0 : resto;
    }

    private static boolean cnpjValido(String d) {
        return digitoCnpj(d, 12) == d.charAt(12) - '0' && digitoCnpj(d, 13) == d.charAt(13) - '0';
    }

    private static int digitoCnpj(String d, int ate) {
        int soma = 0;
        for (int i = 0; i < ate; i++) {
            soma += (d.charAt(i) - '0') * PESOS_CNPJ[PESOS_CNPJ.length - ate + i];
        }
        int resto = soma % 11;
        return resto < 2 ? 0 : 11 - resto;
    }

    /** CPF valido a partir de 9 digitos. So para dados de demonstracao e testes. */
    public static String cpfFicticio(long base) {
        String d = String.format("%09d", base % 1_000_000_000L);
        d += digitoCpf(d, 9);
        return d + digitoCpf(d, 10);
    }
}
