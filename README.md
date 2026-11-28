# costostock-backend: microservicios de Costo Stock

Backend de la app **Costo Stock**. Cada carpeta `ms-*` es un microservicio independiente, hecho en Kotlin + Spring Boot 3. Cada uno tiene su propio puerto y su propia base de datos.

| Microservicio | Puerto | Qué hace | Quién puede usarlo |
|---|---|---|---|
| [`ms-auth`](ms-auth) | 8081 | Registro, login y **TOKEN**; perfil; aprobación de vendedores | Público (login/registro); con token (perfil); ADMINISTRADOR (solicitudes) |
| [`ms-productos`](ms-productos) | 8082 | **CRUD de productos** | Solo **VENDEDOR** o **ADMINISTRADOR** (CLIENTE → 403) |
| [`ms-usuarios`](ms-usuarios) | 8083 | **Direcciones y preferencias** de cada usuario | Cualquier cuenta con sesión; cada una solo ve y edita lo suyo |
| [`ms-voucher`](ms-voucher) | 8084 | **Comprobantes de compra** (voucher): emisión y consulta | Cuenta con sesión; cada una solo ve sus vouchers (cuenta demo solo con perfil `dev`) |

```text
costostock-backend/
├── settings.gradle.kts      ← junta los microservicios para abrirlos juntos en IntelliJ
├── .run/                    ← configuraciones de ejecución "ms-auth", "ms-productos", "ms-usuarios" y "ms-voucher"
├── ms-auth/                 ← login y registro (Vicente)
│   ├── build.gradle.kts
│   ├── requests.http
│   └── src/...
├── ms-productos/            ← CRUD de productos
│   ├── build.gradle.kts
│   ├── requests.http
│   └── src/...
├── ms-usuarios/             ← direcciones y preferencias de cada usuario
│   ├── build.gradle.kts
│   ├── requests.http
│   └── src/...
└── ms-voucher/              ← emisión y consulta de comprobantes de compra
    ├── build.gradle.kts
    ├── requests.http
    └── src/...
```

## Cómo funciona el token entre microservicios

```text
App ──login──► ms-auth (8081) ──► entrega accessToken (cifrado con AUTH_TOKEN_KEY)
 │
 └─ Authorization: Bearer <token> ──► ms-productos (8082)
                                        └─ lo descifra con la MISMA clave, lee el rol
                                           y deja entrar solo a VENDEDOR / ADMINISTRADOR
```

Todos los microservicios comparten la clave `AUTH_TOKEN_KEY`. En el perfil de desarrollo ya traen la misma, así que **no hay que configurar nada para probar en el PC**.

## Ejecutar en IntelliJ IDEA

1. **File → Open…** y elige **esta carpeta** (`costostock-backend`). Acepta "Trust Project".
2. Espera la sincronización de Gradle. Aparecen `ms-auth`, `ms-productos`, `ms-usuarios` y `ms-voucher` en la pestaña Gradle. La primera vez se descargan Gradle 8.10.2, las librerías y la JDK 17 si no la tienes.
3. **Gradle JVM:** en **Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JVM**, elige 17 o 21. Con 24 o 25, Gradle 8.10.2 no sincroniza.
4. **Ejecuta los microservicios:**
   - Elige **ms-auth** arriba a la derecha y presiona ▶. Luego elige **ms-productos** y presiona ▶, y lo mismo con **ms-voucher** (esa configuración ya trae `SPRING_PROFILES_ACTIVE=dev`). Cada uno abre su pestaña en la consola.
   - Si una configuración aparece con error, abre el `Application.kt` de ese microservicio y usa el ▶ verde junto a `fun main`.
   - Otra opción: en la pestaña Gradle, `ms-auth` → Tasks → application → **bootRun**, y lo mismo en `ms-productos` (con `ms-voucher` hay que definir además `SPRING_PROFILES_ACTIVE=dev`).
5. **Comprueba que arrancaron:** en la consola deben aparecer `Started AuthServiceApplicationKt` (puerto 8081), `Started ProductosApplicationKt` (puerto 8082) y `Started VoucherServiceApplicationKt` (puerto 8084).

Cada microservicio también se puede abrir solo (**File → Open…** → `ms-auth` o `ms-productos`).

## Probar

- **Pruebas automáticas:** en cada microservicio, clic derecho sobre `src/test` → **Run Tests**.
- **A mano:** abre el `requests.http` de cada microservicio y presiona ▶ en cada petición, en orden. Esto necesita el cliente HTTP de IntelliJ Ultimate, gratis con la licencia de estudiante; también puedes usar Postman.
  - `ms-productos/requests.http` recorre todo el flujo: el admin aprueba a un vendedor, el vendedor hace el CRUD, y un cliente intenta entrar y recibe **403**.
- **Desde el celular:** el PC y el celular deben estar en la misma WiFi.
  1. En el PC ejecuta `ipconfig` y copia la IPv4.
  2. En el navegador del celular abre `http://ESA-IP:8081/api/auth/me` y `http://ESA-IP:8082/api/productos`.
  3. Los dos deben responder `{"error":"Falta el token"}`.

  Si no cargan, permite Java en el Firewall de Windows (redes privadas). En WiFi de universidades o de invitados, usa el hotspot del celular.

Los datos se guardan en la carpeta `data/` de cada microservicio (base H2). Para empezar de cero, detén el servicio y borra esa carpeta.

## ms-voucher y el modo demostración

`ms-voucher` corre en el puerto **8084** (el 8082 es de `ms-productos`). Valida la sesión llamando a `GET /api/auth/me` de `ms-auth` (8081), así que `ms-auth` debe estar levantado cuando se usa un Bearer token.

Mientras la app Android conserve el inicio de sesión local, la cuenta se identifica con el encabezado `X-Demo-Account`, que solo se acepta con el perfil `dev`. La configuración **ms-voucher** de IntelliJ ya lo trae activado; sin ese perfil el servicio exige `Authorization: Bearer <accessToken>`. Más detalle en [`ms-voucher/README.md`](ms-voucher/README.md).

Desde el emulador de Android, la dirección es `http://10.0.2.2:8084/`. En un teléfono físico, cambia `10.0.2.2` por la IPv4 del computador y permite el puerto 8084 en el firewall.

## Agregar otro microservicio

1. Copia `ms-productos` con otro nombre (ej: `ms-ventas`) y cambia lo siguiente:
   - en `settings.gradle.kts` de la copia: `rootProject.name`;
   - en `application.yml`: el puerto (8085, 8086…), `spring.application.name` y el nombre del archivo de la base;
   - el paquete `cl.costostock.productos`.
2. Agrégalo en el `settings.gradle.kts` de esta carpeta: `includeBuild("ms-ventas")`.
3. `Security.kt` ya trae la lectura del token y el control de roles. Cambia `ROLES_PERMITIDOS` y las rutas en `WebConfig` según lo que necesite tu microservicio.
