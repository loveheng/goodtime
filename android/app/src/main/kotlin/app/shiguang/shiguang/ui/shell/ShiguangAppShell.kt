package app.shiguang.shiguang.ui.shell

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ListAlt
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.foundation.interaction.InteractionSource
import kotlin.math.roundToInt
import app.shiguang.core.tokens.StMotion
import app.shiguang.shiguang.ui.theme.ShiguangMotion
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.compose.foundation.layout.size
import app.shiguang.core.tokens.StScale
import app.shiguang.core.tokens.StUi
import app.shiguang.shiguang.ui.nav.ShellTopBarKind
import app.shiguang.shiguang.ui.nav.ShellTopBarSpec
import app.shiguang.shiguang.ui.nav.ShiguangTopBars
import app.shiguang.shiguang.ShiguangApplication
import app.shiguang.shiguang.ui.component.ShiguangScaffold
import app.shiguang.shiguang.ui.component.ShiguangSnackbarHost
import app.shiguang.shiguang.ui.component.ShiguangSnackbarDuration
import app.shiguang.shiguang.ui.component.showShiguangSnackbar
import app.shiguang.shiguang.ui.nav.ShiguangNavHost
import app.shiguang.shiguang.ui.nav.ShiguangRoute
import app.shiguang.shiguang.ui.nav.navigateTab
import app.shiguang.shiguang.ui.plans.PlansPage
import app.shiguang.shiguang.ui.plans.PlansViewModel
import app.shiguang.shiguang.ui.plan.PlanBackgroundPage
import app.shiguang.shiguang.ui.plan.PlanBackgroundViewModel
import app.shiguang.shiguang.ui.plan.PlanDetailPage
import app.shiguang.shiguang.ui.plan.PlanDetailViewModel
import app.shiguang.shiguang.ui.plan.PlanFactsPage
import app.shiguang.shiguang.ui.plan.PlanFactsViewModel
import app.shiguang.shiguang.ui.blocksheet.BlockSheet
import app.shiguang.shiguang.ui.blocksheet.NewBlockSheet
import app.shiguang.shiguang.ui.factsheet.FactMountSheet
import app.shiguang.shiguang.ui.factsheet.FactSheetsViewModel
import app.shiguang.shiguang.ui.factsheet.FactVoucherSheet
import app.shiguang.shiguang.ui.settings.ExceptionsSettingsPage
import app.shiguang.shiguang.ui.settings.PrefsSettingsPage
import app.shiguang.shiguang.ui.settings.RhythmSettingsPage
import app.shiguang.shiguang.ui.settings.SettingsPage
import app.shiguang.shiguang.ui.settings.SettingsViewModel
import app.shiguang.shiguang.ui.mcp.McpSettingsPage
import app.shiguang.shiguang.ui.settings.SubpagesViewModel
import app.shiguang.shiguang.ui.update.UpdatePage
import app.shiguang.shiguang.ui.schedule.QuickNoteDraft
import app.shiguang.shiguang.ui.schedule.SchedulePage
import app.shiguang.shiguang.ui.schedule.TodayViewModel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import app.shiguang.core.model.SettingsKeys
import kotlinx.serialization.json.contentOrNull

/** 空 indication：底部 Tab 按下即切、去 M3 涟漪反弹（2026-12-28 六次拍板）。 */
private object NoRippleIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = NoRippleNode
    override fun hashCode(): Int = System.identityHashCode(this)
    override fun equals(other: Any?): Boolean = other === this
}

private object NoRippleNode : Modifier.Node(), DrawModifierNode {
    override fun ContentDrawScope.draw() = drawContent()
}

