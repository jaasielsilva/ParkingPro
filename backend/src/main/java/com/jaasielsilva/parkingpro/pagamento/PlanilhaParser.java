package com.jaasielsilva.parkingpro.pagamento;

import com.jaasielsilva.parkingpro.shared.Documento;
import com.jaasielsilva.parkingpro.shared.Fuso;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Le a planilha de pagamentos exportada em CSV (Excel: "Salvar como CSV"). Colunas, nessa ordem:
 * documento (CPF/CNPJ), valor, data. Separador ";" ou ","; cabecalho opcional; data dd/MM/yyyy ou yyyy-MM-dd
 * (vazia = hoje). Linhas invalidas nao interrompem a leitura: viram erros com o numero da linha.
 */
public final class PlanilhaParser {

    public static final int MAX_LINHAS = 5000;
    private static final Pattern MILHAR = Pattern.compile("\\d{1,3}(\\.\\d{3})+");
    private static final DateTimeFormatter BR = DateTimeFormatter.ofPattern("dd/MM/uuuu").withResolverStyle(java.time.format.ResolverStyle.STRICT);

    public record Linha(int numero, String documento, BigDecimal valor, LocalDate data) {
    }

    public record Erro(int linha, String motivo) {
    }

    public record Resultado(List<Linha> linhas, List<Erro> erros) {
    }

    private PlanilhaParser() {
    }

    public static Resultado ler(String csv) {
        List<Linha> linhas = new ArrayList<>();
        List<Erro> erros = new ArrayList<>();
        String[] todas = csv.replace("﻿", "").split("\\R");
        int lidas = 0;
        for (int i = 0; i < todas.length; i++) {
            String bruta = todas[i].trim();
            if (bruta.isEmpty()) {
                continue;
            }
            if (++lidas > MAX_LINHAS) {
                erros.add(new Erro(i + 1, "Limite de " + MAX_LINHAS + " linhas por arquivo excedido"));
                break;
            }
            String[] c = bruta.split(bruta.contains(";") ? ";" : ",", -1);
            if (lidas == 1 && ehCabecalho(c)) {
                continue;
            }
            if (c.length < 2) {
                erros.add(new Erro(i + 1, "Linha precisa ter documento, valor e data"));
                continue;
            }
            String doc = Documento.normalizar(limpar(c[0]));
            if (!Documento.temFormato(doc)) {
                erros.add(new Erro(i + 1, "Documento invalido"));
                continue;
            }
            BigDecimal valor = valor(limpar(c[1]));
            if (valor == null || valor.signum() <= 0) {
                erros.add(new Erro(i + 1, "Valor invalido"));
                continue;
            }
            // Sem data nao da para saber se a linha ja foi importada: assumir "hoje" daria baixa de novo no reenvio.
            if (c.length < 3 || limpar(c[2]).isEmpty()) {
                erros.add(new Erro(i + 1, "Informe a data do pagamento (dd/MM/aaaa)"));
                continue;
            }
            LocalDate data = data(limpar(c[2]));
            if (data == null) {
                erros.add(new Erro(i + 1, "Data invalida (use dd/MM/aaaa)"));
                continue;
            }
            linhas.add(new Linha(i + 1, doc, valor, data));
        }
        return new Resultado(linhas, erros);
    }

    private static boolean ehCabecalho(String[] c) {
        return c.length > 0 && !limpar(c[0]).isEmpty() && Fuso.digitos(c[0]).isEmpty();
    }

    private static String limpar(String s) {
        return s.trim().replaceAll("^\"|\"$", "").trim();
    }

    static BigDecimal valor(String texto) {
        String s = texto.replaceAll("(?i)R\\$|\\s", "");
        if (s.isEmpty() || !s.matches("[0-9.,]+")) {
            return null;
        }
        int ponto = s.lastIndexOf('.');
        int virgula = s.lastIndexOf(',');
        if (ponto >= 0 && virgula >= 0) {
            s = ponto > virgula ? s.replace(",", "") : s.replace(".", "").replace(',', '.');
        } else if (virgula >= 0) {
            s = s.replace(".", "").replace(',', '.');
        } else if (MILHAR.matcher(s).matches()) {
            s = s.replace(".", "");
        }
        try {
            BigDecimal v = new BigDecimal(s);
            return v.scale() > 2 ? null : v.setScale(2);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static LocalDate data(String texto) {
        String t = texto.length() > 10 ? texto.substring(0, 10) : texto;
        try {
            return t.contains("/") ? LocalDate.parse(t, BR) : LocalDate.parse(t);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
