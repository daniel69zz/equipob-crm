package com.maxiconecta.crm.segmentacion.kpi;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxiconecta.crm.segmentacion.kpi.ConsultaKpis.Kpi;
import com.maxiconecta.crm.segmentacion.kpi.ConsultaKpis.Punto;
import com.maxiconecta.crm.segmentacion.kpi.ConsultaKpis.SerieKpis;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Exportación de los KPIs a Excel y CSV (SCRUM-738, SCRUM-715):
 * <ul>
 *   <li>la serie diaria de los 7 KPIs del periodo: en Excel, una hoja «Filtro» con el filtro aplicado y una hoja por KPI
 *       (criterio 1); en CSV, una fila por día y KPI (criterio 2);</li>
 *   <li>el detalle de clientes de un KPI (SCRUM-714) con el periodo y el segmento, en Excel o CSV.</li>
 * </ul>
 * Cada exportación queda en la auditoría de exportaciones como {@code REPORTE_EXPORTADO} (criterio 3), como las de
 * SCRUM-60 y SCRUM-667. Las series de los KPIs son de toda la cartera: el segmento del filtro se anota en la hoja
 * «Filtro» y se aplica al detalle de clientes.
 */
@Service
public class ExportacionKpis {

    private static final DateTimeFormatter MARCA = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final ConsultaKpis consulta;
    private final ClientesKpi clientes;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock reloj;

    public ExportacionKpis(ConsultaKpis consulta, ClientesKpi clientes, JdbcTemplate jdbc, ObjectMapper json,
                           Clock reloj) {
        this.consulta = consulta;
        this.clientes = clientes;
        this.jdbc = jdbc;
        this.json = json;
        this.reloj = reloj;
    }

    public enum Formato {
        XLSX("xlsx", MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")),
        CSV("csv", MediaType.parseMediaType("text/csv; charset=UTF-8"));

        private final String extension;
        private final MediaType tipo;

        Formato(String extension, MediaType tipo) {
            this.extension = extension;
            this.tipo = tipo;
        }

        public MediaType tipo() {
            return tipo;
        }

        public static Formato de(String texto) {
            try {
                return valueOf(texto.strip().toUpperCase(Locale.ROOT));
            } catch (RuntimeException ex) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Formato inválido: use xlsx o csv");
            }
        }
    }

    public record Archivo(String nombre, Formato formato, byte[] contenido) {
    }

    /** La serie diaria de los 7 KPIs del periodo del filtro. */
    public Archivo serie(FiltroDashboard filtro, Formato formato, String usuario) {
        SerieKpis serie = consulta.consultar(filtro.desde(), filtro.hasta());
        String nombre = "kpis_" + filtro.desde() + "_" + filtro.hasta() + "." + formato.extension;
        byte[] contenido;
        int filas = serie.kpis().stream().mapToInt(k -> k.serie().size()).sum();
        if (formato == Formato.XLSX) {
            LibroExcel libro = new LibroExcel().hoja("Filtro", List.of("Campo", "Valor"),
                    filtro(filtro, usuario, "Las series de los KPIs son de toda la cartera; el segmento se aplica al detalle de clientes."));
            for (Kpi kpi : serie.kpis()) {
                libro.hoja(kpi.codigo() + " " + kpi.nombre(),
                        List.of("Fecha", "Valor (" + unidad(kpi.unidad()) + ")", "Numerador", "Denominador", "Sin datos"),
                        kpi.serie().stream().map(ExportacionKpis::filaSerie).toList());
            }
            contenido = libro.bytes();
        } else {
            List<List<Object>> csv = new ArrayList<>();
            csv.add(List.of("codigo", "kpi", "unidad", "fecha", "valor", "numerador", "denominador", "motivo_sin_datos"));
            for (Kpi kpi : serie.kpis()) {
                for (Punto p : kpi.serie()) {
                    csv.add(java.util.Arrays.asList(kpi.codigo(), kpi.nombre(), kpi.unidad(), p.fecha().toString(), p.valor(),
                            p.numerador(), p.denominador(), p.motivo() == null ? null : p.motivo().name()));
                }
            }
            contenido = CsvKpis.escribir(csv);
        }
        auditar(usuario, "KPIS_SERIE", formato, nombre, filtro, filas);
        return new Archivo(nombre, formato, contenido);
    }

    /** Todos los clientes del numerador de un KPI con el periodo y el segmento del filtro. */
    public Archivo clientes(CodigoKpi codigo, FiltroDashboard filtro, Formato formato, boolean soloClientesDelPeriodo,
                            String usuario) {
        ClientesKpi.Detalle detalle = clientes.todos(codigo, filtro.desde(), filtro.hasta(), filtro.segmento(),
                soloClientesDelPeriodo);
        if (!detalle.disponible()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Los datos de " + codigo + " no están disponibles en este momento");
        }
        String nombre = "clientes_" + codigo + "_" + filtro.desde() + "_" + filtro.hasta() + "." + formato.extension;
        List<String> encabezados = List.of("Cliente", "Nombre", "Segmento", detalle.valor());
        List<List<Object>> filas = detalle.clientes().stream().map(c -> java.util.Arrays.<Object>asList(
                c.clienteId(), c.nombre(), c.segmento(), c.valor())).toList();
        byte[] contenido;
        if (formato == Formato.XLSX) {
            contenido = new LibroExcel()
                    .hoja("Filtro", List.of("Campo", "Valor"), filtro(filtro, usuario, codigo + " " + detalle.nombre()))
                    .hoja("Clientes " + codigo, encabezados, filas)
                    .bytes();
        } else {
            List<List<Object>> csv = new ArrayList<>();
            csv.add(List.of("cliente_id", "nombre", "segmento", "valor"));
            csv.addAll(filas);
            contenido = CsvKpis.escribir(csv);
        }
        auditar(usuario, "KPI_" + codigo + "_CLIENTES", formato, nombre, filtro, filas.size());
        return new Archivo(nombre, formato, contenido);
    }

    private List<List<Object>> filtro(FiltroDashboard filtro, String usuario, String nota) {
        return List.of(
                List.of("Desde", filtro.desde().toString()),
                List.of("Hasta", filtro.hasta().toString()),
                List.of("Segmento", filtro.segmento() == null ? "Todos los segmentos" : filtro.segmento()),
                List.of("Exportado por", usuario),
                List.of("Exportado el", MARCA.format(OffsetDateTime.now(reloj))),
                List.of("Nota", nota));
    }

    private static List<Object> filaSerie(Punto p) {
        return java.util.Arrays.asList(p.fecha().toString(), p.valor(), p.numerador(), p.denominador(),
                p.motivo() == null ? null : p.motivo().name());
    }

    private static String unidad(String unidad) {
        return switch (unidad == null ? "" : unidad) {
            case "PORCENTAJE" -> "%";
            case "BOLIVIANOS" -> "Bs";
            case "HORAS" -> "horas";
            default -> unidad;
        };
    }

    private void auditar(String usuario, String entidad, Formato formato, String archivo, FiltroDashboard filtro,
                         int filas) {
        var detalle = json.createObjectNode().put("formato", formato.name()).put("archivo", archivo)
                .put("desde", filtro.desde().toString()).put("hasta", filtro.hasta().toString())
                .put("segmento", filtro.segmento()).put("filas", filas);
        jdbc.update("INSERT INTO auditoria.evento(usuario, operacion, entidad, entidad_id, detalle) "
                + "VALUES (?, 'REPORTE_EXPORTADO', 'REPORTE', ?, ?)", usuario, entidad, detalle.toString());
    }
}
