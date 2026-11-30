# Diagramas del historial de cambios de las metas de los KPIs (SCRUM-755)

Diagrama de clases y de secuencia de SCRUM-718. Las reglas y la API están en
[historial-metas-kpi.md](historial-metas-kpi.md). Están escritos en Mermaid: GitHub los dibuja al abrir este archivo, y
para adjuntarlos a la historia en Jira se exportan como imagen.

## Diagrama de clases

```mermaid
classDiagram
    direction LR

    class MetasKpiController {
        <<SCRUM-693, SCRUM-752>>
        GET /kpis/metas/historial
        GET /kpis/metas/codigo/historial?limite
        PUT /kpis/metas/codigo
        DELETE /kpis/metas/codigo
    }
    class ConfiguracionMetasKpi {
        <<servicio, transaccional>>
        MAX_HISTORIAL = 500
        +guardar(codigo, meta, umbral, version, usuario) MetaKpi
        +eliminar(codigo, version, usuario) MetaKpi
        +historial(codigo, limite) List~CambioMetaKpi~
    }
    class MetasKpi {
        <<repositorio>>
        +buscar(codigo) Optional~MetaKpi~
        +buscarParaCambiar(codigo) Optional~MetaKpi~
        +guardar(codigo, meta, umbral, usuario)
        +eliminar(codigo) boolean
    }
    class AuditoriaReportes {
        <<auditoria.evento, solo inserción>>
        +registrarMetaKpi(usuario, anterior, nueva)
        +cambiosMetasKpi(limite) List~CambioMetaKpi~
        +cambiosMetaKpi(codigo, limite) List~CambioMetaKpi~
    }
    class CambioMetaKpi {
        <<record>>
        fecha
        usuario
        operacion : KPI_META_CONFIGURADA | KPI_META_ELIMINADA
        codigo
        metaAnterior
        umbralAnterior
        metaNueva
        umbralNuevo
        version
    }
    class MetasKpiComponent {
        <<crm-web, SCRUM-753>>
        abierto : codigo del KPI
        historialKpi : CambioMetaKpi[]
        +alternarHistorial(kpi)
    }
    class MetasKpiService {
        <<crm-web>>
        +historial() CambioMetaKpi[]
        +historialKpi(codigo) CambioMetaKpi[]
    }

    MetasKpiController --> ConfiguracionMetasKpi
    MetasKpiController --> AuditoriaReportes : historial general
    ConfiguracionMetasKpi --> MetasKpi
    ConfiguracionMetasKpi --> AuditoriaReportes
    AuditoriaReportes ..> CambioMetaKpi
    MetasKpiComponent --> MetasKpiService
    MetasKpiService ..> MetasKpiController : HTTP vía API Gateway
```

## Secuencia: un cambio queda registrado (criterio 1)

```mermaid
sequenceDiagram
    autonumber
    actor A as Administrador del CRM
    participant W as crm-web (Metas de los KPIs)
    participant GW as API Gateway
    participant S as ConfiguracionMetasKpi
    participant M as MetasKpi
    participant AU as AuditoriaReportes
    participant DB as PostgreSQL

    A->>W: Meta 70 %, alerta 58 % en K1 y Guardar
    W->>GW: PUT /api/segmentacion/reportes/kpis/metas/K1 {meta, umbralAlerta, version}
    GW->>S: + X-Usuario, X-Usuario-Permisos (KPI_METAS_CONFIGURAR)
    S->>M: buscarParaCambiar(K1) (FOR UPDATE)
    M-->>S: anterior: meta 65, alerta 55, versión 2
    S->>S: ReglasMetaKpi y versión (400 / 409 sin registrar nada)
    S->>M: guardar(K1, 70, 58, usuario)
    S->>M: buscarParaCambiar(K1)
    M-->>S: nueva: meta 70, alerta 58, versión 3
    S->>AU: registrarMetaKpi(usuario, anterior, nueva)
    AU->>DB: INSERT auditoria.evento (KPI_META, K1, usuario, now(), {anterior, nuevo, versión})
    Note over S,DB: Misma transacción: si la auditoría falla, la meta no cambia
    S-->>W: 200 MetaKpi versión 3
    W->>GW: GET …/metas/K1/historial (si el historial de K1 está abierto)
```

## Secuencia: ver el historial de un KPI (criterio 2)

```mermaid
sequenceDiagram
    autonumber
    actor A as Administrador del CRM
    participant W as crm-web (Metas de los KPIs)
    participant GW as API Gateway
    participant C as MetasKpiController
    participant S as ConfiguracionMetasKpi
    participant AU as AuditoriaReportes
    participant DB as PostgreSQL

    A->>W: «Ver historial» en la tarjeta de K1
    W->>GW: GET /api/segmentacion/reportes/kpis/metas/K1/historial
    GW->>GW: REPORTES_CONSULTAR (si falta, 403)
    GW->>C: + X-Usuario, X-Usuario-Permisos
    C->>S: historial(K1, 100)
    alt límite fuera de 1..500
        S-->>W: 400
    else KPI inexistente
        S-->>W: 404
    else
        S->>AU: cambiosMetaKpi(K1, 100)
        AU->>DB: SELECT … WHERE entidad = 'KPI_META' AND entidad_id = 'K1'<br/>ORDER BY ocurrido_en DESC, id DESC (idx_evento_entidad)
        DB-->>AU: eventos
        AU-->>W: 200 [CambioMetaKpi] del más reciente al más antiguo
        W-->>A: Fecha · usuario · antes → después
    end
```
