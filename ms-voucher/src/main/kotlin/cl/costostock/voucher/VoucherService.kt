package cl.costostock.voucher

import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

class VoucherApiException(val status: HttpStatus, message: String) : RuntimeException(message)

@Service
class VoucherService(
    private val vouchers: PurchaseVoucherRepository,
    private val props: VoucherProperties
) {
    private val dateFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm", Locale("es", "CL"))
    private val transactionDateFormatter = DateTimeFormatter.ofPattern("yyyyMMdd", Locale.US)

    @Transactional
    fun create(accountId: String, request: CreateVoucherRequest): PurchaseVoucherResponse {
        val normalizedAccount = accountId.trim().lowercase()
        if (normalizedAccount.isBlank()) {
            throw VoucherApiException(HttpStatus.UNAUTHORIZED, "No se pudo identificar la cuenta")
        }

        val total = calculateTotal(request.items)
        val now = Instant.now()
        val localNow = now.atZone(ZoneId.of(props.timezone))
        val voucherCode = generateUniqueVoucherCode()
        val transactionNumber = generateUniqueTransactionNumber(localNow.format(transactionDateFormatter))

        val entity = PurchaseVoucherEntity(
            voucherCode = voucherCode,
            transactionNumber = transactionNumber,
            accountId = normalizedAccount,
            items = request.items.map {
                VoucherLineItem(
                    title = it.title.trim(),
                    storeName = it.storeName.trim(),
                    address = it.address.trim(),
                    pickupHours = it.pickupHours.trim(),
                    quantity = it.quantity,
                    unitPrice = it.unitPrice
                )
            }.toMutableList(),
            purchaseDate = localNow.format(dateFormatter),
            totalPaid = total,
            buyerName = request.buyerName.trim(),
            buyerEmail = request.buyerEmail.trim(),
            buyerPhone = request.buyerPhone.trim(),
            paymentStatus = "PAGO SIMULADO",
            createdAt = now
        )
        return vouchers.save(entity).toResponse()
    }

    @Transactional(readOnly = true)
    fun listMine(accountId: String): List<PurchaseVoucherResponse> =
        vouchers.findAllByAccountIdOrderByCreatedAtDesc(accountId.trim().lowercase())
            .map { it.toResponse() }

    @Transactional(readOnly = true)
    fun findMine(accountId: String, voucherCode: String): PurchaseVoucherResponse {
        val voucher = vouchers.findByVoucherCode(voucherCode)
            ?: throw VoucherApiException(HttpStatus.NOT_FOUND, "Voucher no encontrado")
        if (!voucher.accountId.equals(accountId.trim(), ignoreCase = true)) {
            // No revelar si existe un voucher perteneciente a otra cuenta.
            throw VoucherApiException(HttpStatus.NOT_FOUND, "Voucher no encontrado")
        }
        return voucher.toResponse()
    }

    private fun calculateTotal(items: List<VoucherLineItemRequest>): Long {
        return try {
            items.fold(0L) { subtotal, item ->
                Math.addExact(subtotal, Math.multiplyExact(item.quantity.toLong(), item.unitPrice.toLong()))
            }.also {
                if (it > Int.MAX_VALUE) {
                    throw VoucherApiException(HttpStatus.BAD_REQUEST, "El total de la compra supera el máximo permitido")
                }
            }
        } catch (e: ArithmeticException) {
            throw VoucherApiException(HttpStatus.BAD_REQUEST, "El total de la compra no es válido")
        }
    }

    private fun generateUniqueVoucherCode(): String {
        repeat(10) {
            val candidate = "CS-${randomToken(10)}"
            if (!vouchers.existsByVoucherCode(candidate)) return candidate
        }
        throw VoucherApiException(HttpStatus.INTERNAL_SERVER_ERROR, "No se pudo generar un código de voucher")
    }

    private fun generateUniqueTransactionNumber(dayStamp: String): String {
        repeat(10) {
            val candidate = "TX-$dayStamp-${randomToken(6)}"
            if (!vouchers.existsByTransactionNumber(candidate)) return candidate
        }
        throw VoucherApiException(HttpStatus.INTERNAL_SERVER_ERROR, "No se pudo generar el número de transacción")
    }

    private fun randomToken(length: Int): String = UUID.randomUUID()
        .toString()
        .replace("-", "")
        .take(length)
        .uppercase(Locale.ROOT)
}
