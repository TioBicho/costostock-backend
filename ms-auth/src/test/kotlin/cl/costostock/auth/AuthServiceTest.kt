package cl.costostock.auth

import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.springframework.http.HttpStatus
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Optional

/**
 * Pruebas unitarias de AuthService: repositorios y TokenService van mockeados (MockK),
 * así que no se levanta Spring ni base de datos.
 */
class AuthServiceTest {

    private val users = mockk<UserRepository>()
    private val refreshTokens = mockk<RefreshTokenRepository>()
    private val tokens = mockk<TokenService>()
    private val encoder = BCryptPasswordEncoder(4) // costo mínimo: tests rápidos
    private val props = AuthProperties(tokenKey = "no-se-usa", accessTtlMinutes = 15, refreshTtlDays = 7)

    private val service = AuthService(users, refreshTokens, tokens, encoder, props)

    @BeforeEach
    fun setUp() {
        every { tokens.newRefreshToken() } returns "refresh-nuevo"
        every { tokens.hash(any()) } answers { "hash:" + firstArg<String>() }
        every { tokens.createAccessToken(any()) } returns "access-nuevo"
        every { refreshTokens.save(any<RefreshTokenEntity>()) } answers { firstArg<RefreshTokenEntity>() }
        every { refreshTokens.revokeAllForUser(any()) } just Runs
    }

    // ---------- Helpers ----------

    private fun user(
        id: Long = 1L,
        role: Role = Role.CLIENTE,
        status: AccountStatus = AccountStatus.APROBADA,
        password: String = "clave12345",
        version: Int = 0
    ) = UserEntity(
        id = id,
        correo = "u$id@mail.cl",
        passwordHash = encoder.encode(password),
        role = role,
        nombre = "Test",
        telefono = "",
        status = status,
        tokenVersion = version
    )

    private fun claimsOf(u: UserEntity, version: Int = u.tokenVersion) = AccessClaims(
        userId = u.id!!,
        correo = u.correo,
        role = u.role,
        version = version,
        expiresAt = Instant.now().plusSeconds(60)
    )

    private fun fichaDto(rut: String = " 76-123456 ") = SellerFichaDto(
        businessRut = rut, legalName = " Tienda SpA ", businessActivity = " Alimentos ",
        activityStartDate = " 2020-01-01 ", region = " Valparaíso ", commune = " Valparaíso ",
        street = " Calle 1 ", municipalPatentNumber = " P-1 ", sanitaryResolutionNumber = " R-1 "
    )

    private fun assertApi(expected: HttpStatus, block: () -> Unit): ApiException {
        val e = assertThrows<ApiException> { block() }
        assertEquals(expected, e.status)
        return e
    }

    private fun stubAuthenticated(u: UserEntity, token: String = "tok") {
        every { tokens.parseAccessToken(token) } returns claimsOf(u)
        every { users.findById(u.id!!) } returns Optional.of(u)
    }

