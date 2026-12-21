package com.gatobolso.updatecontacts.data.telegram

import android.content.Context
import androidx.core.content.edit

data class TelegramCredentials(
    val apiId: Int,
    val apiHash: String
)

class TelegramCredentialsStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): TelegramCredentials? {
        val apiId = prefs.getInt(KEY_API_ID, 0)
        val apiHash = prefs.getString(KEY_API_HASH, "").orEmpty().trim()
        return if (apiId > 0 && apiHash.isNotEmpty()) {
            TelegramCredentials(apiId, apiHash)
        } else {
            null
        }
    }

    fun save(apiId: Int, apiHash: String) {
        prefs.edit {
            putInt(KEY_API_ID, apiId)
            putString(KEY_API_HASH, apiHash.trim())
        }
    }

    fun clear() {
        prefs.edit {
            remove(KEY_API_ID)
            remove(KEY_API_HASH)
        }
    }

    companion object {
        private const val PREFS_NAME = "telegram_tdlib_prefs"
        private const val KEY_API_ID = "api_id"
        private const val KEY_API_HASH = "api_hash"
    }
}
