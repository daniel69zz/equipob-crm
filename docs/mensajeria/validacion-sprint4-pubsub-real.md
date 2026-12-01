# Validación del Sprint 4 en el Pub/Sub real del curso

Esta guía cubre SCRUM-643, SCRUM-652, SCRUM-712 y SCRUM-713. La configuración del curso usa Google Cloud
real para recibir RIO-CRM-07, publicar RIO-CRM-08 y conservar el respaldo de las calificaciones fallidas.
Los reintentos y el monitoreo operan sobre esos mismos eventos. No se inventan eventos adicionales para
representar una pantalla o un reintento: el docente correlaciona los mensajes reales con la bitácora del CRM.

## Recursos y permisos previos

Se necesita el ID real del proyecto y una cuenta de servicio con estos permisos:

- Consumo (`roles/pubsub.subscriber`) sobre una **suscripción propia del CRM** conectada al tópico de entrada.
- Publicación (`roles/pubsub.publisher`) sobre el tópico de respaldo de las calificaciones y el tópico de riesgo.
- Si la suscripción usa la política nativa de mensajes muertos, su agente de servicio de Pub/Sub también debe
  tener los permisos de publicación en el respaldo y consumo de la suscripción que exige Google Cloud.

El docente o administrador debe crear previamente la suscripción del CRM y el tópico de respaldo, con su
suscripción de inspección si se necesita conservar y consultar esos mensajes. El CRM no intenta crearlos.
La suscripción del CRM debe admitir `attributes.ruta = "cliente.calificacion.registrada"`, o la ruta acordada con
Ventas. La suscripción del docente debe existir antes de la prueba y su filtro debe admitir las rutas que revise.

**No usar `ucb-sis323-sub-b-sub` como consumidor del CRM.** Esa suscripción es la bandeja de revisión del docente.
El CRM confirma mensajes únicamente en su propia suscripción; las confirmaciones no consumen la copia de la
suscripción del docente. Un permiso para publicar no concede permiso para recibir ni crear recursos.

## Variables del despliegue

Completar el `.env` del servidor sin sobrescribir las contraseñas ni la configuración SMTP que ya tenga:

```dotenv
FIDELIZACION_SALIDA_PROYECTO=<ID real del proyecto del curso>
PUBSUB_PROYECTO=<ID real del proyecto de entrada; puede ser el mismo>
GCP_CREDENCIALES_ARCHIVO=<ruta absoluta al JSON fuera del repositorio>
CALIFICACIONES_PUBSUB_TOPICO=ucb-sis323-sub-b
CALIFICACIONES_PUBSUB_SUSCRIPCION=<suscripción propia concedida al CRM>
CALIFICACIONES_PUBSUB_RUTA=cliente.calificacion.registrada
CALIFICACIONES_PUBSUB_RESPALDO=<tópico real de mensajes muertos, distinto al de entrada>
PUBSUB_SUSCRIPCION_DOCENTE=ucb-sis323-sub-b-sub
RIESGO_SALIDA_PROYECTO=<ID real del proyecto de salida; puede ser el mismo>
RIESGO_SALIDA_TOPICO=ucb-sis323-sub-b
RIESGO_SALIDA_ENABLED=true
```

Los nombres son datos del entorno, no valores que pueda sustituir una clave SMTP. Las credenciales deben ser
legibles dentro de los contenedores y tener los permisos de entrada y salida anteriores.

Docker activa `pubsub,pubsub-curso` en Interacciones, elimina el emulador de ese cliente y monta el JSON como
Application Default Credentials. La ruta anterior `compra.calificada` sigue disponible en RabbitMQ y en el perfil
local `pubsub`; si Ventas utiliza esa ruta en el curso, configurar explícitamente `CALIFICACIONES_PUBSUB_RUTA`.
Un filtro ya existente debe coincidir con la ruta configurada; la aplicación no lo modifica.

Comportamiento conserva un publicador externo independiente para RIO-CRM-08 y no permite caer al publicador
interno si faltan sus datos. El emulador que siga apareciendo en Compose corresponde a otros intercambios
internos del CRM; no recibe los flujos del Sprint 4 definidos aquí.

