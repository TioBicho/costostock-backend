package cl.costostock.voucher

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.ResultActions
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@SpringBootTest(
    properties = [
        "spring.datasource.url=jdbc:h2:mem:vouchertest;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "voucher.allow-demo-account=true"
    ]
)
@AutoConfigureMockMvc
class VoucherFlowTest @Autowired constructor(
    private val mvc: MockMvc,
    private val mapper: ObjectMapper,
    private val vouchers: PurchaseVoucherRepository
) {
    private val buyer = "cliente@costostock.cl"

    @BeforeEach
    fun cleanDatabase() {
        vouchers.deleteAll()
    }

    private fun payload(
        buyerEmail: String = buyer,
        quantity: Int = 2,
        unitPrice: Int = 1990
    ) = mapOf(
        "buyerName" to "Ana Compradora",
        "buyerEmail" to buyerEmail,
        "buyerPhone" to "+56 9 1234 5678",
        "items" to listOf(
            mapOf(
                "title" to "Pack Yogur Batido 12x120g",
                "storeName" to "Supermercado Central Valparaíso",
                "address" to "Av. Pedro Montt 1820",
                "pickupHours" to "10:00 a 18:00",
                "quantity" to quantity,
                "unitPrice" to unitPrice
            )
        )
    )

    private fun sendCreate(account: String = buyer, body: Any = payload()): ResultActions =
        mvc.perform(
            post("/api/vouchers")
                .header("X-Demo-Account", account)
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(body))
        )

    private fun json(result: ResultActions): JsonNode =
        mapper.readTree(result.andReturn().response.contentAsString)

    @Test
    fun `crear voucher genera codigos y calcula total desde los productos`() {
        val result = sendCreate().andExpect(status().isCreated)
        val body = json(result)

        assertTrue(body["voucherCode"].asText().matches(Regex("CS-[A-F0-9]{10}")))
        assertTrue(body["transactionNumber"].asText().matches(Regex("TX-\\d{8}-[A-F0-9]{6}")))
        assertEquals(buyer, body["accountId"].asText())
        assertEquals(3980L, body["totalPaid"].asLong())
        assertEquals("PAGO SIMULADO", body["paymentStatus"].asText())
        assertEquals("Pack Yogur Batido 12x120g", body["items"][0]["title"].asText())
        assertEquals("Ana Compradora", body["buyerName"].asText())
        assertTrue(body["purchaseDate"].asText().matches(Regex("\\d{2}/\\d{2}/\\d{4} \\d{2}:\\d{2}")))
    }

    @Test
    fun `mis vouchers devuelve solo comprobantes de la cuenta autenticada`() {
        val first = json(sendCreate().andExpect(status().isCreated))
        sendCreate(account = "otra@costostock.cl", body = payload("otra@costostock.cl"))
            .andExpect(status().isCreated)

        val mine = json(
            mvc.perform(get("/api/vouchers/mine").header("X-Demo-Account", buyer))
                .andExpect(status().isOk)
        )
        assertEquals(1, mine.size())
        assertEquals(first["voucherCode"].asText(), mine[0]["voucherCode"].asText())
    }

    @Test
    fun `consultar voucher por codigo permite solo a su propietario`() {
        val created = json(sendCreate().andExpect(status().isCreated))
        val code = created["voucherCode"].asText()

        mvc.perform(get("/api/vouchers/$code").header("X-Demo-Account", buyer))
            .andExpect(status().isOk)
        mvc.perform(get("/api/vouchers/$code").header("X-Demo-Account", "intruso@costostock.cl"))
            .andExpect(status().isNotFound)
        mvc.perform(get("/api/vouchers/CS-NOEXISTE").header("X-Demo-Account", buyer))
            .andExpect(status().isNotFound)
    }

    @Test
    fun `la creacion exige cuenta e informacion valida`() {
        mvc.perform(
            post("/api/vouchers")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(payload()))
        ).andExpect(status().isUnauthorized)

        sendCreate(body = payload(quantity = 0)).andExpect(status().isBadRequest)
        sendCreate(body = payload(buyerEmail = "correo-no-valido")).andExpect(status().isBadRequest)
        sendCreate(body = mapOf(
            "buyerName" to "Ana", "buyerEmail" to buyer, "buyerPhone" to "12345678", "items" to emptyList<Any>()
        )).andExpect(status().isBadRequest)
    }

    @Test
    fun `no acepta total por encima del limite del cliente`() {
        val result = sendCreate(body = payload(quantity = 1000, unitPrice = 2_200_000))
            .andExpect(status().isBadRequest)
        assertFalse(result.andReturn().response.contentAsString.isBlank())
    }
}
