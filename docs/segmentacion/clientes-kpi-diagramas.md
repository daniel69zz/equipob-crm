# Diagramas del detalle de clientes por KPI (SCRUM-737)

Diagrama de clases y de secuencia de SCRUM-714. Las reglas están en [clientes-kpi.md](clientes-kpi.md). Están
escritos en Mermaid: GitHub los dibuja al abrir este archivo, y para adjuntarlos a la historia en Jira se exportan
como imagen.

## Diagrama de clases

```mermaid
classDiagram
    direction LR

    class TarjetasDeKpi {
        <<Angular: indicadores clave y dashboards>>
        Ver clientes con el periodo
    }
    class ClientesKpiComponent {
        <<Angular, SCRUM-734 y 735>>
        filtros en la URL
        +aplicar()
        +irA(pagina)
    }
    class ClientesKpiService {
        <<Angular>>
        +consultar(codigo, filtro, tamanio)
    }
    class ClientesKpiController {
        <<servicio-segmentacion, SCRUM-733>>
        GET /reportes/kpis/codigo/clientes
    }
    class ClientesKpi {
        +consultar(codigo, desde, hasta, segmento, pagina, tamanio) Detalle
    }
    class FuenteClientesKpi {
        +clientes(codigo, desde, hasta) Optional
    }
    class PerfilesClientes {
        +buscar(ids) NombresClientes
    }
    class segmento_cliente {
        <<tabla>>
        cliente_id, segmento
    }
    class ComportamientoClientesKpi {
        <<servicio-comportamiento>>
        K1 K2 K3 K4
    }
    class FidelizacionClientesKpi {
        <<servicio-fidelizacion>>
        K5
    }
    class InteraccionesClientesKpi {
        <<servicio-interacciones>>
        K6 K7
    }

    TarjetasDeKpi ..> ClientesKpiComponent : routerLink
    ClientesKpiComponent --> ClientesKpiService
    ClientesKpiService ..> ClientesKpiController : HTTP vía Gateway
    ClientesKpiController --> ClientesKpi
    ClientesKpi --> FuenteClientesKpi
    ClientesKpi --> PerfilesClientes
    ClientesKpi --> segmento_cliente
    FuenteClientesKpi ..> ComportamientoClientesKpi : HTTP interno
    FuenteClientesKpi ..> FidelizacionClientesKpi : HTTP interno
    FuenteClientesKpi ..> InteraccionesClientesKpi : HTTP interno
```

En cada servicio de origen la clase es un controlador de reportes; en el diagrama llevan otro nombre para
distinguirlas.

## Diagrama de secuencia

```mermaid
sequenceDiagram
    autonumber
    actor Ger as Gerente Comercial
    participant UI as Detalle de clientes
    participant GW as API Gateway
    participant Seg as servicio-segmentacion
    participant Src as Servicio del KPI
    participant Per as servicio-perfil

    Ger->>UI: Ver clientes en la tarjeta K3
    UI->>GW: GET /reportes/kpis/K3/clientes?desde&hasta
    alt sin REPORTES_CONSULTAR
        GW-->>UI: 403
    else con permiso
        GW->>Seg: con la identidad
        Seg->>Src: clientes del numerador en la ventana
        Src-->>Seg: clienteId y valor, del mayor al menor
        Seg->>Seg: segmento de cada cliente y filtro
        Seg->>Seg: página pedida
        Seg->>Per: nombres de la página
        Per-->>Seg: nombres
        Seg-->>UI: total, página y segmentos
        alt total 0
            UI-->>Ger: Sin clientes en este periodo
        else con clientes
            UI-->>Ger: tabla con enlace a la ficha
        end
    end
    Ger->>UI: cambia el segmento o el periodo
    UI->>UI: actualiza la URL y vuelve a consultar
```
