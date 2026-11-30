# Diagramas del dashboard comercial (SCRUM-679)

Diagrama de clases y de secuencia de SCRUM-662. Las reglas están en [dashboard-comercial.md](dashboard-comercial.md).
Están escritos en Mermaid: GitHub los dibuja al abrir este archivo, y para adjuntarlos a la historia en Jira se
exportan como imagen.

## Diagrama de clases

```mermaid
classDiagram
    direction LR

    class DashboardComercialComponent {
        <<Angular, SCRUM-675 a 677>>
        fecha
        +consultar()
        +textoVariacion(tarjeta)
    }
    class DashboardComercialService {
        <<Angular>>
        +consultar(fecha) DashboardComercial
    }
    class DashboardComercialController {
        <<servicio-segmentacion>>
        GET /reportes/dashboard-comercial
        auditoría DASHBOARD_COMERCIAL_CONSULTADO
    }
    class PermisoReportes {
        REPORTES_CONSULTAR
    }
    class DashboardComercial {
        <<SCRUM-674>>
        +consultar(fecha) Dashboard
        ticket(datos)
        valorPorCliente(datos)
        frecuencia(datos)
    }
    class Tarjeta {
        <<record, SCRUM-661>>
        valor, anterior, variacion
        tendencia, motivo
    }
    class FuenteDashboardComercial {
        +consultar(desde, hasta) Optional
    }
    class ComportamientoDashboardComercial {
        <<servicio-comportamiento>>
        GET /reportes/dashboard-comercial
        regla de compra vigente
    }
    class AgregadoConsumoCategorias {
        +consumirVinculadas(desde, hasta)
    }
    class RankingCategorias {
        +calcular(compradas, devueltas)
    }

    DashboardComercialComponent --> DashboardComercialService
    DashboardComercialService ..> DashboardComercialController : HTTP vía Gateway
    PermisoReportes ..> DashboardComercialController : controla
    DashboardComercialController --> DashboardComercial
    DashboardComercial --> FuenteDashboardComercial
    DashboardComercial ..> Tarjeta : crea
    FuenteDashboardComercial ..> ComportamientoDashboardComercial : HTTP interno
    ComportamientoDashboardComercial --> AgregadoConsumoCategorias
    ComportamientoDashboardComercial --> RankingCategorias
```

En servicio-comportamiento la clase se llama `DashboardComercialController`; en el diagrama lleva otro nombre para
distinguirla de la de servicio-segmentacion.

## Diagrama de secuencia

```mermaid
sequenceDiagram
    autonumber
    actor An as Analista Comercial
    participant UI as Dashboard comercial
    participant GW as API Gateway
    participant Seg as servicio-segmentacion
    participant Com as servicio-comportamiento

    An->>UI: abre Análisis › Dashboard comercial
    UI->>GW: GET /api/segmentacion/reportes/dashboard-comercial
    alt sin REPORTES_CONSULTAR
        GW-->>UI: 403
    else con permiso
        GW->>Seg: con la identidad
        Seg->>Com: dashboard-comercial del periodo
        Com->>Com: compras vigentes, acumulado, categorías y 10 clientes
        Com-->>Seg: datos sin las anuladas
        Seg->>Com: dashboard-comercial del periodo anterior
        Com-->>Seg: datos
        Seg->>Seg: ticket, valor por cliente y frecuencia con su variación
        Seg->>Seg: auditar la consulta
        Seg-->>UI: tarjetas, categorías y clientes
        alt periodo sin compras
            UI-->>An: «Sin datos» en lugar de ceros
        else con compras
            UI-->>An: tarjetas con flecha y color, barras y tabla
        end
    end
```
