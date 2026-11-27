package com.nunchuk.android.main.membership.byzantine.addKey

import android.content.Context
import com.nunchuk.android.core.sheet.SheetOptionType
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The option sheet Replace key shows in an assisted wallet (`getKeyOptions`). */
class ReplaceKeyOptionsSatochipTest {
    private val context = mockk<Context> {
        every { getString(any()) } answers { "label-${firstArg<Int>()}" }
    }

    @Test
    fun `Satochip is offered right after Trezor, as its own option type`() {
        val types = getKeyOptions(context, isKeyHolderLimited = false, isStandard = true).map { it.type }

        assertEquals(1, types.count { it == SheetOptionType.TYPE_ADD_SATOCHIP })
        assertEquals(types.indexOf(SheetOptionType.TYPE_ADD_TREZOR) + 1, types.indexOf(SheetOptionType.TYPE_ADD_SATOCHIP))
    }

    @Test
    fun `a limited keyholder is not offered a Satochip`() {
        val types = getKeyOptions(context, isKeyHolderLimited = true, isStandard = true).map { it.type }

        assertTrue(SheetOptionType.TYPE_ADD_SATOCHIP !in types)
    }
}
