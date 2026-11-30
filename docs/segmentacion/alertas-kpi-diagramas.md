# Diagramas de las alertas de KPIs (SCRUM-704)

Diagrama de clases y de secuencia de SCRUM-666. Las reglas están en [alertas-kpi.md](alertas-kpi.md). Están escritos
en Mermaid: GitHub los dibuja al abrir este archivo, y para adjuntarlos a la historia en Jira se exportan como imagen.

## Diagrama de clases

```mermaid
classDiagram
    direction LR

    class ProcesoDiarioKpis {
        <<01:00 America/La_Paz>>
        +calcularDia(fecha)
    }
    class AlertasKpi {
        <<SCRUM-700>>
        +evaluar(fecha, fotografias) List
    }
    class MetasKpi {
        +listar() List
    }
    class SemaforoKpi {
        <<SCRUM-694>>
        +evaluar(sentido, fecha, valor, meta, umbral)
    }
    class NotificadorAlertasKpi {
        <<SCRUM-701>>
        +notificar(alerta)
    }
    class JavaMailSender {
        <<Spring Mail>>
        +send(mensaje)
    }
    class AlertasKpiController {
        <<SCRUM-702>>
        GET alertas-kpi
        GET no-leidas
        POST id/leida
    }
    class CampanaAlertasKpiComponent {
        <<Angular, SCRUM-702>>
        +alternar()
        +marcar(alerta)
    }
    class alerta_kpi {
        <<tabla, SCRUM-699>>
        codigo, fecha, valor, meta, umbral_alerta
        creada_en, resuelta_en
        correo_enviado_en, correo_error
    }
    class alerta_kpi_lectura {
        <<tabla>>
        alerta_id, usuario, leida_en
    }
    class usuario {
        <<seguridad, SCRUM-701>>
        rol, activo, correo
    }

    ProcesoDiarioKpis --> AlertasKpi
    AlertasKpi --> MetasKpi
    AlertasKpi ..> SemaforoKpi
    AlertasKpi --> alerta_kpi
    AlertasKpi --> NotificadorAlertasKpi
    NotificadorAlertasKpi --> usuario : gerentes con correo
    NotificadorAlertasKpi --> JavaMailSender
    NotificadorAlertasKpi --> alerta_kpi : resultado del correo
    AlertasKpiController --> alerta_kpi
    AlertasKpiController --> alerta_kpi_lectura
    CampanaAlertasKpiComponent ..> AlertasKpiController : HTTP vía Gateway
```

## Diagramas de secuencia

### Cálculo diario y alerta (criterios 1, 2 y 4)

```mermaid
sequenceDiagram
    autonumber
    participant Proc as ProcesoDiarioKpis
    participant Al as AlertasKpi
    participant BD as alerta_kpi
    participant Not as NotificadorAlertasKpi
    participant SMTP as Servidor de correo

    Proc->>Proc: calcular y guardar las 7 fotografías
    Proc->>Al: evaluar(fecha, fotografías)
    loop cada KPI con meta
        Al->>Al: semáforo con la meta y el umbral
        alt rojo
            Al->>BD: INSERT ... ON CONFLICT DO NOTHING
            alt ya había una abierta
                BD-->>Al: sin fila, no se duplica
            else nueva
                BD-->>Al: alerta
            end
        else verde o amarillo
            Al->>BD: cerrar la alerta abierta
        else gris
            Al->>Al: sin cambios
        end
    end
    loop cada alerta nueva
        Al->>Not: notificar(alerta)
        Not->>Not: gerentes activos con correo
        Not->>SMTP: correo en copia oculta
        alt enviado
            Not->>BD: correo_enviado_en, destinatarios
        else falla o sin gerentes
            Not->>BD: correo_error
        end
    end
```

### Campana (criterio 3)

```mermaid
sequenceDiagram
    autonumber
    actor Ger as Gerente Comercial
    participant UI as Campana de alertas
    participant GW as API Gateway
    participant Ctrl as AlertasKpiController

    Ger->>UI: entra al CRM
    UI->>GW: GET /alertas-kpi/no-leidas
    GW->>Ctrl: con REPORTES_CONSULTAR
    Ctrl-->>UI: cantidad sin leer
    Ger->>UI: abre la campana
    UI->>GW: GET /alertas-kpi
    Ctrl-->>UI: alertas con KPI, valor, meta y lectura del usuario
    Ger->>UI: Marcar como leída
    UI->>GW: POST /alertas-kpi/{id}/leida
    Ctrl->>Ctrl: lectura del usuario, sin duplicar
    Ctrl-->>UI: 204
    UI->>GW: GET /alertas-kpi/no-leidas
```
