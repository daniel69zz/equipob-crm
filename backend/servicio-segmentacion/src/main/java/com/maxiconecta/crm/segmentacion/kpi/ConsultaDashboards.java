package com.maxiconecta.crm.segmentacion.kpi;

import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Mismo resultado filtrado para la pantalla y la exportación. */
@Service
public class ConsultaDashboards {
    private final DashboardClientes clientes;
    private final DashboardComercial comercial;
    private final DashboardFidelizacion fidelizacion;
    private final DashboardAtencion atencion;
    private final AlcanceDashboard alcance;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final com.fasterxml.jackson.databind.ObjectMapper json;
    public ConsultaDashboards(DashboardClientes clientes, DashboardComercial comercial,
                              DashboardFidelizacion fidelizacion, DashboardAtencion atencion, AlcanceDashboard alcance, org.springframework.jdbc.core.JdbcTemplate jdbc, com.fasterxml.jackson.databind.ObjectMapper json) {
        this.clientes = clientes; this.comercial = comercial; this.fidelizacion = fidelizacion;
        this.atencion = atencion; this.alcance = alcance; this.jdbc = jdbc; this.json = json;
    }
    public Object consultar(String tipo, FiltroDashboard filtro) {
        var ids = alcance.clientes(filtro.segmento());
        return switch (tipo) {
            case "clientes" -> clientes.consultar(filtro, ids);
            case "comercial" -> comercial.consultar(filtro, ids);
            case "fidelizacion" -> fidelizacion.consultar(filtro, ids);
            case "atencion" -> atencion.consultar(filtro, ids);
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Dashboard desconocido");
        };
    }
    public void auditar(String tipo, FiltroDashboard filtro, String usuario) {
        String entidad = "DASHBOARD_" + tipo.toUpperCase(java.util.Locale.ROOT);
        jdbc.update("INSERT INTO auditoria.evento(usuario, operacion, entidad, entidad_id, detalle) VALUES (?, ?, 'REPORTE', ?, ?)",
                usuario, entidad + "_CONSULTADO", entidad, json.valueToTree(filtro).toString());
    }
}
