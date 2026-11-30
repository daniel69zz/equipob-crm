package com.maxiconecta.crm.comportamiento.reporte;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

/** SCRUM-705: null significa toda la cartera; una lista vac?a significa ning?n cliente. */
public record AlcanceClientes(List<Long> clientes) {
    public AlcanceClientes {
        if (clientes != null) {
            if (clientes.stream().anyMatch(id -> id == null || id < 1)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Los clientes deben tener identificadores positivos");
            }
            clientes = clientes.stream().distinct().toList();
        }
    }
    public static String condicion(String columna) {
        return "(:todos OR " + columna + " IN (SELECT jsonb_array_elements_text(CAST(:clientes AS jsonb))::bigint))";
    }
    public MapSqlParameterSource parametros(MapSqlParameterSource base) {
        // JSON evita un par?metro JDBC por cliente y el l?mite de tama?o de una URL.
        return base.addValue("todos", clientes == null).addValue("clientes", clientes == null ? "[]" : clientes.toString());
    }
}
