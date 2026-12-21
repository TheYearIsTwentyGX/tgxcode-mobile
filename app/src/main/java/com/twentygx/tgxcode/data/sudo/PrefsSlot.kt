package com.twentygx.tgxcode.data.sudo

import android.content.Context

/**
 * A [SecureSlot] in its own SharedPreferences file, `tgxcode_sudo.xml`.
 *
 * Its own file so nothing else reads or rewrites it, and SharedPreferences because the
 * whole `sharedpref` domain is already out of cloud backup and device transfer
 * (`res/xml/data_extraction_rules.xml`; `allowBackup="false"` below API 31). Written
 * with `commit`, so a key the bridge handed over once is on disk before the claim is
 * reported as done. It only ever holds ciphertext.
 */
class PrefsSlot(context: Context) : SecureSlot {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override fun read(): String? = prefs.getString(KEY, null)

    override fun write(value: String?) {
        prefs.edit().apply { if (value == null) remove(KEY) else putString(KEY, value) }.commit()
    }

    private companion object {
        const val FILE = "tgxcode_sudo"
        const val KEY = "device_enc"
    }
}
