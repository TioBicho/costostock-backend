package cl.costostock.auth

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.Instant
import java.util.UUID

/**
 * Casos borde de integración. Usa EXACTAMENTE las mismas propiedades que AuthFlowTest
 * para que Spring reutilice el mismo contexto (y no se levante otro más).
 */
@SpringBootTest(
    properties = [
        "spring.datasource.url=jdbc:h2:mem:authtest;DB_CLOSE_DELAY=-1",
        "auth.admin-email=admin@test.cl",
        "auth.admin-password=Admin12345"
    ]
)
@AutoConfigureMockMvc
class AuthEdgeCasesTest(
    @Autowired private val mvc: MockMvc,
    @Autowired private val mapper: ObjectMapper,
    @Autowired private val refreshTokens: RefreshTokenRepository,
    @Autowired private val tokenService: TokenService
) {

    // ---------- Helpers ----------

    private fun send(method: HttpMethod, path: String, body: Any? = null, bearer: String? = null): ResultActions {
        val builder = request(method, path)
        if (body != null) builder.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(body))
        if (bearer != null) builder.header("Authorization", "Bearer $bearer")
        return mvc.perform(builder)
    }

    private fun json(result: ResultActions): JsonNode =
        mapper.readTree(result.andReturn().response.contentAsString)

    private fun uniqueEmail() = "e-${UUID.randomUUID().toString().take(8)}@mail.cl"

    private fun clientBody(correo: String, password: String = "clave12345") =
        mapOf("correo" to correo, "password" to password, "nombre" to "Test")

    private fun sellerBody(correo: String, rut: String) = mapOf(
        "correo" to correo, "password" to "clave12345", "nombre" to "Tienda", "role" to "VENDEDOR",
        "ficha" to mapOf(
            "businessRut" to rut, "legalName" to "Tienda SpA", "businessActivity" to "Alimentos",
            "activityStartDate" to "2020-01-01", "region" to "Valparaíso", "commune" to "Valparaíso",
            "street" to "Calle 1", "municipalPatentNumber" to "P-1", "sanitaryResolutionNumber" to "R-1"
        )
    )

    private fun uniqueRut() = "76-${UUID.randomUUID().toString().take(6)}"

    private fun register(body: Map<String, Any>) = send(HttpMethod.POST, "/api/auth/register", body)

    private fun login(correo: String, password: String = "clave12345") =
        send(HttpMethod.POST, "/api/auth/login", mapOf("correo" to correo, "password" to password))

    private fun registerAndLogin(correo: String = uniqueEmail()): JsonNode {
        register(clientBody(correo)).andExpect(status().isCreated)
        return json(login(correo).andExpect(status().isOk))
    }

    private fun adminAccess(): String =
        json(login("admin@test.cl", "Admin12345").andExpect(status().isOk))["accessToken"].asText()

    // ---------- Autenticación del header ----------

    @Test
    fun `me sin header Authorization devuelve 401`() {
        send(HttpMethod.GET, "/api/auth/me").andExpect(status().isUnauthorized)
    }

    @Test
    fun `me con esquema distinto de Bearer devuelve 401`() {
        mvc.perform(request(HttpMethod.GET, "/api/auth/me").header("Authorization", "Basic abc123"))
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `me con token basura devuelve 401`() {
        send(HttpMethod.GET, "/api/auth/me", bearer = "esto.no.es.un.token").andExpect(status().isUnauthorized)
    }

    // ---------- Validación de entrada ----------

    @Test
    fun `registro con correo invalido devuelve 400 y nombra el campo`() {
        val res = json(register(clientBody("no-es-correo")).andExpect(status().isBadRequest))
        assertTrue(res["error"].asText().contains("correo"))
    }

    @Test
    fun `registro con clave corta devuelve 400`() {
        val res = json(register(clientBody(uniqueEmail(), "corta")).andExpect(status().isBadRequest))
        assertTrue(res["error"].asText().contains("password"))
    }

    @Test
    fun `registro sin nombre devuelve 400`() {
        register(mapOf("correo" to uniqueEmail(), "password" to "clave12345", "nombre" to ""))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `registro de vendedor sin ficha devuelve 400`() {
        register(mapOf("correo" to uniqueEmail(), "password" to "clave12345", "nombre" to "T", "role" to "VENDEDOR"))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `registro de vendedor con ficha incompleta devuelve 400`() {
        val body = sellerBody(uniqueEmail(), uniqueRut()).toMutableMap()
        body["ficha"] = mapOf("businessRut" to uniqueRut()) // faltan 8 campos
        register(body).andExpect(status().isBadRequest)
    }

    @Test
    fun `login con campos vacios devuelve 400`() {
        send(HttpMethod.POST, "/api/auth/login", mapOf("correo" to "", "password" to ""))
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `refresh con token vacio devuelve 400`() {
        send(HttpMethod.POST, "/api/auth/refresh", mapOf("refreshToken" to "")).andExpect(status().isBadRequest)
    }

    // ---------- Registro ----------

    @Test
    fun `el correo no distingue mayusculas ni espacios`() {
        val correo = uniqueEmail()
        register(clientBody(correo.uppercase())).andExpect(status().isCreated)

        login(correo).andExpect(status().isOk)
        register(clientBody(correo)).andExpect(status().isConflict)
    }

    @Test
    fun `RUT de negocio duplicado devuelve 409`() {
        val rut = uniqueRut()
        register(sellerBody(uniqueEmail(), rut)).andExpect(status().isCreated)
        register(sellerBody(uniqueEmail(), rut)).andExpect(status().isConflict)
    }

    @Test
    fun `la respuesta de registro no expone la clave`() {
        val body = register(clientBody(uniqueEmail())).andExpect(status().isCreated)
            .andReturn().response.contentAsString
        assertTrue(!body.contains("clave12345"))
        assertTrue(!body.contains("passwordHash"))
    }

    // ---------- Login ----------

    @Test
    fun `usuario inexistente y clave incorrecta devuelven el mismo mensaje`() {
        val correo = uniqueEmail()
        register(clientBody(correo)).andExpect(status().isCreated)

        val claveMala = json(login(correo, "incorrecta123").andExpect(status().isUnauthorized))["error"].asText()
        val sinUsuario = json(login(uniqueEmail()).andExpect(status().isUnauthorized))["error"].asText()

        assertTrue(claveMala == sinUsuario)
    }

    @Test
    fun `vendedor rechazado no puede iniciar sesion`() {
        val correo = uniqueEmail()
        val id = json(register(sellerBody(correo, uniqueRut())).andExpect(status().isCreated))["id"].asLong()

        send(HttpMethod.PATCH, "/api/admin/users/$id/status", mapOf("status" to "RECHAZADA"), adminAccess())
            .andExpect(status().isOk)

        val res = json(login(correo).andExpect(status().isForbidden))
        assertTrue(res["error"].asText().contains("rechazada"))
    }

    // ---------- Refresh y logout ----------

    @Test
    fun `refresh con token inexistente devuelve 401`() {
        send(HttpMethod.POST, "/api/auth/refresh", mapOf("refreshToken" to "no-existe"))
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `refresh token expirado devuelve 401`() {
        val refresh = registerAndLogin()["refreshToken"].asText()

        val stored = refreshTokens.findByTokenHash(tokenService.hash(refresh))!!
        stored.expiresAt = Instant.now().minusSeconds(60)
        refreshTokens.save(stored)

        send(HttpMethod.POST, "/api/auth/refresh", mapOf("refreshToken" to refresh))
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `logout revoca el refresh token`() {
        val refresh = registerAndLogin()["refreshToken"].asText()

        send(HttpMethod.POST, "/api/auth/logout", mapOf("refreshToken" to refresh))
            .andExpect(status().isNoContent)
        send(HttpMethod.POST, "/api/auth/refresh", mapOf("refreshToken" to refresh))
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `logout con token desconocido responde 204 sin error`() {
        send(HttpMethod.POST, "/api/auth/logout", mapOf("refreshToken" to "desconocido"))
            .andExpect(status().isNoContent)
    }

    @Test
    fun `el refresh token se guarda hasheado, nunca en claro`() {
        val refresh = registerAndLogin()["refreshToken"].asText()

        assertTrue(refreshTokens.findByTokenHash(refresh) == null)
        assertTrue(refreshTokens.findByTokenHash(tokenService.hash(refresh)) != null)
    }

    // ---------- Cambio de contraseña ----------

    @Test
    fun `cambiar clave con la actual incorrecta devuelve 401`() {
        val access = registerAndLogin()["accessToken"].asText()
        send(
            HttpMethod.POST, "/api/auth/change-password",
            mapOf("currentPassword" to "equivocada", "newPassword" to "nuevaClave123"), access
        ).andExpect(status().isUnauthorized)
    }

    @Test
    fun `cambiar clave revoca los refresh tokens anteriores`() {
        val tokens = registerAndLogin()
        val access = tokens["accessToken"].asText()
        val oldRefresh = tokens["refreshToken"].asText()

        send(
            HttpMethod.POST, "/api/auth/change-password",
            mapOf("currentPassword" to "clave12345", "newPassword" to "nuevaClave123"), access
        ).andExpect(status().isOk)

        send(HttpMethod.POST, "/api/auth/refresh", mapOf("refreshToken" to oldRefresh))
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `cambiar clave con la nueva demasiado corta devuelve 400`() {
        val access = registerAndLogin()["accessToken"].asText()
        send(
            HttpMethod.POST, "/api/auth/change-password",
            mapOf("currentPassword" to "clave12345", "newPassword" to "corta"), access
        ).andExpect(status().isBadRequest)
    }

    // ---------- Administración ----------

    @Test
    fun `admin sin token no puede listar solicitudes`() {
        send(HttpMethod.GET, "/api/admin/requests").andExpect(status().isUnauthorized)
    }

    @Test
    fun `un cliente no puede cambiar estados`() {
        val access = registerAndLogin()["accessToken"].asText()
        send(HttpMethod.PATCH, "/api/admin/users/1/status", mapOf("status" to "APROBADA"), access)
            .andExpect(status().isForbidden)
    }

    @Test
    fun `admin no puede devolver una cuenta a PENDIENTE`() {
        val id = json(register(sellerBody(uniqueEmail(), uniqueRut())).andExpect(status().isCreated))["id"].asLong()
        send(HttpMethod.PATCH, "/api/admin/users/$id/status", mapOf("status" to "PENDIENTE"), adminAccess())
            .andExpect(status().isBadRequest)
    }

    @Test
    fun `admin cambiando estado de usuario inexistente recibe 404`() {
        send(HttpMethod.PATCH, "/api/admin/users/999999/status", mapOf("status" to "APROBADA"), adminAccess())
            .andExpect(status().isNotFound)
    }

    @Test
    fun `rechazar a un usuario activo invalida su token y su refresh`() {
        val tokens = registerAndLogin()
        val access = tokens["accessToken"].asText()
        val refresh = tokens["refreshToken"].asText()
        val id = json(send(HttpMethod.GET, "/api/auth/me", bearer = access).andExpect(status().isOk))["id"].asLong()

        send(HttpMethod.PATCH, "/api/admin/users/$id/status", mapOf("status" to "RECHAZADA"), adminAccess())
            .andExpect(status().isOk)

        send(HttpMethod.GET, "/api/auth/me", bearer = access).andExpect(status().isUnauthorized)
        send(HttpMethod.POST, "/api/auth/refresh", mapOf("refreshToken" to refresh))
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `una solicitud aprobada deja de aparecer como pendiente`() {
        val id = json(register(sellerBody(uniqueEmail(), uniqueRut())).andExpect(status().isCreated))["id"].asLong()
        val admin = adminAccess()

        val antes = json(send(HttpMethod.GET, "/api/admin/requests", bearer = admin).andExpect(status().isOk))
        assertTrue(antes.any { it["id"].asLong() == id })

        send(HttpMethod.PATCH, "/api/admin/users/$id/status", mapOf("status" to "APROBADA"), admin)
            .andExpect(status().isOk)

        val despues = json(send(HttpMethod.GET, "/api/admin/requests", bearer = admin).andExpect(status().isOk))
        assertTrue(despues.none { it["id"].asLong() == id })
    }
}
