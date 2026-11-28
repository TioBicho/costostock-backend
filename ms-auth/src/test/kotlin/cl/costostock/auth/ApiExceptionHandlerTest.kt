package cl.costostock.auth

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.core.MethodParameter
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.validation.BeanPropertyBindingResult
import org.springframework.validation.FieldError
import org.springframework.web.bind.MethodArgumentNotValidException

class ApiExceptionHandlerTest {

    private val handler = ApiExceptionHandler()

    @Test
    fun `ApiException se traduce a su status y mensaje`() {
        val res = handler.handleApi(ApiException(HttpStatus.FORBIDDEN, "Requiere rol ADMINISTRADOR"))

        assertEquals(HttpStatus.FORBIDDEN, res.statusCode)
        assertEquals("Requiere rol ADMINISTRADOR", res.body!!.error)
    }

    @Test
    fun `errores de validacion devuelven 400 con todos los campos`() {
        val binding = BeanPropertyBindingResult(Any(), "req").apply {
            addError(FieldError("req", "correo", "debe ser una dirección de correo válida"))
            addError(FieldError("req", "password", "el tamaño debe estar entre 8 y 72"))
        }
        val param = MethodParameter(Any::class.java.getMethod("toString"), -1)

        val res = handler.handleValidation(MethodArgumentNotValidException(param, binding))

        assertEquals(HttpStatus.BAD_REQUEST, res.statusCode)
        assertEquals(
            "correo: debe ser una dirección de correo válida; password: el tamaño debe estar entre 8 y 72",
            res.body!!.error
        )
    }

    @Test
    fun `violacion de integridad devuelve 409`() {
        val res = handler.handleConflict(DataIntegrityViolationException("unique constraint"))

        assertEquals(HttpStatus.CONFLICT, res.statusCode)
        assertEquals("El correo o el RUT ya está registrado", res.body!!.error)
    }
}
