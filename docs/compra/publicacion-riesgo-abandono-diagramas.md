# Diagramas de publicación del riesgo de abandono (SCRUM-660)

Historia SCRUM-652, contrato RIO-CRM-08. GitHub representa los diagramas Mermaid;
para adjuntarlos a Jira se pueden exportar como imágenes. Flujo y operación en
[publicación de riesgo](publicacion-riesgo-abandono.md).

## Clases

```mermaid
classDiagram
    class RiesgoAbandonoScheduler {
        +ejecutar()
    }
    class CalculadoraRiesgoAbandono {
        +recalcularTodos() ResultadoRecalculo
        +recalcular(clienteId) Optional
    }
    class RiesgoAbandonoCliente {
        +clienteId
        +nivel
        +enSeguimientoDesde
        +aplicar(evaluacion, ahora) boolean
    }
    class RegistroSalidaRiesgo {
        +bloquearCalculo()
        +registrar(clienteId, evaluacion, ahora)
    }
    class SalidaRiesgoAbandono {
        +secuencia
        +idEvento
        +clienteId
        +contenido
        +estado
        +intentos
        +proximoIntento
        +contextualizadoEn
        +publicadoEn
        +idMensaje
        +ultimoError
    }
    class PublicadorRiesgoPubSub {
        +publicarPendientes()
    }
    class ContextoClienteRiesgo {
        +obtener(clienteId) Contexto
    }
    class DestinoRiesgoExterno {
        +publicador
    }
    class SalidasRiesgoController {
        +buscar(estado, clienteId, pagina, tamanio) Pagina
    }
    RiesgoAbandonoScheduler --> CalculadoraRiesgoAbandono
    CalculadoraRiesgoAbandono --> RiesgoAbandonoCliente : detecta entrada a ALTO
    CalculadoraRiesgoAbandono --> RegistroSalidaRiesgo : misma transaccion
    RegistroSalidaRiesgo --> SalidaRiesgoAbandono : inserta PENDIENTE
    PublicadorRiesgoPubSub --> SalidaRiesgoAbandono : bloquea fila y actualiza
    PublicadorRiesgoPubSub --> ContextoClienteRiesgo
    PublicadorRiesgoPubSub --> DestinoRiesgoExterno : proyecto del curso
    SalidasRiesgoController --> SalidaRiesgoAbandono : consulta con permiso
```

`SalidaRiesgoAbandono` representa la tabla PostgreSQL; se usa JDBC, sin entidad JPA adicional.

## Secuencia

```mermaid
sequenceDiagram
    participant R as Scheduler o compra confirmada
    participant C as CalculadoraRiesgoAbandono
    participant BD as PostgreSQL
    participant P as PublicadorRiesgoPubSub
    participant S as Perfil, Segmentacion y Fidelizacion
    participant G as Pub/Sub del curso
    participant V as Marketplace y Ventas
    R->>C: recalcular
    C->>BD: BEGIN y bloqueo transaccional del calculo
    C->>BD: leer indicadores y nivel anterior
    alt entra en ALTO
        C->>BD: actualizar riesgo e insertar salida PENDIENTE con UUID
    else sigue en ALTO o queda en otro nivel
        C->>BD: actualizar riesgo, sin salida nueva
    end
    C->>BD: COMMIT
    C-->>R: calculo terminado, sin depender del broker
    loop pendientes con proximo_intento vencido
        P->>BD: BEGIN, seleccionar primero del cliente FOR UPDATE SKIP LOCKED
        opt contexto todavia no resuelto
            P->>S: consultar id origen, segmento y nivel
            S-->>P: contexto o error
            P->>BD: guardar contexto si las tres consultas son validas
        end
        alt contexto valido
            P->>G: RIO-CRM-08, ruta=cliente.riesgo.alto, UUID estable
            alt broker confirma
                G-->>P: messageId
                P->>BD: PUBLICADO, fecha, messageId, incrementar intentos
            else error o timeout
                P->>BD: ERROR, causa, intentos, proximo intento
            end
        else servicio no disponible o id ambiguo
            P->>BD: ERROR, causa, intentos, proximo intento
        end
        P->>BD: COMMIT
    end
    G-->>V: entrega al menos una vez, deduplicar por idEvento
    Note over P,G: El CRM no consume ni confirma la suscripcion del docente
```
