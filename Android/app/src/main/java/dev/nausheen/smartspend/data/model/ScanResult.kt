package dev.nausheen.smartspend.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class LineItem(
    val name: String,
    val amount: Double,
    val category: String? = null,
)

@Serializable
data class ScanResult(
    @SerialName("merchant_name") val merchantName: String? = null,
    @SerialName("receipt_date") val receiptDate: String? = null,
    @SerialName("total_amount") val totalAmount: Double? = null,
    val currency: String = "INR",
    val items: List<LineItem> = emptyList(),
    /** Taxes and charges on top of the items (GST, service charge, tip...). */
    @SerialName("tax_amount") val taxAmount: Double? = null,
    /** Discounts, coupons and offers, as a positive number. */
    @SerialName("discount_amount") val discountAmount: Double? = null,
    @SerialName("is_anomaly") val isAnomaly: Boolean = false,
    @SerialName("anomaly_reason") val anomalyReason: String? = null,
    @SerialName("receipt_id") val receiptId: String? = null,
)
