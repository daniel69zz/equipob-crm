# Diagramas del monitoreo de la integración (SCRUM-732)

Diagrama de clases y de secuencia de SCRUM-713. Las reglas de cada número, el reproceso y la API están en
[monitoreo-integracion.md](monitoreo-integracion.md). Están escritos en Mermaid: GitHub los dibuja al abrir este
archivo, y para adjuntarlos a la historia en Jira se exportan como imagen.

## Diagrama de clases

```mermaid
classDiagram
    direction LR

    class MonitoreoIntegracionComponent {
        <<Angular, SCRUM-730>>
        dia
        +consultar()
        +seleccionar(evento)
        +reprocesar(evento)
    }
    class MonitoreoIntegracionService {
        <<Angular>>
        +consultar(dia) Monitoreo
        +contenido(evento) string
        +reprocesar(evento)
    }
    class SecurityConfig {
        <<API Gateway>>
        /api/interacciones/eventos/** EVENTOS_REPROCESAR
        /api/comportamiento/eventos/** EVENTOS_REPROCESAR
    }
    class MonitoreoCalificacionesController {
        <<servicio-interacciones>>
        GET resumen, fallidos, id
        POST id/reprocesar
    }
    class MonitoreoCalificaciones {
        <<SCRUM-729>>
        HORAS_SIN_EVENTOS = 24
        +resumen(dia) Resumen
        +fallidas(dia, limite) List
        +detalle(id) Optional
    }
    class IngestaCalificaciones {
        CAUSA_TRANSITORIA
        +recibir(contenido)
        +reprocesar(fallida, contenido, usuario) id
    }
    class BitacoraCalificaciones {
        +recibido(contenido) id
        +reproceso(fallida, contenido, usuario) id
        +marcar(id, estado, causa)
    }
    class evento_calificacion {
        <<tabla>>
        id PK
        id_evento, id_compra, contenido
        estado, causa, recibido_en
        reproceso_de FK, reprocesado_por
    }
    class SalidasRiesgoController {
        <<servicio-comportamiento>>
        GET resumen, fallidos, secuencia
        POST secuencia/reprocesar
    }
    class MonitoreoSalidaRiesgo {
        <<SCRUM-729>>
        maxIntentos = 5
        +resumen(dia) Resumen
        +conError(dia, limite) List
        +detalle(secuencia) Optional
        +reprocesar(secuencia, usuario) boolean
    }
    class PublicadorRiesgoPubSub {
        <<SCRUM-656>>
        +publicarPendientes()
    }
    class salida_riesgo_abandono {
        <<tabla>>
        secuencia PK
        id_evento, cliente_id, contenido
        estado, intentos, proximo_intento
        ultimo_error, reprocesado_por, reprocesado_en
    }

    MonitoreoIntegracionComponent --> MonitoreoIntegracionService
    MonitoreoIntegracionService ..> SecurityConfig : HTTP
    SecurityConfig ..> MonitoreoCalificacionesController
    SecurityConfig ..> SalidasRiesgoController
    MonitoreoCalificacionesController --> MonitoreoCalificaciones
    MonitoreoCalificacionesController --> IngestaCalificaciones
    IngestaCalificaciones --> BitacoraCalificaciones
    MonitoreoCalificaciones --> evento_calificacion
    BitacoraCalificaciones --> evento_calificacion
    SalidasRiesgoController --> MonitoreoSalidaRiesgo
    MonitoreoSalidaRiesgo --> salida_riesgo_abandono
    PublicadorRiesgoPubSub --> salida_riesgo_abandono
```

## Diagramas de secuencia

### Abrir el panel (criterios 1 y 2)

```mermaid
sequenceDiagram
    autonumber
    actor Admin as Administrador de CRM
    participant UI as Monitoreo de la integración
    participant GW as API Gateway
    participant Int as servicio-interacciones
    participant Com as servicio-comportamiento

    Admin->>UI: abre Integración › Monitoreo
    par RIO-CRM-07
        UI->>GW: GET /api/interacciones/eventos/calificaciones/resumen y /fallidos
        GW->>Int: con EVENTOS_REPROCESAR
        Int-->>UI: conteos del día, última recepción, fallidos
    and RIO-CRM-08
        UI->>GW: GET /api/comportamiento/eventos/salidas-riesgo/resumen y /fallidos
        GW->>Com: con EVENTOS_REPROCESAR
        Com-->>UI: conteos del día, última publicación, avisos con error
    end
    UI-->>Admin: tarjetas por tipo de evento y tabla de fallidos
    opt última calificación hace más de 24 horas o ninguna
        UI-->>Admin: advertencia de integración detenida
    end
```

### Ver el motivo y reprocesar (criterio 3)

```mermaid
sequenceDiagram
    autonumber
    actor Admin as Administrador de CRM
    participant UI as Monitoreo de la integración
    participant Ctrl as MonitoreoCalificacionesController
    participant Ing as IngestaCalificaciones
    participant Bit as BitacoraCalificaciones
    participant Sal as SalidasRiesgoController
    participant Pub as PublicadorRiesgoPubSub

    Admin->>UI: Ver detalle
    UI->>Ctrl: GET /calificaciones/{id}
    Ctrl-->>UI: motivo y mensaje original
    Admin->>UI: Reprocesar
    alt RIO-CRM-07
        UI->>Ctrl: POST /calificaciones/{id}/reprocesar
        Ctrl->>Ctrl: fallida y sin resolver, si no 409
        Ctrl->>Ing: reprocesar(id, contenido, usuario)
        Ing->>Bit: entrega nueva con reproceso_de y reprocesado_por
        Ing->>Ing: misma validación e idempotencia
        Ing->>Bit: PROCESADO, DESCARTADO o FALLIDO
        Ctrl-->>UI: 200 con la entrega nueva
    else RIO-CRM-08
        UI->>Sal: POST /salidas-riesgo/{secuencia}/reprocesar
        Sal->>Sal: con ERROR, si no 409
        Sal->>Sal: proximo_intento = ahora, reprocesado_por
        Sal-->>UI: 202
        Pub->>Pub: siguiente ciclo publica con el mismo idEvento
    end
    UI->>UI: vuelve a consultar el panel
```
