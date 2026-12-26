package com.controlithos.app

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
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

class ProfileStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("mythos_profiles", Context.MODE_PRIVATE)
    private val cipher = TokenCipher()

    fun loadAll(): List<ServerProfile> {
        val raw = prefs.getString("profiles", "[]") ?: "[]"
        val out = mutableListOf<ServerProfile>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val token = try {
                    cipher.decrypt(o.optString("token_enc", ""))
                } catch (_: Exception) {
                    ""
                }
                val gif = o.optString("gif_path", "").ifBlank { null }
                out += ServerProfile(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    name = o.optString("name", "Servidor"),
                    baseUrl = o.optString("base_url", ""),
                    token = token,
                    gifPath = gif,
                )
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun saveAll(profiles: List<ServerProfile>) {
        val arr = JSONArray()
        for (p in profiles) {
            val o = JSONObject()
            o.put("id", p.id)
            o.put("name", p.name)
            o.put("base_url", p.baseUrl)
            o.put("token_enc", cipher.encrypt(p.token))
            if (p.gifPath.isNullOrBlank()) o.put("gif_path", "") else o.put("gif_path", p.gifPath)
            arr.put(o)
        }
        prefs.edit().putString("profiles", arr.toString()).commit()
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
