package app.veksel

import android.app.LocaleManager
import android.content.Context
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 界面语言的选择 */
enum class AppLanguage { SYSTEM, ZH, EN }

/**
 * 界面语言。只有中文和英文两种：文字直接写成 tr("中文", "English") 放在用的地方，
 * 改一处时两种语言挨在一起，不会漏。系统语言既不是中文也不是英文时用英文。
 */
object Lang {
    /** 现在是不是英文界面。是 Compose 的快照状态：切换后界面自动重画 */
    var english by mutableStateOf(false)
        private set

    private const val PREFS = "veksel_lang"
    private const val KEY = "language"

    /** 用户选的语言。Android 13 以上以系统的「应用语言」为准（在系统设置里改的也算） */
    fun choice(context: Context): AppLanguage {
        if (Build.VERSION.SDK_INT >= 33) {
            val list = context.getSystemService(LocaleManager::class.java)?.applicationLocales
            if (list == null || list.isEmpty) return AppLanguage.SYSTEM
            return if (list[0].language == "zh") AppLanguage.ZH else AppLanguage.EN
        }
        return runCatching { AppLanguage.valueOf(prefs(context).getString(KEY, null)!!) }.getOrDefault(AppLanguage.SYSTEM)
    }

    fun set(context: Context, v: AppLanguage) {
        prefs(context).edit().putString(KEY, v.name).apply()
        if (Build.VERSION.SDK_INT >= 33) {
            // 系统会重建界面，系统自带的日期选择器等也跟着换语言
            context.getSystemService(LocaleManager::class.java)?.applicationLocales = when (v) {
                AppLanguage.SYSTEM -> LocaleList.getEmptyLocaleList()
                AppLanguage.ZH -> LocaleList.forLanguageTags("zh-CN")
                AppLanguage.EN -> LocaleList.forLanguageTags("en")
            }
        }
        refresh(context)
    }

    /** 重新判断一次（启动、回到界面、系统语言变了时调用） */
    fun refresh(context: Context) {
        english = when (choice(context)) {
            AppLanguage.ZH -> false
            AppLanguage.EN -> true
            AppLanguage.SYSTEM -> Resources.getSystem().configuration.locales[0].language != "zh"
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** 按当前界面语言二选一 */
fun tr(zh: String, en: String): String = if (Lang.english) en else zh

/** 内置分类的英文名（数据库里存的是中文；用户自己起的名字原样显示） */
private val CATEGORY_EN = mapOf(
    "餐饮" to "Food", "超市" to "Groceries", "外卖" to "Takeaway", "餐厅" to "Restaurants",
    "咖啡饮料" to "Coffee & drinks", "零食酒水" to "Snacks & alcohol",
    "交通" to "Transport", "公共交通" to "Public transport", "打车" to "Taxi", "加油停车" to "Fuel & parking",
    "机票火车" to "Flights & trains", "共享单车" to "Bike share",
    "购物" to "Shopping", "日用品" to "Household", "服饰" to "Clothing", "电子产品" to "Electronics", "美妆个护" to "Beauty & care",
    "住房" to "Housing", "房租" to "Rent", "水电网" to "Utilities & internet", "家居" to "Home", "手机话费" to "Phone bill",
    "娱乐" to "Entertainment", "电影演出" to "Movies & shows", "游戏" to "Games", "旅行" to "Travel",
    "影音制品" to "Music & video", "运动健身" to "Sports & fitness", "兴趣爱好" to "Hobbies",
    "医疗" to "Health", "药品" to "Medicine", "看病" to "Doctor",
    "订阅" to "Subscriptions", "AI 服务" to "AI services", "影音会员" to "Streaming", "软件云服务" to "Software & cloud",
    "新闻阅读" to "News & reading",
    "教育" to "Education", "课程" to "Courses", "书籍" to "Books",
    "人情" to "Social", "礼物" to "Gifts", "红包" to "Red packets", "请客" to "Treating others",
    "金融" to "Finance", "手续费" to "Fees", "利息" to "Interest", "税费" to "Taxes",
    "其他" to "Other", "未分类" to "Uncategorized",
    "工资" to "Salary", "奖金" to "Bonus", "退款" to "Refunds", "报销" to "Reimbursement", "转账收入" to "Transfers in",
    "利息理财" to "Interest & investing", "二手转卖" to "Resale", "其他收入" to "Other income",
)

/** 分类显示名：英文界面下内置分类显示英文，其它原样 */
fun catName(name: String): String = if (Lang.english) CATEGORY_EN[name] ?: name else name

@JvmName("catNameOrNull")
fun catName(name: String?): String? = name?.let { catName(it) }

/** 内置默认账户的中英文名：数据库里存中文，英文界面下没改过名的显示英文（和内置分类一样） */
private val ACCOUNT_NAMES = listOf("支付宝" to "Alipay", "微信" to "WeChat", "现金" to "Cash")

fun accName(name: String): String =
    if (Lang.english) ACCOUNT_NAMES.firstOrNull { it.first == name }?.second ?: name else name

@JvmName("accNameOrNull")
fun accName(name: String?): String? = name?.let { accName(it) }

/** 通知来源的英文名（规则文件里写的是中文名） */
private val SOURCE_EN = mapOf("支付宝" to "Alipay", "微信支付" to "WeChat Pay", "手动" to "Manual")

fun sourceLabel(name: String): String = if (Lang.english) SOURCE_EN[name] ?: name else name
