package app.veksel.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 账户详情页每笔的余额变化：和余额查询同一套算法 */
class BalanceDeltaTest {
    private fun row(
        kind: TxKind, amount: Long, currency: String = "DKK", accountId: Long = 1, accountCurrency: String = "DKK",
        toAccountId: Long? = null, toAccountCurrency: String? = null, toAmount: Long? = null, accountAmount: Long? = null,
    ) = TransactionRow(
        id = 1, kind = kind, amountMinor = amount, currency = currency,
        toAccountId = toAccountId, toAccountName = null, toAccountCurrency = toAccountCurrency, toAmountMinor = toAmount,
        merchant = null, note = null, occurredAt = 0, origin = TxOrigin.MANUAL, accountName = "A", categoryName = null,
        accountId = accountId, categoryId = null, rateToBase = null, baseCurrency = null, categoryIcon = null,
        accountAmountMinor = accountAmount, accountCurrency = accountCurrency,
    )

    @Test fun sameCurrency() {
        assertEquals(-2500L, row(TxKind.EXPENSE, 2500).balanceDelta(1))
        assertEquals(10000L, row(TxKind.INCOME, 10000).balanceDelta(1))
        assertEquals(-300L, row(TxKind.ADJUST, -300).balanceDelta(1))
    }

    @Test fun foreignNeedsAccountAmount() {
        assertNull(row(TxKind.EXPENSE, 1800, currency = "CNY").balanceDelta(1))
        assertEquals(-1712L, row(TxKind.EXPENSE, 1800, currency = "CNY", accountAmount = 1712).balanceDelta(1))
    }

    @Test fun transfersBothSides() {
        val t = row(TxKind.TRANSFER, 10000, toAccountId = 2, toAccountCurrency = "EUR", toAmount = 1335)
        assertEquals(-10000L, t.balanceDelta(1))
        assertEquals(1335L, t.balanceDelta(2))
        val same = row(TxKind.TRANSFER, 5000, toAccountId = 3, toAccountCurrency = "DKK")
        assertEquals(5000L, same.balanceDelta(3))
        assertNull(same.balanceDelta(9))
    }
}
