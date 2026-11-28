package cl.costostock.voucher

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientResponseException
import org.springframework.web.client.ResourceAccessException

@ConfigurationProperties("voucher")
data class VoucherProperties(
    val authBaseUrl: String = "http://localhost:8081",
    val allowDemoAccount: Boolean = false,
    val timezone: String = "America/Santiago"
)

data class AuthenticatedAccount(val accountId: String)

@JsonIgnoreProperties(ignoreUnknown = true)
data class AuthUserResponse(val id: Long, val correo: String)

interface CurrentAccountResolver {
    fun resolve(authorization: String?, demoAccount: String?): AuthenticatedAccount
}

@Component
class AuthServiceAccountResolver(private val props: VoucherProperties) : CurrentAccountResolver {
    private val authClient = RestClient.builder()
        .baseUrl(props.authBaseUrl.trimEnd('/'))
        .build()

    override fun resolve(authorization: String?, demoAccount: String?): AuthenticatedAccount {
        val bearer = authorization?.takeIf { it.startsWith("Bearer ") }
        if (bearer != null) {
            return try {
                val user = authClient.get()
                    .uri("/api/auth/me")
                    .header("Authorization", bearer)
                    .retrieve()
                    .body(AuthUserResponse::class.java)
                    ?: throw VoucherApiException(HttpStatus.UNAUTHORIZED, "No se pudo validar la sesión")
                AuthenticatedAccount(user.correo.trim().lowercase())
            } catch (e: RestClientResponseException) {
                throw VoucherApiException(HttpStatus.UNAUTHORIZED, "Sesión inválida o expirada")
            } catch (e: ResourceAccessException) {
                throw VoucherApiException(HttpStatus.SERVICE_UNAVAILABLE, "Auth Service no está disponible")
            }
        }

        val account = demoAccount?.trim()?.lowercase().orEmpty()
        if (props.allowDemoAccount && account.isNotBlank()) {
            return AuthenticatedAccount(account)
        }
        throw VoucherApiException(HttpStatus.UNAUTHORIZED, "Debes iniciar sesión para acceder a tus vouchers")
    }
}
