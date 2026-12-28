package app.veksel.data

/** 第一次打开时建的默认分类（通用一套，之后可以在分类管理里改）和默认账户 */
object DefaultData {
    val expense: List<Pair<String, List<String>>> = listOf(
        "餐饮" to listOf("超市", "外卖", "餐厅", "咖啡饮料"),
        "交通" to listOf("公共交通", "打车", "加油停车", "机票火车"),
        "购物" to listOf("日用品", "服饰", "电子产品"),
        "住房" to listOf("房租", "水电网", "家居"),
        "娱乐" to listOf("电影演出", "游戏", "旅行"),
        "医疗" to listOf("药品", "看病"),
        "订阅" to listOf(),
        "教育" to listOf(),
        "人情" to listOf("礼物", "红包"),
        "其他" to listOf(),
    )

    val income: List<String> = listOf("工资", "退款", "转账收入", "其他收入")

    val accounts: List<Account> = listOf(
        Account(name = "Revolut", currency = "DKK", sourceIds = "revolut,googlewallet", sortOrder = 0),
        Account(name = "支付宝", currency = "CNY", sourceIds = "alipay", sortOrder = 1),
        Account(name = "微信", currency = "CNY", sourceIds = "wechat", sortOrder = 2),
        Account(name = "MobilePay", currency = "DKK", sourceIds = "mobilepay", sortOrder = 3),
        Account(name = "Danske Bank", currency = "DKK", sortOrder = 4),
        Account(name = "现金", currency = "DKK", sortOrder = 5),
    )
}
