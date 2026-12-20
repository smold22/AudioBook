package com.yourapp.audiobook.ui

import com.yourapp.audiobook.data.SettingsStore
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewModeTest {

    @Test
    fun `tablet keeps multi column modes in portrait`() {
        assertEquals(
            SettingsStore.VIEW_GRID4,
            resolveViewMode(SettingsStore.VIEW_GRID4, isTablet = true, isWide = false),
        )
        assertEquals(
            SettingsStore.VIEW_GRID5,
            resolveViewMode(SettingsStore.VIEW_GRID5, isTablet = true, isWide = false),
        )
        assertEquals(
            SettingsStore.VIEW_GRID6,
            resolveViewMode(SettingsStore.VIEW_GRID6, isTablet = true, isWide = false),
        )
        assertEquals(
            SettingsStore.VIEW_GRID3,
            resolveViewMode(SettingsStore.VIEW_GRID3, isTablet = true, isWide = false),
        )
    }

    @Test
    fun `narrow phone falls back to two column grid`() {
        assertEquals(
            SettingsStore.VIEW_GRID,
            resolveViewMode(SettingsStore.VIEW_GRID3, isTablet = false, isWide = false),
        )
        assertEquals(
            SettingsStore.VIEW_GRID,
            resolveViewMode(SettingsStore.VIEW_GRID6, isTablet = false, isWide = false),
        )
    }

    @Test
    fun `landscape phone keeps three column mode`() {
        assertEquals(
            SettingsStore.VIEW_GRID3,
            resolveViewMode(SettingsStore.VIEW_GRID3, isTablet = false, isWide = true),
        )
    }

    @Test
    fun `list and two column modes are unchanged`() {
        assertEquals(
            SettingsStore.VIEW_LIST,
            resolveViewMode(SettingsStore.VIEW_LIST, isTablet = false, isWide = false),
        )
        assertEquals(
            SettingsStore.VIEW_GRID,
            resolveViewMode(SettingsStore.VIEW_GRID, isTablet = false, isWide = false),
        )
    }

    @Test
    fun `span count matches selected grid`() {
        assertEquals(1, spanCountForViewMode(SettingsStore.VIEW_LIST, isTv = false))
        assertEquals(2, spanCountForViewMode(SettingsStore.VIEW_GRID, isTv = false))
        assertEquals(3, spanCountForViewMode(SettingsStore.VIEW_GRID3, isTv = false))
        assertEquals(5, spanCountForViewMode(SettingsStore.VIEW_GRID3, isTv = true))
        assertEquals(4, spanCountForViewMode(SettingsStore.VIEW_GRID4, isTv = false))
        assertEquals(5, spanCountForViewMode(SettingsStore.VIEW_GRID5, isTv = false))
        assertEquals(6, spanCountForViewMode(SettingsStore.VIEW_GRID6, isTv = false))
    }
}
