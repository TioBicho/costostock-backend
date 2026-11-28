package cl.costostock.voucher

import jakarta.validation.Valid
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.Size

data class VoucherLineItemRequest(
    @field:NotBlank val title: String,
    @field:NotBlank val storeName: String,
    @field:NotBlank val address: String,
    @field:NotBlank val pickupHours: String,
    @field:Min(1) val quantity: Int,
    @field:Min(0) val unitPrice: Int
)

data class CreateVoucherRequest(
    @field:NotBlank val buyerName: String,
    @field:Email @field:NotBlank val buyerEmail: String,
    @field:NotBlank val buyerPhone: String,
    @field:NotEmpty @field:Size(max = 100) @field:Valid
    val items: List<VoucherLineItemRequest>
)

data class VoucherLineItemResponse(
    val title: String,
    val storeName: String,
    val address: String,
    val pickupHours: String,
    val quantity: Int,
    val unitPrice: Int
)

data class PurchaseVoucherResponse(
    val voucherCode: String,
    val transactionNumber: String,
    val accountId: String,
    val items: List<VoucherLineItemResponse>,
    val purchaseDate: String,
    val totalPaid: Long,
    val buyerName: String,
    val buyerEmail: String,
    val buyerPhone: String,
    val paymentStatus: String
)

data class ErrorResponse(val error: String)

fun PurchaseVoucherEntity.toResponse() = PurchaseVoucherResponse(
    voucherCode = voucherCode,
    transactionNumber = transactionNumber,
    accountId = accountId,
    items = items.map {
        VoucherLineItemResponse(
            title = it.title,
            storeName = it.storeName,
            address = it.address,
            pickupHours = it.pickupHours,
            quantity = it.quantity,
            unitPrice = it.unitPrice
        )
    },
    purchaseDate = purchaseDate,
    totalPaid = totalPaid,
    buyerName = buyerName,
    buyerEmail = buyerEmail,
    buyerPhone = buyerPhone,
    paymentStatus = paymentStatus
)
