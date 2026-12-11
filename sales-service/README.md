# sales-service (Órdenes, boletas, despacho y contacto)

Puerto **8083** · Base de datos **`sales_db`** · Java 21 · Spring Boot 3.5.7

Gestiona compras, boletas, despacho y reportes de Tu Polera. Se accede solo a través del API Gateway
(`http://localhost:8080`).

> Las órdenes quedan en `PENDIENTE_PAGO`. No se acepta un resultado de pago desde el navegador y no se marca una orden
> como pagada: la integración de proveedor, checkout y webhook está pendiente de elegir un proveedor.

## Qué incluye

- Proyecto Spring Boot independiente (Maven Wrapper incluido) con conexión a `sales_db` y `ddl-auto=none`.
- Seguridad JWT igual que catalog-service: valida firma, expiración y emisor con `JWT_SECRET` y `JWT_ISSUER`
  (los mismos de auth-service); el claim `rol` se convierte en `ROLE_ADMINISTRADOR`, `ROLE_VENDEDOR` o `ROLE_CLIENTE`.
- Esquema (`schema.sql`): configuración, órdenes con snapshots, eventos y mensajes de contacto, con claves únicas,
  índices y restricciones CHECK. Las actualizaciones son aditivas y no eliminan datos.
- Cálculos reproducibles: precio final, neto/IVA (`Dinero`), distancia Haversine (`Geo`) y precio de despacho
  (`PrecioDespacho`).
- Configuración de despacho persistida en MySQL (reemplaza a `localStorage`) y cotización de despacho.

## Endpoints (por el Gateway)

| Método | Ruta | Acceso |
|---|---|---|
| GET | `/api/v1/despacho/configuracion` | Cualquier usuario autenticado |
| PUT | `/api/v1/despacho/configuracion` | Solo ADMINISTRADOR |
| POST | `/api/v1/despacho/cotizacion` | Cualquier usuario autenticado |
| POST | `/api/v1/boletas` | CLIENTE |
| GET | `/api/v1/boletas/mias` | CLIENTE, propio y paginado |
| GET | `/api/v1/boletas/{id}` | Dueño de la orden o ADMINISTRADOR |
| GET | `/api/v1/boletas` | Solo ADMINISTRADOR; búsqueda y estado |
| POST | `/api/v1/contacto/mensajes` | Público, hasta 5 mensajes por IP cada 10 minutos |

Sin token: 401. Rol insuficiente: 403. Datos inválidos: 400 con `detalles` (mismo formato de error que los demás servicios).

### Crear una orden

`POST /api/v1/boletas` recibe `claveIdempotencia`, `items` con `productoId`, `talla` y `cantidad`, y `destino` con
dirección y coordenadas. El usuario sale del `sub` del JWT y se valida con `auth-service`; catálogo provee el precio
vigente y el inventario se descuenta mediante la API interna idempotente. El backend guarda los snapshots y responde
`PENDIENTE_PAGO`. Repetir la misma clave y datos devuelve la misma boleta; reutilizarla con datos distintos devuelve 409.
No se aceptan precios, totales, usuario, estado o resultado de pago del navegador.

Errores de compra: 400 datos inválidos, 401 sesión vencida/usuario inactivo, 403 rol no permitido, 404 producto o talla
inexistente, 409 stock insuficiente/conflicto de idempotencia, 422 destino fuera de cobertura y 503 si un servicio
interno no permite confirmar la reserva. Ante respuesta incierta, reintentar con la misma clave.

El inventario queda descontado como reserva mientras se define pago/cancelación y política de expiración. No hay
`POST /boletas/{id}/pago` ni webhook todavía; no simules confirmaciones usando `resultadoPago`.

### Contacto

`POST /api/v1/contacto/mensajes` es público, valida nombre, apellido, correo, teléfono y mensaje, guarda el contenido
como texto y responde `202` con id, estado `RECIBIDO` y fecha UTC. El límite actual es local a cada instancia; para
despliegues con varias réplicas se debe mover a Gateway o a un almacenamiento compartido.

### Cotización: `POST /api/v1/despacho/cotizacion`

El frontend (Google Maps) envía la dirección legible y las coordenadas del punto elegido. **No se envía distancia ni
precio**: el backend los calcula.

```json
{ "direccion": "Av. Providencia 1234, Providencia, Santiago", "latitud": -33.4251, "longitud": -70.6167 }
```
```json
{ "direccion": "Av. Providencia 1234, Providencia, Santiago", "latitud": -33.4251, "longitud": -70.6167,
  "distanciaKm": 3.421, "tipoCalculo": "HAVERSINE_LINEA_RECTA", "precio": 3500,
  "origen": { "nombre": "Bodega de prueba Tu Polera", "direccion": "Calle Ficticia 1234, Santiago, Región Metropolitana",
              "latitud": -33.4372, "longitud": -70.6506, "esUbicacionPrueba": true } }
```

Validaciones: dirección no vacía (se normalizan los espacios), latitud y longitud obligatorias, números finitos (ni NaN ni
infinito), latitud entre -90 y 90, longitud entre -180 y 180 y dentro del rectángulo aproximado de Chile (el mismo del
frontend: latitud -56,5 a -17,4 y longitud -110 a -66; no es un polígono exacto del país). Fuera de eso: 400.

### Configuración: `PUT /api/v1/despacho/configuracion` (solo ADMINISTRADOR)

