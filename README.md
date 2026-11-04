# snkrlab-ms-reportes

Microservicio de reportes de ventas con estadísticas, historial y **exportación CSV asíncrona**. Recibe eventos de ventas desde Órdenes por RabbitMQ y usa una cola de trabajos para generar exportaciones sin bloquear el request inicial.

## Endpoints

| Método | Ruta | Función |
|---|---|---|
| GET | `/api/v1/reportes/resumen` | Resumen de ventas, filtros opcionales `desde`/`hasta` |
| GET | `/api/v1/reportes/ventas` | Listado de ventas, filtros opcionales `desde`/`hasta` |
| POST | `/api/v1/reportes/exportaciones?tipo=VENTAS` | Solicitar exportación; responde HTTP 202 |
| GET | `/api/v1/reportes/exportaciones/ultima` | Consultar última exportación del usuario |
| GET | `/api/v1/reportes/exportaciones/{id}` | Consultar estado |
| GET | `/api/v1/reportes/exportaciones/{id}/archivo` | Descargar CSV cuando esté listo |

Las exportaciones pueden filtrarse por fechas (`desde`, `hasta`). El archivo solo se ofrece cuando alcanza estado `LISTO`; mientras tanto, la ruta de descarga devuelve error de conflicto.

## Mensajería

- `reportes.ventas.queue`: recibe eventos de ventas para el historial.
- `reportes.exportaciones.queue`: procesa los pedidos de exportación en segundo plano (`ExportacionListener`).

Los datos y estados se persisten con MySQL; validar dependencias y configuración en `application.yaml` antes de ejecutar.

## Desarrollo y ejecución

Desde esta carpeta, con Java y el wrapper Maven:

```bash
./mvnw spring-boot:run
```

En Windows: `mvnw.cmd spring-boot:run`. Para el entorno integral, iniciar dependencias con `docker compose up -d --build` desde la raíz del proyecto. Ajustar las variables de entorno y servicios dependientes antes de ejecutar.

## Seguridad y configuración

Consultar `src/main/resources/application.yaml` o `application.properties` y la configuración de seguridad del servicio. No publicar contraseñas, secretos de correo, tokens ni valores de producción. Se deben verificar los permisos en el servidor y no solo en React.

## Contexto de documentación

Este microservicio se incorporó después de EV1 y no contaba con README en el ZIP original. Este documento se añade siguiendo el formato de los README existentes.
