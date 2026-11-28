package cl.costostock.auth

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertDoesNotThrow
import org.springframework.boot.DefaultApplicationArguments
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder

class ConfigTest {

    private val users = mockk<UserRepository>()
    private val encoder = BCryptPasswordEncoder(4)
    private val args = DefaultApplicationArguments()

    private fun seeder(email: String, password: String) = AdminSeeder(
        AuthProperties(tokenKey = "k", adminEmail = email, adminPassword = password),
        users,
        encoder
    )

    // ---------- AuthProperties ----------

    @Test
    fun `AuthProperties trae valores por defecto razonables`() {
        val p = AuthProperties(tokenKey = "k")
        assertEquals(15L, p.accessTtlMinutes)
        assertEquals(7L, p.refreshTtlDays)
        assertEquals("", p.adminEmail)
        assertEquals("", p.adminPassword)
    }

    // ---------- PasswordEncoder ----------

    @Test
    fun `passwordEncoder es BCrypt y no es reversible`() {
        val enc = SecurityBeans().passwordEncoder()
        val hash = enc.encode("clave12345")!!

        assertTrue(hash.startsWith("\$2"))
        assertNotEquals("clave12345", hash)
        assertTrue(enc.matches("clave12345", hash))
        assertTrue(!enc.matches("otra", hash))
        // sal aleatoria: el mismo texto da hashes distintos
        assertNotEquals(hash, enc.encode("clave12345"))
    }

    // ---------- AdminSeeder ----------

    @Test
    fun `sin correo de admin no hace nada`() {
        seeder("", "Admin12345").run(args)
        verify(exactly = 0) { users.save(any<UserEntity>()) }
        verify(exactly = 0) { users.findByCorreo(any()) }
    }

    @Test
    fun `sin clave de admin no hace nada`() {
        seeder("admin@mail.cl", "  ").run(args)
        verify(exactly = 0) { users.save(any<UserEntity>()) }
    }

    @Test
    fun `si el admin ya existe no lo duplica`() {
        every { users.findByCorreo("admin@mail.cl") } returns UserEntity(id = 1, correo = "admin@mail.cl")

        seeder("admin@mail.cl", "Admin12345").run(args)

        verify(exactly = 0) { users.save(any<UserEntity>()) }
    }

    @Test
    fun `crea el admin inicial con correo normalizado, clave hasheada y cuenta aprobada`() {
        every { users.findByCorreo("admin@mail.cl") } returns null
        val saved = slot<UserEntity>()
        every { users.save(capture(saved)) } answers { saved.captured }

        seeder("  ADMIN@Mail.cl ", "Admin12345").run(args)

        val admin = saved.captured
        assertEquals("admin@mail.cl", admin.correo)
        assertEquals(Role.ADMINISTRADOR, admin.role)
        assertEquals(AccountStatus.APROBADA, admin.status)
        assertNotEquals("Admin12345", admin.passwordHash)
        assertTrue(encoder.matches("Admin12345", admin.passwordHash))
    }

    // ---------- DevProfileWarning ----------

    @Test
    fun `el aviso de perfil dev no lanza errores`() {
        assertNotNull(DevProfileWarning())
        assertDoesNotThrow { DevProfileWarning().warn() }
    }
}
