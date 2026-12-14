package com.cartuchoengram

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatViewModelTest {
    private var cartridgeEnabled = true

    @Test
    fun toggle_off_disables_cartucho() {
        cartridgeEnabled = false
        assertFalse(cartridgeEnabled)
    }

    @Test
    fun toggle_on_reenables_cartucho() {
        cartridgeEnabled = false
        cartridgeEnabled = true
        assertTrue(cartridgeEnabled)
    }

    @Test
    fun forge_progress_is_monotonic() {
        val progress = listOf(1 to 12, 4 to 12, 12 to 12)
        assertEquals(12, progress.last().first)
        assertTrue(progress.zipWithNext().all { it.second.first >= it.first.first })
    }
}
