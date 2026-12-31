package app.veksel.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/** 速记半屏弹窗未提交时的临时草稿 */
data class QuickDraft(
    val kind: TxKind = TxKind.EXPENSE,
    val amountExpr: String = "",
    val currency: String = "",
    val accountId: Long = 0L,
    val toAccountId: Long = 0L,
    val toAmountExpr: String = "",
    val categoryId: Long = 0L,
    val merchant: String = "",
    val note: String = "",
    val savedAt: Long = 0L,
) {
    val hasContent: Boolean
        get() = amountExpr.isNotBlank() || toAmountExpr.isNotBlank() || merchant.isNotBlank() || note.isNotBlank()
}

/** 上次成功取到汇率的时间（0 = 从没取到过）和最近一次失败的原因（成功后清空） */
data class FxStatus(val fetchedAt: Long = 0L, val error: String? = null)

/** 自动备份多久一次 */
enum class BackupInterval(val days: Int) { OFF(0), DAILY(1), WEEKLY(7) }

/** 上次自动备份成功的时间（0 = 还没有）和最近一次失败的原因（成功后清空） */
data class AutoBackupStatus(val lastAt: Long = 0L, val error: String? = null)

/** 界面风格：MD（Material 3）或 HyperOS */
enum class UiStyle { MD, HYPER }

/** 深色模式：跟随系统 / 浅色 / 深色 */
enum class DarkMode { SYSTEM, LIGHT, DARK }

