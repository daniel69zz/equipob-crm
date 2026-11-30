# Filtros y PDF de dashboards: diagramas (SCRUM-710)

Historia SCRUM-667. GitHub representa estos diagramas Mermaid. Pueden exportarse
como imágenes para adjuntarlos a Jira. [Funcionamiento y verificación](dashboards-filtros-exportacion.md).

## Clases

```mermaid
classDiagram
    class FiltrosDashboardComponent {
        +aplicar()
        +exportar()
        +filtrar
    }
    class FiltroDashboard {
        +desde
        +hasta
        +segmento
        +anterior()
    }
    class ConsultaDashboards {
        +consultar(tipo, filtro)
        +auditar(tipo, filtro, usuario)
    }
    class AlcanceDashboard {
        +clientes(segmento)
        +segmentos()
    }
    class DashboardClientes
    class DashboardComercial
    class DashboardFidelizacion
    class DashboardAtencion
    class ExportacionDashboards {
        +exportar(tipo, filtro, usuario)
    }
    class DocumentoDashboard {
        +indicadores
        +graficos
        +tablas
        +periodo
        +segmento
    }
    class ExportacionDashboardPdf {
        +exportar(documento)
    }
    class DocumentoPdf {
        +encabezado()
        +tabla()
        +grafico()
        +cerrar()
    }
    FiltrosDashboardComponent --> FiltroDashboard : URL
    ConsultaDashboards --> FiltroDashboard : valida
    ConsultaDashboards --> AlcanceDashboard : resuelve grupo
    ConsultaDashboards --> DashboardClientes
    ConsultaDashboards --> DashboardComercial
    ConsultaDashboards --> DashboardFidelizacion
    ConsultaDashboards --> DashboardAtencion
    ExportacionDashboards --> ConsultaDashboards : misma consulta
    ExportacionDashboards --> DocumentoDashboard
    DocumentoDashboard --> ExportacionDashboardPdf : API interna
    ExportacionDashboardPdf --> DocumentoPdf : reutiliza SCRUM-60
```

Los cuatro dashboards consultan las fuentes de sus dominios por HTTP. El modelo
del PDF tiene la misma estructura JSON en Segmentación y Comportamiento; no es
una entidad persistida ni un dato aportado por el navegador.

## Secuencia

```mermaid
sequenceDiagram
    actor A as Analista
    participant F as FiltrosDashboardComponent
    participant U as Router y URL
    participant G as API Gateway
    participant S as Segmentacion
    participant D as Dominios de datos
    participant P as Generador PDF de SCRUM-60
    participant B as Auditoria
    A->>F: elegir periodo y segmento
    alt periodo invalido
        F-->>A: error, sin consultar
    else periodo valido
        F->>U: guardar desde, hasta, segmento
        U-->>F: filtro de URL, tambien al recargar o volver atras
        F->>G: consultar dashboard con filtro
        G->>S: comprobar REPORTES_CONSULTAR y reenviar identidad
        S->>S: validar rango y resolver miembros actuales
        S->>D: POST de alcance, periodo actual y anterior
        D-->>S: indicadores y series del mismo grupo
        S->>B: registrar consulta con filtros
        S-->>F: tarjetas y graficos filtrados
        F-->>A: mostrar filtro aplicado
    end
    A->>F: Exportar PDF
    F->>G: descargar con el filtro aplicado
    G->>S: exigir consulta y exportacion
    S->>S: misma ConsultaDashboards
    S->>D: recalcular datos autorizados
    D-->>S: datos
    S->>P: modelo interno de indicadores, graficos y tablas
    P-->>S: PDF con DocumentoPdf
    S->>B: REPORTE_EXPORTADO con usuario y filtros
    alt auditoria confirmada
        S-->>F: adjunto PDF sin cache
        F-->>A: descargar archivo
    else falla generacion o auditoria
        S-->>F: error, sin entregar archivo
    end
```