    // =====================================================================
    @Nested
    inner class Register {

        private val saved = slot<UserEntity>()

        @BeforeEach
        fun stubs() {
            every { users.findByCorreo(any()) } returns null
            every { users.existsByFichaBusinessRut(any()) } returns false
            every { users.save(capture(saved)) } answers { saved.captured.also { it.id = 10L } }
        }

        @Test
        fun `cliente queda aprobado, con correo normalizado y clave hasheada`() {
            val res = service.register(
                RegisterRequest(correo = "  Ana@Mail.CL ", password = "clave12345", nombre = " Ana ", telefono = " 123 ")
            )

            assertEquals(10L, res.id)
            assertEquals("ana@mail.cl", res.correo)
            assertEquals("Ana", res.nombre)
            assertEquals("123", res.telefono)
            assertEquals(Role.CLIENTE, res.role)
            assertEquals(AccountStatus.APROBADA, res.status)

            val entity = saved.captured
            assertNull(entity.requestedAt)
            assertNull(entity.ficha)
            assertNotEquals("clave12345", entity.passwordHash)
            assertTrue(encoder.matches("clave12345", entity.passwordHash))
        }

        @Test
        fun `vendedor queda PENDIENTE con ficha recortada y fecha de solicitud`() {
            val res = service.register(
                RegisterRequest(
                    correo = "tienda@mail.cl", password = "clave12345", nombre = "Tienda",
                    role = Role.VENDEDOR, ficha = fichaDto()
                )
            )

            assertEquals(AccountStatus.PENDIENTE, res.status)
            assertEquals(Role.VENDEDOR, res.role)

            val entity = saved.captured
            assertNotNull(entity.requestedAt)
            val f = entity.ficha!!
            assertEquals("76-123456", f.businessRut)
            assertEquals("Tienda SpA", f.legalName)
            assertEquals("Alimentos", f.businessActivity)
            assertEquals("2020-01-01", f.activityStartDate)
            assertEquals("Valparaíso", f.region)
            assertEquals("Calle 1", f.street)
            assertEquals("P-1", f.municipalPatentNumber)
            assertEquals("R-1", f.sanitaryResolutionNumber)
        }

        @Test
        fun `no permite registrar un administrador (403) y no guarda nada`() {
            assertApi(HttpStatus.FORBIDDEN) {
                service.register(
                    RegisterRequest(correo = "a@b.cl", password = "clave12345", nombre = "X", role = Role.ADMINISTRADOR)
                )
            }
            verify(exactly = 0) { users.save(any<UserEntity>()) }
        }

        @Test
        fun `correo duplicado devuelve 409`() {
            every { users.findByCorreo("ana@mail.cl") } returns user()
            assertApi(HttpStatus.CONFLICT) {
                service.register(RegisterRequest(correo = "ANA@mail.cl", password = "clave12345", nombre = "Ana"))
            }
            verify(exactly = 0) { users.save(any<UserEntity>()) }
        }

        @Test
        fun `vendedor sin ficha devuelve 400`() {
            assertApi(HttpStatus.BAD_REQUEST) {
                service.register(
                    RegisterRequest(correo = "t@mail.cl", password = "clave12345", nombre = "T", role = Role.VENDEDOR)
                )
            }
            verify(exactly = 0) { users.save(any<UserEntity>()) }
        }

        @Test
        fun `RUT de negocio duplicado devuelve 409`() {
            every { users.existsByFichaBusinessRut("76-123456") } returns true
            assertApi(HttpStatus.CONFLICT) {
                service.register(
                    RegisterRequest(
                        correo = "t@mail.cl", password = "clave12345", nombre = "T",
                        role = Role.VENDEDOR, ficha = fichaDto()
                    )
                )
            }
            verify(exactly = 0) { users.save(any<UserEntity>()) }
        }
    }