## Evidencia de cada historia

### SCRUM-643: recepción real

1. Usar un cliente y una compra existentes del entorno. Ventas publica un JSON RIO-CRM-07 válido en el tópico
   real, con `ruta=cliente.calificacion.registrada` y un `idEvento` único. El JSON está en el contrato RIO-CRM-07.
2. Guardar `idEvento`, `messageId`, proyecto, tópico y fecha. El docente comprueba su copia del mensaje desde
   su suscripción, sin confirmarla; el CRM guarda la calificación y el estado `PROCESADO` en la bitácora.
3. Con un puntaje de 1 o 2, comprobar también el reclamo abierto. Repetir el mismo evento y comprobar que
   queda `DESCARTADO` sin otra calificación ni otro reclamo.

### SCRUM-652: publicación real

1. Preparar un cliente de prueba que entre a riesgo ALTO al recalcular. Una calificación baja por sí sola no
   implica esa transición. El cálculo deja una fila en `comportamiento.salida_riesgo_abandono`.
2. Esperar `PUBLICADO` y guardar el UUID y `id_mensaje`. El docente encuentra el mismo UUID en su suscripción
   del tópico `ucb-sis323-sub-b`, con `ruta=cliente.riesgo.alto`.
3. Recalcular mientras siga en ALTO: no se genera otro aviso. `PUBLICADO` acredita aceptación por Pub/Sub;
   no acredita que Ventas ya haya aplicado una promoción.

### SCRUM-712: fallos y recuperación sobre los flujos reales

1. En un entorno de prueba controlado, provocar un error transitorio del procesamiento de una calificación
   real, por ejemplo la indisponibilidad temporal de Perfil. La bitácora cuenta hasta 5 intentos del mismo UUID;
   el mensaje rechazado se publica en el tópico real de respaldo con el atributo `causa`.
2. Restaurar el servicio y reprocesar desde el panel. Comprobar una sola calificación, el usuario que lo pidió y
   el resultado. Un JSON o puntaje inválido va al respaldo de inmediato, sin reintentos.
3. Para RIO-CRM-08, comprobar la conservación del aviso y sus errores de publicación; al agotarse los intentos
   queda `MUERTO` en la base del CRM. Ese estado no es otro tópico de Pub/Sub. Corregir la causa y reprocesar:
   cuando se publique, el docente verá el mismo `idEvento` en el tópico real.

Si Pub/Sub no acepta un mensaje, ese intento fallido no puede aparecer como mensaje publicado en su
suscripción. Los fallos se acreditan con `ultimo_error` y la bitácora; la recuperación, con el UUID publicado.

### SCRUM-713: monitoreo y correlación

1. Abrir Integración → Monitoreo de la integración con un usuario con `EVENTOS_REPROCESAR`.
2. Comparar los UUID y estados del panel con los mensajes reales anteriores. Los recibidos cuentan entregas,
   incluidos los reintentos, mientras que los publicados acreditan aceptación por el broker.
3. Revisar un error, su detalle y su reproceso. La advertencia de más de 24 horas sin calificaciones usa las
   recepciones guardadas en la bitácora. El panel se valida en el CRM junto con la evidencia de Pub/Sub.

## Alcance de las pruebas automatizadas

`ConfiguracionPubSubCursoTest` comprueba el perfil real, el bloqueo del emulador, la ruta configurada y el rechazo
de la suscripción del docente y de la creación automática de recursos. `PubSubCalificacionesIntegracionTest`
comprueba con el emulador el transporte, los 5 intentos, el respaldo y que el ACK del CRM no confirma los
mensajes del docente. `DestinoRiesgoRealTest` impide la caída silenciosa al publicador interno. Las pruebas de
riesgo y monitoreo verifican la bandeja de salida y el reproceso con PostgreSQL.

Estas pruebas no acreditan conexión al proyecto del curso. Solo se puede declarar completada la validación
real cuando se ejecuten los casos anteriores con proyecto, recursos, credenciales y evidencia reales.
