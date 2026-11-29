# Diagramas de las calificaciones post-compra RIO-CRM-07 (SCRUM-651)

Diagrama de clases y de secuencia de SCRUM-643. El contrato, los criterios, los fallidos y la API están en
[calificaciones-compra.md](calificaciones-compra.md). Están escritos en Mermaid: GitHub los dibuja al abrir este
archivo, y para adjuntarlos a la historia en Jira se exportan como imagen.

## Diagrama de clases

```mermaid
classDiagram
    direction LR

    class SuscriptorPubSub {
        <<mensajería, perfil pubsub>>
        suscripción crm.interacciones.calificaciones
        filtro ruta = compra.calificada
        +entregar(suscripcion, mensaje)
    }
    class ReceptorCalificaciones {
        <<RabbitMQ>>
        cola crm.interacciones.calificaciones
        +recibir(mensaje)
    }
    class IngestaCalificaciones {
        <<SCRUM-646>>
        +recibir(contenido)
    }
    class LectorCalificaciones {
        +leer(contenido) EventoCalificacion
    }
    class EventoCalificacion {
        <<record>>
        idEvento
        idCompra
        idCliente
        puntaje 1..5
        comentario
        fecha
        +esBaja() boolean
    }
    class EventoInvalidoException {
        <<FALLIDO sin reintentos>>
    }
    class BitacoraCalificaciones {
        <<SCRUM-645>>
        +recibido(contenido) id
        +identificar(id, idEvento, idCompra)
        +yaProcesado(idEvento, id) boolean
        +marcar(id, estado, causa)
    }
    class RegistroCalificaciones {
        +compraCalificada(idCompra) boolean
        +guardar(clienteId, evento, idBitacora) id
        +asociarReclamo(id, interaccionId)
        +delCliente(clienteId, limite) List
    }
    class ReclamoPorCalificacion {
        <<SCRUM-647>>
        usuario sistema.calificaciones
        +crear(clienteId, evento) interaccionId
    }
    class RegistroInteracciones {
        +registrar(clienteId, campos, usuario, rol)
    }
    class AuditoriaInteracciones {
        +creada(interaccion)
    }
    class ClientesPerfil {
        <<HTTP servicio-perfil>>
        +buscarPorOrigen(idCliente) Optional
        +identificadores(clienteId) Optional
    }
    class ComprasCliente {
        <<HTTP servicio-comportamiento>>
        +buscar(clienteId, ids, idCompra) Optional
    }
    class CalificacionesController {
        <<SCRUM-649>>
        GET /clientes/id/calificaciones
    }
    class CalificacionClienteComponent {
        <<Angular, SCRUM-649>>
        última calificación en Interacciones
    }
    class evento_calificacion {
        <<tabla>>
        id PK
        id_evento, id_compra
        contenido
        estado, causa
    }
    class calificacion_compra {
        <<tabla>>
        id PK
        id_compra_origen UNIQUE
        cliente_id, puntaje, comentario
        calificada_en
        interaccion_id FK
    }

    SuscriptorPubSub --> IngestaCalificaciones
    ReceptorCalificaciones --> IngestaCalificaciones
    IngestaCalificaciones --> LectorCalificaciones
    LectorCalificaciones ..> EventoCalificacion : crea
    LectorCalificaciones ..> EventoInvalidoException : lanza
    IngestaCalificaciones --> BitacoraCalificaciones
    IngestaCalificaciones --> RegistroCalificaciones
    IngestaCalificaciones --> ReclamoPorCalificacion
    IngestaCalificaciones --> ClientesPerfil
    IngestaCalificaciones --> ComprasCliente
    ReclamoPorCalificacion --> RegistroInteracciones
    ReclamoPorCalificacion --> AuditoriaInteracciones
    BitacoraCalificaciones --> evento_calificacion
    RegistroCalificaciones --> calificacion_compra
    calificacion_compra --> evento_calificacion
    CalificacionesController --> RegistroCalificaciones
    CalificacionClienteComponent ..> CalificacionesController : HTTP vía Gateway
```

## Diagrama de secuencia

### Recepción de una calificación (criterios 1 a 4)

```mermaid
sequenceDiagram
    autonumber
    participant MyV as Marketplace y Ventas
    participant PS as Pub/Sub (ventas.eventos)
    participant Sus as SuscriptorPubSub
    participant Ing as IngestaCalificaciones
    participant Bit as BitacoraCalificaciones
    participant Per as servicio-perfil
    participant Com as servicio-comportamiento
    participant Reg as RegistroCalificaciones
    participant Rec as ReclamoPorCalificacion

    MyV->>PS: publish RIO-CRM-07, ruta = compra.calificada
    PS->>Sus: mensaje (suscripción filtrada)
    Sus->>Ing: recibir(contenido)
    Ing->>Bit: recibido(contenido)
    Ing->>Ing: leer y validar contra el contrato
    alt JSON ilegible o regla incumplida
        Ing->>Bit: FALLIDO con la causa
        Ing-->>Sus: rechazo
        Sus->>PS: copia al tópico de respaldo y ack
    else idEvento ya procesado o compra ya calificada
        Ing->>Bit: DESCARTADO
        Sus->>PS: ack
    else válido
        Ing->>Per: GET /clientes?idClienteOrigen
        Ing->>Com: compras del cliente
        alt cliente o compra inexistente
            Ing->>Bit: FALLIDO
            Sus->>PS: copia al respaldo y ack
        else servicio caído
            Ing->>Bit: FALLIDO (se reintentará)
            Sus->>PS: nack, Pub/Sub reintenta
        else encontrados
            Note over Ing,Rec: una transacción
            Ing->>Reg: guardar calificación
            opt puntaje 1 o 2
                Ing->>Rec: crear reclamo ABIERTA y auditarlo
                Ing->>Reg: asociar reclamo
            end
            Ing->>Bit: PROCESADO
            Sus->>PS: ack
        end
    end
```

### Ficha del cliente (criterio 5)

```mermaid
sequenceDiagram
    autonumber
    actor Agente as Agente de Atención
    participant UI as Interacciones del cliente
    participant GW as API Gateway
    participant Ctrl as CalificacionesController
    participant Reg as RegistroCalificaciones

    Agente->>UI: abre las interacciones del cliente
    UI->>GW: GET /api/interacciones/clientes/id/calificaciones?limite=1
    GW->>Ctrl: con INTERACCIONES_CONSULTAR
    Ctrl->>Reg: delCliente(clienteId, 1)
    Reg-->>Ctrl: última calificación
    Ctrl-->>UI: 200
    UI-->>Agente: estrellas, comentario, compra, fecha y reclamo generado
```
