package app.veksel.data

import app.veksel.tr

import app.veksel.core.Fx
import app.veksel.core.FxRate
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

/**
 * 从 frankfurter（欧洲央行参考汇率的免费接口，不用注册）取汇率。
 * 这是 app 里唯一会联网的地方；请求里只有日期和币种代码，不带任何个人信息。
 */
fun interface RateFetcher {
    /** 取 [start]..[end] 每个工作日 1 EUR 折合多少 [symbols] 里的币种 */
    fun fetch(start: LocalDate, end: LocalDate, symbols: Set<String>): List<FxRate>
}

class FrankfurterFetcher(private val host: String = "https://api.frankfurter.dev") : RateFetcher {
    override fun fetch(start: LocalDate, end: LocalDate, symbols: Set<String>): List<FxRate> {
        if (symbols.isEmpty()) return emptyList()
        val path = if (start == end) "$start" else "$start..$end"
        val url = URL("$host/v1/$path?base=EUR&symbols=" + symbols.sorted().joinToString(","))
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("User-Agent", "Veksel")
            conn.setRequestProperty("Accept", "application/json")
            val code = conn.responseCode
            if (code !in 200..299) throw java.io.IOException(tr("汇率接口返回 HTTP $code", "Rate service returned HTTP $code"))
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            return Fx.parseFrankfurter(body)
        } finally {
            conn.disconnect()
        }
    }
}
