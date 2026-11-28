# ms-voucher: comprobantes de compra (Costo Stock)

Microservicio REST independiente para emitir, persistir y consultar comprobantes de compra. Usa Kotlin 1.9, Spring Boot 3.3, Spring Data JPA, Bean Validation y H2/PostgreSQL, siguiendo el stack del backend del equipo.

## Responsabilidad

- Generar `voucherCode` (`CS-` + 10 caracteres) y `transactionNumber` (`TX-yyyymmdd-` + 6 caracteres).
- Guardar una fotografía de los productos, local, dirección, horario, cantidad y precio unitario al momento de la compra.
- Calcular el total en el servidor; no se recibe ni confía en un total calculado por Android.
- Persistir comprador, cuenta propietaria, fecha y estado `PAGO SIMULADO`.
- Entregar los datos para que Android muestre el comprobante y dibuje el QR con `COSTOSTOCK|voucherCode|transactionNumber`.
- Listar los comprobantes de la cuenta actual y consultar uno por código, validando su propietario.

El servicio no procesa pagos reales ni descuenta inventario. El pago es simulado y el inventario sigue siendo responsabilidad del flujo actual de la aplicación/productos.

## Puertos del proyecto

| Servicio | Puerto |
|---|---:|
| Auth (`ms-auth`) | 8081 |
| Productos (`ms-productos`) | 8082 |
| Usuarios (`ms-usuarios`) | 8083 |
| Voucher | **8084** |

Voucher utiliza `8084` para no competir con `ms-productos`.

## Ejecutar en IntelliJ IDEA

1. Abre la carpeta `costostock-backend` (**File → Open…**) y espera la sincronización de Gradle, igual que con los demás microservicios.
2. Elige **ms-voucher** arriba a la derecha y presiona ▶. Esa configuración ya trae `SPRING_PROFILES_ACTIVE=dev`, que activa el modo demostración (`X-Demo-Account`) que usa la app mientras conserva el inicio de sesión local.
3. Debe aparecer `Started VoucherServiceApplicationKt` en la consola, en el puerto **8084**.

Alternativas:

- Con el ▶ verde junto a `fun main` en `Application.kt` o con `bootRun` desde la pestaña Gradle, **no** se aplica el perfil `dev` y el servicio exigirá un Bearer token. Para el modo demostración, define `SPRING_PROFILES_ACTIVE=dev` en esa configuración de ejecución.
- Desde terminal: `SPRING_PROFILES_ACTIVE=dev ./gradlew bootRun` (Linux/macOS) o, en PowerShell, `$env:SPRING_PROFILES_ACTIVE = "dev"; .\gradlew.bat bootRun`.

Requisitos: JDK 17 o superior. El servicio usa H2 con persistencia local en `./data/voucherdb`.

**Seguridad:** el perfil `dev` habilita `X-Demo-Account` solo para la demostración mientras la aplicación conserva el inicio de sesión local. Sin perfil `dev`, el encabezado de demostración está deshabilitado. En un despliegue real se debe enviar `Authorization: Bearer <accessToken>`; Voucher valida el token consultando Auth Service (`/api/auth/me`). Se debe usar HTTPS y PostgreSQL en producción.

## Endpoints

| Método | Ruta | Función |
|---|---|---|
| `POST` | `/api/vouchers` | Emite y guarda un voucher; responde `201 Created` |
| `GET` | `/api/vouchers/mine` | Lista los vouchers de la cuenta actual |
| `GET` | `/api/vouchers/{voucherCode}` | Recupera un voucher propio por código |

Los comprobantes emitidos no se modifican ni eliminan.

## Ejemplo de solicitud de desarrollo

```http
POST http://localhost:8084/api/vouchers
Content-Type: application/json
X-Demo-Account: cliente@costostock.cl
```

```json
{
  "buyerName": "Ana Compradora",
  "buyerEmail": "ana@correo.cl",
  "buyerPhone": "+56 9 1234 5678",
  "items": [
    {
      "title": "Pack Yogur Batido 12x120g",
      "storeName": "Supermercado Central Valparaíso",
      "address": "Av. Pedro Montt 1820",
      "pickupHours": "10:00 a 18:00",
      "quantity": 2,
      "unitPrice": 1990
    }
  ]
}
```

El backend devuelve `voucherCode`, `transactionNumber`, `accountId`, `items`, `purchaseDate`, `totalPaid`, `buyerName`, `buyerEmail`, `buyerPhone` y `paymentStatus`.

## Comunicación con Auth Service

Cuando la solicitud incluye `Authorization: Bearer <accessToken>`, Voucher consulta `GET ${AUTH_SERVICE_URL}/api/auth/me` y toma el `correo` devuelto por Auth Service como identificador de propietario. No confía en un correo proporcionado libremente como identidad.

Por defecto, `AUTH_SERVICE_URL=http://localhost:8081`. Si los servicios se ejecutan en máquinas o contenedores diferentes, configura una URL accesible desde el proceso Voucher.

## Datos locales y remotos

| Dato | Ubicación | Motivo |
|---|---|---|
| Voucher, número de transacción, comprador, ítems y total | Base de datos remota de Voucher | Persistencia y consulta entre sesiones/dispositivos |
| QR | Android lo genera localmente con ZXing | Es una representación derivada del código y transacción |
| Formato CLP y presentación visual | Android | Responsabilidad de interfaz |
| Carrito/stock de demostración | Aplicación actual | No se incorporó aquí inventario remoto |

## Configuración

| Variable | Valor predeterminado | Uso |
|---|---|---|
| `SERVER_PORT` | `8084` | Puerto HTTP |
| `SPRING_PROFILES_ACTIVE` | perfil seguro por defecto (sin demo) | Usa `dev` para habilitar cuenta demo |
| `DB_URL` | `jdbc:h2:file:./data/voucherdb` | URL de base de datos |
| `DB_USER` | `sa` | Usuario de base de datos |
| `DB_PASSWORD` | vacío | Contraseña de base de datos |
| `AUTH_SERVICE_URL` | `http://localhost:8081` | URL de Auth |
| `VOUCHER_TIMEZONE` | `America/Santiago` | Zona horaria de fecha de compra |

Para ejecutar pruebas automatizadas:

```bash
./gradlew test
```

Las pruebas utilizan una base H2 en memoria y activan la cuenta demo únicamente dentro de su contexto de prueba.