/** 少量设置，存在 SharedPreferences 里 */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _base = MutableStateFlow(prefs.getString(KEY_BASE, null) ?: DEFAULT_BASE)

    /** 主币种（统计时折算到它），默认 DKK。改了以后要重新锁汇率：用 Repository.changeBaseCurrency */
    val base: StateFlow<String> = _base
    val baseCurrency: String get() = _base.value

    internal fun setBaseCurrency(v: String) {
        prefs.edit().putString(KEY_BASE, v).apply()
        _base.value = v
    }

    private val _fxOnline = MutableStateFlow(prefs.getBoolean(KEY_FX_ONLINE, true))

    /** 联网取汇率（只访问 api.frankfurter.dev）。关掉以后只用手填的汇率。 */
    val fxOnline: StateFlow<Boolean> = _fxOnline

    fun setFxOnline(on: Boolean) {
        prefs.edit().putBoolean(KEY_FX_ONLINE, on).apply()
        _fxOnline.value = on
    }

    private val _autoUpdateCheck = MutableStateFlow(prefs.getBoolean(KEY_UPDATE_AUTO, true))

    /** 每天自动查一次有没有新版本（访问 api.github.com）。关掉后只有手动点「检查更新」才联网 */
    val autoUpdateCheck: StateFlow<Boolean> = _autoUpdateCheck

    fun setAutoUpdateCheck(on: Boolean) {
        prefs.edit().putBoolean(KEY_UPDATE_AUTO, on).apply()
        _autoUpdateCheck.value = on
    }

    /** 上次成功检查更新的时间 */
    var updateCheckedAt: Long
        get() = prefs.getLong(KEY_UPDATE_CHECKED_AT, 0L)
        set(v) = prefs.edit().putLong(KEY_UPDATE_CHECKED_AT, v).apply()

    /** 上次检查发现的新版本（UpdateCheck.encode 的 JSON），没有是 null */
    var updateFound: String?
        get() = prefs.getString(KEY_UPDATE_FOUND, null)
        set(v) = prefs.edit().putString(KEY_UPDATE_FOUND, v).apply()

    private val _summaryConverted = MutableStateFlow(prefs.getBoolean(KEY_SUMMARY_CONVERTED, true))

    /** 账单页月度汇总：true 折成主币种一个数，false 按币种分开列 */
    val summaryConverted: StateFlow<Boolean> = _summaryConverted

    fun setSummaryConverted(on: Boolean) {
        prefs.edit().putBoolean(KEY_SUMMARY_CONVERTED, on).apply()
        _summaryConverted.value = on
    }

    private val _fxStatus = MutableStateFlow(
        FxStatus(prefs.getLong(KEY_FX_FETCHED_AT, 0L), prefs.getString(KEY_FX_ERROR, null)),
    )

    /** 上次联网取汇率的结果（设置页显示） */
    val fxStatus: StateFlow<FxStatus> = _fxStatus

    fun setFxStatus(s: FxStatus) {
        prefs.edit().putLong(KEY_FX_FETCHED_AT, s.fetchedAt).putString(KEY_FX_ERROR, s.error).apply()
        _fxStatus.value = s
    }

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

    private val _uiStyle = MutableStateFlow(
        runCatching { UiStyle.valueOf(prefs.getString(KEY_UI_STYLE, null)!!) }.getOrDefault(UiStyle.HYPER),
    )
    val uiStyle: StateFlow<UiStyle> = _uiStyle

    fun setUiStyle(v: UiStyle) {
        prefs.edit().putString(KEY_UI_STYLE, v.name).apply()
        _uiStyle.value = v
    }

    private val _darkMode = MutableStateFlow(
        runCatching { DarkMode.valueOf(prefs.getString(KEY_DARK_MODE, null)!!) }.getOrDefault(DarkMode.SYSTEM),
    )
    val darkMode: StateFlow<DarkMode> = _darkMode

    fun setDarkMode(v: DarkMode) {
        prefs.edit().putString(KEY_DARK_MODE, v.name).apply()
        _darkMode.value = v
    }

    private val _dynamicColor = MutableStateFlow(prefs.getBoolean(KEY_DYNAMIC_COLOR, false))

    /** 跟随壁纸取色（只对 MD 风格、Android 12+ 有效），默认关 */
    val dynamicColor: StateFlow<Boolean> = _dynamicColor

    fun setDynamicColor(on: Boolean) {
        prefs.edit().putBoolean(KEY_DYNAMIC_COLOR, on).apply()
        _dynamicColor.value = on
    }

    private val _expenseRed = MutableStateFlow(prefs.getBoolean(KEY_EXPENSE_RED, false))

    /** 支出金额用红色（默认关：支出用正文颜色，红色只留给警告） */
    val expenseRed: StateFlow<Boolean> = _expenseRed

    fun setExpenseRed(on: Boolean) {
        prefs.edit().putBoolean(KEY_EXPENSE_RED, on).apply()
        _expenseRed.value = on
    }

    private val _hideAmounts = MutableStateFlow(prefs.getBoolean(KEY_HIDE_AMOUNTS, false))

    /** 隐藏金额（给别人看手机、截图时用）：首页汇总、流水、账户、统计里的金额显示成 •••• */
    val hideAmounts: StateFlow<Boolean> = _hideAmounts

    fun setHideAmounts(on: Boolean) {
        prefs.edit().putBoolean(KEY_HIDE_AMOUNTS, on).apply()
        _hideAmounts.value = on
    }

    private val _heroColor = MutableStateFlow(prefs.getString(KEY_HERO_COLOR, null) ?: "cobalt")

    /** HyperOS 首页主卡颜色（预设色的 key，见 ui/Theme.kt 的 HeroColors） */
    val heroColor: StateFlow<String> = _heroColor

    fun setHeroColor(key: String) {
        prefs.edit().putString(KEY_HERO_COLOR, key).apply()
        _heroColor.value = key
    }

    /** 上次导出备份的时间；0 表示从没导出过 */
    var lastExportAt: Long
        get() = prefs.getLong(KEY_LAST_EXPORT, 0L)
        set(v) = prefs.edit().putLong(KEY_LAST_EXPORT, v).apply()

    /** 「该导出备份了」提醒被用户暂时关掉到这个时间 */
    var exportReminderSnoozedUntil: Long
        get() = prefs.getLong(KEY_EXPORT_SNOOZE, 0L)
        set(v) = prefs.edit().putLong(KEY_EXPORT_SNOOZE, v).apply()

    /** 已经补过的默认分类版本（见 DefaultData.CATEGORY_VERSION） */
    var categoryDefaultsVersion: Int
        get() = prefs.getInt(KEY_CATEGORY_DEFAULTS, 0)
        set(v) = prefs.edit().putInt(KEY_CATEGORY_DEFAULTS, v).apply()

    /** 快捷磁贴半屏速记上次选用的账户 id */
    var lastQuickAccountId: Long
        get() = prefs.getLong(KEY_LAST_QUICK_ACCOUNT, 0L)
        set(v) = prefs.edit().putLong(KEY_LAST_QUICK_ACCOUNT, v).apply()

    /** 保存半屏速记草稿（输入为空时自动清空） */
    fun saveQuickDraft(draft: QuickDraft) {
        if (!draft.hasContent) {
            clearQuickDraft()
            return
        }
        val json = JSONObject()
            .put("kind", draft.kind.name)
            .put("amountExpr", draft.amountExpr)
            .put("currency", draft.currency)
            .put("accountId", draft.accountId)
            .put("toAccountId", draft.toAccountId)
            .put("toAmountExpr", draft.toAmountExpr)
            .put("categoryId", draft.categoryId)
            .put("merchant", draft.merchant)
            .put("note", draft.note)
            .put("savedAt", draft.savedAt)
            .toString()
        prefs.edit().putString(KEY_QUICK_DRAFT, json).apply()
    }

    /** 读取有效期内（默认 30 分钟内）的半屏速记草稿 */
    fun loadQuickDraft(nowMillis: Long = System.currentTimeMillis(), maxAgeMillis: Long = QUICK_DRAFT_TTL_MILLIS): QuickDraft? {
        val raw = prefs.getString(KEY_QUICK_DRAFT, null) ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            val savedAt = obj.optLong("savedAt", 0L)
            if (savedAt <= 0L || nowMillis - savedAt > maxAgeMillis) {
                clearQuickDraft()
                return null
            }
            val kind = runCatching { TxKind.valueOf(obj.optString("kind", TxKind.EXPENSE.name)) }.getOrDefault(TxKind.EXPENSE)
            QuickDraft(
                kind = kind,
                amountExpr = obj.optString("amountExpr", ""),
                currency = obj.optString("currency", ""),
                accountId = obj.optLong("accountId", 0L),
                toAccountId = obj.optLong("toAccountId", 0L),
                toAmountExpr = obj.optString("toAmountExpr", ""),
                categoryId = obj.optLong("categoryId", 0L),
                merchant = obj.optString("merchant", ""),
                note = obj.optString("note", ""),
                savedAt = savedAt,
            ).takeIf { it.hasContent }
        }.getOrNull()
    }

    fun clearQuickDraft() {
        prefs.edit().remove(KEY_QUICK_DRAFT).apply()
    }

    // ---------- 自动备份 ----------

    private val _backupFolder = MutableStateFlow(prefs.getString(KEY_AB_FOLDER, null))

    /** 自动备份写到的文件夹（系统文件夹选择器给的 tree URI，已经拿了长期读写授权） */
    val backupFolder: StateFlow<String?> = _backupFolder

    fun setBackupFolder(uri: String?) {
        prefs.edit().putString(KEY_AB_FOLDER, uri).apply()
        _backupFolder.value = uri
    }

    private val _backupInterval = MutableStateFlow(
        runCatching { BackupInterval.valueOf(prefs.getString(KEY_AB_INTERVAL, null)!!) }.getOrDefault(BackupInterval.OFF),
    )
    val backupInterval: StateFlow<BackupInterval> = _backupInterval

    fun setBackupInterval(v: BackupInterval) {
        prefs.edit().putString(KEY_AB_INTERVAL, v.name).apply()
        _backupInterval.value = v
    }

    private val _backupStatus = MutableStateFlow(
        AutoBackupStatus(prefs.getLong(KEY_AB_LAST, 0L), prefs.getString(KEY_AB_ERROR, null)),
    )
    val backupStatus: StateFlow<AutoBackupStatus> = _backupStatus

    fun setBackupStatus(s: AutoBackupStatus) {
        prefs.edit().putLong(KEY_AB_LAST, s.lastAt).putString(KEY_AB_ERROR, s.error).apply()
        _backupStatus.value = s
    }

    private companion object {
        const val KEY_BASE = "base_currency"
        const val DEFAULT_BASE = "DKK"
        const val KEY_FX_ONLINE = "fx_online"
        const val KEY_SUMMARY_CONVERTED = "summary_converted"
        const val KEY_FX_FETCHED_AT = "fx_fetched_at"
        const val KEY_FX_ERROR = "fx_error"
        const val KEY_CAPTURE_ALL = "capture_all"
        const val KEY_DUP_WINDOW = "duplicate_window_min"
        const val KEY_CONNECTED_AT = "listener_connected_at"
        const val KEY_LAST_CAPTURE = "last_capture_at"
        const val KEY_LAST_QUICK_ACCOUNT = "last_quick_account_id"
        const val KEY_QUICK_DRAFT = "quick_record_draft"
        const val KEY_LAST_EXPORT = "last_export_at"
        const val KEY_EXPORT_SNOOZE = "export_reminder_snoozed_until"
        const val KEY_CATEGORY_DEFAULTS = "category_defaults_version"
        const val KEY_UI_STYLE = "ui_style"
        const val KEY_DARK_MODE = "dark_mode"
        const val KEY_DYNAMIC_COLOR = "dynamic_color"
        const val KEY_EXPENSE_RED = "expense_red"
        const val KEY_HIDE_AMOUNTS = "hide_amounts"
        const val KEY_HERO_COLOR = "hero_color"
        const val KEY_AB_FOLDER = "auto_backup_folder"
        const val KEY_AB_INTERVAL = "auto_backup_interval"
        const val KEY_AB_LAST = "auto_backup_last_at"
        const val KEY_AB_ERROR = "auto_backup_error"
        const val KEY_UPDATE_AUTO = "update_auto_check"
        const val KEY_UPDATE_CHECKED_AT = "update_checked_at"
        const val KEY_UPDATE_FOUND = "update_found"
        const val QUICK_DRAFT_TTL_MILLIS = 30 * 60_000L
    }
}
