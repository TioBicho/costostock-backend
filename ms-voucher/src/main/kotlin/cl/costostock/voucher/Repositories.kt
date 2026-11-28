package cl.costostock.voucher

import org.springframework.data.jpa.repository.JpaRepository

interface PurchaseVoucherRepository : JpaRepository<PurchaseVoucherEntity, Long> {
    fun findByVoucherCode(voucherCode: String): PurchaseVoucherEntity?
    fun findAllByAccountIdOrderByCreatedAtDesc(accountId: String): List<PurchaseVoucherEntity>
    fun existsByVoucherCode(voucherCode: String): Boolean
    fun existsByTransactionNumber(transactionNumber: String): Boolean
}
