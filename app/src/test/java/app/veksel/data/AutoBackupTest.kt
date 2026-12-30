package app.veksel.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneOffset

/** 备份加密、自动备份的到期判断、文件命名和清理 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class AutoBackupTest {
    private val plain = """{"app":"Veksel","formatVersion":3,"accounts":[],"categories":[],"transactions":[],"note":"咖啡 45,50 kr."}"""
    private val pw = "correct horse".toCharArray()
    private val fast = 10_000 // 测试里少迭代几次，跑得快

    @Test fun encryptThenDecryptGivesTheSameText() {
        val enc = BackupCrypto.encrypt(plain, pw, iterations = fast)
        assertTrue(BackupCrypto.isEncrypted(enc))
        assertFalse(BackupCrypto.isEncrypted(plain))
        assertFalse(enc.contains("咖啡"))
        assertFalse(enc.contains("Veksel\",\"formatVersion"))
        assertEquals(plain, BackupCrypto.decrypt(enc, pw))
    }

    @Test fun everyFileGetsItsOwnSaltAndIv() {
        val a = JSONObject(BackupCrypto.encrypt(plain, pw, iterations = fast)).getJSONObject("encrypted")
        val b = JSONObject(BackupCrypto.encrypt(plain, pw, iterations = fast)).getJSONObject("encrypted")
        assertNotEquals(a.getString("salt"), b.getString("salt"))
        assertNotEquals(a.getString("iv"), b.getString("iv"))
    }

    @Test fun wrongPasswordOrTamperingIsRejected() {
        val enc = BackupCrypto.encrypt(plain, pw, iterations = fast)
        expectFailure("密码不对") { BackupCrypto.decrypt(enc, "wrong password".toCharArray()) }

        // 改了密文
        val root = JSONObject(enc)
        val data = root.getString("data").toCharArray()
        data[10] = if (data[10] == 'A') 'B' else 'A'
        expectFailure("密码不对") { BackupCrypto.decrypt(JSONObject(enc).put("data", String(data)).toString(), pw) }

        // 改了头部（比如把迭代次数改小，想降低破解难度）
        val header = JSONObject(root.getString("headerText")).put("iter", fast + 1).toString()
        expectFailure("密码不对") { BackupCrypto.decrypt(JSONObject(enc).put("headerText", header).toString(), pw) }
    }

    @Test fun decryptedBackupParses() {
        val enc = BackupCrypto.encrypt(plain, pw, iterations = fast)
        assertEquals(3, Backup.parse(BackupCrypto.decrypt(enc, pw)).formatVersion)
    }

    @Test fun dueDailyAndWeekly() {
        val h = 60 * 60_000L
        val day = 24 * h
        assertTrue(AutoBackup.isDue(0, BackupInterval.DAILY, 1_000))
        assertFalse(AutoBackup.isDue(10 * day, BackupInterval.DAILY, 10 * day + 20 * h))
        assertTrue(AutoBackup.isDue(10 * day, BackupInterval.DAILY, 10 * day + 22 * h))
        assertFalse(AutoBackup.isDue(10 * day, BackupInterval.WEEKLY, 15 * day))
        assertTrue(AutoBackup.isDue(10 * day, BackupInterval.WEEKLY, 17 * day))
        assertFalse(AutoBackup.isDue(0, BackupInterval.OFF, 100 * day))
    }

    @Test fun namesSortByTimeAndOnlyOwnFilesArePruned() {
        val t = 1_767_000_000_000L // 2025-12-29 09:20 UTC
        assertEquals("veksel-auto-20251229-092000.json", AutoBackup.fileName(t, encrypted = false, zone = ZoneOffset.UTC))
        assertEquals("veksel-auto-20251229-092000.enc.json", AutoBackup.fileName(t, encrypted = true, zone = ZoneOffset.UTC))

        val names = (1..12).map { "veksel-auto-202612%02d-080000.json".format(it) } +
            listOf("veksel-auto-20261213-080000.enc.json", "my-notes.json", "veksel-20261201-0800.json", "veksel-auto-x.txt")
        val deleted = AutoBackup.toDelete(names, keep = 10)
        assertEquals(listOf("veksel-auto-20261203-080000.json", "veksel-auto-20261202-080000.json", "veksel-auto-20261201-080000.json"), deleted)
    }

    private fun expectFailure(contains: String, block: () -> Unit) {
        try {
            block()
            fail("应该失败")
        } catch (e: BackupFormatException) {
            assertTrue("「${e.message}」应包含「$contains」", e.message!!.contains(contains))
        }
    }
}
