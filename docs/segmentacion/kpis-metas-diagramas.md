# Diagramas de las metas y el semáforo de los KPIs (SCRUM-698)

Diagrama de clases y de secuencia de SCRUM-665. Las reglas, la API y los permisos están en [kpis.md](kpis.md#metas-y-semáforo-scrum-665).
Están escritos en Mermaid: GitHub los dibuja al abrir este archivo, y para adjuntarlos a la historia en Jira se
exportan como imagen.

## Diagrama de clases

```mermaid
classDiagram
    direction LR

    class MetasKpiController {
        <<SCRUM-693>>
        GET /api/segmentacion/reportes/kpis/metas
        GET /api/segmentacion/reportes/kpis/metas/historial
        PUT /api/segmentacion/reportes/kpis/metas/codigo
        DELETE /api/segmentacion/reportes/kpis/metas/codigo
        exige KPI_METAS_CONFIGURAR para escribir
    }
    class ConfiguracionMetasKpi {
        <<servicio, transaccional>>
        +listar() List~MetaKpi~
        +guardar(codigo, meta, umbral, version, usuario) MetaKpi
        +eliminar(codigo, version, usuario) MetaKpi
    }
    class ReglasMetaKpi {
        <<criterio 2>>
        +validar(codigo, nombre, unidad, sentido, meta, umbral) Optional~String~
    }
    class MetasKpi {
        <<repositorio, SCRUM-692>>
        +listar() List~MetaKpi~
        +buscarParaCambiar(codigo) Optional~MetaKpi~
        +guardar(codigo, meta, umbral, usuario)
        +eliminar(codigo) boolean
    }
    class MetaKpi {
        <<record>>
        codigo
        nombre
        unidad
        sentido : SUBE | BAJA
        meta
        umbralAlerta
        version
        actualizadoPor
        actualizadoEn
        +configurada() boolean
    }
    class AuditoriaReportes {
        <<auditoria.evento>>
        +registrarMetaKpi(usuario, anterior, nueva)
        +cambiosMetasKpi(limite) List~CambioMetaKpi~
    }
    class ConsultaKpis {
        <<SCRUM-638, SCRUM-694>>
        +consultar(desde, hasta) SerieKpis
        ~semaforo(sentido, serie, meta) SemaforoKpi
    }
    class SemaforoKpi {
        <<record, criterios 3 y 4>>
        color : VERDE | AMARILLO | ROJO | GRIS
        fecha
        valor
        meta
        umbralAlerta
        motivo : SIN_META | SIN_DATOS
        +evaluar(sentido, fecha, valor, meta, umbral)$ SemaforoKpi
    }
    class Kpi {
        <<record>>
        codigo, nombre, unidad, sentido
        serie : List~Punto~
        semaforo : SemaforoKpi
    }

    MetasKpiController --> ConfiguracionMetasKpi
    MetasKpiController --> AuditoriaReportes : historial
    ConfiguracionMetasKpi --> ReglasMetaKpi
    ConfiguracionMetasKpi --> MetasKpi
    ConfiguracionMetasKpi --> AuditoriaReportes
    MetasKpi ..> MetaKpi
    ConsultaKpis --> MetasKpi
    ConsultaKpis ..> SemaforoKpi
    Kpi *-- SemaforoKpi
```

En la base, `segmentacion.kpi_meta` tiene una fila por KPI con meta (sin fila, el KPI no tiene meta) y el
disparador `trg_kpi_meta_coherente` vuelve a comprobar el sentido del umbral.

En el frontend, `MetasKpiComponent` (pantalla **Análisis → Metas de los KPIs**, SCRUM-695) usa `MetasKpiService`, y
`TarjetaKpiComponent` (SCRUM-696) pinta cada KPI con su semáforo y se reutiliza en los dashboards.

## Secuencia: configurar una meta (criterios 1 y 2)

```mermaid
sequenceDiagram
    autonumber
    actor G as Gerente Comercial
    participant W as crm-web (Metas de los KPIs)
    participant GW as API Gateway
    participant C as MetasKpiController
    participant S as ConfiguracionMetasKpi
    participant R as ReglasMetaKpi
    participant DB as PostgreSQL

    G->>W: Meta 65 %, alerta 55 % en K1 y Guardar
    W->>W: validarMetaKpi (misma regla, mensaje junto al campo)
    W->>GW: PUT /api/segmentacion/reportes/kpis/metas/K1 {meta, umbralAlerta, version}
    GW->>GW: REPORTES_CONSULTAR y KPI_METAS_CONFIGURAR
    GW->>C: + X-Usuario, X-Usuario-Permisos
    C->>C: PermisoReportes y KPI_METAS_CONFIGURAR (si falta, 403)
    C->>S: guardar(K1, 65, 55, version, usuario)
    S->>DB: SELECT catálogo + meta FOR UPDATE
    S->>R: validar(unidad, sentido, meta, umbral)
    alt umbral incoherente (p. ej. alerta 70 sobre meta 60 en un KPI que sube)
        R-->>S: «K1 Tasa de retención mejora cuando sube: el umbral…»
        S-->>W: 400 con el mensaje
        W-->>G: Mensaje junto al KPI, nada cambia
    else válido
        S->>S: version igual a la vista (si no, 409)
        S->>DB: INSERT … ON CONFLICT DO UPDATE kpi_meta (disparador vuelve a validar)
        S->>DB: INSERT auditoria.evento KPI_META_CONFIGURADA (usuario, fecha, anterior y nuevo)
        S-->>W: 200 MetaKpi con version + 1
        W->>GW: GET /kpis (vista del semáforo) y /kpis/metas/historial
        W-->>G: «Se guardó la meta…» y tarjetas actualizadas
    end
```

## Secuencia: semáforo en un dashboard (criterios 3 y 4)

```mermaid
sequenceDiagram
    autonumber
    participant D as Dashboard (TarjetaKpiComponent)
    participant GW as API Gateway
    participant K as KpisController
    participant Q as ConsultaKpis
    participant DB as PostgreSQL

    D->>GW: GET /api/segmentacion/reportes/kpis?desde&hasta
    GW->>K: REPORTES_CONSULTAR
    K->>Q: consultar(desde, hasta)
    Q->>DB: fotografías del rango
    Q->>DB: catálogo + metas (LEFT JOIN kpi_meta)
    loop cada KPI
        Q->>Q: último día del rango con valor
        alt sin meta
            Q->>Q: GRIS, motivo SIN_META
        else sin valor en el rango
            Q->>Q: GRIS, motivo SIN_DATOS
        else
            Q->>Q: VERDE / AMARILLO / ROJO según sentido, meta y umbral
        end
    end
    Q-->>K: SerieKpis con semaforo en cada KPI
    K-->>D: 200
    D->>D: borde y fondo del color + estado en texto
```
