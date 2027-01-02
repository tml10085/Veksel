package app.veksel.data

/** 第一次打开时建的默认分类（通用一套，之后可以在分类管理里改）和默认账户 */
object DefaultData {
    /**
     * 默认分类的版本。改了下面的列表就加 1：已经在用的 app 启动时只会补上缺的分类（按名字找），
     * 不删、不改用户已有的；每个版本只补一次，用户以后改名或归档的不会被加回来。
     */
    const val CATEGORY_VERSION = 3

    val expense: List<Pair<String, List<String>>> = listOf(
        "餐饮" to listOf("超市", "外卖", "餐厅", "咖啡饮料", "零食酒水"),
        "交通" to listOf("公共交通", "打车", "加油停车", "机票火车", "共享单车"),
        "购物" to listOf("日用品", "服饰", "电子产品", "美妆个护"),
        "住房" to listOf("房租", "水电网", "家居", "手机话费"),
        // 影音制品：CD、专辑、黑胶、蓝光、数字专辑等实体或单次购买
        "娱乐" to listOf("电影演出", "游戏", "旅行", "影音制品", "运动健身", "兴趣爱好"),
        "医疗" to listOf("药品", "看病"),
        // AI 服务：ChatGPT、Claude、DeepSeek 等；影音会员：Netflix、Spotify 等
        "订阅" to listOf("AI 服务", "影音会员", "软件云服务", "新闻阅读"),
        "教育" to listOf("课程", "书籍"),
        "人情" to listOf("礼物", "红包", "请客"),
        // 银行和换汇手续费、利息、税
        "金融" to listOf("手续费", "利息", "税费"),
        "其他" to listOf(),
    )

    val income: List<String> = listOf("工资", "奖金", "红包", "退款", "报销", "转账收入", "利息理财", "二手转卖", "其他收入")

    /** 默认账户：名字按第一次打开时的界面语言起（之后就是用户的数据，不再跟着语言变） */
    val accounts: List<Account> get() = listOf(
        Account(name = "Revolut", currency = "DKK", sourceIds = "revolut,googlewallet", sortOrder = 0),
        Account(name = app.veksel.tr("支付宝", "Alipay"), currency = "CNY", sourceIds = "alipay", sortOrder = 1),
        Account(name = app.veksel.tr("微信", "WeChat"), currency = "CNY", sourceIds = "wechat", sortOrder = 2),
        Account(name = "MobilePay", currency = "DKK", sourceIds = "mobilepay", sortOrder = 3),
        Account(name = "Danske Bank", currency = "DKK", sortOrder = 4),
        Account(name = app.veksel.tr("现金", "Cash"), currency = "DKK", sortOrder = 5),
    )
}
