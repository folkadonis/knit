package com.privateai.gallery.data

import android.content.Context
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the 32-byte symmetric key used to encrypt the on-device database.
 *
 * The key is generated once on first run and stored in
 * [EncryptedSharedPreferences], which wraps the value with a key kept in the
 * Android Keystore. That binds the DB key to this device — it cannot be read
 * out of a phone backup, even by the user, without the Keystore root.
 *
 * The key is never logged and never leaves the process.
 */
@Singleton
class KeyVault @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /**
     * Android Keystore-backed master key. Same physical key is used to wrap
     * the DB key (via EncryptedSharedPreferences below) and the on-disk
     * encrypted user document (via EncryptedFile in UserDocumentStore).
     */
    val masterKey: MasterKey by lazy {
        MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
    }

    private val prefs by lazy {
        EncryptedSharedPreferences.create(
            context,
            PREFS_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    /** 32 random bytes — generated lazily on first use, persisted thereafter. */
    val dbKey: ByteArray by lazy {
        val encoded = prefs.getString(KEY_DB_KEY, null)
        if (encoded != null) {
            Base64.decode(encoded, Base64.NO_WRAP)
        } else {
            val fresh = ByteArray(32).also { SecureRandom().nextBytes(it) }
            prefs.edit()
                .putString(KEY_DB_KEY, Base64.encodeToString(fresh, Base64.NO_WRAP))
                .apply()
            fresh
        }
    }

    private companion object {
        const val PREFS_NAME = "secure_prefs"
        const val KEY_DB_KEY = "db_key"
    }
}
