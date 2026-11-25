/**************************************************************************
 * This file is part of the Nunchuk software (https://nunchuk.io/)        *
 * Copyright (C) 2026 Nunchuk                                             *
 *                                                                        *
 * This program is free software; you can redistribute it and/or          *
 * modify it under the terms of the GNU General Public License            *
 * as published by the Free Software Foundation; either version 3         *
 * of the License, or (at your option) any later version.                 *
 *                                                                        *
 * This program is distributed in the hope that it will be useful,        *
 * but WITHOUT ANY WARRANTY; without even the implied warranty of         *
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the          *
 * GNU General Public License for more details.                           *
 *                                                                        *
 * You should have received a copy of the GNU General Public License      *
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.  *
 *                                                                        *
 **************************************************************************/

package com.nunchuk.android.core.guestmode.migration

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nunchuk.android.core.util.orUnknownError
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class GuestMigrationViewModel @Inject constructor(
    private val migrateGuestToAccountUseCase: MigrateGuestToAccountUseCase,
) : ViewModel() {
    private val _state = MutableStateFlow(GuestMigrationUiState())
    val state = _state.asStateFlow()

    // Buffered: a result that arrives while the sheet is stopped is delivered when it restarts.
    private val _event = Channel<GuestMigrationEvent>(Channel.BUFFERED)
    val event = _event.receiveAsFlow()

    fun migrate(keep: Boolean) {
        if (_state.value.isMigrating) return
        _state.update { it.copy(isMigrating = true) }
        viewModelScope.launch {
            migrateGuestToAccountUseCase(MigrateGuestToAccountUseCase.Param(keep = keep))
                .onSuccess { _event.send(GuestMigrationEvent.Migrated(keep = keep)) }
                .onFailure { _event.send(GuestMigrationEvent.Error(it.message.orUnknownError())) }
            _state.update { it.copy(isMigrating = false) }
        }
    }
}

data class GuestMigrationUiState(val isMigrating: Boolean = false)

sealed class GuestMigrationEvent {
    data class Migrated(val keep: Boolean) : GuestMigrationEvent()
    data class Error(val message: String) : GuestMigrationEvent()
}