    // =====================================================================
    @Nested
    inner class Login {

        @Test
        fun `credenciales correctas emiten tokens y guardan el refresh hasheado`() {
            val u = user()
            every { users.findByCorreo("u1@mail.cl") } returns u
            val refreshSaved = slot<RefreshTokenEntity>()
            every { refreshTokens.save(capture(refreshSaved)) } answers { refreshSaved.captured }

            val res = service.login(LoginRequest(correo = "  U1@Mail.cl ", password = "clave12345"))

            assertEquals("access-nuevo", res.accessToken)
            assertEquals("refresh-nuevo", res.refreshToken)
            assertEquals("Bearer", res.tokenType)
            assertEquals(15L * 60, res.expiresIn)
            assertEquals(u.correo, res.user.correo)

            // se guarda el HASH, nunca el token en claro
            assertEquals("hash:refresh-nuevo", refreshSaved.captured.tokenHash)
            assertEquals(1L, refreshSaved.captured.userId)
            assertFalse(refreshSaved.captured.revoked)
            val expected = Instant.now().plus(7, ChronoUnit.DAYS)
            assertTrue(refreshSaved.captured.expiresAt.isAfter(expected.minusSeconds(60)))
            assertTrue(refreshSaved.captured.expiresAt.isBefore(expected.plusSeconds(60)))
        }

        @Test
        fun `usuario inexistente devuelve 401`() {
            every { users.findByCorreo(any()) } returns null
            assertApi(HttpStatus.UNAUTHORIZED) { service.login(LoginRequest("nadie@mail.cl", "clave12345")) }
        }

        @Test
        fun `clave incorrecta devuelve 401 con el mismo mensaje que usuario inexistente`() {
            every { users.findByCorreo("u1@mail.cl") } returns user()
            every { users.findByCorreo("nadie@mail.cl") } returns null

            val claveMala = assertApi(HttpStatus.UNAUTHORIZED) { service.login(LoginRequest("u1@mail.cl", "mala")) }
            val sinUsuario = assertApi(HttpStatus.UNAUTHORIZED) { service.login(LoginRequest("nadie@mail.cl", "mala")) }

            // no filtra si el correo existe o no
            assertEquals(claveMala.message, sinUsuario.message)
        }

        @Test
        fun `cuenta PENDIENTE devuelve 403 y no emite tokens`() {
            every { users.findByCorreo("u1@mail.cl") } returns user(role = Role.VENDEDOR, status = AccountStatus.PENDIENTE)
            val e = assertApi(HttpStatus.FORBIDDEN) { service.login(LoginRequest("u1@mail.cl", "clave12345")) }
            assertTrue(e.message!!.contains("pendiente"))
            assertTrue(e.message!!.contains("vendedor"))
            verify(exactly = 0) { tokens.createAccessToken(any()) }
        }

        @Test
        fun `cuenta RECHAZADA devuelve 403 y no emite tokens`() {
            every { users.findByCorreo("u1@mail.cl") } returns user(role = Role.VENDEDOR, status = AccountStatus.RECHAZADA)
            val e = assertApi(HttpStatus.FORBIDDEN) { service.login(LoginRequest("u1@mail.cl", "clave12345")) }
            assertTrue(e.message!!.contains("rechazada"))
            verify(exactly = 0) { tokens.createAccessToken(any()) }
        }
    }

    // =====================================================================
    @Nested
    inner class Refresh {

        private fun stored(revoked: Boolean = false, expiresAt: Instant = Instant.now().plus(1, ChronoUnit.DAYS)) =
            RefreshTokenEntity(id = 1, tokenHash = "hash:rt", userId = 1L, expiresAt = expiresAt, revoked = revoked)

        @Test
        fun `token valido se rota: el viejo queda revocado y se emiten tokens nuevos`() {
            val s = stored()
            every { refreshTokens.findByTokenHash("hash:rt") } returns s
            every { users.findById(1L) } returns Optional.of(user())

            val res = service.refresh("rt")

            assertTrue(s.revoked)
            assertEquals("access-nuevo", res.accessToken)
            assertEquals("refresh-nuevo", res.refreshToken)
            verify { refreshTokens.save(s) }
        }

        @Test
        fun `token desconocido devuelve 401`() {
            every { refreshTokens.findByTokenHash(any()) } returns null
            assertApi(HttpStatus.UNAUTHORIZED) { service.refresh("rt") }
            verify(exactly = 0) { refreshTokens.revokeAllForUser(any()) }
        }

        @Test
        fun `token ya revocado devuelve 401 y cierra todas las sesiones del usuario`() {
            every { refreshTokens.findByTokenHash("hash:rt") } returns stored(revoked = true)

            val e = assertApi(HttpStatus.UNAUTHORIZED) { service.refresh("rt") }

            assertTrue(e.message!!.contains("reutilizado"))
            verify(exactly = 1) { refreshTokens.revokeAllForUser(1L) }
        }

        @Test
        fun `token expirado devuelve 401 sin revocar otras sesiones`() {
            every { refreshTokens.findByTokenHash("hash:rt") } returns
                stored(expiresAt = Instant.now().minusSeconds(60))

            val e = assertApi(HttpStatus.UNAUTHORIZED) { service.refresh("rt") }

            assertTrue(e.message!!.contains("expirado"))
            verify(exactly = 0) { refreshTokens.revokeAllForUser(any()) }
        }

        @Test
        fun `usuario eliminado devuelve 401`() {
            every { refreshTokens.findByTokenHash("hash:rt") } returns stored()
            every { users.findById(1L) } returns Optional.empty()
            assertApi(HttpStatus.UNAUTHORIZED) { service.refresh("rt") }
        }

        @Test
        fun `usuario que paso a RECHAZADA no puede renovar (403) y su token no se rota`() {
            val s = stored()
            every { refreshTokens.findByTokenHash("hash:rt") } returns s
            every { users.findById(1L) } returns Optional.of(user(status = AccountStatus.RECHAZADA))

            assertApi(HttpStatus.FORBIDDEN) { service.refresh("rt") }
            assertFalse(s.revoked)
        }
    }

