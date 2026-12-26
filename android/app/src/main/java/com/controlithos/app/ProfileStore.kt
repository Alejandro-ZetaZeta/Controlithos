package com.controlithos.app

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private class TokenCipher {
    private val alias = "controlithos_profile_token_aes_v1"

    // Clave AES-256 aleatoria generada y custodiada por AndroidKeyStore (no hay passphrase fija).
    private fun getKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return kg.generateKey() as SecretKey
    }

    fun encrypt(plain: String): String {
        if (plain.isEmpty()) return ""
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val out = ByteArray(1 + iv.size + ct.size)
        out[0] = iv.size.toByte()
        System.arraycopy(iv, 0, out, 1, iv.size)
        System.arraycopy(ct, 0, out, 1 + iv.size, ct.size)
        return Base64.encodeToString(out, Base64.NO_WRAP)
    }

    fun decrypt(encoded: String): String {
        if (encoded.isEmpty()) return ""
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        val ivLen = bytes[0].toInt()
        val iv = bytes.copyOfRange(1, 1 + ivLen)
        val ct = bytes.copyOfRange(1 + ivLen, bytes.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ct), Charsets.UTF_8)
    }
}

private class AppDbHelper(context: Context) : SQLiteOpenHelper(context, "controlithos.db", null, 1) {
    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE profiles (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                base_url TEXT NOT NULL,
                token_enc TEXT NOT NULL,
                gif_path TEXT,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE settings (
                key TEXT PRIMARY KEY,
                value TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Versión 1 inicial.
    }
}

class ProfileStore(context: Context) {
    private val appContext = context.applicationContext
    private val helper = AppDbHelper(appContext)
    private val cipher = TokenCipher()

    init {
        migrateLegacyJson()
    }

    /** Migra el JSON de SharedPreferences de versiones anteriores a SQLite una sola vez. */
    private fun migrateLegacyJson() {
        val prefs = appContext.getSharedPreferences("mythos_profiles", Context.MODE_PRIVATE)
        val raw = prefs.getString("profiles", null) ?: return
        try {
            val arr = JSONArray(raw)
            val db = helper.writableDatabase
            val existing = db.rawQuery("SELECT COUNT(*) FROM profiles", null).use { c ->
                if (c.moveToFirst()) c.getInt(0) else 0
            }
            if (existing == 0 && arr.length() > 0) {
                db.beginTransaction()
                try {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val cv = ContentValues()
                        cv.put("id", o.optString("id").ifBlank { UUID.randomUUID().toString() })
                        cv.put("name", o.optString("name", "Servidor"))
                        cv.put("base_url", o.optString("base_url", ""))
                        cv.put("token_enc", o.optString("token_enc", ""))
                        cv.put("gif_path", o.optString("gif_path", "").ifBlank { null })
                        cv.put("created_at", i.toLong())
                        db.insertWithOnConflict("profiles", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
            prefs.edit().remove("profiles").apply()
        } catch (_: Exception) {
            // Si el JSON está corrupto se deja intacto para no perder datos.
        }
    }

    fun loadAll(): List<ServerProfile> {
        val out = mutableListOf<ServerProfile>()
        val db = helper.readableDatabase
        db.rawQuery(
            "SELECT id, name, base_url, token_enc, gif_path FROM profiles ORDER BY created_at ASC",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val tokenEnc = c.getString(3) ?: ""
                val token = try {
                    cipher.decrypt(tokenEnc)
                } catch (_: Exception) {
                    ""
                }
                val gif = if (c.isNull(4)) null else c.getString(4)?.ifBlank { null }
                out += ServerProfile(
                    id = c.getString(0),
                    name = c.getString(1) ?: "Servidor",
                    baseUrl = c.getString(2) ?: "",
                    token = token,
                    gifPath = gif,
                )
            }
        }
        return out
    }

    fun saveAll(profiles: List<ServerProfile>) {
        val db = helper.writableDatabase
        db.beginTransaction()
        try {
            db.delete("profiles", null, null)
            val base = System.currentTimeMillis()
            for ((i, p) in profiles.withIndex()) {
                val cv = ContentValues()
                cv.put("id", p.id)
                cv.put("name", p.name)
                cv.put("base_url", p.baseUrl)
                cv.put("token_enc", cipher.encrypt(p.token))
                if (p.gifPath.isNullOrBlank()) cv.putNull("gif_path") else cv.put("gif_path", p.gifPath)
                cv.put("created_at", base + i)
                db.insertWithOnConflict("profiles", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getSetting(key: String, default: String): String {
        val db = helper.readableDatabase
        db.rawQuery("SELECT value FROM settings WHERE key = ?", arrayOf(key)).use { c ->
            if (c.moveToFirst()) return c.getString(0) ?: default
        }
        return default
    }

    fun setSetting(key: String, value: String) {
        val db = helper.writableDatabase
        val cv = ContentValues()
        cv.put("key", key)
        cv.put("value", value)
        db.insertWithOnConflict("settings", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun copyAvatarFromUri(uri: Uri, maxBytes: Long = 8L * 1024 * 1024): String {
        val dir = File(appContext.filesDir, "avatars").apply { mkdirs() }
        val file = File(dir, "avatar_${UUID.randomUUID()}.gif")
        val input = appContext.contentResolver.openInputStream(uri)
            ?: throw IOException("No se pudo abrir la imagen")
        input.use { inp ->
            FileOutputStream(file).use { out ->
                val buf = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val n = inp.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > maxBytes) {
                        file.delete()
                        throw IOException("La imagen supera 8 MB")
                    }
                    out.write(buf, 0, n)
                }
            }
        }
        if (file.length() == 0L) {
            file.delete()
            throw IOException("La imagen está vacía")
        }
        return file.absolutePath
    }

    fun deleteAvatar(path: String?) {
        if (path.isNullOrBlank()) return
        try {
            File(path).delete()
        } catch (_: Exception) {
        }
    }
}
