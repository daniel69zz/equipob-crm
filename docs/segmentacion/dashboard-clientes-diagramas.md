# Diagramas del dashboard de clientes (SCRUM-673)

Diagrama de clases y de secuencia de SCRUM-661. Las reglas están en [dashboard-clientes.md](dashboard-clientes.md).
Están escritos en Mermaid: GitHub los dibuja al abrir este archivo, y para adjuntarlos a la historia en Jira se
exportan como imagen.

## Diagrama de clases

```mermaid
classDiagram
    direction LR

    class DashboardClientesComponent {
        <<Angular, SCRUM-669 a 671>>
        fecha
        +consultar()
        +alternarRiesgo()
    }
    class DashboardClientesService {
        <<Angular>>
        +consultar(fecha) DashboardClientes
        +clientesEnRiesgo() ClienteEnRiesgo
    }
    class KpisController {
        <<servicio-segmentacion>>
        GET /reportes/dashboard-clientes
    }
    class PermisoReportes {
        REPORTES_CONSULTAR
    }
    class DashboardClientes {
        <<SCRUM-668>>
        MESES_TENDENCIA = 6
        +consultar(fecha) Dashboard
    }
    class Tarjeta {
        <<record>>
        codigo, valor, anterior
        variacion, variacionPorcentual
        tendencia, cantidad, motivo
    }
    class FotografiasKpi {
        +entre(desde, hasta) List
    }
    class FuentesKpis {
        +clientes(desde, hasta) Optional
    }
    class AuditoriaReportes {
        +registrarDashboardClientes(usuario, fecha)
    }
    class ClientesDashboardController {
        <<servicio-comportamiento>>
        GET /reportes/clientes-dashboard
    }
    class ClientesEnRiesgoController {
        <<servicio-comportamiento>>
        GET /clientes?riesgoAbandono=ALTO
    }

    DashboardClientesComponent --> DashboardClientesService
    DashboardClientesService ..> KpisController : HTTP vía Gateway
    DashboardClientesService ..> ClientesEnRiesgoController : HTTP vía Gateway
    PermisoReportes ..> KpisController : controla
    KpisController --> DashboardClientes
    KpisController --> AuditoriaReportes
    DashboardClientes --> FotografiasKpi
    DashboardClientes --> FuentesKpis
    DashboardClientes ..> Tarjeta : crea
    FuentesKpis ..> ClientesDashboardController : HTTP interno
```

## Diagrama de secuencia

```mermaid
sequenceDiagram
    autonumber
    actor Ger as Gerente Comercial
    participant UI as Dashboard de clientes
    participant GW as API Gateway
    participant Seg as servicio-segmentacion
    participant Com as servicio-comportamiento

    Ger->>UI: abre Análisis › Dashboard de clientes
    UI->>GW: GET /api/segmentacion/reportes/dashboard-clientes
    alt sin REPORTES_CONSULTAR
        GW-->>UI: 403
    else con permiso
        GW->>Seg: con la identidad
        Seg->>Seg: fotografías de K1 y K2 de 6 meses
        Seg->>Com: clientes-dashboard del periodo y del anterior
        Com-->>Seg: activos y nuevos
        Seg->>Seg: variación y tendencia de cada tarjeta
        Seg->>Seg: auditar la consulta
        Seg-->>UI: tarjetas y retención mensual
        UI-->>Ger: tarjetas con flecha y color, gráfico de líneas
    end
    Ger->>UI: pulsa la tarjeta de riesgo
    UI->>GW: GET /api/comportamiento/clientes?riesgoAbandono=ALTO
    GW->>Com: con INDICADORES_CONSULTAR
    Com-->>UI: clientes en riesgo alto
    UI-->>Ger: lista con enlace a la ficha de cada cliente
```
