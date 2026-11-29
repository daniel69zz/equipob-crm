# Contratos de eventos

Definición de los mensajes que intercambian el CRM y el módulo **Marketplace y Ventas** del ERP, su única integración. Los eventos RIO-CRM-01, 02, 03, 05 y 07 vienen de ese módulo; RIO-CRM-06 y 08 los publica el CRM. Los clientes, compras y anulaciones se identifican por su identificador en Marketplace y Ventas.

| Contrato | Tipo | Descripción |
|---|---|---|
| [RIO-CRM-01](RIO-CRM-01-datos-cliente.md) | Evento (RabbitMQ) | Datos del cliente |
| [RIO-CRM-02](RIO-CRM-02-compra-confirmada.md) | Evento (RabbitMQ) | Compra confirmada |
| [RIO-CRM-03](RIO-CRM-03-movimiento-puntos.md) | Evento (RabbitMQ) | Movimiento de puntos: acumulación, redención y reversa |
| [RIO-CRM-04](RIO-CRM-04-consulta-puntos.md) | Consulta síncrona (REST) | Saldo, nivel y caducidad de puntos de un cliente, para Marketplace y Ventas |
| [RIO-CRM-05](RIO-CRM-05-anulacion-compra.md) | Evento (RabbitMQ) | Anulación o devolución de compra |
| [RIO-CRM-07](RIO-CRM-07-calificacion-compra.md) | Evento (Pub/Sub o RabbitMQ) | Calificación post-compra (SCRUM-643) |

Cada contrato se documenta en su propio archivo con sus campos, tipos y un ejemplo en JSON.

Salida del CRM: [RIO-CRM-06 · Saldo y nivel de puntos actualizados](RIO-CRM-06-saldo-puntos-actualizado.md),
evento Google Cloud Pub/Sub hacia Marketplace y Ventas, con bandeja de salida transaccional (SCRUM-594).

[RIO-CRM-08 · Cliente en riesgo de abandono alto](RIO-CRM-08-cliente-riesgo-abandono.md): salida de
Comportamiento hacia Marketplace y Ventas por Pub/Sub, ruta `cliente.riesgo.alto`, con bandeja de salida y reintentos (SCRUM-652).
