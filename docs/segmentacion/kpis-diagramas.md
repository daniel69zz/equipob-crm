# Diagramas del cálculo diario de KPIs (SCRUM-642)

Diagrama de clases y de secuencia de SCRUM-634. Las fórmulas, las fuentes, el proceso y los permisos están en
[kpis.md](kpis.md). Están escritos en Mermaid: GitHub los dibuja al abrir este archivo, y para adjuntarlos a
la historia en Jira se exportan como imagen.

## Diagrama de clases

```mermaid
classDiagram
    direction LR

    class ProcesoDiarioKpis {
        <<servicio-segmentacion, SCRUM-637>>
        cron 01:00 America/La_Paz
        +ejecutar()
        +calcularDia(fecha) List~FotografiaKpi~
    }
    class CalculoKpis {
        <<SCRUM-636>>
        ventanaDias = 30
        +calcular(fecha) List~FotografiaKpi~
    }
    class FuentesKpis {
        <<cliente HTTP>>
        +comportamiento(desde, hasta) Optional
        +fidelizacion(desde, hasta) Optional
        +interacciones(desde, hasta) Optional
    }
    class FotografiaKpi {
        <<record>>
        fecha
        codigo : CodigoKpi
        valor
        numerador
        denominador
        motivo : Motivo
        ventanaDesde
        ventanaHasta
        +sinDatos() boolean
    }
    class CodigoKpi {
        <<enum>>
        K1..K7
        unidad : PORCENTAJE | BOLIVIANOS | HORAS
    }
    class Motivo {
        <<enum>>
        SIN_DATOS
        NO_DISPONIBLE
        FUENTE_PENDIENTE
    }
    class FotografiasKpi {
        <<repositorio, SCRUM-635>>
        +guardar(fotografias) upsert (fecha, codigo)
        +entre(desde, hasta) List~FotografiaKpi~
    }
    class KpisController {
        <<SCRUM-638>>
        GET /api/segmentacion/reportes/kpis
        +kpis(desde, hasta, usuario) SerieKpis
    }
    class ConsultaKpis {
        +consultar(desde, hasta) SerieKpis
    }
    class PermisoReportes {
        <<interceptor>>
        REPORTES_CONSULTAR
    }
    class AuditoriaReportes {
        +registrarKpis(usuario, desde, hasta)
    }
    class SecurityConfig {
        <<API Gateway, SCRUM-639>>
        GET segmentacion/reportes: REPORTES_CONSULTAR
        reportes/kpis internos: denegados
    }
    class BaseKpisComportamiento {
        <<servicio-comportamiento>>
        GET /api/comportamiento/reportes/kpis
        K1 K2 K3 K4
    }
    class KpisFidelizacionController {
        <<servicio-fidelizacion>>
        GET /api/fidelizacion/reportes/kpis
        K5
    }
    class KpisInteraccionesController {
        <<servicio-interacciones>>
        GET /api/interacciones/reportes/kpis
        K7
    }
    class kpi_definicion {
        <<tabla>>
        codigo PK
        nombre, formula, fuente
        unidad, sentido, orden
    }
    class kpi_fotografia {
        <<tabla>>
        fecha + codigo PK
        valor, numerador, denominador
        sin_datos, motivo
        ventana_desde, ventana_hasta
    }

    ProcesoDiarioKpis --> CalculoKpis
    ProcesoDiarioKpis --> FotografiasKpi
    CalculoKpis --> FuentesKpis
    CalculoKpis ..> FotografiaKpi : crea
    FotografiaKpi --> CodigoKpi
    FotografiaKpi --> Motivo
    FuentesKpis ..> BaseKpisComportamiento : HTTP interno
    FuentesKpis ..> KpisFidelizacionController : HTTP interno
    FuentesKpis ..> KpisInteraccionesController : HTTP interno
    FotografiasKpi --> kpi_fotografia
    kpi_fotografia --> kpi_definicion : codigo
    SecurityConfig ..> KpisController : REPORTES_CONSULTAR
    PermisoReportes ..> KpisController : revalida
    KpisController --> ConsultaKpis
    KpisController --> AuditoriaReportes
    ConsultaKpis --> FotografiasKpi
    ConsultaKpis --> kpi_definicion
```

## Diagrama de secuencia

### Proceso diario (criterios 1, 2 y 3)

```mermaid
sequenceDiagram
    autonumber
    participant Reloj as Programador (01:00 La Paz)
    participant Proceso as ProcesoDiarioKpis
    participant Calculo as CalculoKpis
    participant Fuentes as FuentesKpis
    participant Comp as servicio-comportamiento
    participant Fid as servicio-fidelizacion
    participant Int as servicio-interacciones
    participant BD as kpi_fotografia

    Reloj->>Proceso: ejecutar()
    Proceso->>Calculo: calcular(ayer)
    Note over Calculo: ventana = 30 días hasta el cierre de ayer
    Calculo->>Fuentes: comportamiento(desde, hasta)
    Fuentes->>Comp: GET /reportes/kpis
    Comp-->>Fuentes: K1 a K4 (numerador, denominador)
    Calculo->>Fuentes: fidelizacion(desde, hasta)
    Fuentes->>Fid: GET /reportes/kpis
    Fid-->>Fuentes: puntos emitidos y redimidos (K5)
    Calculo->>Fuentes: interacciones(desde, hasta)
    Fuentes->>Int: GET /reportes/kpis
    alt servicio-interacciones no responde
        Int--xFuentes: error o tiempo agotado
        Note over Calculo: K7 = NO_DISPONIBLE
    else responde
        Int-->>Fuentes: cerradas y horas (K7)
    end
    Note over Calculo: denominador 0 = SIN_DATOS (valor nulo, no 0)<br/>K6 = FUENTE_PENDIENTE hasta SCRUM-643
    Calculo-->>Proceso: 7 fotografías
    Proceso->>BD: INSERT ... ON CONFLICT (fecha, codigo) DO UPDATE
    Note over BD: Si corre dos veces el mismo día,<br/>la segunda reemplaza a la primera
```

### Consulta de la serie (criterio 4)

```mermaid
sequenceDiagram
    autonumber
    actor Gerente as Gerente Comercial
    participant GW as API Gateway
    participant Ctrl as KpisController
    participant Permiso as PermisoReportes
    participant Consulta as ConsultaKpis
    participant BD as kpi_definicion + kpi_fotografia
    participant Aud as auditoria.evento

    Gerente->>GW: GET /api/segmentacion/reportes/kpis?desde&hasta
    alt sin REPORTES_CONSULTAR (Agente)
        GW-->>Gerente: 403
    else con permiso
        GW->>Ctrl: con X-Usuario y X-Usuario-Permisos
        Ctrl->>Permiso: revalidar identidad y permiso
        Ctrl->>Consulta: consultar(desde, hasta)
        alt rango invertido o mayor a 366 días
            Consulta-->>Gerente: 400
        else rango válido
            Consulta->>BD: catálogo y fotografías del rango
            BD-->>Consulta: 7 KPIs con su serie diaria
            Ctrl->>Aud: KPIS_CONSULTADOS (solo el rango)
            Ctrl-->>Gerente: 200 con la serie de cada KPI
        end
    end
```
