package app.veksel.data

import android.content.Context
import android.util.Log
import app.veksel.core.RuleEngine
import app.veksel.core.RuleJson
import app.veksel.core.SourceRules

/** 所有来源的解析规则。某个文件写坏了只跳过它，并记下错误给设置页显示。 */
class RuleStore(val sources: List<SourceRules>, val errors: List<LoadError> = emptyList()) {
    data class LoadError(val file: String, val message: String)

    val engine: RuleEngine = RuleEngine(sources)

    fun sourceName(id: String?): String = app.veksel.sourceLabel(sources.firstOrNull { it.id == id }?.name ?: id ?: "手动")

    companion object {
        private const val DIR = "rules"
        private const val TAG = "RuleStore"

        /** 从 assets/rules/ 读 */
        fun fromAssets(context: Context): RuleStore {
            val ok = mutableListOf<SourceRules>()
            val bad = mutableListOf<LoadError>()
            val files = context.assets.list(DIR).orEmpty().filter { it.endsWith(".json") }.sorted()
            for (f in files) {
                try {
                    val rules = context.assets.open("$DIR/$f").bufferedReader().use { RuleJson.decode(it.readText()) }
                    RuleEngine(listOf(rules)) // 先单独编译一遍，正则写错就在这里报出来
                    ok += rules
                } catch (e: Exception) {
                    Log.e(TAG, "规则 $f 读取失败", e)
                    bad += LoadError(f, e.message ?: e.javaClass.simpleName)
                }
            }
            return RuleStore(ok, bad)
        }
    }
}
