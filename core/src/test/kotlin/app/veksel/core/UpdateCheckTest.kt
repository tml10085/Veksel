package app.veksel.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 检测更新：GitHub Releases 列表的解析和挑选。JSON 是按 GitHub API 的字段手写的 */
class UpdateCheckTest {
    private fun release(tag: String, pre: Boolean, apk: String?, draft: Boolean = false, digest: String? = null) = """
        {"tag_name":"$tag","name":"Veksel $tag","draft":$draft,"prerelease":$pre,"body":"说明 $tag",
         "assets":[${if (apk == null) "" else """{"name":"$apk","size":1234,"browser_download_url":"https://github.com/tml10085/Veksel/releases/download/$tag/$apk"${digest?.let { ",\"digest\":\"$it\"" } ?: ""}}"""}]}
    """.trimIndent()

    private val sha = "a".repeat(64)
    private val list = UpdateCheck.parseReleases("[" + listOf(
        release("build-52", true, "Veksel-52.apk", digest = "sha256:$sha"),
        release("v1.2.0", false, "Veksel-1.2.0-b51.apk"),
        release("build-50", true, "Veksel-50.apk"),
        release("build-53", true, "Veksel-53.apk", draft = true),
        release("build-54", true, null),
        release("v1.1.0", false, "Veksel-1.1.0.apk"),
    ).joinToString(",") + "]")

    @Test fun parsesAndSkipsDraftsAndReleasesWithoutApk() {
        assertEquals(listOf("build-52", "v1.2.0", "build-50", "v1.1.0"), list.map { it.tag })
        val b52 = list[0]
        assertEquals(52, b52.build)
        assertTrue(b52.prerelease)
        assertEquals(sha, b52.sha256)
        assertEquals(1234L, b52.apkSize)
        val v120 = list[1]
        assertEquals(51, v120.build)
        assertEquals(listOf(1, 2, 0), v120.version)
        assertNull(v120.sha256)
        // 1.1.0 的 APK 名字里没有构建编号
        assertNull(list[3].build)
        assertEquals(listOf(1, 1, 0), list[3].version)
    }

    @Test fun devBuildsSeeEveryReleaseByBuildNumber() {
        assertTrue(UpdateCheck.isDevBuild("dev.50"))
        assertEquals("build-52", UpdateCheck.pick(list, "dev.50", 50)?.tag)
        assertNull(UpdateCheck.pick(list, "dev.52", 52))
        // 草稿 build-53 和没 APK 的 build-54 不算
        assertNull(UpdateCheck.pick(list, "dev.53", 53))
    }

    @Test fun stableBuildsOnlySeeStableReleases() {
        assertFalse(UpdateCheck.isDevBuild("1.1.0"))
        assertEquals("v1.2.0", UpdateCheck.pick(list, "1.1.0", 40)?.tag)
        // 测试版 build-52 编号更大也不提醒
        assertNull(UpdateCheck.pick(list, "1.2.0", 51))
    }

    @Test fun versionsCompareNumerically() {
        assertTrue(UpdateCheck.compareVersions(listOf(1, 10, 0), listOf(1, 9, 3)) > 0)
        assertEquals(0, UpdateCheck.compareVersions(listOf(1, 2), listOf(1, 2, 0)))
        assertNull(UpdateCheck.parseVersion("dev.50"))
    }

    @Test fun badInputGivesNothing() {
        assertEquals(emptyList<ReleaseInfo>(), UpdateCheck.parseReleases("{\"message\":\"API rate limit exceeded\"}"))
        assertEquals(emptyList<ReleaseInfo>(), UpdateCheck.parseReleases("not json"))
    }

    @Test fun savedReleaseRoundTrips() {
        val r = list[0]
        assertEquals(r, UpdateCheck.decode(UpdateCheck.encode(r)))
        assertTrue(UpdateCheck.isNewer(r, "dev.51", 51))
        assertFalse(UpdateCheck.isNewer(r, "dev.52", 52))
        assertEquals("build 52（测试版）", UpdateCheck.label(r))
        assertEquals("1.2.0", UpdateCheck.label(list[1]))
    }
}
