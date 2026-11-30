# Diagramas de recálculo diario (SCRUM-764)

## Clases

```mermaid
classDiagram
  MetasKpiComponent --> RecalculoKpisComponent : solo administrador con permisos
  RecalculoKpisComponent --> RecalculoKpisController : GET límites / POST fecha
  SecurityConfig --> RecalculoKpisController : rol y permisos
  RecalculoKpisController --> RecalculoKpis : validar acceso
  RecalculoKpis --> Clock : fecha del negocio
  RecalculoKpis --> FotografiasKpi : bloquear y leer anteriores
  RecalculoKpis --> ProcesoDiarioKpis : calcularDia(fecha)
  ProcesoDiarioKpis --> CalculoKpis
  CalculoKpis --> FuentesKpis : mismos siete indicadores
  ProcesoDiarioKpis --> FotografiasKpi : guardar por fecha y código
  ProcesoDiarioKpis --> AlertasKpi : evaluar
  AlertasKpi --> NotificadorAlertasKpi : después del commit
  RecalculoKpis --> EventoAuditoria : KPIS_RECALCULADOS
  class RecalculoKpis {
    limites() Limites
    recalcular(fecha, usuario) Resultado
  }
```

## Secuencia

```mermaid
sequenceDiagram
  actor Admin as Administrador
  participant UI as Metas de KPIs
  participant API as Gateway y controlador
  participant R as RecalculoKpis
  participant P as ProcesoDiarioKpis
  participant DB as PostgreSQL
  participant A as AlertasKpi
  participant C as NotificadorAlertasKpi
  Admin->>UI: Abrir recálculo
  UI->>API: GET límites
  API->>API: Exigir rol y dos permisos
  API->>R: limites()
  R-->>UI: Desde hace 366 días hasta hoy, ayer sugerido
  Admin->>UI: Elegir día y recalcular
  UI->>API: POST con fecha
  API->>API: Exigir identidad, rol y permisos
  API->>R: recalcular(fecha, usuario)
  R->>R: Validar fecha del negocio antes de calcular
  alt Fecha inválida
    R-->>UI: 400 sin consultar fuentes
  else Fecha permitida
    R->>DB: BEGIN y bloqueo transaccional de la fecha
    R->>DB: Leer fotografías anteriores
    R->>P: calcularDia(fecha)
    P->>P: Consultar fuentes y calcular siete KPIs
    P->>DB: UPSERT por fecha y código
    P->>A: Reevaluar semáforos
    A->>DB: Abrir o cerrar alertas
    P-->>R: Fotografías nuevas
    R->>R: Comparar con anteriores
    R->>DB: Auditar usuario, día y KPIs cambiados
    alt Error de persistencia o auditoría
      R->>DB: ROLLBACK y liberar bloqueo
      R-->>UI: Error sin fotografías ni alertas nuevas
    else Correcto
      R->>DB: COMMIT y liberar bloqueo
      A->>C: Notificar nuevas alertas tras commit
      C->>DB: Registrar estado del correo en transacción propia
      R-->>UI: Fecha, total y códigos cambiados
      UI->>API: Actualizar tarjetas de semáforo
      UI-->>Admin: Mostrar resultado
    end
  end
```
