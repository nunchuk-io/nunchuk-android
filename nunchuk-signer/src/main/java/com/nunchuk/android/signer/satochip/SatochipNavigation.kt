package com.nunchuk.android.signer.satochip

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.nunchuk.android.signer.components.name.SetKeyNameScreen
import kotlinx.serialization.Serializable

@Serializable
internal data object SatochipIntroRoute

/** A blank card ([needsPin]) or a card without a seed. */
@Serializable
internal data class SatochipSetupPendingRoute(val needsPin: Boolean)

@Serializable
internal data class SatochipNameRoute(val defaultName: String)

internal fun NavGraphBuilder.satochipIntro(
    onBack: () -> Unit,
    onContinue: () -> Unit,
) {
    composable<SatochipIntroRoute> {
        SatochipIntroScreen(onBack = onBack, onContinue = onContinue)
    }
}

internal fun NavGraphBuilder.satochipSetupPending(onClose: () -> Unit) {
    composable<SatochipSetupPendingRoute> { entry ->
        SatochipSetupPendingScreen(needsPin = entry.toRoute<SatochipSetupPendingRoute>().needsPin, onClose = onClose)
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

internal fun NavController.navigateToSatochipSetupPending(needsPin: Boolean) {
    navigate(SatochipSetupPendingRoute(needsPin)) {
        popUpTo<SatochipIntroRoute> { inclusive = true }
    }
}

/** The key already exists by now, so the intro is not returned to. */
internal fun NavController.navigateToSatochipName(defaultName: String) {
    navigate(SatochipNameRoute(defaultName)) {
        popUpTo<SatochipIntroRoute> { inclusive = true }
    }
}
