# Diagramas: resumen de KPIs en el inicio (SCRUM-760)

## Clases

```mermaid
classDiagram
  InicioComponent --> AuthService : REPORTES_CONSULTAR
  InicioComponent --> ResumenKpisComponent : muestra si tiene permiso
  ResumenKpisComponent --> MetasKpiService : semaforos()
  ResumenKpisComponent --> TarjetaKpiComponent : siete indicadores
  ResumenKpisComponent --> ClientesKpiComponent : enlace con código y periodo
  MetasKpiService --> KpisController : GET /reportes/kpis
  KpisController --> SemaforoKpi : metas y último valor
```

## Secuencia

```mermaid
sequenceDiagram
  actor Usuario
  participant Inicio
  participant Resumen
  participant API as API de KPIs
  participant Detalle as Clientes del KPI
  Usuario->>Inicio: Abrir inicio
  alt Tiene REPORTES_CONSULTAR
    Inicio->>Resumen: Crear componente
    Resumen->>API: GET /api/segmentacion/reportes/kpis
    alt Respuesta correcta
      API-->>Resumen: Periodo y siete KPIs con semáforo
      Resumen-->>Usuario: Tarjetas con valor y color
      Usuario->>Detalle: Activar tarjeta roja (código, desde, hasta)
    else Error
      Resumen-->>Usuario: Aviso y botón de reintento
      Usuario->>Resumen: Reintentar
      Resumen->>API: GET /api/segmentacion/reportes/kpis
    end
  else Sin permiso
    Inicio-->>Usuario: Módulos autorizados sin resumen de KPIs
  end
```
