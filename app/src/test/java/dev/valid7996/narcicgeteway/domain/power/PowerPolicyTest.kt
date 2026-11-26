package dev.valid7996.narcicgeteway.domain.power

import dev.valid7996.narcicgeteway.core.LogBus
import dev.valid7996.narcicgeteway.domain.model.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerPolicyTest {
    @Test
    fun `screen off uses calm 60s watchdog and disables notifications and widget updates`() {
        val off = PowerPolicy.cadence(
            screenOn = false,
            appInForeground = false,
            showSpeedNotification = true,
            powerSaveMode = false,
        )
        assertEquals(60_000L, off.tickMs)
        assertEquals(-1, off.notifySeconds)
        assertEquals(300, off.autoPollSeconds)
    }

    @Test
    fun `background without speed surfaces throttles to 15s`() {
        val bgIdle = PowerPolicy.cadence(
            screenOn = true,
            appInForeground = false,
            showSpeedNotification = false,
            powerSaveMode = false,
        )
        assertEquals(15_000L, bgIdle.tickMs)
        assertEquals(30, bgIdle.notifySeconds)
        assertEquals(30, bgIdle.autoPollSeconds)
    }

    @Test
    fun `background with speed surface uses 3s updates instead of 1s tight polling`() {
        val bgSpeed = PowerPolicy.cadence(
            screenOn = true,
            appInForeground = false,
            showSpeedNotification = true,
            powerSaveMode = false,
        )
        assertEquals(3_000L, bgSpeed.tickMs)
        assertEquals(3, bgSpeed.notifySeconds)
        assertEquals(15, bgSpeed.autoPollSeconds)
    }

    @Test
    fun `battery saver mode throttles foreground and silences background notifications`() {
        val fgSaver = PowerPolicy.cadence(
            screenOn = true,
            appInForeground = true,
            showSpeedNotification = true,
            powerSaveMode = true,
        )
        assertEquals(3_000L, fgSaver.tickMs)
        assertEquals(6, fgSaver.notifySeconds)

        val bgSaver = PowerPolicy.cadence(
            screenOn = true,
            appInForeground = false,
            showSpeedNotification = true,
            powerSaveMode = true,
        )
        assertEquals(30_000L, bgSaver.tickMs)
        assertEquals(-1, bgSaver.notifySeconds)
        assertEquals(120, bgSaver.autoPollSeconds)
    }

    @Test
    fun `foreground interactive keeps 1s live chart responsiveness`() {
        val fg = PowerPolicy.cadence(
            screenOn = true,
            appInForeground = true,
            showSpeedNotification = true,
            powerSaveMode = false,
        )
        assertEquals(1_000L, fg.tickMs)
        assertEquals(3, fg.notifySeconds)
        assertEquals(5, fg.autoPollSeconds)
    }

    @Test
    fun `legacy 2-arg cadence keeps screen-off calm guarantee`() {
        assertEquals(1_000L, PowerPolicy.cadence(screenOn = true).tickMs)
        assertEquals(-1, PowerPolicy.cadence(screenOn = false).notifySeconds)
        assertEquals(60_000L, PowerPolicy.cadence(screenOn = false).tickMs)
    }

    @Test
    fun `power state mutators update reactive flows cleanly`() {
        try {
            PowerPolicy.setScreenAwake(false)
            PowerPolicy.setAppForeground(false)
            PowerPolicy.setPowerSaveMode(true)
            assertFalse(PowerPolicy.screenAwake.value)
            assertFalse(PowerPolicy.appInForeground.value)
            assertTrue(PowerPolicy.powerSaveMode.value)
        } finally {
            PowerPolicy.setScreenAwake(true)
            PowerPolicy.setAppForeground(true)
            PowerPolicy.setPowerSaveMode(false)
        }
    }

    @Test
    fun `default background probe and subscription sync intervals are battery friendly`() {
        val defaults = AppSettings()
        assertEquals(60, defaults.autoSelectCheckSeconds)
        assertEquals(6, defaults.subscriptionUpdateIntervalHours)
    }

    @Test
    fun `LogBus watcher refcount accurately gates verbose log streaming`() {
        while (LogBus.hasWatchers()) LogBus.detach()
        assertFalse(LogBus.hasWatchers())
        LogBus.attach()
        assertTrue(LogBus.hasWatchers())
        LogBus.attach()
        assertTrue(LogBus.hasWatchers())
        LogBus.detach()
        assertTrue(LogBus.hasWatchers())
        LogBus.detach()
        assertFalse(LogBus.hasWatchers())
    }
}
