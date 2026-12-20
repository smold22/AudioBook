package com.yourapp.audiobook.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SourceSelectionTest {

    private val all = setOf("izibuk", "akniga", "knigoblud")

    @Test
    fun `full selection is stored as null`() {
        assertNull(normalizeSourceSelection(all, all))
    }

    @Test
    fun `partial selection is kept as is`() {
        assertEquals(setOf("akniga"), normalizeSourceSelection(setOf("akniga"), all))
    }

    @Test
    fun `empty selection stays empty`() {
        assertEquals(emptySet<String>(), normalizeSourceSelection(emptySet(), all))
    }

    @Test
    fun `unknown extra ids do not break all-selected state`() {
        assertNull(normalizeSourceSelection(all + "hidden", all))
    }

    @Test
    fun `no available sources normalizes to all`() {
        assertNull(normalizeSourceSelection(emptySet(), emptySet()))
    }
}
