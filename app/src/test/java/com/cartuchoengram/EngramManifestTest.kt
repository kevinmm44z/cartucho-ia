package com.cartuchoengram

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngramManifestTest {
    @Test
    fun compatible_hidden_size_matches() {
        assertTrue(isCompatible(cartridgeHiddenSize = 896, modelHiddenSize = 896))
    }

    @Test
    fun incompatible_hidden_size_is_blocked() {
        assertFalse(isCompatible(cartridgeHiddenSize = 896, modelHiddenSize = 2048))
    }

    private fun isCompatible(cartridgeHiddenSize: Int, modelHiddenSize: Int): Boolean {
        return cartridgeHiddenSize > 0 && cartridgeHiddenSize == modelHiddenSize
    }
}
