# Diagramas de la exportación de los KPIs a Excel y CSV (SCRUM-741)

Diagrama de clases y de secuencia de SCRUM-715. Las reglas están en [exportacion-kpis.md](exportacion-kpis.md). Están
escritos en Mermaid: GitHub los dibuja al abrir este archivo, y para adjuntarlos a la historia en Jira se exportan
como imagen.

## Diagrama de clases

```mermaid
classDiagram
    direction LR

    class ExportarKpisComponent {
        <<Angular, SCRUM-739>>
        botones Excel y CSV
        +exportar(formato)
    }
    class FiltrosDashboardComponent {
        <<Angular, SCRUM-706>>
        filtro aplicado de los dashboards
    }
    class IndicadoresClaveComponent {
        <<Angular, SCRUM-711>>
    }
    class ClientesKpiComponent {
        <<Angular, SCRUM-714>>
    }
    class ExportacionKpisController {
        <<servicio-segmentacion, SCRUM-738>>
        GET reportes/kpis/exportar
        GET reportes/kpis/codigo/clientes/exportar
    }
    class ExportacionKpis {
        +serie(filtro, formato, usuario) Archivo
        +clientes(codigo, filtro, formato, solo, usuario) Archivo
    }
    class LibroExcel {
        <<Office Open XML>>
        +hoja(nombre, encabezados, filas)
        +bytes() xlsx
    }
    class CsvKpis {
        RFC 4180, BOM UTF-8
        +escribir(filas) bytes
    }
    class ConsultaKpis {
        <<SCRUM-634>>
        +consultar(desde, hasta) SerieKpis
    }
    class ClientesKpi {
        <<SCRUM-714>>
        +todos(codigo, desde, hasta, segmento, solo) Detalle
    }
    class FiltroDashboard {
        <<record, SCRUM-705>>
        desde, hasta, segmento
    }
    class auditoria_evento {
        <<tabla>>
        REPORTE_EXPORTADO
    }

    FiltrosDashboardComponent --> ExportarKpisComponent
    IndicadoresClaveComponent --> ExportarKpisComponent
    ClientesKpiComponent --> ExportarKpisComponent
    ExportarKpisComponent ..> ExportacionKpisController : HTTP vía Gateway
    ExportacionKpisController --> ExportacionKpis
    ExportacionKpisController ..> FiltroDashboard : valida
    ExportacionKpis --> ConsultaKpis
    ExportacionKpis --> ClientesKpi
    ExportacionKpis --> LibroExcel
    ExportacionKpis --> CsvKpis
    ExportacionKpis --> auditoria_evento
```

## Diagrama de secuencia

```mermaid
sequenceDiagram
    autonumber
    actor An as Analista Comercial
    participant UI as Dashboard filtrado
    participant GW as API Gateway
    participant Ctrl as ExportacionKpisController
    participant Exp as ExportacionKpis
    participant Con as ConsultaKpis
    participant BD as auditoria.evento

    An->>UI: Excel o CSV con el filtro aplicado
    UI->>GW: GET reportes/kpis/exportar?formato&desde&hasta&segmento
    alt sin REPORTES_EXPORTAR
        GW-->>UI: 403
    else con permiso
        GW->>Ctrl: con la identidad
        Ctrl->>Ctrl: formato y periodo válidos, si no 400
        Ctrl->>Exp: serie(filtro, formato, usuario)
        Exp->>Con: consultar(desde, hasta)
        Con-->>Exp: serie diaria de los 7 KPIs
        alt xlsx
            Exp->>Exp: hoja Filtro y una hoja por KPI con LibroExcel
        else csv
            Exp->>Exp: una fila por día y KPI con CsvKpis
        end
        Exp->>BD: REPORTE_EXPORTADO con formato, filtro y filas
        Exp-->>Ctrl: archivo
        Ctrl-->>UI: adjunto kpis_desde_hasta
        UI-->>An: descarga
    end
```