/**
 * 主框架壳（routing_map OP1/OP4 拍板：三顶层 destination，本件=bottomBar+FAB 宿主；
 * §A 转正清单）：底部三 Tab「日程｜清单｜设置」+ 右下角快记 FAB 两 Tab 常驻（守卫
 * 态不撤=快记永不关门平移；设置页无 FAB）+ AppBar 标题随 Tab + AI 建言推送面
 * （suggestion bus → SnackBar 8s+「去设置」跳设置 Tab）。
 * 今日页反馈面（命令/快记事件）在本壳统一消费——组件零直调 Snackbar。
 * Plans/Settings 两 Tab 内容区暂空占位（随 N7/N8 接页，不落文案）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShiguangAppShell(modifier: Modifier = Modifier) {
    val container = (LocalContext.current.applicationContext as ShiguangApplication).container
    val nav = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var floatingSnackbar by remember { mutableStateOf(false) }
    // ui-design §3.1（2026-11-18 拍板）：下滑隐藏/上滑重现改为设置项 nav_auto_hide（默认关=常驻）
    var navBarVisible by remember { mutableStateOf(true) }
    // 错误底色状态（update_page 转正清单 §A：error 口径 SnackBar——壳层统一提升）
    var errorSnackbar by remember { mutableStateOf(false) }
    val vm: TodayViewModel = viewModel(factory = TodayViewModel.factory)
    val plansVm: PlansViewModel = viewModel(factory = PlansViewModel.factory)
    val settingsVm: SettingsViewModel = viewModel(factory = SettingsViewModel.factory)
    // nav_auto_hide（uiOnly，默认 false=常驻）：开启时才挂滚动隐现连接（设置变更重挂连接）
    val settingsUi by settingsVm.uiState.collectAsState()
    val navAutoHide = (settingsUi.settings?.get(SettingsKeys.NAV_AUTO_HIDE) as? JsonPrimitive)
        ?.contentOrNull == "true"
    val navBarScrollConnection = remember(navAutoHide) {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPreScroll(
                available: androidx.compose.ui.geometry.Offset,
                source: androidx.compose.ui.input.nestedscroll.NestedScrollSource,
            ): androidx.compose.ui.geometry.Offset {
                if (!navAutoHide) {
                    navBarVisible = true // 关闭开关（或默认）：强制常驻
                    return androidx.compose.ui.geometry.Offset.Zero
                }
                val dy = available.y
                if (dy < -40f) navBarVisible = false // 下滑内容→隐
                else if (dy > 40f) navBarVisible = true // 上滑→回
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }
    val subpagesVm: SubpagesViewModel = viewModel(factory = SubpagesViewModel.factory)
    // 浮层族宿主（D25 轮；B7 丢失点 #9：rememberSaveable 进程死亡可恢复——
    // NewBlockRequest 例外见下）
    val factSheetsVm: FactSheetsViewModel = viewModel(factory = FactSheetsViewModel.factory)
    var quickNoteInitial by rememberSaveable(stateSaver = quickNoteDraftSaver) {
        mutableStateOf<QuickNoteDraft?>(null)
    }
    var showQuickNote by rememberSaveable { mutableStateOf(false) }
    var blockSheetBlock by rememberSaveable(stateSaver = scheduleBlockSaver()) {
        mutableStateOf<app.shiguang.core.model.ScheduleBlock?>(null)
    }
    // NewBlockRequest 持 ScheduleDayData 装配数据（非 Bundleable）——进程死亡后由
    // 用户重唤新建 sheet，代价近零，故保留 remember 不做 saver。
    var newSheetReq by remember { mutableStateOf<NewBlockRequest?>(null) }
    var mountFactId by rememberSaveable { mutableStateOf<String?>(null) }
    var shellVoucher by rememberSaveable(stateSaver = artifactSaver()) {
        mutableStateOf<app.shiguang.core.model.Artifact?>(null)
    }
    // 手势·换乘候选选择面（D6 拍板：左滑过卡点呼出「换件轻松的？」候选列表显式挑选）
    var swapReq by rememberSaveable(stateSaver = swapRequestSaver()) {
        mutableStateOf<Pair<app.shiguang.core.model.ScheduleBlock, List<app.shiguang.core.model.Plan>>?>(null)
    }
    // 丢失点 #8：浮层逐层返回（嵌套浮层 BackHandler 逐层压栈消费，禁止透传页面级返回；
    // 后注册者优先=天然 LIFO——宿主 composition 序即层级）
    androidx.activity.compose.BackHandler(enabled = showQuickNote) {
        showQuickNote = false
        quickNoteInitial = null
        vm.onSheetClosed()
    }
    androidx.activity.compose.BackHandler(enabled = blockSheetBlock != null) { blockSheetBlock = null }
    androidx.activity.compose.BackHandler(enabled = newSheetReq != null) { newSheetReq = null }
    androidx.activity.compose.BackHandler(enabled = mountFactId != null) { mountFactId = null }
    androidx.activity.compose.BackHandler(enabled = shellVoucher != null) { shellVoucher = null }
    androidx.activity.compose.BackHandler(enabled = swapReq != null) { swapReq = null }

    // 今日页反馈面（D15 事件面）：四档时长消费；浮动=快记 1s FAB 净空；打卡撤销=restore_block
    LaunchedEffect(vm) {
        vm.events.collect { e ->
            floatingSnackbar = e.floating
            errorSnackbar = e.error
            val result = snackbarHostState.showShiguangSnackbar(
                e.message,
                ShiguangSnackbarDuration.fromMs(e.durationMs),
                actionLabel = e.actionLabel,
            )
            if (result == SnackbarResult.ActionPerformed && e.actionUndoBlockId != null) {
                // B7 清 !!：undo 字段缺失=事件畸形，跳过该次撤销不崩溃
                val blockId = e.actionUndoBlockId ?: return@collect
                vm.blockRestore(blockId, e.actionUndoBlockToStatus ?: app.shiguang.core.model.ScheduleBlock.STATUS_CONFIRMED)
            }
            // 挤压重算整体撤销（#2 §7「可一键撤销」）：预像缺失=畸形，跳过不崩溃
            if (result == SnackbarResult.ActionPerformed && e.actionUndoReflow != null) {
                val undo = e.actionUndoReflow ?: return@collect
                vm.blockUndoReflow(undo)
            }
            // 融化补记（§5.4 Day-2 附问）：补记动作=按原块时段 retro_log 逆向记账
            if (result == SnackbarResult.ActionPerformed && e.actionRetroPlanId != null) {
                val retroDate = e.actionRetroDate ?: return@collect
                val retroStart = e.actionRetroStartMin ?: return@collect
                val retroEnd = e.actionRetroEndMin ?: return@collect
                vm.retroLogMelted(
                    date = retroDate,
                    startMin = retroStart,
                    endMin = retroEnd,
                    planId = e.actionRetroPlanId,
                    label = e.actionRetroLabel,
                )
            }
        }
    }
    // 通关卡族反馈面（fact_sheet.md §C–§E：挂载/改挂/删除/复制事件）
    LaunchedEffect(factSheetsVm) {
        factSheetsVm.events.collect { e ->
            floatingSnackbar = e.floating
            errorSnackbar = e.error
            snackbarHostState.showShiguangSnackbar(e.message, ShiguangSnackbarDuration.fromMs(e.durationMs))
        }
    }
    // 分享入册→挂载 sheet 唤起（GateViewModel.mountedBus → 容器总线上抛，浮层族轮 D25 接线）
    LaunchedEffect(Unit) {
        container.mountedFactId.collect { mountFactId = it }
    }
    // 清单页反馈面（N7）：归档撤销（ActionPerformed→undoArchive）/失败 3s
    LaunchedEffect(plansVm) {
        plansVm.events.collect { e ->
            floatingSnackbar = e.floating
            errorSnackbar = e.error
            val result = snackbarHostState.showShiguangSnackbar(
                e.message,
                ShiguangSnackbarDuration.fromMs(e.durationMs),
                actionLabel = e.actionLabel,
            )
            if (result == SnackbarResult.ActionPerformed && e.actionUndoPlanId != null) {
                plansVm.undoArchive(e.actionUndoPlanId ?: return@collect, e.actionUndoVersion ?: 0L)
            }
        }
    }
    // 设置页反馈面（N8a）：采纳/复制事件
    LaunchedEffect(settingsVm) {
        settingsVm.events.collect { e ->
            floatingSnackbar = e.floating
            errorSnackbar = e.error
            snackbarHostState.showShiguangSnackbar(e.message, ShiguangSnackbarDuration.fromMs(e.durationMs))
        }
    }
    // 基线采集浮层面（capture stage3/4 open_overlay → 合成态截图；release 无发射方）：
    // block_sheet 族=种子块（id=baseline_ov_a）唤 BlockSheet；fact_sheet 族挂账随验收轮
    LaunchedEffect(Unit) {
        container.baselineOverlayBus.collect { req ->
            when (req.split(":").firstOrNull()) {
                "block_sheet", "block_sheet_edit" -> {
                    val blocks = vm.uiState.value.data?.blocks.orEmpty()
                    blockSheetBlock = blocks.firstOrNull { it.id == "baseline_ov_a" }
                        ?: blocks.firstOrNull { it.status == "proposed" || it.status == "confirmed" }
                }
            }
        }
    }
    // 调试走查导航面（NativeDebugBridgeWiring nav 动作 → 路由；release 无发射方）
    LaunchedEffect(Unit) {
        container.navRequests.collect { route ->
            if (route == ShiguangRoute.Today || route == ShiguangRoute.Plans || route == ShiguangRoute.Settings) {
                nav.navigateTab(route)
            } else {
                nav.navigate(route)
            }
        }
    }
    // AI 建言推送面（§A）：suggest_user_setting → SnackBar 8s + 「去设置」跳设置 Tab
    LaunchedEffect(Unit) {
        container.suggestionBus.collect { s ->
            val key = (s["key"] as? JsonPrimitive)?.contentOrNull ?: ""
            val reason = (s["reason"] as? JsonPrimitive)?.contentOrNull ?: ""
            floatingSnackbar = false
            val result = snackbarHostState.showShiguangSnackbar(
                "AI 建议修改「$key」：$reason",
                duration = ShiguangSnackbarDuration.SEC8,
                actionLabel = "去设置",
            )
            if (result == SnackbarResult.ActionPerformed) {
                nav.navigateTab(ShiguangRoute.Settings)
            }
        }
    }

    val backStack by nav.currentBackStackEntryAsState()
    val destRoute = backStack?.destination?.route ?: ""
    // 归族收口（ShellRouteFamily 纯函数，与 ShiguangTopBars 顶栏表联合对拍）：
    // 子路由归入所属 Tab，杜绝 11-18「标题/底部选中恒落设置 else 分支」的归族型残留。
    val shellTab = app.shiguang.shiguang.ui.nav.ShellRouteFamily.tabOf(destRoute)
    val isTodayFamily = shellTab == app.shiguang.shiguang.ui.nav.ShellTab.TODAY
    val isPlans = shellTab == app.shiguang.shiguang.ui.nav.ShellTab.PLANS
    val isPrimaryTab = app.shiguang.shiguang.ui.nav.ShellRouteFamily.isPrimaryTab(destRoute)

    ShiguangScaffold(
        modifier = modifier,
        snackbarHostState = snackbarHostState,
        snackbarHost = {
            // 浮动 SnackBar（FAB 净空 §3.2 层叠规则）：快记 1s 提交反馈避让右下角 FAB
            if (floatingSnackbar) {
                Box(Modifier.padding(bottom = StScale.fabClearanceDp.dp, start = StScale.insetLg.dp, end = StScale.insetLg.dp)) {
                    ShiguangSnackbarHost(
                        snackbarHostState,
                        containerColorOverride = if (errorSnackbar) MaterialTheme.colorScheme.error else null,
                    )
                }
            } else {
                ShiguangSnackbarHost(
                    snackbarHostState,
                    containerColorOverride = if (errorSnackbar) MaterialTheme.colorScheme.error else null,
                )
            }
        },
        topBar = {
            // C 方案（2026-11-24 拍板）：壳层顶栏恒驻——TopAppBar 高度恒定（M3 内置
            // statusBars 避让），内容按路由键 AnimatedContent 纯 fade 切换（无收展/无
            // 位移，维持 2026-11-23「不做收缩/收展类退出动画」拍板）。Scaffold padding.top
            // 全程恒定 → Tab↔子路由转场零布局瞬变；子路由返回键统一壳层承载。
            //
            // 顶栏淡变时序跟随内容转场语义（2026-12-28 修「协同日程→日程」等跨族
            // PUSH/POP 顶栏残影）：旧版写死顺序淡变 120ms（60+60）只对 Tab↔Tab 成立；
            // PUSH/POP 内容转场 220ms，顶栏若仍 120ms 则时长错位——旧标题在内容已就位后
            // 残留半透明残像（真机实证 f04 帧顶栏「协同日程」淡影）。现按目标路由 kind
            // 分派，**两档均顺序淡变**（旧标题先淡出至透明、新标题后淡入，两标题前景零
            // 时间重叠=不叠印；同时淡变会致两标题交叉淡化共存，12-28 已实证否）：
            //   TAB（平级）→ 顺序淡变 240ms（120+120，与内容 navTabCoverMs 同窗，2026-12-28 五次拍板 160→240）
            //   BACK/CLOSE（层级）→ 顺序淡变 220ms（110+110，与内容 navPushMs 同窗，消 chrome 错位）
            // 曲线统一 navDecelerate（四次拍板）：起点斜率 3 点击即动，消 fastOutSlowIn 起点斜率 0 的延迟感。
            val tabHalfMs = StMotion.navTitleFadeMs / 2
            val tabFadeSpec = tween<Float>(tabHalfMs, easing = ShiguangMotion.navDecelerate)
            val tabFadeInSpec = tween<Float>(tabHalfMs, delayMillis = tabHalfMs, easing = ShiguangMotion.navDecelerate)
            val pushHalfMs = StMotion.navPushMs / 2
            val pushFadeSpec = tween<Float>(pushHalfMs, easing = ShiguangMotion.navDecelerate)
            val pushFadeInSpec = tween<Float>(pushHalfMs, delayMillis = pushHalfMs, easing = ShiguangMotion.navDecelerate)
            AnimatedContent(
                // spec 与 entry 配对：转场淡出帧须按「旧态自己的 entry」解析动态状态
                // （toRoute 必须与 spec 匹配；对新 entry 解析旧 spec 会 route 不匹配）
                targetState = ShiguangTopBars.resolve(destRoute) to backStack,
                // 时序按目标路由 kind 分派：targetState.first 即 resolve 产出的 ShellTopBarSpec，
                // 直接读 .kind——TAB=顺序淡变 240ms / BACK·CLOSE=顺序淡变 220ms。禁反查表/自造方向判定。
                transitionSpec = {
                    if (targetState.first.kind == ShellTopBarKind.TAB) {
                        fadeIn(tabFadeInSpec) togetherWith fadeOut(tabFadeSpec)
                    } else {
                        fadeIn(pushFadeInSpec) togetherWith fadeOut(pushFadeSpec)
                    }
                },
                label = "shellTopBar",
            ) { (spec, barEntry) ->
                ShellTopAppBar(spec = spec, entry = barEntry, nav = nav)
            }
        },
        bottomBar = {
            // ui-design §3.1（2026-11-18 拍板）：64dp 仅图标（无标签，双层结构在 64dp 含手势带内裁切）
            // + 下滑隐藏/上滑重现（scroll-aware chrome，slide 动效）
            // 底栏隐现时长与 Tab 内容转场同窗（navTabCoverMs=240，2026-12-28 验证轮修
            // 漏改——旧版沿用 navTabFadeMs=120 与顶栏 240ms 不同窗，chrome 节奏错位）
            val navBarShiftPx = with(LocalDensity.current) { StMotion.navChromeShiftDp.dp.toPx().roundToInt() }
            val chromeSpec = tween<Float>(StMotion.navTabCoverMs, easing = ShiguangMotion.navDecelerate)
            val chromeOffsetSpec = tween<IntOffset>(StMotion.navTabCoverMs, easing = ShiguangMotion.navDecelerate)
            val navBarOrigin = TransformOrigin(0.5f, 1f)
            AnimatedVisibility(
                visible = navBarVisible,
                enter = fadeIn(chromeSpec) +
                    slideInVertically(chromeOffsetSpec) { navBarShiftPx } +
                    scaleIn(chromeSpec, initialScale = StMotion.navChromeScaleInitial, transformOrigin = navBarOrigin),
                exit = fadeOut(chromeSpec) +
                    slideOutVertically(chromeOffsetSpec) { navBarShiftPx } +
                    scaleOut(chromeSpec, targetScale = StMotion.navChromeScaleInitial, transformOrigin = navBarOrigin),
            ) {
                // 按下即切（2026-12-28 六次拍板，修「按钮按下反弹之后页面才开始切换」）：
                // M3 NavigationBarItem 的 ripple 在 DOWN 扩散、onClick 导航在 UP 触发，
                // 造成「先看到按钮反弹、页面才动」的空档。局部关 indication 去涟漪，
                // 并用 onPress 在 DOWN 立即触发导航；onClick 保留供无障碍 TalkBack 语义点击
                // （navigateTab 幂等，双触发无害）。
                CompositionLocalProvider(LocalIndication provides NoRippleIndication) {
                    NavigationBar(
                        modifier = Modifier.height(StScale.navBarHeightDp.dp),
                        // 内建 bottom inset（手势带 24dp）保留：图标+标签悬于其上，
                        // 与系统小横条不重叠（对齐云闪付同级高度）
                        containerColor = MaterialTheme.colorScheme.background,
                    ) {
                        // ui-design §3.1（2026-11-18 拍板，云闪付参考）：选中态无药丸底，
                        // 纯靠图标着色区分——选中=primary，未选中=中性灰
                        val navItemColors = NavigationBarItemDefaults.colors(
                            indicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                        )
                        fun pressModifier(route: ShiguangRoute) = Modifier.pointerInput(route) {
                            detectTapGestures(onPress = { nav.navigateTab(route) })
                        }
                        NavigationBarItem(
                            modifier = pressModifier(ShiguangRoute.Today),
                            selected = isTodayFamily,
                            onClick = { nav.navigateTab(ShiguangRoute.Today) },
                            icon = {
                                Icon(
                                    Icons.Outlined.CalendarMonth,
                                    contentDescription = "日程",
                                    tint = if (isTodayFamily) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            label = { Text("日程") },
                            colors = navItemColors,
                        )
                        NavigationBarItem(
                            modifier = pressModifier(ShiguangRoute.Plans),
                            selected = isPlans,
                            onClick = { nav.navigateTab(ShiguangRoute.Plans) },
                            icon = {
                                Icon(
                                    Icons.AutoMirrored.Outlined.ListAlt,
                                    contentDescription = "清单",
                                    tint = if (isPlans) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            label = { Text("清单") },
                            colors = navItemColors,
                        )
                        NavigationBarItem(
                            modifier = pressModifier(ShiguangRoute.Settings),
                            selected = !isTodayFamily && !isPlans,
                            onClick = { nav.navigateTab(ShiguangRoute.Settings) },
                            icon = {
                                Icon(
                                    Icons.Outlined.Settings,
                                    contentDescription = "设置",
                                    tint = if (!isTodayFamily && !isPlans) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            label = { Text("设置") },
                            colors = navItemColors,
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            // 快记两 Tab 恒在（OP1）；设置页与子路由（详情/编辑器）无 FAB
            if (isPrimaryTab) {
                val hasDraft by vm.hasDraft.collectAsState()
                QuickNoteFab(
                    hasDraft = hasDraft,
                    onOpen = {
                        // 打开抽屉前预载草稿（防异步回填覆盖输入）
                        scope.launch {
                            val draft = vm.loadDraft()
                            quickNoteInitial = draft
                            showQuickNote = true
                        }
                    },
                )
            }
        },
        content = { padding ->
            // 丢失点 #8（Day-2 修订 2026-11-17）：仅保留底部手势带避让；横向保留区曾致
            // 内容两侧各 30dp 额外内缩（+页面 insetLg=46dp 大外边界，用户报「左右没全屏」）。
            // 回退手势区横排透传=系统返回手势区与内容重叠属标准 e2e 行为。
            // 丢失点 #8（Day-2 五轮修订）：手势带扣减已由 Scaffold bottomBar padding 承担，
            // 此处再叠 windowInsetsPadding 属重复扣减——内容区底界恒定、导航栏缩减全部
            // 无效（用户报「总高度一直没降」的真正根因）。横向保留区此前亦已撤销。
            // C 方案（2026-11-24 拍板）：壳层顶栏恒驻 → Scaffold padding.top 恒含
            // 状态栏+顶栏高度，2026-11-23 的条件 statusBars 避让随「顶栏条件显隐」
            // 一并退役（该瞬变曾是转场「在跳」的第二根因）。
            Box(
                Modifier
                    .padding(padding)
                    .nestedScroll(navBarScrollConnection),
            ) {
                ShiguangNavHost(navController = nav, startDestination = ShiguangRoute.Today) {
                    composable<ShiguangRoute.Today> {
                        SchedulePage(
                            vm = vm,
                            onBlockTap = { blockSheetBlock = it },
                            onBackgroundTap = { slot, past ->
                                newSheetReq = vm.uiState.value.data?.let { NewBlockRequest(it, slot, past) }
                            },
                            onCreateFromEmpty = {
                                newSheetReq = vm.uiState.value.data?.let { NewBlockRequest(it, null, false) }
                            },
                            // 三手势命令链接线（S4 对拍发现项）：降档/融化直发命令；
                            // 换乘=候选直查→空池轻提示 / 非空弹「换件轻松的？」候选选择
                            onDegrade = { vm.degradeBlock(it) },
                            onMelt = { vm.meltBlock(it) },
                            onSwap = { b ->
                                scope.launch {
                                    val candidates = vm.swapCandidates(b)
                                    if (candidates.isEmpty()) {
                                        snackbarHostState.showShiguangSnackbar(
                                            "愿望池没有可换乘的轻松事（light/anywhere 且未被排期）",
                                            ShiguangSnackbarDuration.fromMs(3000),
                                        )
                                    } else {
                                        swapReq = b to candidates
                                    }
                                }
                            },
                            // digest 区跳转钮（B11 拍板 2026-12-27）：去排程/去澄清→计划详情
                            onOpenPlanDetail = { planId -> nav.navigate(ShiguangRoute.PlanDetail(planId)) },
                        )
                    }
                    composable<ShiguangRoute.Plans> {
                        PlansPage(
                            vm = plansVm,
                            factVm = factSheetsVm,
                            onOpenPlanDetail = { planId ->
                                nav.navigate(ShiguangRoute.PlanDetail(planId))
                            },
                            onOpenQuickNote = {
                                // 空态记一笔=快记抽屉统一通道（§B；预载草稿防回填覆盖）
                                scope.launch {
                                    val draft = vm.loadDraft()
                                    quickNoteInitial = draft
                                    showQuickNote = true
                                }
                            },
                        )
                    }
                    composable<ShiguangRoute.Settings> {
                        SettingsPage(
                            vm = settingsVm,
                            onNavigate = { route -> nav.navigate(route) },
                        )
                    }
                    // 设置族三编辑器接装（N8b）；update/mcp 接装 N8c；account 占位随协作轮
                    composable<ShiguangRoute.RhythmSettings> { RhythmSettingsPage(vm = subpagesVm) }
                    composable<ShiguangRoute.ExceptionsSettings> { ExceptionsSettingsPage(vm = subpagesVm) }
                    composable<ShiguangRoute.PrefsSettings> { PrefsSettingsPage(vm = subpagesVm) }
                    composable<ShiguangRoute.Update> { UpdatePage() }
                    composable<ShiguangRoute.McpDebug> { McpSettingsPage() }
                    // 协同账号页接装（T4.8——占位退役）
                    composable<ShiguangRoute.Account> { app.shiguang.shiguang.ui.collab.AccountPage() }
                    // 协作九页接装随协作轮——扫码页（D26 夜链）+好友页（T4.1）
                    composable<ShiguangRoute.CollabScan> {
                        app.shiguang.shiguang.ui.collab.ScanPage(onDone = { nav.popBackStack() })
                    }
                    composable<ShiguangRoute.CollabFriends> {
                        app.shiguang.shiguang.ui.collab.FriendsPage(
                            onOpenMyQr = { nav.navigate(ShiguangRoute.CollabMyQr) },
                            onOpenScan = { nav.navigate(ShiguangRoute.CollabScan) },
                            onVerify = { uid -> nav.navigate(ShiguangRoute.CollabSafetyNumber(uid)) },
                        )
                    }
                    composable<ShiguangRoute.CollabMemberCalendar> {
                        app.shiguang.shiguang.ui.collab.MemberCalendarPage(
                            onOpenFriends = { nav.navigate(ShiguangRoute.CollabFriends) },
                            onOpenCompose = { nav.navigate(ShiguangRoute.CollabComposeBundle) },
                            onOpenTimeline = { bid -> nav.navigate(ShiguangRoute.CollabAuditTimeline(bid)) },
                            onOpenDecisions = { bid -> nav.navigate(ShiguangRoute.CollabDecisionMatrix(bid)) },
                        )
                    }
                    composable<ShiguangRoute.CollabDecisionMatrix> { entry ->
                        val r = entry.toRoute<ShiguangRoute.CollabDecisionMatrix>()
                        val vm: app.shiguang.shiguang.ui.collab.DecisionMatrixViewModel = viewModel(
                            key = "decision_matrix_${r.bundleId}",
                            factory = app.shiguang.shiguang.ui.collab.DecisionMatrixViewModel.factory(r.bundleId),
                        )
                        app.shiguang.shiguang.ui.collab.DecisionMatrixPage(vm = vm)
                    }
                    composable<ShiguangRoute.CollabComposeBundle> {
                        app.shiguang.shiguang.ui.collab.ComposeBundlePage(
                            onAddFriend = { nav.navigate(ShiguangRoute.CollabFriends) },
                            onDone = { nav.popBackStack() },
                        )
                    }
                    composable<ShiguangRoute.CollabAuditTimeline> { entry ->
                        val r = entry.toRoute<ShiguangRoute.CollabAuditTimeline>()
                        val vm: app.shiguang.shiguang.ui.collab.AuditTimelineViewModel = viewModel(
                            key = "audit_timeline_${r.bundleId}",
                            factory = app.shiguang.shiguang.ui.collab.AuditTimelineViewModel.factory(r.bundleId),
                        )
                        app.shiguang.shiguang.ui.collab.AuditTimelinePage(vm = vm)
                    }
                    composable<ShiguangRoute.CollabMyQr> {
                        app.shiguang.shiguang.ui.collab.MyQrPage()
                    }
                    composable<ShiguangRoute.CollabSafetyNumber> { entry ->
                        val r = entry.toRoute<ShiguangRoute.CollabSafetyNumber>()
                        app.shiguang.shiguang.ui.collab.SafetyNumberPage(friendUserId = r.friendUserId)
                    }
                    composable<ShiguangRoute.CollabCanvas> { entry ->
                        val r = entry.toRoute<ShiguangRoute.CollabCanvas>()
                        app.shiguang.shiguang.ui.collab.CollabCanvasPage(
                            bundleId = r.bundleId,
                            windowStartMs = r.windowStartMs,
                            windowEndMs = r.windowEndMs,
                        )
                    }
                    // 详情族三页接装（D24 轮：plan_detail + 背景子页 + 凭证子页，planId 随路由注入）
                    composable<ShiguangRoute.PlanDetail> { entry ->
                        val route = entry.toRoute<ShiguangRoute.PlanDetail>()
                        val vm: PlanDetailViewModel = viewModel(
                            key = "plan_detail_${route.planId}",
                            factory = PlanDetailViewModel.factory(route.planId),
                        )
                        PlanDetailPage(
                            vm = vm,
                            onOpenBackground = { nav.navigate(ShiguangRoute.PlanBackground(route.planId)) },
                            onOpenFacts = { nav.navigate(ShiguangRoute.PlanFacts(route.planId)) },
                        )
                    }
                    composable<ShiguangRoute.PlanBackground> { entry ->
                        val route = entry.toRoute<ShiguangRoute.PlanBackground>()
                        val vm: PlanBackgroundViewModel = viewModel(
                            key = "plan_background_${route.planId}",
                            factory = PlanBackgroundViewModel.factory(route.planId),
                        )
                        PlanBackgroundPage(vm = vm)
                    }
                    composable<ShiguangRoute.PlanFacts> { entry ->
                        val route = entry.toRoute<ShiguangRoute.PlanFacts>()
                        val vm: PlanFactsViewModel = viewModel(
                            key = "plan_facts_${route.planId}",
                            factory = PlanFactsViewModel.factory(route.planId),
                        )
                        PlanFactsPage(vm = vm)
                    }
                }
                quickNoteInitial?.let { draft ->
                    if (showQuickNote) {
                        QuickNoteSheet(
                            initial = draft,
                            vm = vm,
                            onDismiss = {
                                showQuickNote = false
                                quickNoteInitial = null
                            },
                        )
                    }
                }
                // 块弹层（M1 点块表单；block_sheet.md）
                blockSheetBlock?.let { b ->
                    BlockSheet(vm = vm, block = b, onDismiss = { blockSheetBlock = null })
                }
                // 新建事项/逆向记账双通道（new_block_sheets.md）
                newSheetReq?.let { r ->
                    NewBlockSheet(vm = vm, data = r.data, slotStart = r.slotStart, past = r.past, onDismiss = { newSheetReq = null })
                }
                // 挂载 sheet（分享入册→归属归一；fact_sheet.md §D）
                mountFactId?.let { fid ->
                    FactMountSheet(
                        factId = fid,
                        vm = factSheetsVm,
                        onDismiss = { mountFactId = null },
                        onOpenVoucher = { f -> shellVoucher = f },
                    )
                }
                // 换乘候选选择（D6 拍板形态：显式挑选经 SwapBlockCommand 换入）
                swapReq?.let { (b, candidates) ->
                    AlertDialog(
                        onDismissRequest = { swapReq = null },
                        title = { Text("换件轻松的？") },
                        text = {
                            Column {
                                for (p in candidates) {
                                    TextButton(onClick = {
                                        swapReq = null
                                        p.id?.let { vm.swapBlock(b, it) }
                                    }) { Text(p.title) }
                                }
                            }
                        },
                        confirmButton = {},
                    )
                }
                // 通关卡宿主（挂载 sheet 常驻组点按）
                shellVoucher?.let { f ->
                    FactVoucherSheet(
                        fact = f,
                        onDismiss = { shellVoucher = null },
                        onCopy = { code -> factSheetsVm.notifyFactCopied(code) },
                    )
                }
            }
        },
    )
}

/** 空槽/空态唤起请求（new_block_sheets.md：data+slot+past 三参聚合）。 */
private data class NewBlockRequest(
    val data: app.shiguang.shiguang.ui.schedule.ScheduleDayData,
    val slotStart: Int?,
    val past: Boolean,
)

