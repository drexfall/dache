package dev.dache.app

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class TokenSwitchTest {
    @Test
    fun tokensGoOnlyPastTheDeviceLock() =
        runTest {
            var asked = 0
            val passes: suspend () -> Boolean = {
                asked++
                true
            }

            assertEquals(TokenSwitch.ON, tokenSwitch(on = true, confirmWithLock = passes))
            assertEquals(TokenSwitch.REFUSED, tokenSwitch(on = true, confirmWithLock = { false }))
            assertEquals(1, asked)
        }

    @Test
    fun withoutALockTheAppAsksAndTurningOffNeverDoes() =
        runTest {
            assertEquals(TokenSwitch.ASK, tokenSwitch(on = true, confirmWithLock = null))
            assertEquals(TokenSwitch.OFF, tokenSwitch(on = false, confirmWithLock = { error("asked to turn off") }))
        }
}
