package com.maxiconecta.crm.segmentacion.kpi;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * CSV de los KPIs (SCRUM-738, SCRUM-715) con el formato estándar de los reportes (SCRUM-479,
 * docs/compra/exportacion-reportes.md): RFC 4180 con separador coma, fin de línea CRLF, campos con coma, comillas o
 * saltos de línea entre comillas dobles, y la marca de orden de bytes UTF-8 para que Excel muestre bien las tildes.
 */
final class CsvKpis {

    static final String BOM = "﻿";
    private static final String FIN = "\r\n";

    private CsvKpis() {
    }

    static byte[] escribir(List<List<Object>> filas) {
        StringBuilder csv = new StringBuilder(BOM);
        for (List<Object> fila : filas) {
            csv.append(String.join(",", fila.stream().map(CsvKpis::campo).toList())).append(FIN);
        }
        return csv.toString().getBytes(StandardCharsets.UTF_8);
    }

    static String campo(Object valor) {
        if (valor == null) {
            return "";
        }
        String texto = valor instanceof BigDecimal numero ? numero.toPlainString() : valor.toString();
        if (texto.contains(",") || texto.contains("\"") || texto.contains("\n") || texto.contains("\r")) {
            return "\"" + texto.replace("\"", "\"\"") + "\"";
        }
        return texto;
    }
}
