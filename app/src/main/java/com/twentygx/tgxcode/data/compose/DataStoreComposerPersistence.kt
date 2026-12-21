package com.twentygx.tgxcode.data.compose

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

/**
 * Its own file, apart from the settings: drafts change on every keystroke, and the
 * settings file is read by everything at start.
 *
 * Under `files/datastore`, so `data_extraction_rules.xml` already keeps it out of
 * backups and device transfers. A draft can hold anything you were about to send.
 */
private val Context.composerStore: DataStore<Preferences> by preferencesDataStore("composer")

private val STATE = stringPreferencesKey("state")

class DataStoreComposerPersistence(private val context: Context) : ComposerPersistence {
    override suspend fun read(): String? = context.composerStore.data.first()[STATE]

    override suspend fun write(json: String) {
        context.composerStore.edit { it[STATE] = json }
    }
}
