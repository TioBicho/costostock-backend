package cl.costostock.auth

import jakarta.validation.Validation
import jakarta.validation.Validator
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/** Valida las anotaciones de Bean Validation de los DTOs, sin levantar Spring. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DtoValidationTest {

    private val factory = Validation.buildDefaultValidatorFactory()
    private val validator: Validator = factory.validator

    @AfterAll
    fun cerrar() = factory.close()

    private fun fichaValida() = SellerFichaDto(
        businessRut = "76-1", legalName = "Tienda SpA", businessActivity = "Alimentos",
        activityStartDate = "2020-01-01", region = "Valparaíso", commune = "Valparaíso",
        street = "Calle 1", municipalPatentNumber = "P-1", sanitaryResolutionNumber = "R-1"
    )

    private fun registro(
        correo: String = "ana@mail.cl",
        password: String = "clave12345",
        nombre: String = "Ana",
        ficha: SellerFichaDto? = null
    ) = RegisterRequest(correo = correo, password = password, nombre = nombre, ficha = ficha)

    /** Nombres de los campos con error (incluye rutas anidadas como "ficha.businessRut"). */
    private fun campos(obj: Any): Set<String> =
        validator.validate(obj).map { it.propertyPath.toString() }.toSet()

    // ---------- RegisterRequest ----------

    @Test
    fun `registro valido no tiene errores`() {
        assertTrue(campos(registro()).isEmpty())
    }

    @Test
    fun `correo con formato invalido falla`() {
        assertEquals(setOf("correo"), campos(registro(correo = "no-es-un-correo")))
    }

    @Test
    fun `correo en blanco falla`() {
        assertTrue("correo" in campos(registro(correo = "   ")))
    }

    @Test
    fun `password de 7 caracteres falla y de 8 pasa`() {
        assertEquals(setOf("password"), campos(registro(password = "1234567")))
        assertTrue(campos(registro(password = "12345678")).isEmpty())
    }

    @Test
    fun `password de 73 caracteres falla y de 72 pasa`() {
        assertEquals(setOf("password"), campos(registro(password = "a".repeat(73))))
        assertTrue(campos(registro(password = "a".repeat(72))).isEmpty())
    }

    @Test
    fun `nombre en blanco falla`() {
        assertEquals(setOf("nombre"), campos(registro(nombre = " ")))
    }

    @Test
    fun `ficha valida pasa`() {
        assertTrue(campos(registro(ficha = fichaValida())).isEmpty())
    }

    @Test
    fun `ficha con campos en blanco se valida en cascada`() {
        val ficha = fichaValida().copy(businessRut = "", street = " ")
        assertEquals(setOf("ficha.businessRut", "ficha.street"), campos(registro(ficha = ficha)))
    }

    @Test
    fun `ficha con todos los campos vacios reporta los 9 errores`() {
        val vacia = SellerFichaDto("", "", "", "", "", "", "", "", "")
        assertEquals(9, campos(registro(ficha = vacia)).size)
    }

    // ---------- Otros DTOs ----------

    @Test
    fun `login exige correo y password no vacios`() {
        assertTrue(campos(LoginRequest("a@b.cl", "x")).isEmpty())
        assertEquals(setOf("correo", "password"), campos(LoginRequest("", " ")))
    }

    @Test
    fun `refresh exige refreshToken no vacio`() {
        assertTrue(campos(RefreshRequest("abc")).isEmpty())
        assertEquals(setOf("refreshToken"), campos(RefreshRequest("")))
    }

    @Test
    fun `cambio de clave exige actual no vacia y nueva de 8 a 72`() {
        assertTrue(campos(ChangePasswordRequest("actual", "nuevaClave123")).isEmpty())
        assertEquals(setOf("currentPassword"), campos(ChangePasswordRequest("", "nuevaClave123")))
        assertEquals(setOf("newPassword"), campos(ChangePasswordRequest("actual", "corta")))
        assertEquals(setOf("newPassword"), campos(ChangePasswordRequest("actual", "a".repeat(73))))
    }

    // ---------- Mapeo entidad -> respuesta ----------

    @Test
    fun `toResponse copia los campos publicos y no expone la clave`() {
        val entity = UserEntity(
            id = 4, correo = "ana@mail.cl", passwordHash = "SECRETO", role = Role.VENDEDOR,
            nombre = "Ana", telefono = "123", status = AccountStatus.PENDIENTE
        )

        val res = entity.toResponse()

        assertEquals(UserResponse(4, "ana@mail.cl", "Ana", "123", Role.VENDEDOR, AccountStatus.PENDIENTE, null, null), res)
        assertTrue(!res.toString().contains("SECRETO"))
    }

    @Test
    fun `RegisterRequest usa CLIENTE y telefono vacio por defecto`() {
        val req = registro()
        assertEquals(Role.CLIENTE, req.role)
        assertEquals("", req.telefono)
    }
}
