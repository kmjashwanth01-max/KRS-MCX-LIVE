package com.example

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KrsApplicationLifecycleTest {

    @Test
    fun krsApplication_tracksForegroundStateAcrossActivityLifecycle() {
        assertFalse(KrsApplication.isAppInForeground)
        val controller = Robolectric.buildActivity(MainActivity::class.java)
        controller.create().start().resume()
        assertTrue(KrsApplication.isAppInForeground)
        controller.pause().stop()
        assertFalse(KrsApplication.isAppInForeground)
        controller.destroy()
    }
}
