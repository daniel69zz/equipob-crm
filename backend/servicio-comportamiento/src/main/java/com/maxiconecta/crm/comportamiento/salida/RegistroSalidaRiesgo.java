package com.maxiconecta.crm.comportamiento.salida;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maxiconecta.crm.comportamiento.riesgo.EvaluacionRiesgo;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.UUID;

/** SCRUM-655: instantánea local, sin llamadas HTTP ni dependencia del broker en el cálculo. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
public class RegistroSalidaRiesgo {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public RegistroSalidaRiesgo(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Serializa los recálculos nocturnos y por compras, también antes de que exista la primera fila. */
    public void bloquearCalculo() {
        jdbc.execute("SELECT pg_advisory_xact_lock(652, 0)");
    }

    public void registrar(long clienteId, EvaluacionRiesgo riesgo, OffsetDateTime ahora) {
        UUID id = UUID.randomUUID();
        ObjectNode cuerpo = json.valueToTree(riesgo);
        cuerpo.remove("nivel");
        cuerpo.remove("puntosRecencia");
        cuerpo.remove("puntosFrecuencia");
        cuerpo.remove("puntosValor");
        cuerpo.remove("puntosCambio");
        cuerpo.put("idEvento", id.toString());
        cuerpo.put("tipoEvento", "CLIENTE_RIESGO_ABANDONO_ALTO");
        cuerpo.put("fechaEmision", ahora.toString());
        cuerpo.put("nivelRiesgo", riesgo.nivel().name());
        cuerpo.putNull("idCliente");
        cuerpo.putNull("segmento");
        cuerpo.putNull("nivelFidelizacion");
        ArrayNode factores = cuerpo.putArray("factores");
        factores.addObject().put("factor", "RECENCIA").put("puntos", riesgo.puntosRecencia());
        factores.addObject().put("factor", "FRECUENCIA").put("puntos", riesgo.puntosFrecuencia());
        factores.addObject().put("factor", "VALOR").put("puntos", riesgo.puntosValor());
        factores.addObject().put("factor", "CAMBIO_COMPORTAMIENTO").put("puntos", riesgo.puntosCambio());
        jdbc.update("""
                INSERT INTO comportamiento.salida_riesgo_abandono (id_evento, cliente_id, contenido)
                VALUES (?, ?, ?::jsonb)
                """, id, clienteId, cuerpo.toString());
    }
}
