# Diagramas de la comparación de KPIs con el periodo anterior (SCRUM-723)

Diagrama de clases y de secuencia de SCRUM-711. La regla de comparación está en [kpis.md](kpis.md). Están escritos
en Mermaid: GitHub los dibuja al abrir este archivo, y para adjuntarlos a la historia en Jira se exportan como imagen.

## Diagrama de clases

```mermaid
classDiagram
    direction LR

    class IndicadoresClaveComponent {
        <<Angular, /analisis/kpis>>
        desde, hasta
        +cargar()
    }
    class VariacionKpiComponent {
        <<Angular, SCRUM-721>>
        comparacion, unidad
        flecha ▲ ▼ y color
    }
    class KpisService {
        <<Angular>>
        +consultar(desde, hasta) SerieKpis
    }
    class KpisController {
        GET /api/segmentacion/reportes/kpis
    }
    class ConsultaKpis {
        <<SCRUM-720>>
        +consultar(desde, hasta) SerieKpis
    }
    class FotografiasKpi {
        +entre(desde, hasta) List~FotografiaKpi~
    }
    class Kpi {
        <<record>>
        codigo, nombre, unidad, sentido
        serie : List~Punto~
        comparacion : ComparacionKpi
    }
    class ComparacionKpi {
        <<record, SCRUM-719>>
        anteriorDesde, anteriorHasta
        actual : Valor
        anterior : Valor
        variacion
        variacionPorcentual
        tendencia : Tendencia
        comparable, motivo
        +periodoAnterior(desde, hasta)$
        +calcular(desde, hasta, sentido, actual, anterior)$
        +tendencia(sentido, variacion)$
    }
    class Tendencia {
        <<enum>>
        MEJORA
        EMPEORA
        IGUAL
    }

    IndicadoresClaveComponent --> KpisService
    IndicadoresClaveComponent --> VariacionKpiComponent
    KpisService ..> KpisController : HTTP vía Gateway
    KpisController --> ConsultaKpis
    ConsultaKpis --> FotografiasKpi
    ConsultaKpis ..> Kpi : crea
    Kpi --> ComparacionKpi
    ComparacionKpi --> Tendencia
```

## Diagrama de secuencia

```mermaid
sequenceDiagram
    autonumber
    actor Gerente as Gerente Comercial
    participant UI as Indicadores clave
    participant GW as API Gateway
    participant Consulta as ConsultaKpis
    participant BD as kpi_fotografia
    participant Comp as ComparacionKpi

    Gerente->>UI: elige el periodo (desde, hasta)
    UI->>GW: GET /reportes/kpis?desde&hasta
    GW->>Consulta: con REPORTES_CONSULTAR
    Note over Consulta: periodo anterior = misma duración,<br/>termina el día antes de desde
    Consulta->>BD: fotografías desde el inicio del anterior hasta el fin del actual
    BD-->>Consulta: fotografías de los dos periodos
    loop cada KPI
        Consulta->>Comp: calcular(serie actual, serie anterior, sentido)
        alt el anterior no tiene fotografías con valor
            Comp-->>Consulta: comparable = false, «Sin datos para comparar»
        else los dos tienen valor
            Note over Comp: valor = última fotografía con valor<br/>variación en unidades y en %<br/>tendencia según el sentido
            Comp-->>Consulta: MEJORA, EMPEORA o IGUAL
        end
    end
    Consulta-->>UI: 7 KPIs con serie y comparación
    UI-->>Gerente: valor, periodo anterior y variación ▲▼ en verde o rojo
```