```json
{ "nombreBodega": "Bodega Central", "direccionBodega": "Av. Siempre Viva 742, Santiago",
  "latitudBodega": -33.45, "longitudBodega": -70.66, "precioBase": 3500, "costoPorKm": 200,
  "tarifaMinima": 3000, "tarifaMaxima": 18000, "esUbicacionPrueba": false }
```
`tarifaMinima` y `tarifaMaxima` son opcionales (si se omiten, no hay límite). La máxima no puede ser menor que la mínima y
la bodega debe estar dentro de Chile. Se registra el id del administrador que hizo el cambio.

Valores iniciales (bodega de prueba, ficticia): base $2.990, $150 por km, mínimo $2.990, máximo $15.000,
latitud -33,4372, longitud -70,6506, `esUbicacionPrueba = true`.

## Cómo se calcula (en español sencillo)

1. **Distancia (Haversine):** distancia geográfica en **línea recta** entre la bodega y el destino. **No es la distancia
   real por calles** (el recorrido en auto suele ser mayor). Es una aproximación para esta primera versión; no usa Google
   Routes ni servicios externos.
2. **Precio:** `precio = precioBase + costoPorKm × max(0, distanciaKm)`; luego se aplica la tarifa mínima y la máxima, y
   se redondea a la decena más cercana (el .5 sube). Es la misma fórmula de `despacho.js`; se usa `double` como
   JavaScript para obtener resultados idénticos. La distancia que se muestra va redondeada a 3 decimales, pero el
   precio se calcula con la distancia exacta.

| Distancia | Precio (configuración inicial) |
|---:|---:|
| 0 km | $2.990 |
| 10 km | $4.490 |
| 12,34 km | $4.840 |
| 25 km | $6.740 |
| 100 km | $15.000 |

3. **Dinero (CLP, enteros):** precio final = `Math.round(precio - precio × descuento / 100.0)`. Los precios ya incluyen
   IVA 19%: `neto = (200 × bruto + 119) / 238` e `iva = bruto - neto`. El IVA se calcula **solo sobre el subtotal de
   productos**; el despacho va aparte y `total = subtotal de productos + despacho`.

## Variables de entorno

Se usan `DB_USERNAME`, `DB_PASSWORD`, `JWT_SECRET`, `JWT_ISSUER`, `AUTH_SERVICE_URL`, `CATALOG_SERVICE_URL` e
`INTERNAL_API_KEY`. Esta última debe ser una clave aleatoria de al menos 32 caracteres e idéntica en `catalog-service`
y `sales-service`; agrégala a tu `.env` local. No compartas ni subas ese archivo.

Opcional: `SALES_DB_URL`. En desarrollo (perfil por defecto) se usa
`jdbc:mysql://localhost:3306/sales_db?...`; en producción es obligatoria. (No se modificó `.env.example` porque es un
archivo compartido.)

## Cómo ejecutar y probar (Windows, desde la carpeta `backend`)

```powershell
# Pruebas
.\scripts\run-service.ps1 sales-service test

# Ejecutar (MySQL levantado; el Gateway y auth-service para probar por el Gateway)
.\scripts\run-service.ps1 sales-service
```

| Grupo | Pruebas | Requiere |
|---|---:|---|
| `DineroTest` (precio final, neto/IVA; compara contra BigDecimal en 300.000 montos) | 16 | nada |
| `GeoTest` (Haversine contra valores del frontend, rangos, Chile) | 6 | nada |
| `PrecioDespachoTest` (valores obtenidos ejecutando `despacho.js`) | 19 | nada |
| `DespachoServiceTest` (cotización, configuración, validaciones) | 15 | nada |
| `DespachoWebTest` (401, 403, 200, 400) | 7 | nada |
| `EstadoDockerTest` (solo informa si hay Docker) | 1 | nada |
| **Subtotal sin Docker** | **64** | |
| `SalesDbIntegracionTest` (MySQL 8 real: esquema, configuración, restricciones) | 17 | **Docker Desktop en ejecución** |
| **Total con Docker** | **81** | |

Igual que en catalog-service: si Docker no está disponible, las 17 pruebas de integración **se omiten**. Al final se
imprime el recuadro `PRUEBAS DE INTEGRACION CON DOCKER` (ejecutadas, aprobadas y **OMITIDAS**) y queda en
`target\resumen-integracion-docker.txt`. Un `BUILD SUCCESS` con pruebas omitidas no valida el esquema real.

Comprobaciones manuales (con sales-service, auth-service y el Gateway levantados; usa el token de login de auth):

1. `GET http://localhost:8080/api/v1/despacho/configuracion` sin token → 401; con token → 200 (base 2990).
2. `POST /api/v1/despacho/cotizacion` con Providencia (-33.4251, -70.6167) → `precio` 3500, `distanciaKm` 3.421.
3. El mismo POST con Buenos Aires (-34.6037, -58.3816) → 400.
4. `PUT /api/v1/despacho/configuracion` con el token de CLIENTE → 403; con el de ADMINISTRADOR → 200.
5. En MySQL: `SHOW TABLES FROM sales_db;` → tablas de configuración, boletas, detalle, eventos y contacto.

## Decisiones de diseño

- La configuración vive en MySQL (una sola fila, `id = 1`); si faltara, se crea con los valores iniciales.
- Las fechas se guardan en UTC; los reportes (Etapa 2) las convertirán a `America/Santiago`.
- La boleta guardará una fotografía histórica del comprador, del destino (dirección, coordenadas, distancia y tipo de
  cálculo) y de la bodega usada, además de los productos (nombre, imagen, precios, talla), para no depender de que
  auth, catalog o Google Maps cambien después.
- El esquema impone combinaciones coherentes de estado e inventario y que `total = subtotal + despacho` y
  `neto + iva = subtotal`. Las órdenes existentes no se borran durante la migración.
