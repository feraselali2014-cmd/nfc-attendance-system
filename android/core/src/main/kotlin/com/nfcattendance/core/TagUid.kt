package com.nfcattendance.core

/** NFC tag UID helpers. The UID identifies a tag; it is not proof of identity (UIDs can be cloned). */
object TagUid {
    private val VALID = Regex("^[0-9A-F]{8,32}$")

    /** Converts raw bytes from Android's Tag.getId() to uppercase hex, e.g. 04A1B2C3D4E5F6. */
    fun fromBytes(bytes: ByteArray): String = bytes.joinToString("") { "%02X".format(it.toInt() and 0xFF) }

    /** Same normalisation as the database function public.normalize_tag_uid. */
    fun normalize(raw: String): String = raw.filter { it.isLetterOrDigit() }.uppercase().filter { it in "0123456789ABCDEF" }

    fun isValid(uid: String): Boolean = VALID.matches(uid)

    /** Formats 04A1B2C3D4E5F6 as 04:A1:B2:C3:D4:E5:F6 for display. */
    fun display(uid: String): String = uid.chunked(2).joinToString(":")
}
