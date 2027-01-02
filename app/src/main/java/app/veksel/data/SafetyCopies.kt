package app.veksel.data

import app.veksel.tr

import java.io.File

/**
 * 「替换恢复」之前自动留的当前数据（JSON 备份），存在 app 私有目录 `filesDir/before-restore/`，
 * 只用来「撤销上次恢复」。只留最近 [KEEP] 份。`allowBackup=false`，不会进系统云备份。
 */
object SafetyCopies {
    const val DIR = "before-restore"
    const val KEEP = 3
    private const val PREFIX = "before-restore-"

    fun dir(filesDir: File) = File(filesDir, DIR)

    fun write(dir: File, json: String, now: Long = System.currentTimeMillis()): File {
        dir.mkdirs()
        val f = File(dir, "$PREFIX$now.json")
        val tmp = File(dir, "${f.name}.tmp")
        tmp.writeText(json, Charsets.UTF_8)
        if (!tmp.renameTo(f)) {
            tmp.delete()
            error(tr("保存恢复前的数据失败", "Couldn't save the pre-restore data"))
        }
        all(dir).drop(KEEP).forEach { it.delete() }
        return f
    }

    /** 新的在前 */
    fun all(dir: File): List<File> =
        dir.listFiles { f -> f.isFile && f.name.startsWith(PREFIX) && f.name.endsWith(".json") }
            .orEmpty().sortedByDescending { savedAt(it) }

    fun latest(dir: File): File? = all(dir).firstOrNull()

    fun savedAt(f: File): Long = f.name.removePrefix(PREFIX).removeSuffix(".json").toLongOrNull() ?: 0L
}
