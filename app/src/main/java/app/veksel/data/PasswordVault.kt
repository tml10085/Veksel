package app.veksel.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 自动备份的加密密码：自动备份在后台跑，得记住密码。
 * 用 Android Keystore 里不能导出的密钥加密后存在私有 SharedPreferences；
 * 单拷走 prefs 文件解不开。`allowBackup=false`，不会进系统云备份。
 */
class PasswordVault(context: Context) {
    private val prefs = context.getSharedPreferences("vault", Context.MODE_PRIVATE)

    val hasPassword: Boolean get() = prefs.contains(KEY)

    fun save(password: CharArray) {
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val plain = String(password).toByteArray(Charsets.UTF_8)
        val ct = cipher.doFinal(plain)
        plain.fill(0)
        val blob = cipher.iv + ct
        prefs.edit().putString(KEY, Base64.getEncoder().encodeToString(blob)).apply()
    }

    /** 读不出来（例如系统清了 Keystore）返回 null，调用方当成「没设密码」处理并提示重设 */
    fun load(): CharArray? {
        val s = prefs.getString(KEY, null) ?: return null
        return runCatching {
            val blob = Base64.getDecoder().decode(s)
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob, 0, 12))
            val plain = cipher.doFinal(blob, 12, blob.size - 12)
            String(plain, Charsets.UTF_8).toCharArray().also { plain.fill(0) }
        }.getOrNull()
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "veksel_backup_password"
        const val CIPHER = "AES/GCM/NoPadding"
        const val KEY = "backup_password"
    }
}
