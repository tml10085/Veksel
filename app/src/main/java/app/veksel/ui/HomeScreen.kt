package app.veksel.ui

import app.veksel.tr

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.veksel.vekselApp
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.launch

/** 底栏三个标签：账单 / 账户 / 我的。待确认并入账单页顶部的横幅。 */
const val TAB_BILLS = 0
const val TAB_ACCOUNTS = 1
const val TAB_ME = 2

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(nav: NavState) {
    val context = LocalContext.current
    val repo = context.vekselApp.repo
    val c = V.colors
    val pendingCount by remember { repo.observeOpenPendingCount() }.collectAsState(initial = 0)
    val updater = context.vekselApp.updater
    val update by updater.state.collectAsState()
    // 回到 app 时也看看今天查过更新没有（进程一直活着时 onCreate 不会再跑）
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { updater.checkIfDue() }
    val tab = nav.tab.intValue.coerceIn(TAB_BILLS, TAB_ME)
    var showPending by rememberSaveable { mutableStateOf(false) }
    val haze = rememberHazeState()
    // 三个页面左右滑动切换；点底栏时滑过去
    val pager = rememberPagerState(initialPage = tab) { 3 }
    LaunchedEffect(pager.settledPage) { if (nav.tab.intValue != pager.settledPage) nav.tab.intValue = pager.settledPage }
    LaunchedEffect(tab) { if (pager.currentPage != tab) pager.animateScrollToPage(tab) }

    // 往下滚（手指往上推）时收起底栏、底部渐变和「记一笔」按钮，往上滚或滚到底时再出来。
    // 平时多看几行；手机长截屏时底栏一直收着，系统拼图不会被会变的毛玻璃底栏干扰。
    var barShown by remember { mutableStateOf(true) }
    LaunchedEffect(tab) { barShown = true }
    val barScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -BAR_SCROLL_THRESHOLD) barShown = false
                else if (available.y > BAR_SCROLL_THRESHOLD) barShown = true
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                // 已经滚到底、还在往下推：没有内容可看了，把底栏放出来
                if (available.y < -BAR_SCROLL_THRESHOLD && consumed.y == 0f) barShown = true
                return Offset.Zero
            }
        }
    }
    val hide by animateFloatAsState(if (barShown) 0f else 1f, tween(220), label = "bar")

    Box(Modifier.fillMaxSize().background(c.bg)) {
        // 页面内容标记为毛玻璃的来源，底栏把它模糊后透出来
        Box(Modifier.fillMaxSize().background(c.bg).hazeSource(haze).nestedScroll(barScroll)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 2) { page ->
        when (page) {
            TAB_BILLS -> TransactionsTab(
                onOpen = { nav.push(Route.EditTx(txId = it)) },
                onSetup = { nav.tab.intValue = TAB_ME },
                pendingCount = pendingCount,
                onOpenPending = { showPending = true },
                onReport = { nav.push(Route.Report) },
            )
            TAB_ACCOUNTS -> AccountsTab(
                onOpen = { nav.push(Route.AccountDetail(it)) },
                onAdd = { nav.push(Route.EditAccount()) },
            )
            else -> SettingsTab(
                onDebug = { nav.push(Route.Debug) },
                onFx = { nav.push(Route.Fx) },
                onCategories = { nav.push(Route.Categories) },
            )
        }
        }
        }

        BottomScrim(Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = 1f - hide })

        if (tab == TAB_BILLS) {
            RecordButton(
                Modifier.align(Alignment.BottomEnd)
                    // 移出屏幕（点击区域也跟着移走，不会挡住列表）
                    .graphicsLayer { translationY = hide * HIDE_DISTANCE.toPx(); alpha = 1f - hide }
                    .navigationBarsPadding().padding(end = 16.dp, bottom = FabBottomGap),
            ) {
                // 和控制中心磁贴是同一个速记面板
                context.startActivity(Intent(context, QuickRecordActivity::class.java))
            }
        }

        VFloatingNavBar(
            items = listOf(
                NavItem(tr("账单", "Bills"), VIcons.Bills, dot = pendingCount > 0),
                NavItem(tr("账户", "Accounts"), VIcons.Accounts),
                NavItem(tr("我的", "Me"), VIcons.Me, dot = update.found != null),
            ),
            selected = tab,
            onSelect = { nav.tab.intValue = it },
            position = { pager.currentPage + pager.currentPageOffsetFraction },
            modifier = Modifier.align(Alignment.BottomCenter)
                .graphicsLayer { translationY = hide * size.height },
            haze = haze,
        )
    }

    if (showPending) {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        ModalBottomSheet(
            onDismissRequest = { showPending = false },
            sheetState = sheet,
            containerColor = c.bg,
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        ) {
            Text(tr("待确认", "To confirm"), Modifier.padding(start = 20.dp, bottom = 4.dp), fontSize = 18.sp,
                fontWeight = FontWeight.Bold, color = c.text)
            PendingTab(
                Modifier.fillMaxWidth(),
                onEdit = { id, offset ->
                    scope.launch { sheet.hide() }.invokeOnCompletion {
                        showPending = false
                        nav.push(Route.EditTx(pendingId = id, offset = offset))
                    }
                },
            )
        }
    }
}

/** 一次滚动超过这么多像素才切换底栏显示，避免手指轻微抖动时闪 */
private const val BAR_SCROLL_THRESHOLD = 4f

/** 收起时「记一笔」按钮往下移的距离（足够移出屏幕） */
private val HIDE_DISTANCE = 240.dp

/** 「记一笔」按钮：MD 是带字的圆角按钮，HyperOS 是圆形 + 号 */
@Composable
private fun RecordButton(modifier: Modifier, onClick: () -> Unit) {
    val c = V.colors
    if (V.hyper) {
        Box(
            modifier.size(54.dp)
                .shadow(10.dp, CircleShape, ambientColor = c.primary.copy(alpha = 0.3f), spotColor = c.primary.copy(alpha = 0.3f))
                .clip(CircleShape).background(c.primary).clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(VIcons.Plus, tr("记一笔", "Record"), Modifier.size(26.dp), tint = c.onPrimary)
        }
    } else {
        val shape = RoundedCornerShape(18.dp)
        // 主色是墨黑（深色模式是浅灰白）：阴影一律用黑色，深色模式里浅色阴影会像一圈光晕
        val shadow = Color.Black.copy(alpha = if (c.dark) 0.5f else 0.25f)
        Row(
            modifier
                .shadow(10.dp, shape, ambientColor = shadow, spotColor = shadow)
                .clip(shape).background(c.primary).clickable(onClick = onClick)
                .padding(start = 14.dp, end = 18.dp, top = 13.dp, bottom = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(VIcons.Plus, null, Modifier.size(18.dp), tint = c.onPrimary)
            Text(tr("记一笔", "Record"), Modifier.padding(start = 6.dp), color = c.onPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}
