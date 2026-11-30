# Diagramas del resumen semanal de KPIs (SCRUM-751)

Diagrama de clases y de secuencia de SCRUM-717. Las reglas, la API y la configuración están en
[resumen-semanal-kpis.md](resumen-semanal-kpis.md). Están escritos en Mermaid: GitHub los dibuja al abrir este archivo, y
para adjuntarlos a la historia en Jira se exportan como imagen.

## Diagrama de clases

```mermaid
classDiagram
    direction LR

    class ResumenSemanalKpis {
        <<proceso programado, SCRUM-747>>
        cron crm.kpis.resumen-semanal.cron
        +ejecutar()
        +enviar(lunes) Resultado
    }
    class Resultado {
        <<record>>
        enviados
        omitidos
        fallidos
    }
    class ConsultaKpis {
        <<SCRUM-638, SCRUM-694, SCRUM-720>>
        +consultar(desde, hasta) SerieKpis
    }
    class PlantillaResumenSemanal {
        <<SCRUM-748>>
        +generar(serie, urlBaja) Correo
        ~valor(unidad, valor)$ String
        ~semaforo(semaforo)$ String
        ~variacion(kpi)$ String
    }
    class Correo {
        <<record>>
        asunto
        texto
        html
    }
    class SuscripcionesResumenKpis {
        <<repositorio, SCRUM-749>>
        +buscar(usuario) Optional~Suscripcion~
        +correo(usuario) Optional~String~
        +suscribir(usuario)
        +darDeBaja(usuario) boolean
        +existeToken(token) boolean
        +darDeBajaPorToken(token) Optional~String~
        +destinatarios() List~Destinatario~
    }
    class EnviosResumenKpis {
        <<repositorio, SCRUM-747>>
        RECLAMO_VENCIDO = 15 min
        +reclamar(lunes, usuario, correo) boolean
        +marcarEnviado(lunes, usuario)
        +marcarError(lunes, usuario, error)
    }
    class SuscripcionResumenKpisController {
        <<SCRUM-749>>
        GET PUT DELETE /reportes/resumen-semanal/suscripcion
    }
    class BajaResumenKpisController {
        <<SCRUM-749, pública>>
        GET POST /resumen-semanal/baja?token
    }
    class ResumenSemanalComponent {
        <<crm-web, Indicadores clave>>
        +alternar(suscrito)
    }
    class JavaMailSender {
        <<Spring Mail, SMTP>>
    }

    ResumenSemanalKpis --> SuscripcionesResumenKpis : destinatarios
    ResumenSemanalKpis --> ConsultaKpis : semana y semana anterior
    ResumenSemanalKpis --> EnviosResumenKpis : reclamar / marcar
    ResumenSemanalKpis --> PlantillaResumenSemanal
    ResumenSemanalKpis --> JavaMailSender
    ResumenSemanalKpis ..> Resultado
    PlantillaResumenSemanal ..> Correo
    SuscripcionResumenKpisController --> SuscripcionesResumenKpis
    BajaResumenKpisController --> SuscripcionesResumenKpis
    ResumenSemanalComponent ..> SuscripcionResumenKpisController : HTTP vía API Gateway
```

En la base: `segmentacion.resumen_kpi_suscripcion` (una fila por usuario, con su token de baja) y
`segmentacion.resumen_kpi_envio` (una fila por lunes y usuario, clave que impide el duplicado). El correo y el permiso se
leen de `seguridad.usuario`, `seguridad.rol_permiso` y `seguridad.permiso`, del Gateway.

## Secuencia: envío de los lunes y reintento (criterios 1 y 3)

```mermaid
sequenceDiagram
    autonumber
    participant P as Planificador (lunes 08:00…12:00)
    participant R as ResumenSemanalKpis
    participant S as SuscripcionesResumenKpis
    participant Q as ConsultaKpis
    participant E as EnviosResumenKpis
    participant T as PlantillaResumenSemanal
    participant M as Servidor SMTP
    participant DB as PostgreSQL

    P->>R: ejecutar()
    R->>R: lunes = hoy (zona del negocio)
    R->>S: destinatarios()
    S->>DB: suscripción activa + usuario activo con correo + REPORTES_CONSULTAR
    S-->>R: [usuario, correo, token]
    R->>Q: consultar(lunes − 7, lunes − 1)
    Q-->>R: 7 KPIs con semáforo y comparación con la semana anterior
    loop cada destinatario
        R->>E: reclamar(lunes, usuario, correo)
        E->>DB: INSERT … ENVIANDO ON CONFLICT DO UPDATE<br/>solo si ERROR o ENVIANDO vencido (se confirma ya)
        alt ya ENVIADO o lo envía otra instancia
            E-->>R: false (omitido)
        else le toca
            E-->>R: true
            R->>T: generar(serie, urlBaja con token)
            T-->>R: asunto, texto, HTML
            R->>M: send(correo + List-Unsubscribe)
            alt aceptado
                R->>E: marcarEnviado → ENVIADO
            else MailException
                R->>E: marcarError → ERROR con el motivo
                Note over R,E: La siguiente corrida de la hora lo reintenta
            end
        end
    end
    R-->>P: Resultado(enviados, omitidos, fallidos)
```

## Secuencia: suscribirse y darse de baja desde el correo (criterio 2)

```mermaid
sequenceDiagram
    autonumber
    actor G as Gerente Comercial
    participant W as crm-web (Indicadores clave)
    participant GW as API Gateway
    participant C as SuscripcionResumenKpisController
    participant B as BajaResumenKpisController
    participant S as SuscripcionesResumenKpis
    participant DB as PostgreSQL

    G->>W: Marca «Recibir cada lunes el resumen por correo»
    W->>GW: PUT /api/segmentacion/reportes/resumen-semanal/suscripcion
    GW->>GW: REPORTES_CONSULTAR (si falta, 403)
    GW->>C: + X-Usuario
    C->>S: correo(usuario)
    alt sin correo
        C-->>W: 409 «Su usuario no tiene un correo registrado…»
    else
        C->>S: suscribir(usuario)
        S->>DB: INSERT … ON CONFLICT reactiva (mismo token)
        C-->>W: {suscrito: true, correo}
    end

    Note over G,DB: El lunes llega el correo con el enlace …/resumen-semanal/baja?token=…
    G->>GW: GET /api/segmentacion/resumen-semanal/baja?token (sin sesión)
    GW->>B: permitAll
    B->>S: existeToken(token)
    B-->>G: Página «Darme de baja» (404 si el enlace no existe)
    G->>GW: POST …/baja?token
    GW->>B: permitAll
    B->>S: darDeBajaPorToken(token)
    S->>DB: SELECT … FOR UPDATE y UPDATE activa = false, baja_en = now()
    B-->>G: «No recibirá más el resumen semanal»
    Note over S,DB: El lunes siguiente destinatarios() ya no lo incluye
```
