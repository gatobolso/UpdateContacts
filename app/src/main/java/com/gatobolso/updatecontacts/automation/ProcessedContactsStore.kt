package com.gatobolso.updatecontacts.automation

import android.content.Context

class ProcessedContactsStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getProcessedIds(): Set<Long> {
        return prefs.getStringSet(KEY_PROCESSED_IDS, emptySet())
            ?.mapNotNull { it.toLongOrNull() }
            ?.toSet()
            ?: emptySet()
    }

    fun markProcessed(contactId: Long) {
        val current = prefs.getStringSet(KEY_PROCESSED_IDS, emptySet())?.toMutableSet() ?: mutableSetOf()
        current.add(contactId.toString())
        prefs.edit().putStringSet(KEY_PROCESSED_IDS, current).apply()
    }

    fun clearAll() {
        prefs.edit().remove(KEY_PROCESSED_IDS).apply()
    }

    companion object {
        private const val PREFS_NAME = "update_contacts_processed"
        private const val KEY_PROCESSED_IDS = "processed_contact_ids"
    }
}
