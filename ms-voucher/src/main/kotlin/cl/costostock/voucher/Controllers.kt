package cl.costostock.voucher

import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/vouchers")
class VoucherController(
    private val vouchers: VoucherService,
    private val accounts: CurrentAccountResolver
) {
    @PostMapping
    fun create(
        @RequestHeader("Authorization", required = false) authorization: String?,
        @RequestHeader("X-Demo-Account", required = false) demoAccount: String?,
        @Valid @RequestBody request: CreateVoucherRequest
    ): ResponseEntity<PurchaseVoucherResponse> {
        val account = accounts.resolve(authorization, demoAccount)
        return ResponseEntity.status(HttpStatus.CREATED).body(vouchers.create(account.accountId, request))
    }

    @GetMapping("/mine")
    fun mine(
        @RequestHeader("Authorization", required = false) authorization: String?,
        @RequestHeader("X-Demo-Account", required = false) demoAccount: String?
    ): List<PurchaseVoucherResponse> {
        val account = accounts.resolve(authorization, demoAccount)
        return vouchers.listMine(account.accountId)
    }

    @GetMapping("/{voucherCode}")
    fun byCode(
        @RequestHeader("Authorization", required = false) authorization: String?,
        @RequestHeader("X-Demo-Account", required = false) demoAccount: String?,
        @PathVariable voucherCode: String
    ): PurchaseVoucherResponse {
        val account = accounts.resolve(authorization, demoAccount)
        return vouchers.findMine(account.accountId, voucherCode)
    }
}

@RestControllerAdvice
class VoucherExceptionHandler {
    @ExceptionHandler(VoucherApiException::class)
    fun handleVoucher(e: VoucherApiException): ResponseEntity<ErrorResponse> =
        ResponseEntity.status(e.status).body(ErrorResponse(e.message ?: "Error"))

    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun handleValidation(e: MethodArgumentNotValidException): ResponseEntity<ErrorResponse> {
        val message = e.bindingResult.fieldErrors.joinToString("; ") {
            "${it.field}: ${it.defaultMessage}"
        }
        return ResponseEntity.badRequest().body(ErrorResponse(message.ifBlank { "Solicitud no válida" }))
    }
}
