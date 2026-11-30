package com.maxiconecta.crm.segmentacion.kpi;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.util.List;

/** La pertenencia al segmento se resuelve una vez, en el dominio que la administra. */
@Service
public class AlcanceDashboard {
    private final JdbcTemplate jdbc;
    public AlcanceDashboard(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public List<Long> clientes(String segmento) {
        return segmento == null ? null : jdbc.queryForList(
                "SELECT cliente_id FROM segmentacion.segmento_cliente WHERE segmento = ? ORDER BY cliente_id", Long.class, segmento);
    }
    public List<String> segmentos() {
        return jdbc.queryForList("SELECT DISTINCT segmento FROM segmentacion.segmento_cliente ORDER BY segmento", String.class);
    }
    public record Clientes(List<Long> clientes) { }
}
