package com.nunchuk.android.core.manager

import android.app.Activity
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityManagerTest {
    private val created = mutableListOf<Activity>()

    @After
    fun tearDown() = created.forEach(ActivityManager::onActivityDestroyed)

    private fun activity() = mockk<Activity>(relaxed = true).also(::create)

    private fun host(isAwaitingKey: Boolean): Activity {
        val host = mockk<Activity>(relaxed = true, moreInterfaces = arrayOf(AddKeyHost::class))
        every { (host as AddKeyHost).isAwaitingKey } returns isAwaitingKey
        return host.also(::create)
    }

    private fun create(activity: Activity) {
        created += activity
        ActivityManager.onActivityCreated(activity, null)
    }

    @Test
    fun `finishes only what is above the waiting host`() {
        val main = activity()
        val host = host(isAwaitingKey = true)
        val addKey = activity()
        val passphrase = activity()

        assertTrue(ActivityManager.popUntilAwaitingKeyHost())

        verify { addKey.finish() }
        verify { passphrase.finish() }
        verify(exactly = 0) { host.finish() }
        verify(exactly = 0) { main.finish() }
    }

    @Test
    fun `finishes nothing when the host is not waiting`() {
        val host = host(isAwaitingKey = false)
        val top = activity()

        assertFalse(ActivityManager.popUntilAwaitingKeyHost())

        verify(exactly = 0) { host.finish() }
        verify(exactly = 0) { top.finish() }
    }

    @Test
    fun `finishes nothing without a host`() {
        val top = activity()

        assertFalse(ActivityManager.popUntilAwaitingKeyHost())

        verify(exactly = 0) { top.finish() }
    }
}
