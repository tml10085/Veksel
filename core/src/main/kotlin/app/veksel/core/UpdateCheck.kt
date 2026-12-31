package app.veksel.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.longOrNull

/** GitHub Releases 里的一个版本（只留检测更新用得到的字段） */
@Serializable
data class ReleaseInfo(
    val tag: String,
    val name: String,
    val prerelease: Boolean,
    val body: String,
    val apkName: String,
    val apkUrl: String,
    val apkSize: Long,
    /** GitHub 给附件算的 SHA-256（十六进制小写）；老附件可能没有 */
    val sha256: String? = null,
    /** CI 构建编号，等于 versionCode：测试版从 tag「build-N」读，正式版从 APK 文件名里的「-bN」读 */
    val build: Int? = null,
    /** 正式版的版本号（tag「vX.Y.Z」）；测试版是 null */
    val version: List<Int>? = null,
)

/**
 * 检测更新：从 GitHub Releases 的列表里挑出比当前安装的更新的版本。
 *
 * - 测试版（versionName 是「dev.N」）：所有版本都提醒，按构建编号比较；
 * - 正式版（versionName 是「X.Y.Z」）：只提醒正式版，按版本号比较。
 *
 * 只有带 APK 附件的版本才算。
 */
object UpdateCheck {
    const val REPO = "tml10085/Veksel"
    const val RELEASES_URL = "https://api.github.com/repos/$REPO/releases?per_page=30"

    private val json = Json { ignoreUnknownKeys = true }
    private val buildTag = Regex("""^build-(\d+)$""")
    private val versionTag = Regex("""^v?(\d+)\.(\d+)\.(\d+)$""")
    private val buildInApk = Regex("""-b(\d+)\.apk$""")
    private val sha = Regex("""^sha256:([0-9a-fA-F]{64})$""")

    /** 解析 GitHub `GET /repos/{repo}/releases` 的返回；草稿和没有 APK 的跳过 */
    fun parseReleases(body: String): List<ReleaseInfo> {
        val list = runCatching { json.parseToJsonElement(body).jsonArray }.getOrNull() ?: return emptyList()
        return list.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            if (o.bool("draft") == true) return@mapNotNull null
            val tag = o.str("tag_name") ?: return@mapNotNull null
            val asset = (o["assets"] as? JsonArray).orEmpty()
                .mapNotNull { it as? JsonObject }
                .firstOrNull { it.str("name")?.endsWith(".apk", ignoreCase = true) == true }
                ?: return@mapNotNull null
            val apkName = asset.str("name")!!
            val url = asset.str("browser_download_url")?.takeIf { it.startsWith("https://") } ?: return@mapNotNull null
            ReleaseInfo(
                tag = tag,
                name = o.str("name")?.takeIf { it.isNotBlank() } ?: tag,
                prerelease = o.bool("prerelease") == true,
                body = o.str("body").orEmpty(),
                apkName = apkName,
                apkUrl = url,
                apkSize = asset.long("size") ?: 0L,
                sha256 = asset.str("digest")?.let { sha.find(it)?.groupValues?.get(1)?.lowercase() },
                build = buildTag.find(tag)?.groupValues?.get(1)?.toIntOrNull()
                    ?: buildInApk.find(apkName)?.groupValues?.get(1)?.toIntOrNull(),
                version = parseVersion(tag),
            )
        }
    }

    /** 「1.2.0」「v1.2.0」→ [1, 2, 0]；不是这种格式返回 null */
    fun parseVersion(s: String): List<Int>? =
        versionTag.find(s.trim())?.groupValues?.drop(1)?.map { it.toInt() }

    /** 当前安装的是不是测试版（只有正式版的 versionName 是 X.Y.Z） */
    fun isDevBuild(versionName: String): Boolean = parseVersion(versionName) == null

    /** 挑出该提醒的最新版本；没有更新的返回 null */
    fun pick(releases: List<ReleaseInfo>, versionName: String, versionCode: Int): ReleaseInfo? {
        if (isDevBuild(versionName)) {
            return releases.filter { (it.build ?: 0) > versionCode }.maxByOrNull { it.build!! }
        }
        val current = parseVersion(versionName)!!
        return releases
            .filter { !it.prerelease && it.version != null && compareVersions(it.version, current) > 0 }
            .maxWithOrNull { a, b -> compareVersions(a.version!!, b.version!!) }
    }

    /** 这个版本还比当前安装的新吗（装好新版后，之前存下的提醒要清掉） */
    fun isNewer(r: ReleaseInfo, versionName: String, versionCode: Int): Boolean = pick(listOf(r), versionName, versionCode) != null

    fun compareVersions(a: List<Int>, b: List<Int>): Int {
        for (i in 0 until maxOf(a.size, b.size)) {
            val d = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    /** 给界面看的版本名：「build 51（测试版）」或「1.2.0」 */
    fun label(r: ReleaseInfo): String = when {
        r.version != null -> r.version.joinToString(".")
        r.build != null -> "build ${r.build}（测试版）"
        else -> r.tag
    }

    fun encode(r: ReleaseInfo): String = json.encodeToString(ReleaseInfo.serializer(), r)
    fun decode(s: String): ReleaseInfo? = runCatching { json.decodeFromString(ReleaseInfo.serializer(), s) }.getOrNull()

    private fun JsonObject.str(k: String): String? = (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull
    private fun JsonObject.bool(k: String): Boolean? = (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNull
    private fun JsonObject.long(k: String): Long? = (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.longOrNull
}
