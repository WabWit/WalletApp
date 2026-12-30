package com.pesobudget.app

import android.app.Application

class PesoBudgetApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.cleanUpOrphanedFiles()
        container.watchForWidgetUpdates()
    }
}
