package com.callguard

import android.content.Context
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.callguard.data.AndroidHistoryRepository
import com.callguard.data.AndroidNumberListRepository
import com.callguard.data.AndroidProtectionRepository
import com.callguard.data.AndroidSettingsRepository
import com.callguard.presentation.CallGuardViewModel
import com.callguard.presentation.HistoryViewModel
import com.callguard.presentation.ProtectionViewModel

internal fun callGuardFactory(context: Context) = viewModelFactory {
    val app = context.applicationContext
    initializer { CallGuardViewModel(AndroidSettingsRepository(app)) }
    initializer { ProtectionViewModel(AndroidProtectionRepository(app), AndroidNumberListRepository(app)) }
    initializer { HistoryViewModel(AndroidHistoryRepository(app)) }
}