/**
 * 壳层恒驻顶栏内容分支（C 方案）：按 [ShellTopBarSpec.key] 渲染——主 Tab 大标题、
 * 子路由返回键+标题+actions。PlanDetail/时间轴的动态状态经 viewModel(owner=entry)
 * 与页内同 key 复用同一 VM 实例：actions 直调 VM，页侧经事件通道开 picker/sheet；
 * 其余子路由静态映射自 [ShiguangTopBars]，返回键统一壳层承载。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ShellTopAppBar(spec: ShellTopBarSpec, entry: NavBackStackEntry?, nav: NavHostController) {
    when (spec.key) {
        ShiguangTopBars.KEY_PLAN_DETAIL -> {
            val r = entry?.toRoute<ShiguangRoute.PlanDetail>()
            if (r != null && entry != null) {
                val vm: PlanDetailViewModel = viewModel(
                    viewModelStoreOwner = entry,
                    key = "plan_detail_${r.planId}",
                    factory = PlanDetailViewModel.factory(r.planId),
                )
                val s by vm.uiState.collectAsState()
                TopAppBar(
                    title = { Text(if (s.editing) "编辑计划" else "计划详情") },
                    navigationIcon = { ShellTopBarBack(nav) },
                    actions = {
                        TextButton(onClick = { vm.requestSchedulePick() }, enabled = s.plan != null) {
                            Icon(Icons.Outlined.EventAvailable, contentDescription = null, modifier = Modifier.size(StUi.iconSmDp.dp))
                            Text("排期")
                        }
                        TextButton(onClick = { vm.toggleEditing() }, enabled = s.plan != null) {
                            Text(if (s.editing) "完成" else "编辑")
                        }
                    },
                )
            }
        }
        ShiguangTopBars.KEY_COLLAB_TIMELINE -> {
            val r = entry?.toRoute<ShiguangRoute.CollabAuditTimeline>()
            if (r != null && entry != null) {
                val vm: app.shiguang.shiguang.ui.collab.AuditTimelineViewModel = viewModel(
                    viewModelStoreOwner = entry,
                    key = "audit_timeline_${r.bundleId}",
                    factory = app.shiguang.shiguang.ui.collab.AuditTimelineViewModel.factory(r.bundleId),
                )
                TopAppBar(
                    title = { Text(spec.title) },
                    navigationIcon = { ShellTopBarBack(nav) },
                    actions = {
                        IconButton(onClick = { vm.requestNoteSheet() }) {
                            Icon(Icons.AutoMirrored.Outlined.NoteAdd, contentDescription = "步骤便签")
                        }
                    },
                )
            }
        }
        ShiguangTopBars.KEY_COLLAB_DECISION -> {
            val r = entry?.toRoute<ShiguangRoute.CollabDecisionMatrix>()
            TopAppBar(
                title = { Text(spec.title) },
                navigationIcon = { ShellTopBarBack(nav) },
                actions = {
                    // Day-2 F1（2026-11-17 用户裁决）：排期画板正式入口=决策矩阵页顶栏
                    if (r != null) {
                        TextButton(onClick = { nav.navigate(ShiguangRoute.CollabCanvas(r.bundleId, 0L, 0L)) }) {
                            Text("画板")
                        }
                    }
                },
            )
        }
        ShiguangTopBars.KEY_COLLAB_MEMBER_CALENDAR -> TopAppBar(
            title = { Text(spec.title) },
            navigationIcon = { ShellTopBarBack(nav) },
            actions = {
                IconButton(onClick = { nav.navigate(ShiguangRoute.CollabFriends) }) {
                    Icon(Icons.Outlined.PeopleOutline, contentDescription = "好友")
                }
            },
        )
        else -> TopAppBar(
            title = { Text(spec.title) },
            navigationIcon = {
                when (spec.kind) {
                    ShellTopBarKind.BACK -> ShellTopBarBack(nav)
                    ShellTopBarKind.CLOSE -> IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.Filled.Close, contentDescription = "关闭")
                    }
                    ShellTopBarKind.TAB -> {}
                }
            },
            actions = {
                if (spec.key == ShiguangTopBars.KEY_TAB_TODAY) {
                    // 协同日程入口（ui-pages §9.1：日程 Tab 顶部「👥」图标钮——T4.9 接线）
                    IconButton(onClick = { nav.navigate(ShiguangRoute.CollabMemberCalendar) }) {
                        Icon(Icons.Outlined.Groups, contentDescription = "协同日程")
                    }
                }
            },
        )
    }
}

/** 子路由返回键（C 方案：返回统一壳层承载，ArrowBack 语义一致）。 */
@Composable
private fun ShellTopBarBack(nav: NavHostController) {
    IconButton(onClick = { nav.popBackStack() }) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
    }
}
