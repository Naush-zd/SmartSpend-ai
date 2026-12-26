package dev.nausheen.smartspend.scan

import dev.nausheen.smartspend.data.model.LineItem
import dev.nausheen.smartspend.data.model.ScanResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptCheckTest {

    private fun receipt(total: Double?, vararg amounts: Double, tax: Double? = null, discount: Double? = null) =
        ScanResult(
            totalAmount = total,
            items = amounts.mapIndexed { i, a -> LineItem("Item $i", a) },
            taxAmount = tax,
            discountAmount = discount,
        )

    @Test fun `items that add up are fine`() {
        assertFalse(receipt(500.0, 400.0, 100.0).checkTotals()!!.mismatch)
    }

    @Test fun `tax is allowed for`() {
        val t = receipt(525.0, 400.0, 100.0, tax = 25.0).checkTotals()!!
        assertFalse(t.mismatch)
        assertEquals(525.0, t.expected, 0.0)
    }

    @Test fun `discount is allowed for`() {
        assertFalse(receipt(450.0, 400.0, 100.0, discount = 50.0).checkTotals()!!.mismatch)
    }

    @Test fun `tax and discount together`() {
        // 1000 items - 100 off + 45 GST = 945
        assertFalse(receipt(945.0, 600.0, 400.0, tax = 45.0, discount = 100.0).checkTotals()!!.mismatch)
    }

    @Test fun `round-off up to a rupee is not a mismatch`() {
        assertFalse(receipt(525.0, 524.10).checkTotals()!!.mismatch)
        assertFalse(receipt(524.0, 524.99).checkTotals()!!.mismatch)
    }

    @Test fun `float noise does not trigger a warning`() {
        // 0.1 + 0.2 style sums
        assertFalse(receipt(0.3, 0.1, 0.2).checkTotals()!!.mismatch)
        assertEquals(0.0, receipt(70.0, 33.33, 33.33, 3.34).checkTotals()!!.difference, 0.0)
    }

    @Test fun `missed item is flagged with a positive difference`() {
        val t = receipt(650.0, 400.0, 100.0, tax = 25.0).checkTotals()!!
        assertTrue(t.mismatch)
        assertEquals(125.0, t.difference, 0.0)
    }

    @Test fun `items above the total are flagged with a negative difference`() {
        val t = receipt(400.0, 400.0, 100.0).checkTotals()!!
        assertTrue(t.mismatch)
        assertEquals(-100.0, t.difference, 0.0)
    }

    @Test fun `negative discount from the scanner is treated as positive`() {
        assertFalse(receipt(450.0, 500.0, discount = -50.0).checkTotals()!!.mismatch)
    }

    @Test fun `nothing to compare without items or total`() {
        assertNull(receipt(500.0).checkTotals())
        assertNull(receipt(null, 400.0).checkTotals())
    }
}
