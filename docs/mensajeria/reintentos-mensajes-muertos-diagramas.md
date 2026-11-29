# Diagramas de los reintentos y la cola de mensajes muertos (SCRUM-728)

Diagrama de clases y de secuencia de SCRUM-712. Las reglas están en
[reintentos-mensajes-muertos.md](reintentos-mensajes-muertos.md). Están escritos en Mermaid: GitHub los dibuja al
abrir este archivo, y para adjuntarlos a la historia en Jira se exportan como imagen.

## Diagrama de clases

```mermaid
classDiagram
    direction LR

    class ConfiguracionRabbit {
        <<SCRUM-724>>
        +politicaReintentos(maxIntentos)
        +mensajesMuertos(rabbit) RepublishMessageRecoverer
    }
    class RecursosPubSub {
        <<SCRUM-724>>
        RetryPolicy 2 a 60 s
        DeadLetterPolicy 5 entregas
    }
    class SuscriptorPubSub {
        +entregar(suscripcion, mensaje)
    }
    class ReceptorCalificaciones {
        <<RabbitMQ>>
        +recibir(mensaje)
    }
    class IngestaCalificaciones {
        maxIntentos = 5
        +recibir(contenido)
        +reprocesar(fallida, contenido, usuario) id
    }
    class BitacoraCalificaciones {
        <<SCRUM-725>>
        +intento(id) int
        +enviarAMuertos(id)
        +reproceso(fallida, contenido, usuario) id
    }
    class evento_calificacion {
        <<tabla>>
        estado, causa
        muerto_en
        reproceso_de, reprocesado_por
    }
    class MonitoreoCalificacionesController {
        <<SCRUM-726>>
        POST id/reprocesar
    }
    class PublicadorRiesgoPubSub {
        maxIntentos = 5
        espera 5 por 2 a la n s
        +publicarPendientes()
    }
    class MonitoreoSalidaRiesgo {
        <<SCRUM-726>>
        +reprocesar(secuencia, usuario) boolean
    }
    class salida_riesgo_abandono {
        <<tabla>>
        estado PENDIENTE ERROR MUERTO PUBLICADO
        intentos, ultimo_error, muerto_en
        reprocesado_por, resultado_reproceso
    }

    ConfiguracionRabbit ..> ReceptorCalificaciones : reintentos
    RecursosPubSub ..> SuscriptorPubSub : suscripción
    ReceptorCalificaciones --> IngestaCalificaciones
    SuscriptorPubSub --> IngestaCalificaciones
    IngestaCalificaciones --> BitacoraCalificaciones
    BitacoraCalificaciones --> evento_calificacion
    MonitoreoCalificacionesController --> IngestaCalificaciones
    PublicadorRiesgoPubSub --> salida_riesgo_abandono
    MonitoreoSalidaRiesgo --> salida_riesgo_abandono
```

## Diagramas de secuencia

### RIO-CRM-07: reintentos y paso a mensajes muertos (criterios 1 y 2)

```mermaid
sequenceDiagram
    autonumber
    participant B as Broker (RabbitMQ o Pub/Sub)
    participant Ing as IngestaCalificaciones
    participant Bit as BitacoraCalificaciones
    participant Per as servicio-perfil
    participant R as Respaldo (mensajes muertos)

    loop intentos 1 a 4
        B->>Ing: entrega
        Ing->>Bit: recibido
        Ing->>Per: buscar cliente
        Per--xIng: no responde
        Ing->>Bit: FALLIDO, intento n
        Ing-->>B: error, reintentar
        B->>B: espera creciente
    end
    B->>Ing: entrega 5
    Ing->>Per: buscar cliente
    Per--xIng: no responde
    Ing->>Bit: FALLIDO con muerto_en y motivo
    Ing-->>B: rechazo sin reintentos
    B->>R: mensaje con el motivo
```

### Reproceso desde mensajes muertos (criterios 3 y 4)

```mermaid
sequenceDiagram
    autonumber
    actor Admin as Administrador de CRM
    participant Ctrl as Monitoreo (07 o 08)
    participant Ing as IngestaCalificaciones
    participant Bit as BitacoraCalificaciones
    participant Sal as salida_riesgo_abandono
    participant Pub as PublicadorRiesgoPubSub

    Admin->>Ctrl: Reprocesar
    alt RIO-CRM-07
        Ctrl->>Ing: reprocesar(id, contenido, usuario)
        Ing->>Bit: entrega nueva con reprocesado_por
        alt ya procesado
            Ing->>Bit: DESCARTADO, sin duplicar
        else procesado ahora
            Ing->>Bit: PROCESADO
        else vuelve a fallar
            Ing->>Bit: FALLIDO con muerto_en
        end
        Ctrl-->>Admin: resultado
    else RIO-CRM-08
        Ctrl->>Sal: ERROR, reprocesado_por, resultado pendiente
        Ctrl-->>Admin: 202
        Pub->>Sal: toma el aviso
        alt Pub/Sub confirma
            Pub->>Sal: PUBLICADO, resultado PUBLICADO
        else falla de nuevo
            Pub->>Sal: MUERTO, resultado MUERTO
        end
    end
```
