package dev.nausheen.smartspend.scan

import dev.nausheen.smartspend.data.model.ScanResult
import kotlin.math.abs
import kotlin.math.roundToLong

/** Receipts round to the nearest rupee, so a gap up to ₹1 is round-off, not a misread. */
const val RECEIPT_TOLERANCE = 1.0

/**
 * items + tax - discount, compared with the printed total. All money is held
 * in paise so floating-point noise can't trigger a false warning.
 */
data class ReceiptTotals(
    val itemsTotal: Double,
    val tax: Double,
    val discount: Double,
    val total: Double,
) {
    /** What the items, tax and discounts add up to. */
    val expected: Double get() = paise(itemsTotal + tax - discount) / 100.0

    /** total - expected: positive means the receipt charged more than the items explain. */
    val difference: Double get() = (paise(total) - paise(itemsTotal + tax - discount)) / 100.0

    val mismatch: Boolean get() = abs(difference) > RECEIPT_TOLERANCE

    val hasAdjustments: Boolean get() = tax > 0 || discount > 0
}

private fun paise(rupees: Double): Long = (rupees * 100).roundToLong()

/** Null when there is nothing to compare (no items read, or no total printed). */
fun ScanResult.checkTotals(): ReceiptTotals? {
    val total = totalAmount ?: return null
    if (items.isEmpty()) return null
    return ReceiptTotals(
        itemsTotal = items.sumOf { it.amount },
        tax = (taxAmount ?: 0.0).coerceAtLeast(0.0),
        discount = abs(discountAmount ?: 0.0),
        total = total,
    )
}
