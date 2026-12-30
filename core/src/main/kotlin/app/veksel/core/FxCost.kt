package app.veksel.core

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * 一次换汇：付出 [paidMinor] 的 [paidCurrency]，换到 [gotMinor] 的 [gotCurrency]。
 * - 跨币种转账：付出 = 转出金额，换到 = 转入到账金额；
 * - 外币消费：付出 = 账户实际扣的钱（账户币种），换到 = 商户收的钱（交易币种）；
 * - 外币收入（例如外币退款）：付出 = 对方付的外币，换到 = 账户实际入账。
 */
data class FxLeg(
    val paidMinor: Long,
    val paidCurrency: String,
    val gotMinor: Long,
    val gotCurrency: String,
)

data class FxCostResult(
    /** 实际汇率：1 付出币种换到多少换到币种 */
    val effectiveRate: BigDecimal,
    /** 当天的中间价（欧洲央行参考汇率或手填汇率），同一个方向 */
    val midRate: BigDecimal,
    /** 换汇成本，付出币种的最小单位：正的是亏了，负的是比中间价还划算 */
    val costMinor: Long,
    /** 成本占付出金额的比例：0.012 = 1.2% */
    val ratio: BigDecimal,
)

/**
 * 换汇成本：按中间价，换到的钱值多少付出币种；实际付出的比它多出来的部分就是成本（手续费 + 汇率加价）。
 * 成本 = 付出 − 换到 ÷ 中间价。
 */
object FxCost {
    private val MC = MathContext(16, RoundingMode.HALF_EVEN)

    /** [mid] 是 1 付出币种 = ? 换到币种。同币种、金额不是正数、没有中间价时返回 null */
    fun compute(leg: FxLeg, mid: BigDecimal?): FxCostResult? {
        if (mid == null || mid.signum() <= 0) return null
        if (leg.paidMinor <= 0 || leg.gotMinor <= 0) return null
        if (leg.paidCurrency.equals(leg.gotCurrency, ignoreCase = true)) return null
        val paid = Money.fromMinor(leg.paidMinor, leg.paidCurrency)
        val got = Money.fromMinor(leg.gotMinor, leg.gotCurrency)
        val worth = got.divide(mid, MC)
        val cost = paid.subtract(worth)
        val digits = Money.fractionDigits(leg.paidCurrency)
        val costMinor = cost.setScale(digits, RoundingMode.HALF_EVEN).movePointRight(digits).longValueExact()
        return FxCostResult(
            effectiveRate = got.divide(paid, MC),
            midRate = mid,
            costMinor = costMinor,
            ratio = cost.divide(paid, MC),
        )
    }

    /** 显示用的百分比，例如 0.01234 → "1.23%"，−0.002 → "-0.20%" */
    fun percent(ratio: BigDecimal): String =
        ratio.movePointRight(2).setScale(2, RoundingMode.HALF_EVEN).toPlainString() + "%"

    /** 显示用的汇率：有效数字 6 位左右，去掉末尾的 0 */
    fun rateText(rate: BigDecimal): String {
        val r = rate.round(MathContext(6, RoundingMode.HALF_EVEN)).stripTrailingZeros()
        return if (r.scale() < 0) r.setScale(0).toPlainString() else r.toPlainString()
    }
}
