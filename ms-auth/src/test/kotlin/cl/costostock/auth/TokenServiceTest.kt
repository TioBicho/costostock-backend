package cl.costostock.auth

import io.jsonwebtoken.Jwts
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.Date
import javax.crypto.spec.SecretKeySpec

/** Pruebas unitarias puras: no levantan Spring ni base de datos. */
class TokenServiceTest {

    private val keyBytes = ByteArray(32) { it.toByte() }
    private val keyB64: String = Base64.getEncoder().encodeToString(keyBytes)

    private fun service(key: String = keyB64, accessTtlMinutes: Long = 15) =
        TokenService(AuthProperties(tokenKey = key, accessTtlMinutes = accessTtlMinutes))

    private fun user(id: Long = 7, role: Role = Role.VENDEDOR, version: Int = 3) =
        UserEntity(id = id, correo = "ana@mail.cl", role = role, tokenVersion = version)

    // ---------- Validación de la clave ----------

    @Test
    fun `clave que no es Base64 lanza IllegalStateException`() {
        val e = assertThrows<IllegalStateException> { service(key = "esto no es base64!!") }
        assertTrue(e.message!!.contains("Base64"))
    }

    @Test
    fun `clave de largo distinto a 32 bytes lanza IllegalStateException`() {
        val corta = Base64.getEncoder().encodeToString(ByteArray(16))
        val larga = Base64.getEncoder().encodeToString(ByteArray(48))
        assertThrows<IllegalStateException> { service(key = corta) }
        assertThrows<IllegalStateException> { service(key = larga) }
    }

    @Test
    fun `clave valida de 32 bytes se acepta`() {
        assertNotNull(service())
    }

    // ---------- Access token ----------

    @Test
    fun `crear y parsear un access token devuelve los mismos datos`() {
        val svc = service()
        val before = Instant.now()

        val claims = svc.parseAccessToken(svc.createAccessToken(user()))

        assertNotNull(claims)
        assertEquals(7L, claims!!.userId)
        assertEquals("ana@mail.cl", claims.correo)
        assertEquals(Role.VENDEDOR, claims.role)
        assertEquals(3, claims.version)
        // expira aprox. en 15 minutos (el JWT guarda segundos, por eso la tolerancia)
        assertTrue(claims.expiresAt.isAfter(before.plus(14, ChronoUnit.MINUTES)))
        assertTrue(claims.expiresAt.isBefore(before.plus(16, ChronoUnit.MINUTES)))
    }

    @Test
    fun `el access token es un JWE de 5 partes`() {
        val token = service().createAccessToken(user())
        assertEquals(5, token.split(".").size)
    }

    @Test
    fun `el contenido del token no es legible sin la clave`() {
        val token = service().createAccessToken(user())
        assertTrue(!token.contains("ana@mail.cl"))
        val payloadDecoded = runCatching { String(Base64.getUrlDecoder().decode(token.split(".")[3])) }
            .getOrDefault("")
        assertTrue(!payloadDecoded.contains("ana@mail.cl"))
    }

    @Test
    fun `un token expirado devuelve null`() {
        val svc = service(accessTtlMinutes = -1) // ya nace vencido
        assertNull(svc.parseAccessToken(svc.createAccessToken(user())))
    }

    @Test
    fun `un token cifrado con otra clave devuelve null`() {
        val otraClave = Base64.getEncoder().encodeToString(ByteArray(32) { (it + 1).toByte() })
        val token = service(key = otraClave).createAccessToken(user())
        assertNull(service().parseAccessToken(token))
    }

    @Test
    fun `un token alterado devuelve null`() {
        val svc = service()
        val parts = svc.createAccessToken(user()).split(".").toMutableList()
        parts[3] = (if (parts[3].first() == 'A') "B" else "A") + parts[3].drop(1)
        assertNull(svc.parseAccessToken(parts.joinToString(".")))
    }

    @Test
    fun `basura o cadena vacia devuelve null`() {
        val svc = service()
        assertNull(svc.parseAccessToken(""))
        assertNull(svc.parseAccessToken("abc"))
        assertNull(svc.parseAccessToken("a.b.c.d.e"))
    }

    @Test
    fun `un token con emisor distinto devuelve null`() {
        val token = Jwts.builder()
            .issuer("otro-servicio")
            .subject("7")
            .claim("correo", "ana@mail.cl")
            .claim("role", "CLIENTE")
            .claim("ver", 0)
            .expiration(Date.from(Instant.now().plus(5, ChronoUnit.MINUTES)))
            .encryptWith(SecretKeySpec(keyBytes, "AES"), Jwts.ENC.A256GCM)
            .compact()

        assertNull(service().parseAccessToken(token))
    }

    @Test
    fun `un token con rol desconocido devuelve null`() {
        val token = Jwts.builder()
            .issuer("costostock-auth")
            .subject("7")
            .claim("correo", "ana@mail.cl")
            .claim("role", "SUPERUSUARIO")
            .claim("ver", 0)
            .expiration(Date.from(Instant.now().plus(5, ChronoUnit.MINUTES)))
            .encryptWith(SecretKeySpec(keyBytes, "AES"), Jwts.ENC.A256GCM)
            .compact()

        assertNull(service().parseAccessToken(token))
    }

    @Test
    fun `un token con subject no numerico devuelve null`() {
        val token = Jwts.builder()
            .issuer("costostock-auth")
            .subject("no-es-un-numero")
            .claim("correo", "ana@mail.cl")
            .claim("role", "CLIENTE")
            .claim("ver", 0)
            .expiration(Date.from(Instant.now().plus(5, ChronoUnit.MINUTES)))
            .encryptWith(SecretKeySpec(keyBytes, "AES"), Jwts.ENC.A256GCM)
            .compact()

        // toLong() lanza NumberFormatException (subclase de IllegalArgumentException) => null
        assertNull(service().parseAccessToken(token))
    }

    @Test
    fun `el tokenVersion viaja en el token`() {
        val svc = service()
        val v0 = svc.parseAccessToken(svc.createAccessToken(user(version = 0)))!!
        val v5 = svc.parseAccessToken(svc.createAccessToken(user(version = 5)))!!
        assertEquals(0, v0.version)
        assertEquals(5, v5.version)
    }

    // ---------- Refresh token ----------

    @Test
    fun `newRefreshToken genera 32 bytes en Base64 URL sin relleno`() {
        val token = service().newRefreshToken()
        assertTrue(Regex("^[A-Za-z0-9_-]{43}$").matches(token), "formato inesperado: $token")
    }

    @Test
    fun `newRefreshToken no repite valores`() {
        val svc = service()
        val generados = (1..200).map { svc.newRefreshToken() }.toSet()
        assertEquals(200, generados.size)
    }

    // ---------- Hash ----------

    @Test
    fun `hash entrega SHA-256 en hexadecimal (vector conocido)`() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            service().hash("abc")
        )
    }

    @Test
    fun `hash es deterministico, de 64 caracteres y distinto para entradas distintas`() {
        val svc = service()
        assertEquals(svc.hash("token"), svc.hash("token"))
        assertEquals(64, svc.hash("token").length)
        assertNotEquals(svc.hash("token-a"), svc.hash("token-b"))
    }
}
