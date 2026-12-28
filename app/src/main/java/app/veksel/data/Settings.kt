package app.veksel.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** 少量设置，存在 SharedPreferences 里 */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** 主币种（统计时折算到它），默认 DKK */
    var baseCurrency: String
        get() = prefs.getString(KEY_BASE, "DKK")!!
        set(v) = prefs.edit().putString(KEY_BASE, v).apply()

    private val _captureAll = MutableStateFlow(prefs.getBoolean(KEY_CAPTURE_ALL, false))

    /**
     * 调试用：记录所有 app 的通知（不只是白名单里的），用来找包名和看通知格式。
     * 默认关，用完要关掉。
     */
    val captureAll: StateFlow<Boolean> = _captureAll

    fun setCaptureAll(on: Boolean) {
        prefs.edit().putBoolean(KEY_CAPTURE_ALL, on).apply()
        _captureAll.value = on
    }

    /** 判断“可能重复”的时间窗口（分钟） */
    var duplicateWindowMinutes: Int
        get() = prefs.getInt(KEY_DUP_WINDOW, 5)
        set(v) = prefs.edit().putInt(KEY_DUP_WINDOW, v).apply()

    /** 通知监听最后一次连上的时间，用来在设置页显示状态 */
    var listenerConnectedAt: Long
        get() = prefs.getLong(KEY_CONNECTED_AT, 0)
        set(v) = prefs.edit().putLong(KEY_CONNECTED_AT, v).apply()

    /** 最近收到一条白名单通知的时间 */
    var lastCaptureAt: Long
        get() = prefs.getLong(KEY_LAST_CAPTURE, 0)
        set(v) = prefs.edit().putLong(KEY_LAST_CAPTURE, v).apply()

    private companion object {
        const val KEY_BASE = "base_currency"
        const val KEY_CAPTURE_ALL = "capture_all"
        const val KEY_DUP_WINDOW = "duplicate_window_min"
        const val KEY_CONNECTED_AT = "listener_connected_at"
        const val KEY_LAST_CAPTURE = "last_capture_at"
    }
}
