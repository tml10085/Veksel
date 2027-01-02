package app.veksel.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 页面栈存成文字后能原样读回来（装更新后回到原来的子页面） */
class RouteCodecTest {
    @Test fun everyRouteRoundTrips() {
        val all = listOf(
            Route.Home, Route.EditTx(12, 0, false), Route.EditTx(0, 34, true), Route.EditAccount(5),
            Route.AccountDetail(7), Route.Debug, Route.RawDetail(99), Route.Fx, Route.Categories, Route.Report,
        )
        all.forEach { assertEquals(it, decodeRoute(encodeRoute(it))) }
    }

    @Test fun unknownOrBrokenIsDropped() {
        assertNull(decodeRoute("Nope"))
        assertNull(decodeRoute("EditAccount:x"))
        assertNull(decodeRoute("RawDetail"))
    }
}
