# Diagramas del dashboard de atención (SCRUM-691)

Diagrama de clases y de secuencia de SCRUM-664. Las reglas están en [dashboard-atencion.md](dashboard-atencion.md).
Están escritos en Mermaid: GitHub los dibuja al abrir este archivo, y para adjuntarlos a la historia en Jira se
exportan como imagen.

## Diagrama de clases

```mermaid
classDiagram
    direction LR

    class DashboardAtencionComponent {
        <<Angular, SCRUM-689>>
        fecha
        +consultar()
        +segmentos(agente)
    }
    class DashboardAtencionService {
        <<Angular>>
        +consultar(fecha) DashboardAtencion
    }
    class DashboardAtencionController {
        <<servicio-segmentacion>>
        GET /reportes/dashboard-atencion
        auditoría DASHBOARD_ATENCION_CONSULTADO
    }
    class PermisoReportes {
        REPORTES_CONSULTAR
    }
    class DashboardAtencion {
        <<SCRUM-688>>
        +consultar(fecha) Dashboard
        csat(datos)
        horasPromedio(datos)
        agentes(carga)
    }
    class Tarjeta {
        <<record, SCRUM-661>>
        valor, anterior, variacion
        tendencia, motivo
    }
    class FuenteDashboardAtencion {
        +consultar(desde, hasta) Optional
    }
    class InteraccionesDashboardAtencion {
        <<servicio-interacciones, SCRUM-686 y 687>>
        GET /reportes/dashboard-atencion
    }
    class calificacion_compra {
        <<tabla>>
        puntaje, calificada_en
        interaccion_id
    }
    class interaccion {
        <<tabla>>
        tipo, estado, responsable
        registrado_en, estado_actualizado_en
    }

    DashboardAtencionComponent --> DashboardAtencionService
    DashboardAtencionService ..> DashboardAtencionController : HTTP vía Gateway
    PermisoReportes ..> DashboardAtencionController : controla
    DashboardAtencionController --> DashboardAtencion
    DashboardAtencion --> FuenteDashboardAtencion
    DashboardAtencion ..> Tarjeta : crea
    FuenteDashboardAtencion ..> InteraccionesDashboardAtencion : HTTP interno
    InteraccionesDashboardAtencion --> calificacion_compra
    InteraccionesDashboardAtencion --> interaccion
    calificacion_compra --> interaccion : reclamo por calificación baja
```

En servicio-interacciones la clase se llama `DashboardAtencionController`; en el diagrama lleva otro nombre para
distinguirla de la de servicio-segmentacion.

## Diagrama de secuencia

```mermaid
sequenceDiagram
    autonumber
    actor Sup as Supervisor de Atención
    participant UI as Dashboard de atención
    participant GW as API Gateway
    participant Seg as servicio-segmentacion
    participant Int as servicio-interacciones

    Sup->>UI: abre Análisis › Dashboard de atención
    UI->>GW: GET /api/segmentacion/reportes/dashboard-atencion
    alt sin REPORTES_CONSULTAR
        GW-->>UI: 403
    else con permiso
        GW->>Seg: con la identidad
        Seg->>Int: dashboard-atencion del periodo
        Int->>Int: CSAT, cerradas y horas, carga abierta por agente y tipo
        Int-->>Seg: datos
        Seg->>Int: dashboard-atencion del periodo anterior
        Int-->>Seg: datos
        Seg->>Seg: CSAT y horas promedio con su variación, carga ordenada
        Seg->>Seg: auditar la consulta
        Seg-->>UI: tarjetas y carga
        UI-->>Sup: tarjetas con flecha y color, barras apiladas por agente
    end
```
