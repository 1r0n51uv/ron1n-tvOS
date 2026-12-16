package it.ron1n.tvos

import it.ron1n.tvos.update.AppUpdater
import it.ron1n.tvos.update.ReleaseChecker
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val appModule = module {
    single { ReleaseChecker(get(), get(), BuildConfig.VERSION_NAME) }
    single { AppUpdater(androidContext(), get(), get(), get()) }
}