    // =====================================================================
    @Nested
    inner class Logout {

        @Test
        fun `revoca el refresh token existente`() {
            val s = RefreshTokenEntity(id = 1, tokenHash = "hash:rt", userId = 1L)
            every { refreshTokens.findByTokenHash("hash:rt") } returns s

            service.logout("rt")

            assertTrue(s.revoked)
            verify { refreshTokens.save(s) }
        }

        @Test
        fun `token desconocido se ignora sin error`() {
            every { refreshTokens.findByTokenHash(any()) } returns null

            service.logout("rt")

            verify(exactly = 0) { refreshTokens.save(any<RefreshTokenEntity>()) }
        }
    }

    // =====================================================================
    @Nested
    inner class Me {

        @Test
        fun `sin header devuelve 401`() {
            val e = assertApi(HttpStatus.UNAUTHORIZED) { service.me(null) }
            assertTrue(e.message!!.contains("Falta"))
        }

        @Test
        fun `header sin prefijo Bearer devuelve 401`() {
            assertApi(HttpStatus.UNAUTHORIZED) { service.me("Basic abc") }
            assertApi(HttpStatus.UNAUTHORIZED) { service.me("tok") }
        }

        @Test
        fun `token invalido o expirado devuelve 401`() {
            every { tokens.parseAccessToken("tok") } returns null
            assertApi(HttpStatus.UNAUTHORIZED) { service.me("Bearer tok") }
        }

        @Test
        fun `usuario inexistente devuelve 401`() {
            val u = user()
            every { tokens.parseAccessToken("tok") } returns claimsOf(u)
            every { users.findById(1L) } returns Optional.empty()
            assertApi(HttpStatus.UNAUTHORIZED) { service.me("Bearer tok") }
        }

        @Test
        fun `tokenVersion distinto devuelve 401 (token revocado)`() {
            val u = user(version = 2)
            every { tokens.parseAccessToken("tok") } returns claimsOf(u, version = 1)
            every { users.findById(1L) } returns Optional.of(u)
            val e = assertApi(HttpStatus.UNAUTHORIZED) { service.me("Bearer tok") }
            assertTrue(e.message!!.contains("revocado"))
        }

        @Test
        fun `cuenta no aprobada devuelve 401`() {
            val u = user(status = AccountStatus.RECHAZADA)
            stubAuthenticated(u)
            assertApi(HttpStatus.UNAUTHORIZED) { service.me("Bearer tok") }
        }

        @Test
        fun `token valido devuelve el usuario`() {
            val u = user()
            stubAuthenticated(u)
            val res = service.me("Bearer tok")
            assertEquals(1L, res.id)
            assertEquals("u1@mail.cl", res.correo)
        }

        @Test
        fun `acepta espacios sobrantes despues de Bearer`() {
            val u = user()
            stubAuthenticated(u)
            assertEquals(1L, service.me("Bearer   tok  ").id)
        }
    }

