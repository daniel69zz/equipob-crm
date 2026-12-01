# Publicación de clientes en riesgo de abandono (SCRUM-652)

El servicio de Comportamiento notifica a Marketplace y Ventas cada entrada de un
cliente a riesgo ALTO para que pueda ofrecerle una promoción de retención. Usa el
[contrato RIO-CRM-08](../contratos-eventos/RIO-CRM-08-cliente-riesgo-abandono.md),
Google Cloud Pub/Sub, tópico `ucb-sis323-sub-b` y atributo `ruta=cliente.riesgo.alto`.

## Cálculo y registro local (SCRUM-654, SCRUM-655)

Flyway aplica `V16__salida_riesgo_abandono.sql` al arrancar. No requiere cambios en
las migraciones anteriores ni una base compartida entre los dominios.

`CalculadoraRiesgoAbandono` usa la detección de entrada a ALTO de SCRUM-35 y registra
el aviso en la misma transacción del riesgo. No llama a Pub/Sub ni a otros servicios.
El aviso conserva el puntaje, los factores y los indicadores del cálculo, con UUID
y fecha estables. Un rollback revierte ambos registros.

Se registra en la ejecución nocturna (04:30 por defecto, `RIESGO_ABANDONO_CRON`) y
en el recálculo posterior a compras/anulaciones. Seguir en ALTO no crea otro aviso.
Salir de ALTO y volver a entrar permite uno nuevo, también si el cliente se quedó
sin compras vigentes entre ambos cálculos. No se envían avisos retroactivos de los
clientes que ya estaban en ALTO al aplicar la migración.

El bloqueo transaccional PostgreSQL `pg_advisory_xact_lock(652, 0)` serializa los
recálculos del riesgo entre instancias, antes de leer los datos; cubre también la
primera evaluación, cuando todavía no hay una fila para bloquear. Se libera con
el commit/rollback. Una ejecución general retrasa los recálculos individuales
hasta terminar, pero no incluye las llamadas remotas del publicador.

## Publicación y reintentos (SCRUM-656)

`PublicadorRiesgoPubSub` toma solamente filas confirmadas, una por transacción,
con `FOR UPDATE SKIP LOCKED`. Resuelve mediante las APIs de los otros servicios:

- Perfil: el identificador único de origen. No publica un perfil consolidado,
  inexistente, ambiguo o con una identidad diferente de la solicitada.
- Segmentación: el segmento actual o ausencia confirmada con `sinDatos=true`.
- Fidelización: el nivel actual (BRONCE, PLATA, ORO o nulo).

El contexto es el observado al preparar el primer envío (`contextualizadoEn`), no
un dato histórico del momento del cálculo. Una caída de un servicio o una respuesta
incompleta deja la salida en ERROR, nunca se disfraza de un cliente sin contexto.
Cuando logra resolverlo, guarda ese contexto y lo conserva en los reintentos.

Cada fallo incrementa `intentos`, guarda `ultimo_error` y programa `proximo_intento`
con espera exponencial de 5, 10, 20 y 40 segundos. Tras 5 intentos pasa a `MUERTO`
con el motivo (SCRUM-712), hasta que el administrador lo reprocesa. La
confirmación del broker guarda `id_mensaje`, `publicado_en` y estado PUBLICADO.
Una salida anterior sin publicar impide adelantar avisos del mismo cliente; las
de otros clientes pueden continuar.

La entrega es al menos una vez: si se pierde la confirmación en la base después
del envío, puede repetirse el UUID. El receptor debe deduplicar por `idEvento` y
considerar `fechaEmision` y `secuencia`. Un aviso retrasado no implica que el
cliente siga en ALTO: este contrato no emite recuperaciones.

## Consulta operativa (SCRUM-657)

`GET /api/comportamiento/eventos/salidas-riesgo`

Filtros opcionales: `estado=PENDIENTE|ERROR|PUBLICADO|MUERTO` (sin distinguir mayúsculas),
`clienteId=<número del CRM>`, `pagina=0`, `tamanio=20` (máximo 100). Orden: secuencia
descendente. Devuelve `content`, `pagina`, `tamanio`, `total`; cada fila contiene
secuencia, UUID, cliente, estado, intentos, fechas, ID de mensaje y último error.

Exige `EVENTOS_REPROCESAR`, igual que la bitácora de ingesta, tanto en el Gateway
como en el servicio. Sin identidad responde 401; sin permiso, 403. En los roles
actuales lo consulta el Administrador de CRM. El Gerente recibe el beneficio de
negocio mediante las promociones de Ventas; la bandeja es una consulta operativa.
No se expone una acción pública que permita enviar mensajes arbitrarios.

## Configuración y producción (SCRUM-658)

