package com.nunchuk.android.main.rollover

import com.nunchuk.android.core.data.model.RollOverWalletParam
import com.nunchuk.android.model.SigningPath
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SigningPathHelperTest {
    private val path = SigningPath(listOf(listOf(0, 1)))

    @Test
    fun `a non-miniscript wallet continues without counting`() = runTest {
        var counted = false
        val check = resolveSigningPathCheck(
            isMiniscript = false,
            countSigningPaths = { counted = true; 3 },
            singlePath = { path },
        )

        assertEquals(SigningPathCheck.Continue(null), check)
        assertFalse(counted)
    }

    @Test
    fun `no path continues without one`() = runTest {
        assertEquals(
            SigningPathCheck.Continue(null),
            resolveSigningPathCheck(isMiniscript = true, countSigningPaths = { 0 }, singlePath = { path }),
        )
    }

    @Test
    fun `one path continues with the stored path`() = runTest {
        assertEquals(
            SigningPathCheck.Continue(path),
            resolveSigningPathCheck(isMiniscript = true, countSigningPaths = { 1 }, singlePath = { path }),
        )
    }

    @Test
    fun `several paths ask the user to pick one`() = runTest {
        assertEquals(
            SigningPathCheck.SelectPath,
            resolveSigningPathCheck(isMiniscript = true, countSigningPaths = { 2 }, singlePath = { path }),
        )
    }

    @Test
    fun `rollover consolidation counts the paths of consolidating the balance`() = runTest {
        val viewModel = mockk<RollOverWalletViewModel>()
        coEvery { viewModel.checkSigningPathsForConsolidation() } returns 2

        assertEquals(2, viewModel.signingPathCounter(rollOverWalletParam = null)())

        coVerify(exactly = 1) { viewModel.checkSigningPathsForConsolidation() }
        coVerify(exactly = 0) { viewModel.checkSigningPathsForRollOver(any()) }
    }

    @Test
    fun `rollover to a new wallet counts the paths of the rollover`() = runTest {
        val viewModel = mockk<RollOverWalletViewModel>()
        val param = mockk<RollOverWalletParam>()
        coEvery { viewModel.checkSigningPathsForRollOver(param) } returns 1

        assertEquals(1, viewModel.signingPathCounter(param)())

        coVerify(exactly = 1) { viewModel.checkSigningPathsForRollOver(param) }
        coVerify(exactly = 0) { viewModel.checkSigningPathsForConsolidation() }
    }
}
