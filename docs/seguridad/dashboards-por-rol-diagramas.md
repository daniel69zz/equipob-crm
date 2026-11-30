# Diagramas de los dashboards por rol (SCRUM-746)

Diagrama de clases y de secuencia de SCRUM-716. Las reglas están en [dashboards-por-rol.md](dashboards-por-rol.md).
Están escritos en Mermaid: GitHub los dibuja al abrir este archivo, y para adjuntarlos a la historia en Jira se
exportan como imagen.

## Diagrama de clases

```mermaid
classDiagram
    direction LR

    class permiso {
        <<tabla, SCRUM-742>>
        DASHBOARD_CLIENTES
        DASHBOARD_COMERCIAL
        DASHBOARD_FIDELIZACION
        DASHBOARD_ATENCION
    }
    class rol_permiso {
        <<tabla>>
        rol_id, permiso_id
    }
    class RolesComponent {
        <<Angular>>
        casillas de permisos por rol
    }
    class RolController {
        PUT admin/roles/id
    }
    class RolService {
        +actualizar(id, solicitud, actor) Rol
    }
    class AuditoriaService {
        ROL_ACTUALIZADO
        permisos antes y después
    }
    class JwtService {
        permisos del rol en el token
        +emitir(usuario) token
    }
    class SecurityConfig {
        <<API Gateway, SCRUM-743>>
        dashboard-tipo exige REPORTES_CONSULTAR y DASHBOARD_TIPO
        +dashboard(permisos) AuthorizationManager
    }
    class PermisoReportes {
        <<servicio-segmentacion>>
        vuelve a comprobar DASHBOARD_TIPO
    }
    class permisoGuard {
        <<Angular, SCRUM-744>>
        data.permisos requeridos
    }
    class LayoutComponent {
        <<Angular, SCRUM-744>>
        menú con enlace.permisos
    }

    rol_permiso --> permiso
    RolesComponent ..> RolController : HTTP
    RolController --> RolService
    RolService --> rol_permiso
    RolService --> AuditoriaService
    JwtService --> rol_permiso
    SecurityConfig ..> JwtService : autoridades del token
    SecurityConfig ..> PermisoReportes : reenvía X-Usuario-Permisos
    permisoGuard ..> JwtService : sesión
    LayoutComponent ..> JwtService : sesión
```

## Diagramas de secuencia

### El administrador cambia los dashboards de un rol (criterios 2 y 3)

```mermaid
sequenceDiagram
    autonumber
    actor Adm as Administrador de CRM
    participant UI as Roles
    participant GW as API Gateway
    participant Srv as RolService
    participant Aud as AuditoriaService

    Adm->>UI: desmarca DASHBOARD_ATENCION en el rol Gerente Comercial
    UI->>GW: PUT admin/roles/id con los permisos
    GW->>Srv: actualizar(rol, permisos, actor)
    Srv->>Srv: reemplazar los permisos del rol
    Srv->>Aud: ROL_ACTUALIZADO con permisos antes y después
    GW-->>UI: 200
    Note over UI: los gerentes ven el cambio al volver a iniciar sesión
```

### Un usuario sin el dashboard (criterio 1)

```mermaid
sequenceDiagram
    autonumber
    actor Ger as Gerente Comercial
    participant UI as CRM
    participant GW as API Gateway
    participant Seg as servicio-segmentacion

    Ger->>UI: inicia sesión
    UI->>UI: menú solo con los dashboards de sus permisos
    Ger->>UI: abre la URL del dashboard de atención
    UI-->>Ger: permisoGuard lo envía a Acceso denegado
    Ger->>GW: GET reportes/dashboard-atencion directo
    alt sin DASHBOARD_ATENCION
        GW-->>Ger: 403
    else con el permiso
        GW->>Seg: con X-Usuario-Permisos
        Seg->>Seg: PermisoReportes vuelve a comprobar
        Seg-->>Ger: 200 con el dashboard
    end
```
