package dev.tuimpv.tuimpv.di

import dev.tuimpv.tuimpv.database.TuiMpvDatabase
import dev.tuimpv.tuimpv.preferences.AdvancedPreferences
import dev.tuimpv.tuimpv.preferences.AppearancePreferences
import dev.tuimpv.tuimpv.preferences.AudioPreferences
import dev.tuimpv.tuimpv.preferences.BrowserPreferences
import dev.tuimpv.tuimpv.preferences.DecoderPreferences
import dev.tuimpv.tuimpv.preferences.FoldersPreferences
import dev.tuimpv.tuimpv.preferences.GesturePreferences
import dev.tuimpv.tuimpv.preferences.PlayerPreferences
import dev.tuimpv.tuimpv.preferences.SettingsManager
import dev.tuimpv.tuimpv.tuitube.TuiTubePreferences
import dev.tuimpv.tuimpv.preferences.SubtitlesPreferences
import dev.tuimpv.tuimpv.preferences.preference.AndroidPreferenceStore
import dev.tuimpv.tuimpv.preferences.preference.PreferenceStore
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.bind
import org.koin.dsl.module

val PreferencesModule =
  module {
    single { AndroidPreferenceStore(androidContext()) }.bind(PreferenceStore::class)

    single { AppearancePreferences(get()) }
    singleOf(::PlayerPreferences)
    singleOf(::GesturePreferences)
    singleOf(::DecoderPreferences)
    singleOf(::SubtitlesPreferences)
    singleOf(::AudioPreferences)
    singleOf(::AdvancedPreferences)
    single { BrowserPreferences(get(), androidContext()) }
    singleOf(::FoldersPreferences)
    singleOf(::SettingsManager)
    singleOf(::TuiTubePreferences)
  }
