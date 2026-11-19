package com.nunchuk.android.core.satochip

import org.junit.Assert.assertEquals
import org.junit.Test

class SatochipArgsTest {
    @Test
    fun `set up seed after a seed reset resumes at the seed source`() {
        assertEquals(SatochipArgs(flow = SatochipFlow.SETUP_RESUME), SatochipArgs.afterSeedReset())
    }

    @Test
    fun `set up card after a factory reset routes a blank card to Set up PIN`() {
        val args = SatochipArgs.afterFactoryReset()
        assertEquals(SatochipFlow.ADD, args.flow)
        assertEquals(SatochipScannedStatus(setupDone = false, seeded = false), args.scannedStatus)
    }
}