    // =====================================================================
    @Nested
    inner class ChangePassword {

        @Test
        fun `clave actual incorrecta devuelve 401 y no cambia nada`() {
            val u = user()
            val hashAntes = u.passwordHash
            stubAuthenticated(u)

            assertApi(HttpStatus.UNAUTHORIZED) {
                service.changePassword("Bearer tok", ChangePasswordRequest("equivocada", "nuevaClave123"))
            }

            assertEquals(hashAntes, u.passwordHash)
            assertEquals(0, u.tokenVersion)
            verify(exactly = 0) { refreshTokens.revokeAllForUser(any()) }
        }

        @Test
        fun `cambio exitoso actualiza hash, sube tokenVersion, revoca sesiones y emite tokens nuevos`() {
            val u = user()
            stubAuthenticated(u)
            every { users.saveAndFlush(any<UserEntity>()) } answers { firstArg<UserEntity>() }

            val res = service.changePassword("Bearer tok", ChangePasswordRequest("clave12345", "nuevaClave123"))

            assertTrue(encoder.matches("nuevaClave123", u.passwordHash))
            assertFalse(encoder.matches("clave12345", u.passwordHash))
            assertEquals(1, u.tokenVersion)
            assertEquals("access-nuevo", res.accessToken)

            // primero se persiste el usuario y recién después se revocan las sesiones
            verifyOrder {
                users.saveAndFlush(u)
                refreshTokens.revokeAllForUser(1L)
            }
        }

        @Test
        fun `sin token devuelve 401`() {
            assertApi(HttpStatus.UNAUTHORIZED) {
                service.changePassword(null, ChangePasswordRequest("a", "nuevaClave123"))
            }
        }
    }

    // =====================================================================
    @Nested
    inner class Admin {

        private val admin = user(id = 99L, role = Role.ADMINISTRADOR)

        @Test
        fun `pendingRequests rechaza a un no administrador (403)`() {
            stubAuthenticated(user(role = Role.CLIENTE))
            assertApi(HttpStatus.FORBIDDEN) { service.pendingRequests("Bearer tok") }
        }

        @Test
        fun `pendingRequests lista las solicitudes pendientes`() {
            stubAuthenticated(admin)
            val pendiente = user(id = 5L, role = Role.VENDEDOR, status = AccountStatus.PENDIENTE)
            every { users.findByStatusOrderByRequestedAtDesc(AccountStatus.PENDIENTE) } returns listOf(pendiente)

            val res = service.pendingRequests("Bearer tok")

            assertEquals(1, res.size)
            assertEquals(5L, res[0].id)
            assertEquals(AccountStatus.PENDIENTE, res[0].status)
        }

        @Test
        fun `setStatus rechaza a un no administrador (403)`() {
            stubAuthenticated(user(role = Role.VENDEDOR))
            assertApi(HttpStatus.FORBIDDEN) { service.setStatus("Bearer tok", 5L, AccountStatus.APROBADA) }
        }

        @Test
        fun `setStatus no permite volver a PENDIENTE (400)`() {
            stubAuthenticated(admin)
            assertApi(HttpStatus.BAD_REQUEST) { service.setStatus("Bearer tok", 5L, AccountStatus.PENDIENTE) }
        }

        @Test
        fun `setStatus con usuario inexistente devuelve 404`() {
            stubAuthenticated(admin)
            every { users.findById(5L) } returns Optional.empty()
            assertApi(HttpStatus.NOT_FOUND) { service.setStatus("Bearer tok", 5L, AccountStatus.APROBADA) }
        }

        @Test
        fun `aprobar cambia el estado sin invalidar sesiones`() {
            stubAuthenticated(admin)
            val target = user(id = 5L, role = Role.VENDEDOR, status = AccountStatus.PENDIENTE)
            every { users.findById(5L) } returns Optional.of(target)
            every { users.save(any<UserEntity>()) } answers { firstArg<UserEntity>() }

            val res = service.setStatus("Bearer tok", 5L, AccountStatus.APROBADA)

            assertEquals(AccountStatus.APROBADA, res.status)
            assertEquals(0, target.tokenVersion)
            verify(exactly = 0) { refreshTokens.revokeAllForUser(any()) }
        }

        @Test
        fun `rechazar invalida tokens y revoca las sesiones del usuario`() {
            stubAuthenticated(admin)
            val target = user(id = 5L, role = Role.VENDEDOR, status = AccountStatus.APROBADA)
            every { users.findById(5L) } returns Optional.of(target)
            every { users.save(any<UserEntity>()) } answers { firstArg<UserEntity>() }

            val res = service.setStatus("Bearer tok", 5L, AccountStatus.RECHAZADA)

            assertEquals(AccountStatus.RECHAZADA, res.status)
            assertEquals(1, target.tokenVersion)
            verify(exactly = 1) { refreshTokens.revokeAllForUser(5L) }
        }
    }
}
