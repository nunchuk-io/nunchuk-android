package com.nunchuk.android.signer.satochip

import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.nunchuk.android.signer.components.name.SetKeyNameScreen
import com.nunchuk.android.signer.satochip.setup.SatochipBackupSeedScreen
import com.nunchuk.android.signer.satochip.setup.SatochipImportSeedScreen
import com.nunchuk.android.signer.satochip.setup.SatochipPassphraseScreen
import com.nunchuk.android.signer.satochip.setup.SatochipSeedLengthScreen
import com.nunchuk.android.signer.satochip.setup.SatochipSeedSourceScreen
import com.nunchuk.android.signer.satochip.setup.SatochipSetupPinScreen
import com.nunchuk.android.signer.satochip.setup.SatochipSetupViewModel
import com.nunchuk.android.signer.satochip.setup.SatochipVerifySeedScreen
import kotlinx.serialization.Serializable

@Serializable
internal data object SatochipIntroRoute

@Serializable
internal data class SatochipNameRoute(val defaultName: String)

// Setup of a blank card (PIN first) or of a card without a seed (seed source first).
@Serializable
internal data object SatochipSetupPinRoute

@Serializable
internal data object SatochipSeedSourceRoute

@Serializable
internal data object SatochipSeedLengthRoute

@Serializable
internal data object SatochipBackupSeedRoute

@Serializable
internal data object SatochipVerifySeedRoute

@Serializable
internal data object SatochipImportSeedRoute

@Serializable
internal data object SatochipPassphraseRoute

/** Screens that show the seed or the passphrase in clear: no screenshots, no recents thumbnail. */
internal fun NavDestination.showsSecrets(): Boolean = hasRoute<SatochipBackupSeedRoute>() ||
    hasRoute<SatochipVerifySeedRoute>() ||
    hasRoute<SatochipImportSeedRoute>() ||
    hasRoute<SatochipPassphraseRoute>()

/** Setup screens past the first one, which need what was entered before them. */
internal fun NavDestination.needsSetupData(): Boolean = showsSecrets() || hasRoute<SatochipSeedLengthRoute>()

internal fun NavGraphBuilder.satochipIntro(
    onBack: () -> Unit,
    onContinue: () -> Unit,
) {
    composable<SatochipIntroRoute> {
        SatochipIntroScreen(onBack = onBack, onContinue = onContinue)
    }
}

internal fun NavGraphBuilder.satochipName(
    onBack: () -> Unit,
    onContinue: (String) -> Unit,
) {
    composable<SatochipNameRoute> { entry ->
        SetKeyNameScreen(
            defaultName = entry.toRoute<SatochipNameRoute>().defaultName,
            onBack = onBack,
            onContinue = onContinue,
        )
    }
}

/** The setup screens; navigation follows [SatochipSetupViewModel]'s events. */
internal fun NavGraphBuilder.satochipSetup(
    setupViewModel: SatochipSetupViewModel,
    onBack: () -> Unit,
) {
    composable<SatochipSetupPinRoute> {
        val state by setupViewModel.state.collectAsStateWithLifecycle()
        SatochipSetupPinScreen(
            retries = state.retries,
            onRetriesSelected = setupViewModel::selectRetries,
            onBack = onBack,
            onContinue = setupViewModel::submitPin,
        )
    }
    composable<SatochipSeedSourceRoute> {
        SatochipSeedSourceScreen(
            onBack = onBack,
            onCreate = setupViewModel::selectCreate,
            onImport = setupViewModel::selectImport,
        )
    }
    composable<SatochipSeedLengthRoute> {
        SatochipSeedLengthScreen(onBack = onBack, onContinue = setupViewModel::createSeed)
    }
    composable<SatochipBackupSeedRoute> {
        val state by setupViewModel.state.collectAsStateWithLifecycle()
        SatochipBackupSeedScreen(words = state.words, onBack = onBack, onContinue = setupViewModel::onBackedUp)
    }
    composable<SatochipVerifySeedRoute> {
        val state by setupViewModel.state.collectAsStateWithLifecycle()
        SatochipVerifySeedScreen(
            questions = state.questions,
            selections = state.selections,
            onSelect = setupViewModel::selectWord,
            onBack = onBack,
            onContinue = setupViewModel::verifyWords,
        )
    }
    composable<SatochipImportSeedRoute> {
        val state by setupViewModel.state.collectAsStateWithLifecycle()
        SatochipImportSeedScreen(
            phrase = state.importText,
            showInvalidError = state.isImportInvalid,
            onPhraseChange = setupViewModel::updateImportText,
            onBack = onBack,
            onContinue = setupViewModel::importSeed,
        )
    }
    composable<SatochipPassphraseRoute> {
        val state by setupViewModel.state.collectAsStateWithLifecycle()
        SatochipPassphraseScreen(
            isAssisted = state.isAssisted,
            onBack = onBack,
            onSkip = setupViewModel::skipPassphrase,
            onSubmit = setupViewModel::submitPassphrase,
        )
    }
}

/**
 * First setup screen: PIN for a blank card ([needsPin]), otherwise the seed source. Replaces the
 * whole back stack, so back from it leaves the flow.
 */
internal fun NavController.navigateToSatochipSetup(needsPin: Boolean) {
    val route: Any = if (needsPin) SatochipSetupPinRoute else SatochipSeedSourceRoute
    navigate(route) {
        popUpTo(graph.id) { inclusive = true }
    }
}

/** The key already exists by now, so no earlier screen is returned to. */
internal fun NavController.navigateToSatochipName(defaultName: String) {
    navigate(SatochipNameRoute(defaultName)) {
        popUpTo(graph.id) { inclusive = true }
    }
}
