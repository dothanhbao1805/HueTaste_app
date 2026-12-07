package com.example.huetaste.common.ui

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Shared by every tab through the Activity: the tab where the user changed the location permission or setting tells
 * the others, which each hold their own area, to read it again.
 */
class LocationSyncViewModel : ViewModel() {
    private val _changes = MutableSharedFlow<LocationAccess>(extraBufferCapacity = 1)
    val changes: SharedFlow<LocationAccess> = _changes.asSharedFlow()

    fun notifyChanged(source: LocationAccess) {
        _changes.tryEmit(source)
    }
}
