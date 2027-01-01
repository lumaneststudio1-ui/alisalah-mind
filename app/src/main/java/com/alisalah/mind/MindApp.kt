package com.alisalah.mind

import android.app.Application
import com.alisalah.mind.data.local.AppSettingsStore
import com.alisalah.mind.data.local.MindDatabase
import com.alisalah.mind.data.repository.MindRepository

class MindApp : Application() {
    val database: MindDatabase by lazy { MindDatabase.getInstance(this) }
    val settingsStore: AppSettingsStore by lazy { AppSettingsStore(this) }
    val repository: MindRepository by lazy { MindRepository(this, database.mindDao()) }
}
