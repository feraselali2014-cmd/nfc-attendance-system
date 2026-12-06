package com.nfcattendance.app.nfc

import android.app.Activity
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.util.Log
import com.nfcattendance.core.TagUid

/**
 * NFC Reader Mode wrapper. Reader Mode gives the foreground activity exclusive
 * access to tags (no system NFC dialogs) and works with NTAG215 (NFC-A, ISO 14443-3A).
 * Only the tag UID is read; nothing is written to or stored on the tag.
 */
class NfcReader(private val activity: Activity) {

    private val adapter: NfcAdapter? = NfcAdapter.getDefaultAdapter(activity)
    private var lastUid: String? = null
    private var lastAt: Long = 0

    val isSupported: Boolean get() = adapter != null
    val isEnabled: Boolean get() = adapter?.isEnabled == true

    fun enable(onTag: (uid: String) -> Unit) {
        val a = adapter ?: return
        val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V or
            NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK or NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS
        val extras = Bundle().apply { putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 250) }
        a.enableReaderMode(activity, { tag: Tag ->
            val uid = TagUid.fromBytes(tag.id ?: ByteArray(0))
            val now = System.currentTimeMillis()
            // A tag held against the phone is reported repeatedly; ignore repeats within 2 seconds.
            if (uid == lastUid && now - lastAt < DEBOUNCE_MS) return@enableReaderMode
            lastUid = uid; lastAt = now
            Log.i("NfcReader", "Tag detected: ${tag.techList.joinToString()}")
            activity.runOnUiThread { onTag(uid) }
        }, flags, extras)
    }

    fun disable() {
        runCatching { adapter?.disableReaderMode(activity) }
    }

    private companion object {
        const val DEBOUNCE_MS = 2000L
    }
}
