package cl.costostock.voucher

import jakarta.persistence.*
import java.time.Instant

@Embeddable
class VoucherLineItem(
    @Column(nullable = false) var title: String = "",
    @Column(nullable = false) var storeName: String = "",
    @Column(nullable = false) var address: String = "",
    @Column(nullable = false) var pickupHours: String = "",
    @Column(nullable = false) var quantity: Int = 1,
    @Column(nullable = false) var unitPrice: Int = 0
)

@Entity
@Table(
    name = "purchase_vouchers",
    indexes = [Index(name = "idx_voucher_account_id", columnList = "account_id")]
)
class PurchaseVoucherEntity(
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,

    @Column(name = "voucher_code", nullable = false, unique = true, length = 32)
    var voucherCode: String = "",

    @Column(name = "transaction_number", nullable = false, unique = true, length = 40)
    var transactionNumber: String = "",

    /** En la app original accountId corresponde al correo del comprador. */
    @Column(name = "account_id", nullable = false, length = 254)
    var accountId: String = "",

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
        name = "voucher_items",
        joinColumns = [JoinColumn(name = "voucher_id")]
    )
    @OrderColumn(name = "item_order")
    var items: MutableList<VoucherLineItem> = mutableListOf(),

    @Column(name = "purchase_date", nullable = false)
    var purchaseDate: String = "",

    @Column(name = "total_paid", nullable = false)
    var totalPaid: Long = 0L,

    @Column(name = "buyer_name", nullable = false)
    var buyerName: String = "",

    @Column(name = "buyer_email", nullable = false, length = 254)
    var buyerEmail: String = "",

    @Column(name = "buyer_phone", nullable = false)
    var buyerPhone: String = "",

    @Column(name = "payment_status", nullable = false)
    var paymentStatus: String = "PAGO SIMULADO",

    @Column(name = "created_at", nullable = false)
    var createdAt: Instant = Instant.now()
)
