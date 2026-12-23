package dev.btcad.app.plan

import org.junit.Assert.assertEquals
import org.junit.Test

/** F-44: catalogue rows fill the width, with no hole at the end of a group. */
class BalancedRowsTest {
    private fun sizes(n: Int) = balancedRows(List(n) { it }, 3).map { it.size }

    @Test fun rowsAreEvenAndKeepOrder() {
        assertEquals(listOf(3, 3, 2), sizes(8))
        assertEquals(listOf(3, 3, 2, 2), sizes(10))
        assertEquals(listOf(2, 2), sizes(4))
        assertEquals(listOf(3, 3), sizes(6))
        assertEquals(listOf(1), sizes(1))
        assertEquals(emptyList<Int>(), sizes(0))
        assertEquals((0 until 10).toList(), balancedRows((0 until 10).toList(), 3).flatten())
    }
}
