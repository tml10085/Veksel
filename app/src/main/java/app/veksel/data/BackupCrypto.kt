package app.veksel.data

import app.veksel.tr

import org.json.JSONException
import org.json.JSONObject
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 加密备份：密码经 PBKDF2-HMAC-SHA256 派生 256 位密钥，AES-GCM 加密整个 JSON 备份。
 * 每个文件用新的随机盐和 IV。外面还是一个 JSON 信封，方便认出来、以后换算法：
 *
 * ```
 * {"app":"Veksel","encrypted":{"v":1,"kdf":"PBKDF2WithHmacSHA256","iter":…,"salt":"…","iv":"…"},"data":"…"}
 * ```
 *
 * 忘了密码就打不开，没有后门。
 */
object BackupCrypto {
    const val DEFAULT_ITERATIONS = 210_000
    const val MIN_PASSWORD = 6
    private const val KDF = "PBKDF2WithHmacSHA256"
    private const val CIPHER = "AES/GCM/NoPadding"
    private const val VERSION = 1

    fun encrypt(
        plain: String,
        password: CharArray,
        iterations: Int = DEFAULT_ITERATIONS,
        random: SecureRandom = SecureRandom(),
    ): String {
        val salt = ByteArray(16).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val header = JSONObject()
            .put("v", VERSION).put("kdf", KDF).put("iter", iterations)
            .put("salt", b64(salt)).put("iv", b64(iv))
        val cipher = Cipher.getInstance(CIPHER)
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(128, iv))
        // 头部作为附加数据：改了迭代次数、盐都会解不开
        cipher.updateAAD(header.toString().toByteArray(Charsets.UTF_8))
        val data = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return JSONObject()
            .put("app", "Veksel")
            .put("encrypted", header)
            .put("headerText", header.toString())
            .put("data", b64(data))
            .toString()
    }

    /** 是不是加密备份（不是的话按普通 JSON 备份读） */
    fun isEncrypted(text: String): Boolean = try {
        JSONObject(text).has("encrypted")
    } catch (_: JSONException) {
        false
    }

    /** 解密，返回里面的 JSON 备份原文。密码不对、文件被改过都抛 [BackupFormatException]。 */
    fun decrypt(text: String, password: CharArray): String {
        try {
            val root = JSONObject(text)
            val headerText = root.getString("headerText")
            val header = JSONObject(headerText)
            if (header.optInt("v") != VERSION || header.optString("kdf") != KDF) {
                throw BackupFormatException(tr("这个加密备份来自更新版本的 Veksel，请先升级 app", "This encrypted backup is from a newer Veksel; please update the app first"))
            }
            val iterations = header.getInt("iter")
            if (iterations !in 10_000..10_000_000) throw BackupFormatException(tr("加密备份的参数不对", "Invalid encrypted backup parameters"))
            val cipher = Cipher.getInstance(CIPHER)
            cipher.init(
                Cipher.DECRYPT_MODE,
                key(password, unb64(header.getString("salt")), iterations),
                GCMParameterSpec(128, unb64(header.getString("iv"))),
            )
            cipher.updateAAD(headerText.toByteArray(Charsets.UTF_8))
            return String(cipher.doFinal(unb64(root.getString("data"))), Charsets.UTF_8)
        } catch (_: AEADBadTagException) {
            throw BackupFormatException(tr("密码不对（或者文件被改动过）", "Wrong password (or the file was modified)"))
        } catch (e: JSONException) {
            throw BackupFormatException(tr("加密备份的格式不对：${e.message}", "Invalid encrypted backup format: ${e.message}"))
        } catch (e: IllegalArgumentException) {
            throw BackupFormatException(tr("加密备份的格式不对：${e.message}", "Invalid encrypted backup format: ${e.message}"))
        } catch (e: GeneralSecurityException) {
            throw BackupFormatException(tr("解密失败：${e.message}", "Decryption failed: ${e.message}"))
        }
    }

    private fun key(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            val bytes = SecretKeyFactory.getInstance(KDF).generateSecret(spec).encoded
            return SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String) = Base64.getDecoder().decode(s)
}
