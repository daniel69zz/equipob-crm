# Diagramas del dashboard de fidelización (SCRUM-685)

Diagrama de clases y de secuencia de SCRUM-663. Las reglas están en [dashboard-fidelizacion.md](dashboard-fidelizacion.md).
Están escritos en Mermaid: GitHub los dibuja al abrir este archivo, y para adjuntarlos a la historia en Jira se
exportan como imagen.

## Diagrama de clases

```mermaid
classDiagram
    direction LR

    class DashboardFidelizacionComponent {
        <<Angular, SCRUM-682 y 683>>
        fecha
        +consultar()
        +alto(puntos)
        +porcentaje(nivel)
    }
    class DashboardFidelizacionService {
        <<Angular>>
        +consultar(fecha) DashboardFidelizacion
    }
    class DashboardFidelizacionController {
        <<servicio-segmentacion>>
        GET /reportes/dashboard-fidelizacion
        auditoría DASHBOARD_FIDELIZACION_CONSULTADO
    }
    class PermisoReportes {
        REPORTES_CONSULTAR
    }
    class DashboardFidelizacion {
        <<SCRUM-681>>
        +consultar(fecha) Dashboard
        tasaRedencion(movimientos)
        meses(filas, primero, ultimo)
        niveles(conteos)
    }
    class Tarjeta {
        <<record, SCRUM-661>>
        valor, anterior, variacion
        tendencia, motivo
    }
    class PuntosMes {
        <<record>>
        mes, emitidos, redimidos
        revertidos, caducados, ajustesNetos
    }
    class FuenteDashboardFidelizacion {
        +consultar(desde, hasta) Optional
    }
    class FidelizacionDashboard {
        <<servicio-fidelizacion, SCRUM-680>>
        GET /reportes/dashboard-fidelizacion
        totales, meses, niveles
    }
    class movimiento_puntos {
        <<tabla>>
        tipo_movimiento, puntos
        variacion_ajuste, fecha_transaccion
    }
    class saldo_puntos {
        <<tabla>>
        cliente_id, saldo, nivel
    }

    DashboardFidelizacionComponent --> DashboardFidelizacionService
    DashboardFidelizacionService ..> DashboardFidelizacionController : HTTP vía Gateway
    PermisoReportes ..> DashboardFidelizacionController : controla
    DashboardFidelizacionController --> DashboardFidelizacion
    DashboardFidelizacion --> FuenteDashboardFidelizacion
    DashboardFidelizacion ..> Tarjeta : crea
    DashboardFidelizacion ..> PuntosMes : crea
    FuenteDashboardFidelizacion ..> FidelizacionDashboard : HTTP interno
    FidelizacionDashboard --> movimiento_puntos
    FidelizacionDashboard --> saldo_puntos
```

En servicio-fidelizacion la clase se llama `DashboardFidelizacionController`; en el diagrama lleva otro nombre para
distinguirla de la de servicio-segmentacion.

## Diagrama de secuencia

```mermaid
sequenceDiagram
    autonumber
    actor Ger as Gerente de Fidelización
    participant UI as Dashboard de fidelización
    participant GW as API Gateway
    participant Seg as servicio-segmentacion
    participant Fid as servicio-fidelizacion

    Ger->>UI: abre Análisis › Dashboard de fidelización
    UI->>GW: GET /api/segmentacion/reportes/dashboard-fidelizacion
    alt sin REPORTES_CONSULTAR
        GW-->>UI: 403
    else con permiso
        GW->>Seg: con la identidad
        Seg->>Fid: dashboard-fidelizacion del periodo
        Fid->>Fid: emitidos, redimidos, revertidos, caducados y ajustes, y clientes por nivel
        Fid-->>Seg: datos
        Seg->>Fid: dashboard-fidelizacion del periodo anterior
        Fid-->>Seg: datos
        Seg->>Fid: dashboard-fidelizacion de los últimos 6 meses
        Fid->>Fid: los mismos totales agrupados por mes en la zona del CRM
        Fid-->>Seg: datos
        Seg->>Seg: tasa de redención sin los ajustes y su variación, meses vacíos en cero, BRONCE, PLATA y ORO
        Seg->>Seg: auditar la consulta
        Seg-->>UI: tarjetas, meses, niveles y ajustes
        UI-->>Ger: tarjetas con flecha y color, barras apiladas por mes, barras por nivel, ajustes aparte
    end
```