Sin perfil de salida se siguen registrando los avisos, pero no se envían. Activar
`SPRING_PROFILES_ACTIVE=salida-pubsub` conserva RabbitMQ como entrada; usar
`pubsub,salida-pubsub` para ambos sentidos por Pub/Sub.

Variables de salida:

- `RIESGO_SALIDA_ENABLED`: `true` en el perfil de salida; `false` la pausa sin perder avisos.
- `RIESGO_SALIDA_PROYECTO`: proyecto real del curso. Si está vacío y la salida está habilitada, el servicio
  rechaza el arranque para impedir un envío accidental al emulador. Solo las pruebas pueden habilitar
  explícitamente `RIESGO_SALIDA_PERMITIR_INTERNO=true`; Docker lo fija en `false`.
- `RIESGO_SALIDA_CREDENCIALES`: archivo JSON fuera del repo, o vacío para Application
  Default Credentials. La cuenta necesita `roles/pubsub.publisher` sobre el tópico.
- `RIESGO_SALIDA_TOPICO`: `ucb-sis323-sub-b`.
- `RIESGO_SALIDA_INTERVALO_MS`: 5000; `RIESGO_SALIDA_LOTE`: 20;
  `RIESGO_SALIDA_ESPERA_SEGUNDOS`: 10 (tiempo máximo por envío al broker).
- `SERVICIO_FIDELIZACION_URL`, `FIDELIZACION_TIEMPO_ESPERA`: dirección interna y espera
  HTTP (2 segundos); Perfil y Segmentación usan sus configuraciones existentes.

En Docker Compose, Comportamiento activa ambos perfiles y monta la misma clave
externa `gcp-pubsub` que Fidelización, en modo secreto. El proyecto de salida toma
`RIESGO_SALIDA_PROYECTO` o, si está vacío, `FIDELIZACION_SALIDA_PROYECTO`. El destino
externo tiene fábrica y credenciales propias: nunca hereda el canal del emulador
interno. No se necesita acceso a la suscripción del docente para publicar.

Para habilitarlo en el servidor: completar `.env` siguiendo `.env.example`,
garantizar permiso de publicación para la cuenta montada, construir el JAR y
actualizar Comportamiento con el procedimiento de [despliegue](../despliegue/docker.md).
Verificar salud y consultar la bandeja. No subir claves ni archivos `.env` al repo.

## Verificación (SCRUM-659)

Las pruebas se ejecutan con Docker disponible:

```sh
mvn -f backend/servicio-comportamiento/pom.xml -Dtest=SalidaRiesgoIntegracionTest,SalidaRiesgoPubSubIntegracionTest,ContextoClienteRiesgoTest test
mvn -f backend/api-gateway/pom.xml -Dtest=AccesoPorRolTest test
```

Las pruebas cubren entrada nocturna, permanencia y reentrada, rollback, primera
evaluación concurrente, contexto remoto incompleto/no disponible, estados y
permisos, espera de reintento, caída y recuperación del broker, timeout,
despachadores simultáneos, orden por cliente, aislamiento del destino externo y
reentrega con el mismo UUID tras un fallo de BD posterior a publicar. La prueba
con el emulador oficial verifica el JSON, atributos e ID de mensaje, y vuelve a
leer el mismo mensaje sin confirmar su recepción.

### Prueba en el tópico real del curso

Requiere las credenciales y el proyecto del curso; no se sustituye con la prueba
del emulador. Con un cliente de prueba conocido por Marketplace y Ventas:

1. Preparar compras para que esté en riesgo MEDIO y luego pase a ALTO en el cálculo
   nocturno. Confirmar una sola fila PENDIENTE con el UUID de la transición.
2. Activar la salida hacia el proyecto real. Esperar PUBLICADO y guardar el UUID,
   `id_mensaje`, fecha y resultado de la consulta como evidencia.
3. El docente inspecciona `ucb-sis323-sub-b-sub`, filtrando por
   `ruta=cliente.riesgo.alto` y el UUID. Leer sin confirmar recepción; no usar ack
   ni la opción de confirmación automática. El CRM no inicia consumidores para
   esa suscripción, ni la crea o modifica en producción.
4. Repetir el cálculo aún en ALTO: no aparece otra salida. Verificar una reentrada
   posterior con UUID distinto. Ante una caída, el riesgo queda calculado y la
   bandeja pasa a ERROR; al recuperar el broker, el mismo UUID queda PUBLICADO.

Sin credenciales de Google Cloud no se puede declarar realizada la prueba real.
La revisión por un par, el merge y adjuntar los [diagramas](publicacion-riesgo-abandono-diagramas.md)
a Jira siguen siendo pasos de cierre de la historia.
