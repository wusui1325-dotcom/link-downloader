package com.videodl.app

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val GITHUB_URL = "https://github.com/MoyerZhang-Claude/link-downloader"

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) vm.toast(I18n.t("toast_no_notify"))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleShare(intent)
        // 安卓 13+ 需要用户允许，才能在通知栏显示下载进度
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent { App(vm, this) }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshBattery()       // 从系统设置回来后更新「后台不限速」状态
        vm.refreshGreeting()
        vm.refreshBiliIfOffline()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    /** 在抖音 / B站、网盘等 App 里「分享 → 链接解析下载器」：直接开始解析。
     *  点网页里的磁力链接、在文件管理里点种子文件（选本应用打开）：交给 BT 下载。 */
    private fun handleShare(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            val data = intent.data ?: return
            if (data.scheme.equals("magnet", ignoreCase = true)) vm.submit(data.toString()) else vm.openTorrentFile(data)
            return
        }
        if (intent?.action == Intent.ACTION_SEND) {
            val stream = androidx.core.content.IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)
            when {
                // 图片：打开头像编辑（清单里没有登记图片分享，不会出现在系统分享菜单里，只响应直接发给本应用的图片）
                stream != null && intent.type?.startsWith("image/") == true -> vm.openAvatarImage(stream)
                stream != null -> vm.handleSharedFile(stream)      // 分享的是文件：cookies 就导入，否则提取里面的链接
                text != null -> vm.submit(text)
            }
        }
    }
}

fun openUri(ctx: Context, uri: Uri, mime: String, vm: MainViewModel) {
    runCatching {
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }.onFailure { vm.toast(I18n.t("toast_no_opener")) }
}

/** 12345 → 1.2万 */
fun fmtCount(n: Int): String = if (n >= 10000) String.format(Locale.CHINA, "%.1f万", n / 10000.0).replace(".0万", "万") else n.toString()

fun openWeb(ctx: Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}

fun fmtSize(n: Long): String = when {
    n <= 0 -> ""
    n < 1024 * 1024 -> "%.0f KB".format(n / 1024.0)
    n < 1024L * 1024 * 1024 -> "%.1f MB".format(n / 1048576.0)
    else -> "%.2f GB".format(n / 1073741824.0)
}

private fun fmtDuration(sec: Double): String {
    val s = sec.toInt(); if (s <= 0) return ""
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)
}

private fun fmtTime(ts: Double): String = SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(Date((ts * 1000).toLong()))

private fun fmtAgo(ts: Double): String {
    val d = System.currentTimeMillis() / 1000.0 - ts
    return when {
        d < 60 -> I18n.t("time_just_now")
        d < 3600 -> I18n.t("time_min_ago", (d / 60).toInt())
        d < 86400 -> I18n.t("time_hour_ago", (d / 3600).toInt())
        d < 7 * 86400 -> I18n.t("time_day_ago", (d / 86400).toInt())
        else -> fmtTime(ts).substring(0, 5)
    }
}

private fun clipboardText(ctx: Context): String {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    return cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
}

// ================================================================ 整体框架

@Composable
fun App(vm: MainViewModel, activity: ComponentActivity) {
    val dark = isDarkMode(vm.themeMode)
    LaunchedEffect(dark) {
        val style = if (dark) SystemBarStyle.dark(AColor.TRANSPARENT)
                    else SystemBarStyle.light(AColor.TRANSPARENT, AColor.TRANSPARENT)
        activity.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
    VdTheme(vm.themeMode, vm.darkOled, vm.fontScale / 100f) {
        ProvideAdaptive {
        val adaptive = LocalAdaptive.current
        val layoutDir = if (I18n.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
        CompositionLocalProvider(
            LocalShowTips provides vm.showTips,
            LocalLayoutDirection provides layoutDir,
        ) {
        if (vm.showOnboarding) {
            OnboardingWizard(vm, onFinish = { vm.completeOnboarding() })
            return@CompositionLocalProvider
        }
        var page by rememberSaveable { mutableStateOf("home") }
        LaunchedEffect(vm.homeRequest) { if (vm.homeRequest > 0) page = "home" }
        val drawer = rememberDrawerState(DrawerValue.Closed)
        var tabletSidebarOpen by rememberSaveable { mutableStateOf(true) }
        val scope = rememberCoroutineScope()
        val focus = remember { FocusRequester() }
        fun go(p: String) {
            page = p
            scope.launch { drawer.close() }
            if (p == "history") vm.loadHistory()
        }
        val goHome = { go("home") }
        val openSection = { id: Long -> vm.showSection(id); go("history") }
        val onNewLink = {
            vm.newSession()
            go("home")
            runCatching { focus.requestFocus() }
            Unit
        }
        // 选头像图片：系统照片选择器，不需要存储权限
        val pickAvatar = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) vm.openAvatarImage(uri)
        }
        val chooseAvatar = { pickAvatar.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        BackHandler(enabled = !adaptive.isTablet && drawer.isOpen) { scope.launch { drawer.close() } }
        BackHandler(enabled = page != "home" && (adaptive.isTablet || !drawer.isOpen)) { page = "home" }

        val mainContent: @Composable () -> Unit = {
            Box(Modifier.fillMaxSize().background(P.bg)) {
                when (page) {
                    "tasks" -> TasksScreen(vm) { page = "home" }
                    "history" -> HistoryScreen(vm, { page = "home" }, goHome)
                    "search" -> SearchScreen(vm, { page = "home" }, openSection, goHome)
                    "settings" -> SettingsScreen(vm, chooseAvatar) { page = "home" }
                    else -> HomeScreen(
                        vm = vm,
                        focus = focus,
                        openDrawer = {
                            if (adaptive.isTablet) tabletSidebarOpen = !tabletSidebarOpen
                            else scope.launch { drawer.open() }
                        },
                        goTasks = { go("tasks") },
                    )
                }
                Box(Modifier.navigationBarsPadding().imePadding()) {
                    ToastHost(vm.message, vm.toastSeq, bottom = if (page == "home") 116.dp else 28.dp)
                }
            }
        }

        if (adaptive.isTablet) {
            // Android 平板 / 折叠屏双栏常驻布局：展开侧边栏或精简导航栏 + 右侧主内容区
            Row(Modifier.fillMaxSize().background(P.bg)) {
                val showFullSidebar = if (adaptive.isExpanded) tabletSidebarOpen else !tabletSidebarOpen
                if (showFullSidebar) {
                    Box(Modifier.width(adaptive.sidebarWidth).fillMaxHeight()) {
                        ScaledText(vm.sideFontScale / 100f) {
                            Drawer(
                                vm = vm,
                                page = page,
                                onNavigate = ::go,
                                onNew = onNewLink,
                                onSection = openSection,
                                goHome = goHome,
                                isPermanent = true,
                                onCollapse = { tabletSidebarOpen = !tabletSidebarOpen },
                            )
                        }
                    }
                } else {
                    TabletNavRail(
                        vm = vm,
                        page = page,
                        onNavigate = ::go,
                        onNew = onNewLink,
                        onExpandSidebar = { tabletSidebarOpen = !tabletSidebarOpen },
                    )
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(P.border))
                Box(Modifier.weight(1f).fillMaxHeight()) { mainContent() }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawer,
                gesturesEnabled = page == "home" || drawer.isOpen,
                scrimColor = Color.Transparent,
                drawerContent = {
                    ScaledText(vm.sideFontScale / 100f) {
                        Drawer(vm, page, onNavigate = ::go, onNew = onNewLink, onSection = openSection, goHome = goHome)
                    }
                },
            ) {
                mainContent()
            }
        }
        vm.avatarEdit?.let { AvatarEditorScreen(it, onCancel = { vm.avatarEdit = null }, onPickOther = chooseAvatar,
            onSave = vm::saveAvatar) }
        vm.episodeSheet?.let { EpisodeDialog(it, vm) }
        vm.commentJob?.takeIf { it.shown }?.let { CommentScreen(it, vm) }
        vm.duplicate?.let { (item, hit) -> DuplicateDialog(item, hit, vm) }
        vm.coverItem?.let { CoverDialog(it, vm) }
        if (vm.askBattery) BatteryDialog(vm)
        if (vm.showAppUpdate) AppUpdateDialog(vm)
        if (vm.showCookieHelp) CookieHelpDialog(vm)
        if (vm.showCookieManager) CookieManagerDialog(vm)
        vm.diagText?.let { VdAlert("弹幕版详情", it, "知道了", onConfirm = { vm.diagText = null }, onDismiss = { vm.diagText = null }) }
        vm.renaming?.let { RenameDialog(it, vm) }
        vm.moving?.let { MoveDialog(it, vm) }
        vm.renamingParse?.let { ParseRenameDialog(it, vm) }
        vm.movingParse?.let { ParseMoveDialog(it, vm) }
        vm.sectionEditor?.let { SectionDialog(it, vm) }
        vm.pan.login?.let { PanLoginDialog(it, vm) }
        vm.tg.login?.let { TgLoginDialog(it, vm) }
        vm.tg.picker?.let { TgPickerDialog(it, vm) }
        vm.pan.captcha?.let { PanCaptchaDialog(it, vm) }
        if (vm.showLanguagePicker) LanguagePickerDialog(vm.languageCode, onSelect = vm::changeLanguage,
            onDismiss = { vm.showLanguagePicker = false })
    } } }
}

// ================================================================ 侧边栏（像 Claude 手机版：打开时占满整个屏幕）

@Composable
private fun Drawer(vm: MainViewModel, page: String, onNavigate: (String) -> Unit, onNew: () -> Unit,
                   onSection: (Long) -> Unit, goHome: () -> Unit, isPermanent: Boolean = false,
                   onCollapse: (() -> Unit)? = null) {
    var expandVideo by rememberSaveable { mutableStateOf(true) }
    var expandPan by rememberSaveable { mutableStateOf(true) }
    var expandRecent by rememberSaveable { mutableStateOf(true) }
    Surface(color = if (isPermanent) P.sidebar else P.bg, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 10.dp)) {
            Row(Modifier.fillMaxWidth().height(54.dp).padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Spark(22.dp)
                Spacer(Modifier.width(8.dp))
                Text(S("app_name"), fontFamily = Serif, fontSize = if (isPermanent) 20.sp else 23.sp, color = P.text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                RoundIcon(LineIcons.Search, { onNavigate("search") }, size = 38.dp, iconSize = 20.dp, tint = P.text)
                if (isPermanent && onCollapse != null) {
                    RoundIcon(LineIcons.Sidebar, onCollapse, size = 38.dp, iconSize = 19.dp, tint = P.text2)
                }
            }
            LazyColumn(Modifier.weight(1f)) {
                item {
                    val active = vm.tasks.count { it.active } + PanEngine.activeCount
                    if (isPermanent) {
                        DrawerItem(LineIcons.Home, S("nav_home"), page == "home") { onNavigate("home") }
                    }
                    DrawerItem(LineIcons.Download, S("nav_downloads"), page == "tasks", if (active > 0) "$active" else "") { onNavigate("tasks") }
                    DrawerItem(LineIcons.Clock, S("nav_history"), page == "history" && vm.historySection < 0 && vm.historyMode == "parses") {
                        vm.showSection(-1); onNavigate("history")
                    }
                    DrawerItem(LineIcons.Settings, S("nav_settings"), page == "settings") { onNavigate("settings") }
                    Box(Modifier.padding(vertical = 8.dp).fillMaxWidth().height(1.dp).background(P.border))
                }
                for ((kind, titleKey) in listOf("video" to "nav_video_sections", "pan" to "nav_pan_sections")) {
                    val expanded = if (kind == "video") expandVideo else expandPan
                    item(key = "head-$kind") {
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                .clickable { if (kind == "video") expandVideo = !expandVideo else expandPan = !expandPan }
                                .padding(start = 8.dp, top = if (kind == "pan") 6.dp else 0.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            LIcon(if (expanded) LineIcons.ChevronDown else LineIcons.ChevronRight, P.text3, 14.dp)
                            Spacer(Modifier.width(4.dp))
                            Text(S(titleKey), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = P.text3, modifier = Modifier.weight(1f))
                            RoundIcon(LineIcons.Plus, { vm.sectionEditor = SectionEdit(null, null, kind) }, size = 34.dp, iconSize = 17.dp)
                        }
                    }
                    if (expanded) {
                        items(vm.sections.filter { it.kind == kind && !it.hidden }, key = { "s${it.id}" }) { s ->
                            DrawerItem(LineIcons.named(s.icon), s.name, page == "history" && vm.historySection == s.id,
                                trailing = if (s.count > 0) "${s.count}" else "",
                                onLongClick = { vm.sectionEditor = SectionEdit(s, null, s.kind) }) {
                                onSection(s.id)
                            }
                        }
                    }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .clickable { expandRecent = !expandRecent }
                            .padding(start = 8.dp, top = 10.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LIcon(if (expandRecent) LineIcons.ChevronDown else LineIcons.ChevronRight, P.text3, 14.dp)
                        Spacer(Modifier.width(4.dp))
                        Text(S("nav_recent_downloads"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = P.text3)
                    }
                    if (expandRecent && vm.recent.isEmpty() && LocalShowTips.current) Text(S("nav_recent_empty"), fontSize = 13.sp, color = P.text4,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                }
                if (expandRecent) {
                    items(vm.recent, key = { "r${it.id}" }) { h -> RecentRow(h, vm, goHome) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val b = vm.bili
                Box(Modifier.clip(CircleShape).clickable { onNavigate("settings") }) {
                    Avatar(if (b?.loggedIn == true) b.name else vm.nickname, 38.dp, image = vm.avatar)
                }
                Spacer(Modifier.weight(1f))
                PrimaryButton(S("nav_new_parse"), icon = LineIcons.Plus, onClick = onNew)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerItem(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, selected: Boolean,
                       badge: String = "", trailing: String = "", onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (selected) P.selected else Color.Transparent)
        .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically) {
        LIcon(icon, P.text, 20.dp)
        Spacer(Modifier.width(12.dp))
        Text(text, fontSize = 15.sp, color = P.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (badge.isNotEmpty()) Text(badge, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(CircleShape).background(P.brand).padding(horizontal = 7.dp, vertical = 1.dp))
        else if (trailing.isNotEmpty()) Text(trailing, color = P.text4, fontSize = 13.sp)
    }
}

/** 侧边栏「最近下载」的一行：点一下打开，长按出菜单（重命名、移至分区……） */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentRow(h: HistoryRecord, vm: MainViewModel, goHome: () -> Unit) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                .combinedClickable(onClick = { openRecord(ctx, h, vm) }, onLongClick = { menu = true })
                .padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(h.title, fontSize = 14.sp, color = if (h.exists) P.text else P.text3, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f))
            vm.cloud.status("rec:${h.id}")?.takeIf { it.first != "已传到云盘" }?.let { (t, col) ->
                Text("  " + t.removePrefix("云盘 "), fontSize = 11.sp, color = col, maxLines = 1)
            }
        }
        RecordMenu(h, vm, menu, { menu = false }, goHome)
    }
}

private fun openRecord(ctx: Context, h: HistoryRecord, vm: MainViewModel) {
    if (h.exists) openUri(ctx, Uri.parse(h.uri), "video/*", vm)
    else vm.toast("文件已被删除，可以长按选「重新解析」再下载一次")
}

/** 一条下载记录的菜单（侧边栏、历史记录、搜索通用） */
@Composable
private fun RecordMenu(h: HistoryRecord, vm: MainViewModel, expanded: Boolean, onDismiss: () -> Unit, goHome: () -> Unit) {
    val ctx = LocalContext.current
    DropdownMenu(expanded, onDismiss, containerColor = P.surface, shape = RoundedCornerShape(14.dp)) {
        if (h.exists) MenuItem(LineIcons.PlayCircle, "打开") { onDismiss(); openUri(ctx, Uri.parse(h.uri), "video/*", vm) }
        MenuItem(LineIcons.Edit, "重命名") { onDismiss(); vm.renaming = h }
        MenuItem(LineIcons.FolderMove, "移至分区") { onDismiss(); vm.moving = h }
        if (h.url.isNotEmpty()) MenuItem(LineIcons.Refresh, "重新解析") { onDismiss(); vm.submitUrls(listOf(h.url)); goHome() }
        if (commentSupported(h.url)) MenuItem(LineIcons.Chat, "抓取评论") { onDismiss(); vm.openComments(h.url, h.title) }
        if (expanded && vm.cloud.loggedIn) {
            val fileId = remember(h.id) { vm.cloud.uploadedId(h.uri) }
            if (fileId.isNotEmpty()) MenuItem(LineIcons.CloudUp, "在谷歌云盘中查看") {
                onDismiss(); openWeb(ctx, "https://drive.google.com/file/d/$fileId/view")
            } else if (h.exists) MenuItem(LineIcons.CloudUp, "上传到谷歌云盘") { onDismiss(); vm.cloud.uploadRecord(h) }
            if (vm.cloud.groups["rec:${h.id}"]?.state == "failed") MenuItem(LineIcons.Refresh, "重试上传到云盘") {
                onDismiss(); vm.cloud.retry("rec:${h.id}")
            }
        }
        MenuItem(LineIcons.Trash, "删除记录", P.err) { onDismiss(); vm.deleteHistory(h) }
    }
}

// ================================================================ 首页：问候语 / 解析结果 + 底部输入框

@Composable
private fun HomeScreen(vm: MainViewModel, focus: FocusRequester, openDrawer: () -> Unit, goTasks: () -> Unit) {
    val adaptive = LocalAdaptive.current
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (!adaptive.isTablet) {
                RoundIcon(LineIcons.Menu, openDrawer, size = 42.dp, iconSize = 23.dp, tint = P.text)
            } else {
                Spacer(Modifier.width(8.dp))
            }
            Spacer(Modifier.weight(1f))
            RoundIcon(LineIcons.Globe, { vm.showLanguagePicker = true }, size = 40.dp, iconSize = 20.dp, tint = P.text2)
            val active = vm.tasks.count { it.active } + PanEngine.activeCount
            Box {
                RoundIcon(LineIcons.Download, goTasks, size = 42.dp, iconSize = 22.dp, tint = P.text)
                if (active > 0) Text("$active", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 3.dp).clip(CircleShape)
                        .background(P.brand).widthIn(min = 16.dp).padding(horizontal = 4.dp))
            }
        }
        vm.appBanner?.let { rel ->
            Row(Modifier.padding(horizontal = adaptive.horizontalPad, vertical = 2.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(P.tintAccent).clickable { vm.showAppUpdate = true }.padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Spark(15.dp)
                Spacer(Modifier.width(8.dp))
                Text(S("home_new_version", rel.version), fontSize = 13.sp, color = P.accent, modifier = Modifier.weight(1f))
                RoundIcon(LineIcons.X, { vm.appBannerHidden = true }, size = 34.dp, iconSize = 15.dp, tint = P.accent)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if ((vm.items.isEmpty() && vm.pan.shares.isEmpty() && vm.tg.shares.isEmpty()) || vm.fresh) EmptyHome(vm) else ResultList(vm)
        }
        Composer(vm, focus)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmptyHome(vm: MainViewModel) {
    val ctx = LocalContext.current
    val adaptive = LocalAdaptive.current
    val pickTorrent = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.openTorrentFile(it) }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = if (adaptive.isTablet) 36.dp else 20.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally) {
        Spark(if (adaptive.isTablet) 48.dp else 42.dp, busy = !vm.ready)
        Spacer(Modifier.height(14.dp))
        Text(vm.greeting, fontFamily = Serif, fontSize = if (adaptive.isTablet) 32.sp else 27.sp,
            lineHeight = if (adaptive.isTablet) 42.sp else 36.sp, color = P.text, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        // 紧凑快捷操作条，充分利用首页空间
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.widthIn(max = 560.dp),
        ) {
            OutlineButton(S("quick_paste"), icon = LineIcons.Clipboard) {
                val clip = clipboardText(ctx)
                if (clip.isBlank()) vm.toast(I18n.t("toast_clip_empty")) else vm.submit(clip)
            }
            OutlineButton(S("quick_torrent"), icon = LineIcons.Magnet) {
                pickTorrent.launch(arrayOf("application/x-bittorrent", "application/octet-stream", "*/*"))
            }
            OutlineButton(S("quick_telegram"), icon = LineIcons.BrandTelegram) {
                vm.tg.openPicker()
            }
        }
        val n = vm.items.size + vm.pan.shares.size + vm.tg.shares.size
        if (vm.fresh && n > 0) {
            Spacer(Modifier.height(14.dp))
            OutlineButton(S("home_back_results", n), icon = LineIcons.List, color = P.accent) { vm.backToResults() }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun ResultList(vm: MainViewModel) {
    val adaptive = LocalAdaptive.current
    val header: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)) {
            val ok = vm.items.count { it.state == "ok" }
            val shares = vm.pan.shares
            val channels = vm.tg.shares
            val busy = vm.items.count { it.state == "parsing" } + shares.count { it.state == "opening" } +
                channels.count { it.state == "opening" }
            Column(Modifier.weight(1f)) {
                Text(S("home_results_title"), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = P.text)
                val lists = vm.items.count { it.state == "list" }
                val videos = vm.items.size - lists
                Text(listOfNotNull(if (videos > 0) S("res_videos", ok, videos) else null,
                    if (lists > 0) S("res_lists", lists) else null,
                    shares.count { it.provider != "torrent" }.let { n -> if (n > 0) S("res_pan_shares", n) else null },
                    shares.count { it.provider == "torrent" }.let { n -> if (n > 0) S("res_torrents", n) else null },
                    if (channels.isNotEmpty()) S("res_tg_channels", channels.size) else null).joinToString(" · ") +
                    if (busy > 0) " · " + S("res_parsing_count", busy) else "", fontSize = 12.sp, color = P.text3)
            }
            RoundIcon(LineIcons.Trash, { vm.clearItems() }, size = 36.dp, iconSize = 18.dp)
            Spacer(Modifier.width(4.dp))
            PrimaryButton(S("action_download_all"), icon = LineIcons.Download, enabled = ok > 0 || shares.any { it.state == "list" } ||
                channels.any { it.state == "list" }) { vm.downloadAll() }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cols = adaptive.gridColumns(maxWidth)
        if (cols >= 2) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(cols),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = adaptive.horizontalPad, end = adaptive.horizontalPad, top = 2.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) { header() }
                gridItems(vm.tg.shares, key = { "t${it.seq}" }) { TgShareCard(it, vm) }
                gridItems(vm.pan.shares, key = { "p${it.seq}" }) { PanShareCard(it, vm) }
                gridItems(vm.items, key = { "v${it.id}" }) { VideoCard(it, vm) }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 2.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { header() }
                items(vm.tg.shares, key = { "t${it.seq}" }) { TgShareCard(it, vm) }
                items(vm.pan.shares, key = { "p${it.seq}" }) { PanShareCard(it, vm) }
                items(vm.items, key = { "v${it.id}" }) { VideoCard(it, vm) }
            }
        }
    }
}

/** Claude 式紧凑输入框：平板居中限宽，手机紧凑留白。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Composer(vm: MainViewModel, focus: FocusRequester) {
    val ctx = LocalContext.current
    val adaptive = LocalAdaptive.current
    val keyboard = LocalSoftwareKeyboardController.current
    var text by rememberSaveable { mutableStateOf("") }
    var plusMenu by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf(false) }
    val pickTorrent = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.openTorrentFile(it) }
    }
    fun pasteAndParse() {
        val clip = clipboardText(ctx)
        if (clip.isBlank()) vm.toast(I18n.t("toast_clip_empty")) else vm.submit(clip)
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = P.surface,
            border = BorderStroke(1.dp, P.border),
            shadowElevation = 2.dp,
            modifier = Modifier
                .then(if (adaptive.isTablet) Modifier.widthIn(max = adaptive.composerMaxWidth) else Modifier)
                .fillMaxWidth()
                .padding(horizontal = adaptive.horizontalPad, vertical = 6.dp),
        ) {
            Column(Modifier.padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 8.dp)) {
                BasicTextField(value = text, onValueChange = { text = it }, maxLines = 4,
                    textStyle = TextStyle(fontFamily = Sans, fontSize = 15.sp, color = P.text, lineHeight = 21.sp), cursorBrush = SolidColor(P.accent),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    decorationBox = { inner ->
                        Box {
                            if (text.isEmpty()) Text(S("composer_hint"), fontSize = 15.sp, color = P.text4, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            inner()
                        }
                    })
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box {
                        RoundIcon(LineIcons.Plus, { plusMenu = true }, style = "outline", size = 34.dp, iconSize = 18.dp)
                        DropdownMenu(plusMenu, { plusMenu = false }, containerColor = P.surface, shape = RoundedCornerShape(14.dp)) {
                            MenuItem(LineIcons.Clipboard, S("composer_paste_link")) { plusMenu = false; pasteAndParse() }
                            MenuItem(LineIcons.Settings, S("composer_download_options")) { plusMenu = false; sheet = true }
                            MenuItem(LineIcons.Globe, S("composer_site_login")) { plusMenu = false; vm.showCookieManager = true }
                            MenuItem(LineIcons.BrandTelegram, S("composer_tg_channels")) { plusMenu = false; vm.tg.openPicker() }
                            if (vm.bili?.loggedIn == true)
                                MenuItem(LineIcons.BrandBilibili, S("composer_bili_favs")) { plusMenu = false; vm.openBiliFavorites() }
                            MenuItem(LineIcons.Magnet, S("composer_open_torrent")) {
                                plusMenu = false
                                pickTorrent.launch(arrayOf("application/x-bittorrent", "application/octet-stream", "*/*"))
                            }
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    val summary = listOfNotNull(if (vm.wantSubs) S("composer_subtitles") else null,
                        if (vm.wantCover) S("composer_cover") else null,
                        if (vm.wantDanmaku) S("composer_danmaku") else null).joinToString(" · ").ifEmpty { S("composer_video_only") }
                    Row(Modifier.clip(CircleShape).background(P.chip).clickable { sheet = true }
                        .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(summary, fontSize = 13.sp, color = P.text2, maxLines = 1)
                        Spacer(Modifier.width(4.dp))
                        LIcon(LineIcons.ChevronDown, P.text3, 15.dp)
                    }
                    Spacer(Modifier.weight(1f))
                    if (text.isBlank()) RoundIcon(LineIcons.Clipboard, { pasteAndParse() }, style = "primary", size = 36.dp, iconSize = 18.dp)
                    else RoundIcon(LineIcons.ArrowUp, { vm.submit(text); text = ""; keyboard?.hide() }, style = "accent",
                        size = 36.dp, iconSize = 19.dp)
                }
            }
        }
    }
    if (sheet) ModalBottomSheet(onDismissRequest = { sheet = false }, containerColor = P.bg) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp).verticalScroll(rememberScrollState())) {
            Text(S("composer_download_options"), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = P.text,
                modifier = Modifier.padding(start = 6.dp, bottom = 10.dp))
            SettingsGroup { DownloadOptionRows(vm) }
            Spacer(Modifier.height(12.dp))
            SettingsGroup { BackgroundRows(vm) }
        }
    }
}

@Composable
private fun MenuItem(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color = P.text, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text, color = color, fontSize = 15.sp) }, onClick = onClick,
        leadingIcon = { LIcon(icon, if (color == P.text) P.text2 else color, 19.dp) })
}

@Composable
private fun DownloadOptionRows(vm: MainViewModel) {
    val tips = LocalShowTips.current
    SettingsRow(LineIcons.Monitor, "编码偏好", when (vm.codecPref) {
            "quality" -> "同一清晰度优先选 AV1 / H.265：画质差不多，文件小一半左右；很老的手机、电视可能放不了"
            "best" -> "同一清晰度选数据量最大的版本：文件最大，画质最稳妥"
            else -> "同一清晰度优先选 H.264：文件稍大，但任何手机、电脑、电视都能放"
        }, subtitleIsTip = true) {
        Choice(listOf("compat" to "兼容", "quality" to "体积", "best" to "画质"), vm.codecPref) { vm.chooseCodecPref(it) }
    }
    SettingsRow(null, "显示 HDR / 杜比视界版本", if (vm.showHdr)
                "开：清晰度列表里会多出 HDR、杜比视界版本。任何手机都能下载；要在支持 HDR 的屏幕上看，颜色才会更鲜艳"
                else "关：只列出普通版本。如果视频只有 HDR 版本，会提示到这里打开", subtitleIsTip = true) {
        Switch(vm.showHdr, { vm.toggleShowHdr(it) })
    }
    SettingsRow(LineIcons.Link, "每个文件的连接数", "下载视频时同时用几条连接分段下载：越多一般越快；网络差或经常失败时调小",
        subtitleIsTip = true) {
        Choice(listOf(1 to "1", 4 to "4", 8 to "8", 16 to "16"), vm.connections) { vm.chooseConnections(it) }
    }
    SettingsRow(LineIcons.Subtitles, "同时下载字幕", "视频有中文或原语言字幕时一起下载，存在「字幕」文件夹里", subtitleIsTip = true) {
        Switch(vm.wantSubs, { vm.toggleSubs(it) })
    }
    SettingsRow(LineIcons.Image, "同时保存封面", "把视频封面原图存到相册", subtitleIsTip = true) {
        Switch(vm.wantCover, { vm.toggleCover(it) })
    }
    if (vm.cloud.loggedIn) {
        SettingsRow(LineIcons.CloudUp, "同时上传到谷歌云盘", "下载完成后自动上传。已经下好的视频，长按它选「上传到谷歌云盘」", subtitleIsTip = true) {
            Switch(vm.cloud.uploadOnDownload, { vm.cloud.chooseUploadOnDownload(it) })
        }
    }
    // 这一行的小字前半是状态（开 / 关），后半是解释：关掉「显示功能说明」后只留状态
    SettingsRow(LineIcons.Danmaku, "B站弹幕版", if (vm.wantDanmaku) "开" + (if (tips) "：把弹幕画进视频里，任何播放器都能看到弹幕；下载完要多等一会儿生成" else "")
                else "关" + (if (tips) "：只下载原视频，不带弹幕" else ""), divider = vm.wantDanmaku) {
        Switch(vm.wantDanmaku, { vm.toggleDanmaku(it) })
    }
    if (vm.wantDanmaku) {
        SettingsRow(null, "弹幕流畅度", "只影响弹幕滚动有多顺滑，视频画面不变" +
                if (vm.danmakuFps == 120) "。120 帧在高刷屏上更顺，文件更大、生成更久" else "", subtitleIsTip = true) {
            FpsChoice(vm.danmakuFps) { vm.chooseDanmakuFps(it) }
        }
        // 能播放 120 帧和能编码 4K 120 帧是两回事：手机的 H.264 编码器在 4K 下一般只到 60 帧
        if (vm.danmakuFps == 120) {
            SettingsRow(null, "4K 等高分辨率视频", if (vm.danmakuPreferFps) "手机编不了原分辨率的 120 帧时：保持 120 帧，弹幕版的分辨率降一档"
                    else "手机编不了原分辨率的 120 帧时：保持分辨率，弹幕降为 60 帧", subtitleIsTip = true) {
                Choice(listOf(false to "保持分辨率", true to "保持 120 帧"), vm.danmakuPreferFps) { vm.chooseDanmakuPreferFps(it) }
            }
        }
        SettingsRow(null, "弹幕版编码", if (vm.danmakuHevc) "手机的 H.264 编码器跑不了时改用 H.265（如 4K 120 帧）；很老的电视、电脑可能放不了 H.265"
                else "只用 H.264，任何设备都能放", subtitleIsTip = true, divider = false) {
            Choice(listOf(false to "兼容优先", true to "允许 H.265"), vm.danmakuHevc) { vm.chooseDanmakuHevc(it) }
        }
    }
}

/** 设置 → 个人与外观 → 字号与字体 */
@Composable
private fun FontRows(vm: MainViewModel) {
    var picking by remember { mutableStateOf("latin") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFont(picking, uri)
    }
    SettingsRow(null, "整体字号", "整个 App 的文字在系统字号的基础上再放大 / 缩小，改了马上生效") {
        Stepper(vm.fontScale) { vm.changeFontScale(it) }
    }
    SettingsRow(null, "侧边栏字号", "在整体字号的基础上，再单独调侧边栏（分区、最近下载）") {
        Stepper(vm.sideFontScale) { vm.changeSideFontScale(it) }
    }
    for ((kind, title, desc) in listOf(Triple("latin", "英文字体", "界面里的英文和数字用它，中文仍用手机系统字体"),
                                       Triple("serif", "标题字体", "首页问候语等标题的英文部分用它"))) {
        val name = vm.fontNames[kind].orEmpty()
        SettingsRow(null, title, (if (name.isEmpty()) "默认（自带的开源字体）" else name) +
                (if (LocalShowTips.current) "\n点一下导入手机里的 .ttf / .otf 字体；$desc" else ""),
            divider = kind == "latin", onClick = {
                picking = kind
                pick.launch(arrayOf("font/ttf", "font/otf", "font/*", "application/x-font-ttf", "application/vnd.ms-opentype",
                    "application/octet-stream"))
            }) {
            if (name.isNotEmpty()) TextButton(onClick = { vm.resetFont(kind) }) { Text("恢复默认", color = P.text2) }
            else LIcon(LineIcons.ChevronRight, P.text3, 18.dp)
        }
    }
}

/** 字号：A− 百分比 A+（每次 10%，80% ～ 160%） */
@Composable
private fun Stepper(value: Int, onChange: (Int) -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(10.dp)).background(P.subtle).padding(3.dp), verticalAlignment = Alignment.CenterVertically) {
        for ((label, delta) in listOf("A−" to -10, "" to 0, "A+" to 10)) {
            if (delta == 0) {
                Text("$value%", fontSize = 13.sp, color = P.text, modifier = Modifier.padding(horizontal = 8.dp))
                continue
            }
            val enabled = (value + delta) in 80..160
            Box(Modifier.clip(RoundedCornerShape(8.dp)).clickable(enabled = enabled) { onChange(value + delta) }
                .padding(horizontal = 10.dp, vertical = 6.dp)) {
                Text(label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (enabled) P.text else P.text4)
            }
        }
    }
}

/** 两个选项的小胶囊：60 / 120 帧 */
@Composable
private fun FpsChoice(value: Int, onChange: (Int) -> Unit) =
    Choice(listOf(60 to "60 帧", 120 to "120 帧"), value, onChange)

/** 几个选项的小胶囊（[options]：值 to 显示的文字） */
@Composable
private fun <T> Choice(options: List<Pair<T, String>>, value: T, onChange: (T) -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(10.dp)).background(P.subtle).padding(3.dp)) {
        for ((v, label) in options) {
            val on = value == v
            Box(Modifier.clip(RoundedCornerShape(8.dp)).background(if (on) P.surface else Color.Transparent)
                .clickable { if (!on) onChange(v) }.padding(horizontal = 12.dp, vertical = 6.dp)) {
                Text(label, fontSize = 13.sp, color = if (on) P.text else P.text3,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}

@Composable
private fun BackgroundRows(vm: MainViewModel) {
    val ctx = LocalContext.current
    SettingsRow(LineIcons.Bell, "后台下载不限速", if (vm.bgUnrestricted) "已开启：锁屏后也全速下载" else "未开启：锁屏后可能被系统限速",
        subtitleColor = if (vm.bgUnrestricted) P.ok else P.warn, onClick = if (vm.bgUnrestricted) null else ({ requestUnrestricted(ctx, vm) })) {
        if (!vm.bgUnrestricted) Text("去开启", color = P.accent, fontSize = 14.sp)
    }
    val sites = vm.cookieSites
    val expired = sites.filter { it.expired }
    SettingsRow(LineIcons.Globe, "网站登录信息", when {
        sites.isEmpty() -> "未登录" + if (LocalShowTips.current) "：网站提示「需要登录」时，在这里登录" else ""
        expired.isNotEmpty() -> "已登录 ${sites.joinToString("、") { it.name }}（${expired.joinToString("、") { it.name }} 已过期）"
        else -> "已登录：${sites.joinToString("、") { it.name }}"
    }, subtitleColor = if (sites.isNotEmpty() && expired.isEmpty()) P.ok else null, divider = false,
        onClick = { vm.showCookieManager = true }) {
        LIcon(LineIcons.ChevronRight, P.text3, 18.dp)
    }
}

// ================================================================ 视频卡片

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VideoCard(item: VideoItem, vm: MainViewModel) {
    val ctx = LocalContext.current
    val login = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == android.app.Activity.RESULT_OK) vm.onBiliLoggedIn()
    }
    CardBox(padding = 12.dp) {
        Row {
            Box(Modifier.size(width = 124.dp, height = 70.dp).clip(RoundedCornerShape(10.dp)).background(P.subtle)
                .border(1.dp, P.border, RoundedCornerShape(10.dp))
                .clickable(enabled = item.state == "ok" && item.thumbnail.isNotEmpty()) { vm.coverItem = item },
                contentAlignment = Alignment.Center) {
                when {
                    item.thumbnail.isNotEmpty() -> AsyncImage(item.thumbnail, null, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize())
                    item.state == "parsing" -> Spark(30.dp, busy = true)
                    item.state == "error" -> Text("解析失败", color = P.text3, fontSize = 12.sp)
                    item.state == "list" -> LIcon(LineIcons.List, P.text3, 28.dp)
                    else -> Text(item.platform, color = P.text3, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, lineHeight = 20.sp,
                    fontWeight = if (item.state == "ok" || item.state == "list") FontWeight.SemiBold else FontWeight.Normal,
                    color = if (item.state == "ok" || item.state == "list") P.text else P.text3)
                Spacer(Modifier.height(5.dp))
                when (item.state) {
                    "parsing" -> Text("正在解析…", color = P.text3, fontSize = 13.sp)
                    "error" -> Row {
                        LIcon(LineIcons.Alert, P.err, 15.dp, Modifier.padding(top = 2.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(item.error, color = P.err, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    "list" -> Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (item.platform.isNotEmpty()) { PlatformTag(item.platform); Spacer(Modifier.width(6.dp)) }
                            Tag(item.listLabel, P.tintInfo, P.info)
                        }
                        val info = listOf(item.uploader, item.listInfo).filter { it.isNotEmpty() }.joinToString(" · ")
                        if (info.isNotEmpty()) Text(info, color = P.text3, fontSize = 12.sp, maxLines = 2,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    }
                    else -> Row(verticalAlignment = Alignment.CenterVertically) {
                        PlatformTag(item.platform)
                        if (item.gallery.isNotEmpty()) { Spacer(Modifier.width(6.dp)); Tag("图文", P.tintInfo, P.info) }
                        Text("  " + listOf(item.uploader, item.gallery.ifEmpty { fmtDuration(item.duration) })
                                .filter { it.isNotEmpty() }.joinToString(" · "),
                            color = P.text3, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (item.state == "ok") {
            val canComments = (item.platform.startsWith("B站") || item.platform == "YouTube") && commentSupported(item.url)
            val hasChips = item.history.isNotEmpty() || item.subs.isNotEmpty() || item.collection != null || item.danmaku || canComments
            if (hasChips) FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (item.history.isNotEmpty()) Tag("✓ 已下载 " + item.history.joinToString("、") { it.quality }, P.tintOk, P.ok)
                if (item.subs.isNotEmpty()) Tag("字幕 " + item.subs.joinToString("/"), P.tintInfo, P.info)
                if (item.danmaku) Tag(if (vm.wantDanmaku) "弹幕版" else "有弹幕", P.tintAccent, P.accent) {
                    vm.toast(if (vm.wantDanmaku) "将生成弹幕版（只保存弹幕版）。不想要可以在输入框的选项里关掉"
                             else "这个视频有弹幕。在输入框的选项里打开「B站弹幕版」可以下载弹幕版")
                }
                if (canComments) Row(Modifier.clip(RoundedCornerShape(6.dp)).border(1.dp, P.borderStrong, RoundedCornerShape(6.dp))
                    .clickable { vm.openComments(item.url, item.title, item.commentCount) }.padding(horizontal = 7.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    LIcon(LineIcons.Chat, P.text2, 13.dp)
                    Text(" 评论" + if (item.commentCount > 0) " " + fmtCount(item.commentCount) else "", fontSize = 12.sp, color = P.text2)
                }
                item.collection?.let { c ->
                    val pos = when {
                        c.count < 0 -> ""
                        c.current >= 0 -> " ${c.current + 1}/${c.count}"
                        else -> " ${c.count} 个"
                    }
                    Row(Modifier.clip(RoundedCornerShape(6.dp)).border(1.dp, P.borderStrong, RoundedCornerShape(6.dp))
                        .clickable { vm.openCollection(item) }.padding(horizontal = 7.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        LIcon(LineIcons.List, P.text2, 13.dp)
                        Text(" ${c.kind}$pos · 选集", fontSize = 12.sp, color = P.text2)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            QualitySelector(item)
            // 选了 120 帧弹幕、清晰度又很高：提前说这台手机会怎么处理（查编码器能力放在后台线程）
            val hint by produceState("", item.selected, vm.wantDanmaku, vm.danmakuFps, vm.danmakuHevc, vm.danmakuPreferFps) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { vm.danmakuHint(item) }
            }
            if (hint.isNotEmpty()) Text(hint, color = P.warn, fontSize = 12.sp, lineHeight = 17.sp,
                modifier = Modifier.padding(top = 6.dp))
            if (item.locked.isNotEmpty()) Text(
                "🔒 ${item.locked}：" + if (vm.bili?.loggedIn == true) "需要大会员账号" else "点这里登录 B站 解锁",
                color = P.text3, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)
                    .then(if (vm.bili?.loggedIn == true) Modifier else Modifier.clickable {
                        login.launch(Intent(ctx, BiliLoginActivity::class.java))
                    }))
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.thumbnail.isNotEmpty() && item.gallery.isEmpty())
                    RoundIcon(LineIcons.Image, { vm.coverItem = item }, size = 38.dp, iconSize = 19.dp)
                RoundIcon(LineIcons.X, { vm.remove(item) }, size = 38.dp, iconSize = 19.dp)
                Spacer(Modifier.weight(1f))
                PrimaryButton("下载", icon = LineIcons.Download) { vm.download(item) }
            }
        } else if (item.state == "list") {
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundIcon(LineIcons.X, { vm.remove(item) }, size = 38.dp, iconSize = 19.dp)
                Spacer(Modifier.weight(1f))
                PrimaryButton("选择视频", icon = LineIcons.List) { vm.openList(item) }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { vm.remove(item) }) { Text("移除", color = P.text3) }
                if (item.state == "error") OutlineButton("重试", icon = LineIcons.Refresh) { vm.parse(item) }
                // 报错像是解析内核过期了，而且查到有新内核：更新 → 重启 → 自动重新解析
                if (item.state == "error" && item.outdated && vm.coreNew.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    PrimaryButton(if (vm.coreBusy) "正在更新…" else "更新内核后重试", icon = LineIcons.Refresh, enabled = !vm.coreBusy) {
                        vm.updateCoreAndRetry { restartApp(ctx) }
                    }
                }
            }
        }
        // 这个视频的下载进度
        vm.tasks.filter { it.item === item }.forEach { TaskLine(it, vm) }
    }
}

@Composable
private fun QualitySelector(item: VideoItem) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, P.borderStrong, RoundedCornerShape(12.dp))
            .clickable { open = true }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(item.options.getOrNull(item.selected)?.label ?: "", fontSize = 14.sp, color = P.text, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            LIcon(LineIcons.ChevronDown, P.text3, 18.dp)
        }
        // 选项多时（很多音轨）限制高度，其余滚动
        DropdownMenu(open, { open = false }, containerColor = P.surface, shape = RoundedCornerShape(14.dp),
            modifier = Modifier.heightIn(max = 520.dp)) {
            item.options.forEachIndexed { i, o ->
                DropdownMenuItem(text = { Text(o.label, fontSize = 14.sp, color = P.text) },
                    trailingIcon = { if (i == item.selected) LIcon(LineIcons.Check, P.accent, 18.dp) },
                    onClick = { item.selected = i; open = false })
            }
        }
    }
}

// ================================================================ 下载进度

@Composable
private fun taskStatus(task: DownloadTask): Pair<String, Color> = when (task.status) {
    "queued" -> "等待中" to P.text3
    "running" -> ("${(task.progress * 100).toInt()}%" + if (task.stage.isNotEmpty()) " · ${task.stage}" else "") to P.brand
    "merging" -> "合并音视频…" to P.info
    "converting" -> "转换为 MP4…" to P.info
    "burning" -> ("生成弹幕版 ${(task.progress * 100).toInt()}%" + if (task.stage.isNotEmpty()) " · ${task.stage}" else "") to P.accent
    "saving" -> "保存到下载文件夹…" to P.info
    "finishing" -> "正在收尾…" to P.info
    "done" -> (if (task.note.isNotEmpty()) "已完成 · ${task.note}" else "已完成") to (if (task.note.isNotEmpty()) P.warn else P.ok)
    "cancelled" -> "已取消" to P.text3
    else -> "失败：${task.error}" to P.err
}

@Composable
private fun taskBarColor(task: DownloadTask) = when (task.status) {
    "done" -> P.ok
    "failed" -> P.err
    "cancelled" -> P.text4
    "burning" -> P.accent
    "merging", "converting", "saving", "finishing" -> P.info
    else -> P.brand
}

private fun taskDetail(task: DownloadTask) = listOfNotNull(
    if (task.total > 0 && task.status == "running") "${fmtSize(task.done).ifEmpty { "0 MB" }} / ${fmtSize(task.total)}"
    else if (task.total > 0 && task.status == "done") fmtSize(task.total) else null,
    if (task.status == "running" && task.speed > 0) "${fmtSize(task.speed)}/s" else null,
).joinToString(" · ")

/** 嵌在视频卡片里的一行进度 */
@Composable
private fun TaskLine(task: DownloadTask, vm: MainViewModel) {
    val ctx = LocalContext.current
    Column(Modifier.padding(top = 10.dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(P.border))
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val (status, color) = taskStatus(task)
            Text(task.tag + if (task.burn) " 弹幕版" else "", fontSize = 13.sp, color = P.text2)
            Spacer(Modifier.width(8.dp))
            Text(status, fontSize = 13.sp, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(6.dp))
            Text(taskDetail(task), fontSize = 12.sp, color = P.text3, maxLines = 1, modifier = Modifier.weight(1f))
            when {
                task.cancellable -> RoundIcon(LineIcons.X, { vm.cancel(task) }, size = 32.dp, iconSize = 17.dp)
                task.active -> Spacer(Modifier.size(32.dp))
                task.status == "done" -> RoundIcon(LineIcons.PlayCircle, { task.savedUri?.let { openUri(ctx, it, task.mime, vm) } },
                    size = 32.dp, iconSize = 19.dp, tint = P.ok)
                else -> RoundIcon(LineIcons.Refresh, { vm.retry(task) }, size = 32.dp, iconSize = 17.dp)
            }
        }
        Spacer(Modifier.height(4.dp))
        ProgressLine(if (task.status == "done") 1f else task.progress, taskBarColor(task),
            indeterminate = task.status in setOf("merging", "converting", "saving", "finishing"))
    }
}

// ================================================================ 下载页

@Composable
private fun TasksScreen(vm: MainViewModel, back: () -> Unit) {
    val adaptive = LocalAdaptive.current
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        TopBar(S("nav_downloads"), onBack = if (adaptive.isTablet) null else back) {
            if (vm.tasks.any { !it.active } || vm.pan.batches.any { it.state == "done" }) TextButton(onClick = {
                vm.tasks.filter { !it.active }.forEach { vm.removeTask(it) }
                vm.pan.clearFinished()
            }) {
                Text(S("tasks_clear_finished"), color = P.text2, fontSize = 13.sp)
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val cols = adaptive.gridColumns(maxWidth)
            if (cols >= 2) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(cols),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(adaptive.horizontalPad),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (vm.tasks.isEmpty() && vm.pan.batches.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                        EmptyState(S("tasks_empty_title"), S("tasks_empty_sub"))
                    }
                    gridItems(vm.pan.batches.reversed(), key = { "b${it.id}" }) { PanBatchCard(it, vm) }
                    gridItems(vm.tasks.reversed(), key = { "t${it.id}" }) { TaskCard(it, vm) }
                }
            } else {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (vm.tasks.isEmpty() && vm.pan.batches.isEmpty()) item {
                        EmptyState(S("tasks_empty_title"), S("tasks_empty_sub"))
                    }
                    items(vm.pan.batches.reversed(), key = { "b${it.id}" }) { PanBatchCard(it, vm) }
                    items(vm.tasks.reversed(), key = { "t${it.id}" }) { TaskCard(it, vm) }
                }
            }
        }
    }
}

@Composable
private fun EmptyState(title: String, sub: String) {
    Column(Modifier.fillMaxWidth().padding(top = 90.dp, start = 20.dp, end = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spark(38.dp, color = P.text4)
        Spacer(Modifier.height(14.dp))
        Text(title, fontFamily = Serif, fontSize = 20.sp, color = P.text2)
        // 引导新手的副标题：关掉「显示功能说明」后不显示
        if (LocalShowTips.current) {
            Spacer(Modifier.height(8.dp))
            Text(sub, fontSize = 13.sp, color = P.text3, textAlign = TextAlign.Center, lineHeight = 19.sp)
        }
    }
}

@Composable
private fun TaskCard(task: DownloadTask, vm: MainViewModel) {
    val ctx = LocalContext.current
    CardBox(padding = 12.dp) {
        Row {
            Box(Modifier.size(width = 96.dp, height = 54.dp).clip(RoundedCornerShape(8.dp)).background(P.subtle)) {
                if (task.item.thumbnail.isNotEmpty()) AsyncImage(task.item.thumbnail, null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(task.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, color = P.text,
                    fontSize = 14.sp, lineHeight = 19.sp)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PlatformTag(task.item.platform)
                    val extras = listOfNotNull(if (task.burn) "弹幕版" else null,
                        if (task.subCount > 0) "+${task.subCount} 个字幕" else null, if (task.coverSaved) "+封面" else null)
                    Text("  ${task.tag}" + extras.joinToString("") { "  $it" }, color = P.text3, fontSize = 12.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        ProgressLine(if (task.status == "done") 1f else task.progress, taskBarColor(task), height = 6.dp,
            indeterminate = task.status in setOf("merging", "converting", "saving", "finishing"))
        val (status, color) = taskStatus(task)
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                // 图文存在相册（「图片/链接解析下载器」），视频在「下载/链接解析下载器」
                val where = if (task.item.options.getOrNull(task.optIndex)?.kind == "gallery") "相册「${Storage.FOLDER}」"
                            else "「下载/${Storage.FOLDER}」"
                Text(status + if (task.status == "done" && task.note.isEmpty()) " · 已保存到$where" else "",
                    color = color, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val detail = taskDetail(task)
                if (detail.isNotEmpty() && task.status != "done") Text(detail, color = P.text3, fontSize = 12.sp)
                val cloud = vm.cloud.status("task:${task.id}")
                    ?: if (task.cloud && task.active) "下完后上传云盘" to P.text3 else null
                cloud?.let { (t, col) -> Text(t, color = col, fontSize = 12.sp) }
                if (task.diag.isNotEmpty() && !task.active) Text("弹幕版详情", color = P.accent, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 2.dp).clickable {
                        vm.diagText = (if (task.note.isNotEmpty()) task.note + "\n\n" else "") + task.diag
                    })
            }
            when {
                task.cancellable -> OutlineButton("取消") { vm.cancel(task) }
                task.active -> {}
                task.status == "done" -> {
                    TextButton(onClick = { vm.removeTask(task) }) { Text("移除", color = P.text3) }
                    PrimaryButton("打开", icon = LineIcons.PlayCircle) { task.savedUri?.let { openUri(ctx, it, task.mime, vm) } }
                }
                else -> {
                    TextButton(onClick = { vm.removeTask(task) }) { Text("移除", color = P.text3) }
                    OutlineButton("重试", icon = LineIcons.Refresh) { vm.retry(task) }
                }
            }
        }
    }
}

// ================================================================ 历史页（可按分区筛选）

@Composable
internal fun SearchField(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier,
                        focus: FocusRequester? = null) {
    Row(modifier.clip(RoundedCornerShape(14.dp)).background(P.surface).border(1.dp, P.border, RoundedCornerShape(14.dp))
        .padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        LIcon(LineIcons.Search, P.text3, 19.dp)
        Spacer(Modifier.width(10.dp))
        BasicTextField(value = value, onValueChange = onChange, singleLine = true,
            textStyle = TextStyle(fontFamily = Sans, fontSize = 15.sp, color = P.text), cursorBrush = SolidColor(P.accent),
            modifier = Modifier.weight(1f).then(if (focus != null) Modifier.focusRequester(focus) else Modifier),
            decorationBox = { inner -> Box { if (value.isEmpty()) Text(hint, color = P.text4, fontSize = 15.sp, maxLines = 1); inner() } })
        if (value.isNotEmpty()) RoundIcon(LineIcons.X, { onChange("") }, size = 24.dp, iconSize = 15.dp)
    }
}

@Composable
private fun HistoryScreen(vm: MainViewModel, back: () -> Unit, goHome: () -> Unit) {
    var confirmClear by remember { mutableStateOf(false) }
    val section = vm.sections.firstOrNull { it.id == vm.historySection }
    val downloads = vm.historyMode == "downloads"
    val kind = if (downloads) "" else section?.kind ?: vm.historyKind
    val c = vm.counts
    val adaptive = LocalAdaptive.current
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        TopBar(section?.name ?: if (downloads) S("history_downloaded_videos") else S("nav_history"), onBack = if (adaptive.isTablet) null else back) {
            if (section != null) RoundIcon(LineIcons.Edit, { vm.sectionEditor = SectionEdit(section, null, section.kind) }, size = 40.dp, iconSize = 20.dp)
            else if (if (downloads) vm.history.isNotEmpty() else vm.parses.isNotEmpty())
                RoundIcon(LineIcons.Trash, { confirmClear = true }, size = 40.dp, iconSize = 20.dp)
        }
        SearchField(vm.historySearch, { vm.historySearch = it; vm.loadHistory(it) }, S("history_search_hint"),
            Modifier.padding(horizontal = adaptive.horizontalPad, vertical = 4.dp).fillMaxWidth())
        LazyRow(contentPadding = PaddingValues(horizontal = adaptive.horizontalPad, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item { FilterChipRow(LineIcons.List, S("history_all", c.optInt("all")), !downloads && kind.isEmpty() && section == null) { vm.filterKind("") } }
            item { FilterChipRow(LineIcons.Film, S("history_video", c.optInt("video")), !downloads && kind == "video") { vm.filterKind("video") } }
            item { FilterChipRow(LineIcons.Folder, S("history_pan", c.optInt("pan")), !downloads && kind == "pan" && section == null) { vm.filterKind("pan") } }
            item { FilterChipRow(LineIcons.Download, S("history_downloads", c.optInt("downloads")), downloads && section == null) { vm.showDownloads() } }
            val group = if (downloads) "video" else if (kind == "pan") "pan" else ""
            if (group.isNotEmpty()) {
                items(vm.sections.filter { it.kind == group }, key = { "f${it.id}" }) { s ->
                    FilterChipRow(LineIcons.named(s.icon), "${s.name} ${s.count}", vm.historySection == s.id) { vm.showSection(s.id) }
                }
                item { FilterChipRow(LineIcons.FolderPlus, "新建分区", false) { vm.sectionEditor = SectionEdit(null, null, group) } }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 20.dp)) {
            item {
                Text(when {
                    section?.kind == "video" -> "这个分区有 ${section.count} 个下载好的视频" + if (section.builtin) "（${section.name} 的视频下载后自动放进来）" else ""
                    section != null -> "这个分区有 ${section.count} 个网盘分享，点一下重新解析" + if (section.builtin) "（解析过的${section.name}分享自动放进来）" else ""
                    downloads -> "共 ${vm.history.size} 个下载好的视频"
                    else -> "共 ${vm.parses.size} 条${mapOf("video" to "视频", "pan" to "网盘分享")[kind] ?: ""}解析记录，点一下重新解析"
                }, fontSize = 12.sp, color = P.text3, modifier = Modifier.padding(start = 22.dp, top = 4.dp, bottom = 4.dp))
            }
            if (downloads) {
                if (vm.history.isEmpty()) item {
                    EmptyState(if (vm.historySearch.isNotEmpty()) "没有找到记录" else if (section != null) "这个分区还没有视频" else "还没有下载好的视频",
                        if (vm.historySearch.isNotEmpty()) "换个关键词试试" else if (section != null) "长按任意视频，选「移至分区」就能放进来"
                        else "视频下载完成后会记录在这里，方便再次打开")
                }
                items(vm.history, key = { "h${it.id}" }) { h -> HistoryRow(h, vm, goHome) }
            } else {
                if (vm.parses.isEmpty()) item {
                    EmptyState(if (vm.historySearch.isNotEmpty()) "没有找到记录" else "还没有解析记录",
                        if (vm.historySearch.isNotEmpty()) "换个关键词试试" else "解析过的视频和网盘分享会记录在这里，点一下就能重新解析")
                }
                items(vm.parses, key = { "q${it.id}" }) { r -> ParseRow(r, vm, goHome) }
            }
        }
    }
    if (confirmClear) VdAlert(
        title = if (downloads) "清空视频下载记录？" else "清空${mapOf("video" to "视频的", "pan" to "网盘分享的")[kind] ?: "全部"}解析记录？",
        text = if (downloads) "只删除记录，不会删除已经下载的视频文件。" else "网盘分区里保存的分享链接也会一起清空。",
        confirm = "清空", danger = true, onConfirm = { confirmClear = false; vm.clearHistory() }, onDismiss = { confirmClear = false })
}

/** 一条解析记录：点一下重新解析，长按出菜单（重命名、移至分区……） */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ParseRow(r: ParseRecord, vm: MainViewModel, goHome: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().combinedClickable(onClick = { vm.reparse(r.url); goHome() }, onLongClick = { menu = true })
        .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(r.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, lineHeight = 20.sp, color = P.text)
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlatformTag(r.platform)
                Text("  " + listOf(if (r.kind == "pan") "网盘分享" else "", r.info, fmtAgo(r.ts)).filter { it.isNotEmpty() }.joinToString(" · "),
                    fontSize = 12.sp, color = P.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box {
            RoundIcon(LineIcons.More, { menu = true }, size = 40.dp, iconSize = 20.dp)
            ParseMenu(r, vm, menu, { menu = false }, goHome)
        }
    }
    Box(Modifier.padding(start = 20.dp, end = 20.dp).fillMaxWidth().height(1.dp).background(P.border))
}

@Composable
private fun ParseMenu(r: ParseRecord, vm: MainViewModel, expanded: Boolean, onDismiss: () -> Unit, goHome: () -> Unit) {
    val ctx = LocalContext.current
    DropdownMenu(expanded, onDismiss, containerColor = P.surface, shape = RoundedCornerShape(14.dp)) {
        MenuItem(LineIcons.Refresh, "重新解析") { onDismiss(); vm.reparse(r.url); goHome() }
        if (r.kind != "pan" && commentSupported(r.url)) MenuItem(LineIcons.Chat, "抓取评论") { onDismiss(); vm.openComments(r.url, r.title) }
        MenuItem(LineIcons.Edit, "重命名") { onDismiss(); vm.renamingParse = r }
        if (r.kind == "pan") MenuItem(LineIcons.FolderMove, "移至分区") { onDismiss(); vm.movingParse = r }
        MenuItem(LineIcons.Copy, "复制链接") {
            onDismiss()
            (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(android.content.ClipData.newPlainText("link", r.url))
            vm.toast("已复制链接")
        }
        MenuItem(LineIcons.Trash, "删除记录", P.err) { onDismiss(); vm.deleteParse(r) }
    }
}

@Composable
private fun FilterChipRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.clip(CircleShape).background(if (selected) P.tintAccent else Color.Transparent)
        .border(1.dp, if (selected) P.accent.copy(alpha = 0.4f) else P.borderStrong, CircleShape)
        .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        LIcon(icon, if (selected) P.accent else P.text2, 16.dp)
        Spacer(Modifier.width(6.dp))
        Text(text, fontSize = 14.sp, color = if (selected) P.accent else P.text2, maxLines = 1)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryRow(h: HistoryRecord, vm: MainViewModel, goHome: () -> Unit) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().combinedClickable(onClick = { if (h.exists) openRecord(ctx, h, vm) else menu = true },
        onLongClick = { menu = true }).padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(h.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, lineHeight = 20.sp,
                color = if (h.exists) P.text else P.text3)
            Spacer(Modifier.height(5.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                PlatformTag(h.platform)
                val cloudText = vm.cloud.status("rec:${h.id}")?.first
                Text("  " + listOf(h.quality, fmtSize(h.size), fmtAgo(h.ts)).filter { it.isNotEmpty() }.joinToString(" · ") +
                    (if (!h.exists) " · 文件已删除" else "") + (cloudText?.let { " · $it" } ?: ""),
                    fontSize = 12.sp, color = P.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box {
            RoundIcon(LineIcons.More, { menu = true }, size = 40.dp, iconSize = 20.dp)
            RecordMenu(h, vm, menu, { menu = false }, goHome)
        }
    }
    Box(Modifier.padding(start = 20.dp, end = 20.dp).fillMaxWidth().height(1.dp).background(P.border))
}

// ================================================================ 搜索（侧边栏右上角的放大镜，像 Claude 手机版）

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchScreen(vm: MainViewModel, back: () -> Unit, onSection: (Long) -> Unit, goHome: () -> Unit) {
    val ctx = LocalContext.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        vm.search("")
        runCatching { focus.requestFocus() }
    }
    val q = vm.searchQuery.trim()
    val secs = if (q.isEmpty()) emptyList() else vm.sections.filter { q.lowercase() in it.name.lowercase() }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundIcon(LineIcons.ArrowLeft, back, size = 44.dp, iconSize = 22.dp, tint = P.text)
            Spacer(Modifier.width(4.dp))
            SearchField(vm.searchQuery, { vm.search(it) }, "搜索解析记录、下载好的视频和分区", Modifier.weight(1f), focus)
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 20.dp)) {
            if (secs.isNotEmpty()) {
                item { SearchHeader("分区") }
                items(secs, key = { "ss${it.id}" }) { s ->
                    SearchItem(LineIcons.named(s.icon), s.name, if (s.kind == "pan") "${s.count} 个网盘分享" else "${s.count} 个视频",
                        onClick = { onSection(s.id) })
                }
            }
            if (vm.searchParses.isNotEmpty()) item { SearchHeader(if (q.isEmpty()) "最近解析" else "解析记录") }
            items(vm.searchParses, key = { "sp${it.id}" }) { r ->
                var menu by remember { mutableStateOf(false) }
                val sec = vm.sections.firstOrNull { it.id == r.sectionId }
                Box {
                    SearchItem(if (sec != null) LineIcons.named(sec.icon) else if (r.kind == "pan") LineIcons.Folder else LineIcons.Film, r.title,
                        listOf(if (r.kind == "pan") "网盘分享" else r.platform, r.info, fmtAgo(r.ts), "点击重新解析")
                            .filter { it.isNotEmpty() }.joinToString(" · "),
                        onClick = { vm.reparse(r.url); goHome() }, onLongClick = { menu = true })
                    ParseMenu(r, vm, menu, { menu = false }, goHome)
                }
            }
            if (vm.searchParses.isEmpty() && vm.searchResults.isEmpty()) item {
                EmptyState(if (q.isEmpty()) "还没有解析记录" else "没有找到相关的记录",
                    if (q.isEmpty()) "解析过的视频和网盘分享会出现在这里" else "换个关键词试试")
            }
            if (vm.searchResults.isNotEmpty()) item { SearchHeader("已下载的视频") }
            items(vm.searchResults, key = { "sr${it.id}" }) { h ->
                var menu by remember { mutableStateOf(false) }
                val sec = vm.sections.firstOrNull { it.id == h.sectionId }
                Box {
                    SearchItem(if (sec != null) LineIcons.named(sec.icon) else LineIcons.Film, h.title,
                        listOf(h.quality, sec?.name ?: h.platform, fmtAgo(h.ts), if (h.exists) "" else "文件已删除")
                            .filter { it.isNotEmpty() }.joinToString(" · "),
                        onClick = { openRecord(ctx, h, vm) }, onLongClick = { menu = true })
                    RecordMenu(h, vm, menu, { menu = false }, goHome)
                }
            }
        }
    }
}

@Composable
private fun SearchHeader(text: String) {
    Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = P.text3,
        modifier = Modifier.padding(start = 22.dp, top = 14.dp, bottom = 4.dp))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchItem(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, meta: String,
                       onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).clip(RoundedCornerShape(12.dp))
        .combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically) {
        LIcon(icon, P.text2, 22.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, color = P.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (meta.isNotEmpty()) Text(meta, fontSize = 12.sp, color = P.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ================================================================ 重命名 / 移至分区 / 编辑分区

@Composable
private fun RenameDialog(h: HistoryRecord, vm: MainViewModel) {
    var name by remember(h.id) { mutableStateOf(h.title) }
    AlertDialog(onDismissRequest = { vm.renaming = null }, containerColor = P.surface, shape = RoundedCornerShape(22.dp),
        title = { Text("重命名", color = P.text, fontSize = 18.sp) },
        text = {
            Column {
                Text("只改 App 里显示的名字，不会改动手机里的视频文件。留空 = 恢复成视频原标题。", fontSize = 13.sp, color = P.text3,
                    lineHeight = 19.sp)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(name, { name = it }, singleLine = true, shape = RoundedCornerShape(12.dp),
                    placeholder = { Text(h.origTitle, maxLines = 1) })
            }
        },
        confirmButton = { TextButton(onClick = { vm.renameRecord(h, name); vm.renaming = null }) { Text("保存", color = P.accent) } },
        dismissButton = { TextButton(onClick = { vm.renaming = null }) { Text("取消", color = P.text2) } })
}

@Composable
private fun MoveDialog(h: HistoryRecord, vm: MainViewModel) {
    AlertDialog(onDismissRequest = { vm.moving = null }, containerColor = P.surface, shape = RoundedCornerShape(22.dp),
        title = { Text("移至分区", color = P.text, fontSize = 18.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(h.title, fontSize = 13.sp, color = P.text3, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                vm.sections.filter { it.kind == "video" }.forEach { s ->
                    val here = s.id == h.sectionId
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (here) P.selected else Color.Transparent)
                        .clickable(enabled = !here) { vm.moveRecord(h, s.id); vm.moving = null }
                        .padding(horizontal = 10.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        LIcon(LineIcons.named(s.icon), P.text2, 21.dp)
                        Spacer(Modifier.width(14.dp))
                        Text(s.name, fontSize = 16.sp, color = P.text, modifier = Modifier.weight(1f))
                        if (here) Text("当前", fontSize = 13.sp, color = P.text3)
                    }
                }
                Box(Modifier.padding(vertical = 6.dp).fillMaxWidth().height(1.dp).background(P.border))
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .clickable { vm.moving = null; vm.sectionEditor = SectionEdit(null, h, "video") }
                    .padding(horizontal = 10.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    LIcon(LineIcons.FolderPlus, P.text2, 21.dp)
                    Spacer(Modifier.width(14.dp))
                    Text("新建分区…", fontSize = 16.sp, color = P.text)
                }
                if (h.sectionId >= 0) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .clickable { vm.moveRecord(h, -1); vm.moving = null }
                    .padding(horizontal = 10.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    LIcon(LineIcons.X, P.text2, 21.dp)
                    Spacer(Modifier.width(14.dp))
                    Text("移出分区", fontSize = 16.sp, color = P.text)
                }
            }
        },
        confirmButton = { TextButton(onClick = { vm.moving = null }) { Text("取消", color = P.text2) } })
}

@Composable
private fun ParseRenameDialog(r: ParseRecord, vm: MainViewModel) {
    var name by remember(r.id) { mutableStateOf(r.title) }
    AlertDialog(onDismissRequest = { vm.renamingParse = null }, containerColor = P.surface, shape = RoundedCornerShape(22.dp),
        title = { Text("重命名", color = P.text, fontSize = 18.sp) },
        text = {
            Column {
                Text("只改 App 里显示的名字。留空 = 恢复成原来的标题。", fontSize = 13.sp, color = P.text3, lineHeight = 19.sp)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(name, { name = it }, singleLine = true, shape = RoundedCornerShape(12.dp),
                    placeholder = { Text(r.origTitle, maxLines = 1) })
            }
        },
        confirmButton = { TextButton(onClick = { vm.renameParse(r, name); vm.renamingParse = null }) { Text("保存", color = P.accent) } },
        dismissButton = { TextButton(onClick = { vm.renamingParse = null }) { Text("取消", color = P.text2) } })
}

@Composable
private fun ParseMoveDialog(r: ParseRecord, vm: MainViewModel) {
    AlertDialog(onDismissRequest = { vm.movingParse = null }, containerColor = P.surface, shape = RoundedCornerShape(22.dp),
        title = { Text("移至分区", color = P.text, fontSize = 18.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(r.title, fontSize = 13.sp, color = P.text3, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                vm.sections.filter { it.kind == "pan" }.forEach { s ->
                    val here = s.id == r.sectionId
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (here) P.selected else Color.Transparent)
                        .clickable(enabled = !here) { vm.moveParse(r, s.id); vm.movingParse = null }
                        .padding(horizontal = 10.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        LIcon(LineIcons.named(s.icon), P.text2, 21.dp)
                        Spacer(Modifier.width(14.dp))
                        Text(s.name, fontSize = 16.sp, color = P.text, modifier = Modifier.weight(1f))
                        if (here) Text("当前", fontSize = 13.sp, color = P.text3)
                    }
                }
                Box(Modifier.padding(vertical = 6.dp).fillMaxWidth().height(1.dp).background(P.border))
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .clickable { vm.movingParse = null; vm.sectionEditor = SectionEdit(null, null, "pan", r) }
                    .padding(horizontal = 10.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    LIcon(LineIcons.FolderPlus, P.text2, 21.dp)
                    Spacer(Modifier.width(14.dp))
                    Text("新建分区…", fontSize = 16.sp, color = P.text)
                }
                if (r.sectionId >= 0) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .clickable { vm.moveParse(r, -1); vm.movingParse = null }
                    .padding(horizontal = 10.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    LIcon(LineIcons.X, P.text2, 21.dp)
                    Spacer(Modifier.width(14.dp))
                    Text("移出分区", fontSize = 16.sp, color = P.text)
                }
            }
        },
        confirmButton = { TextButton(onClick = { vm.movingParse = null }) { Text("取消", color = P.text2) } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SectionDialog(edit: SectionEdit, vm: MainViewModel) {
    val s = edit.section
    var name by remember(edit) { mutableStateOf(s?.name ?: "") }
    var icon by remember(edit) { mutableStateOf(s?.icon?.takeIf { it in LineIcons.sectionIcons } ?: "folder") }
    var confirmDelete by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { vm.sectionEditor = null }, containerColor = P.surface, shape = RoundedCornerShape(22.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (s == null) (if (edit.kind == "pan") "新建网盘分区" else "新建视频分区") else if (s.builtin) "重命名分区" else "编辑分区",
                    color = P.text, fontSize = 18.sp, maxLines = 1, softWrap = false)
                // 新建时：标题右边「已移除 N」，点开把从侧边栏移除过的分区放回来
                val hidden = if (s == null) vm.sections.filter { it.kind == edit.kind && it.hidden } else emptyList()
                if (hidden.isNotEmpty()) {
                    var restore by remember { mutableStateOf(false) }
                    Spacer(Modifier.weight(1f))
                    Box {
                        TextButton(onClick = { restore = true }) { Text("已移除 ${hidden.size}", fontSize = 14.sp, color = P.text3) }
                        DropdownMenu(restore, { restore = false }, containerColor = P.surface, shape = RoundedCornerShape(14.dp)) {
                            Text("点一下放回侧边栏", fontSize = 12.sp, color = P.text3,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                            hidden.forEach { h -> MenuItem(LineIcons.named(h.icon), h.name) { restore = false; vm.hideSection(h, false) } }
                        }
                    }
                }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it.take(20) }, singleLine = true, shape = RoundedCornerShape(12.dp),
                    placeholder = { Text("例如：收藏、学习、音乐、动漫") })
                if (s?.builtin == true) {
                    Spacer(Modifier.height(10.dp))
                    Text(if (s.kind == "pan") "解析过的${s.name}分享会自动放进这个分区。" else "${s.name} 的视频下载后会自动放进这个分区。",
                        fontSize = 13.sp, color = P.text3)
                    TextButton(onClick = { vm.hideSection(s); vm.sectionEditor = null; if (vm.historySection == s.id) vm.showSection(-1) },
                        modifier = Modifier.padding(top = 6.dp)) {
                        Text("从侧边栏移除（不用这个平台时）", color = P.err)
                    }
                } else {
                    Spacer(Modifier.height(14.dp))
                    Text("图标", fontSize = 13.sp, color = P.text3)
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LineIcons.sectionIcons.forEach { k ->
                            Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
                                .background(if (k == icon) P.selected else Color.Transparent)
                                .clickable { icon = k }, contentAlignment = Alignment.Center) {
                                LIcon(LineIcons.named(k), if (k == icon) P.text else P.text3, 22.dp)
                            }
                        }
                    }
                }
                if (s != null && !s.builtin) TextButton(onClick = { confirmDelete = true }, modifier = Modifier.padding(top = 6.dp)) {
                    Text("删除这个分区", color = P.err)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank(), onClick = {
                if (s == null) vm.createSection(name, icon, edit.moveIn, edit.kind, edit.moveParse) else vm.updateSection(s, name, icon)
                vm.sectionEditor = null
            }) { Text(if (s == null) "创建" else "保存", color = if (name.isNotBlank()) P.accent else P.text4) }
        },
        dismissButton = { TextButton(onClick = { vm.sectionEditor = null }) { Text("取消", color = P.text2) } })
    if (confirmDelete && s != null) VdAlert("删除分区「${s.name}」？", "里面的记录不会被删除，会回到所属平台的分区。", "删除", danger = true,
        onConfirm = { confirmDelete = false; vm.deleteSection(s); vm.sectionEditor = null; vm.showSection(-1) },
        onDismiss = { confirmDelete = false })
}

// ================================================================ 设置页（Claude 手机版设置的样子）

@Composable
private fun SettingsScreen(vm: MainViewModel, chooseAvatar: () -> Unit, back: () -> Unit) {
    val ctx = LocalContext.current
    val login = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == android.app.Activity.RESULT_OK) vm.onBiliLoggedIn()
    }
    var accountMenu by remember { mutableStateOf(false) }
    var editName by remember { mutableStateOf(false) }
    var avatarMenu by remember { mutableStateOf(false) }
    var credits by remember { mutableStateOf(false) }
    val adaptive = LocalAdaptive.current
    val tips = LocalShowTips.current
    var section by rememberSaveable { mutableStateOf<String?>(null) }
    val activeSection = if (adaptive.isTablet) (section ?: "personal") else section
    BackHandler(enabled = !adaptive.isTablet && section != null) { section = null }
    val sections = listOf(
        Triple("personal", S("set_cat_personal"), LineIcons.User) to S("set_cat_personal_desc"),
        Triple("download", S("set_cat_download"), LineIcons.Download) to S("set_cat_download_desc"),
        Triple("pan", S("set_cat_pan"), LineIcons.Folder) to S("set_cat_pan_desc"),
        Triple("cloud", S("set_cat_cloud"), LineIcons.CloudUp) to S("set_cat_cloud_desc"),
        Triple("background", S("set_cat_background"), LineIcons.Globe) to S("set_cat_background_desc"),
        Triple("core", S("set_cat_core"), LineIcons.Refresh) to S("set_cat_core_desc"),
        Triple("about", S("set_cat_about"), LineIcons.Info) to S("set_cat_about_desc"),
    )
    val b = vm.bili
    val title = if (adaptive.isTablet) S("nav_settings")
    else sections.firstOrNull { it.first.first == section }?.first?.second ?: S("nav_settings")

    val masterList: @Composable () -> Unit = {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box {
                Surface(shape = RoundedCornerShape(16.dp), color = P.surface, border = BorderStroke(1.dp, P.border),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable {
                        if (b?.loggedIn == true) accountMenu = true else login.launch(Intent(ctx, BiliLoginActivity::class.java))
                    }) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(if (b?.loggedIn == true) b.name else vm.nickname, 40.dp, image = vm.avatar)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(when {
                                b?.loggedIn == true -> b.name
                                b?.expired == true -> S("set_bili_expired")
                                else -> S("set_bili_not_logged")
                            }, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = P.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (b?.loggedIn == true) S("set_bili_manage") else S("set_bili_hint"),
                                fontSize = 12.sp, color = P.text3, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (b?.loggedIn == true && b.vipLabel.isNotEmpty()) Text(b.vipLabel, color = P.onPrimary, fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(CircleShape).background(P.primary)
                                .padding(horizontal = 8.dp, vertical = 3.dp))
                        Spacer(Modifier.width(4.dp))
                        LIcon(LineIcons.ChevronRight, P.text3, 17.dp)
                    }
                }
                DropdownMenu(accountMenu, { accountMenu = false }, containerColor = P.surface, shape = RoundedCornerShape(14.dp)) {
                    MenuItem(LineIcons.Tv, S("set_bili_rescan")) { accountMenu = false; login.launch(Intent(ctx, BiliLoginActivity::class.java)) }
                    MenuItem(LineIcons.LogOut, S("set_bili_logout"), P.err) { accountMenu = false; vm.logoutBili() }
                }
            }
            SettingsGroup {
                sections.forEachIndexed { i, (sec, desc) ->
                    val selected = adaptive.isTablet && activeSection == sec.first
                    Box(Modifier.background(if (selected) P.selected else Color.Transparent)) {
                        SettingsRow(sec.third, sec.second, if (adaptive.isTablet) null else desc,
                            divider = i < sections.lastIndex, subtitleIsTip = true,
                            onClick = { section = sec.first }) {
                            LIcon(LineIcons.ChevronRight, if (selected) P.accent else P.text3, 17.dp)
                        }
                    }
                }
            }
            Text("这个软件的代码几乎全部由 Claude 编写。图标「星芒落点」和界面风格是向 Claude 应用致敬的原创设计，" +
                "不是 Anthropic 的官方作品，本项目与 Anthropic 没有任何官方关系。",
                fontSize = 11.sp, color = P.text3, lineHeight = 16.sp, modifier = Modifier.padding(horizontal = 6.dp))
            Spacer(Modifier.height(12.dp))
        }
    }

    val detailPane: @Composable (String) -> Unit = { secKey ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (adaptive.isTablet) {
                Text(
                    sections.firstOrNull { it.first.first == secKey }?.first?.second ?: "",
                    fontFamily = Serif,
                    fontSize = 22.sp,
                    color = P.text,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                )
            }
            if (secKey == "personal") {
                SettingsGroup(S("set_group_language")) {
                    SettingsRow(
                        LineIcons.Globe,
                        S("set_language"),
                        I18n.displayNameFor(vm.languageCode),
                        divider = false,
                        onClick = { vm.showLanguagePicker = true },
                    ) {
                        LIcon(LineIcons.ChevronRight, P.text3, 18.dp)
                    }
                }
                SettingsGroup(S("set_group_personal")) {
                    Box {
                        SettingsRow(LineIcons.User, S("set_avatar"),
                            if (vm.avatar != null) S("set_avatar_set") else S("set_avatar_unset"),
                            onClick = { if (vm.avatar != null) avatarMenu = true else chooseAvatar() }) {
                            Avatar(if (b?.loggedIn == true) b.name else vm.nickname, 34.dp, image = vm.avatar)
                        }
                        DropdownMenu(avatarMenu, { avatarMenu = false }, containerColor = P.surface, shape = RoundedCornerShape(14.dp)) {
                            MenuItem(LineIcons.Image, S("set_avatar_change")) { avatarMenu = false; chooseAvatar() }
                            MenuItem(LineIcons.Edit, S("set_avatar_adjust")) { avatarMenu = false; vm.adjustAvatar() }
                            MenuItem(LineIcons.Trash, S("set_avatar_remove"), P.err) { avatarMenu = false; vm.removeAvatar() }
                        }
                    }
                    SettingsRow(LineIcons.Type, S("set_nickname"), vm.nickname.ifEmpty { S("set_nickname_unset") }, divider = false,
                        onClick = { editName = true }) { LIcon(LineIcons.ChevronRight, P.text3, 18.dp) }
                }
                SettingsGroup(S("set_group_appearance")) {
                    SettingsRow(LineIcons.Monitor, S("set_theme"), when (vm.themeMode) {
                        "light" -> S("set_theme_light"); "dark" -> S("set_theme_dark"); else -> S("set_theme_system")
                    }) {
                        Row(Modifier.clip(RoundedCornerShape(12.dp)).border(1.dp, P.borderStrong, RoundedCornerShape(12.dp)).padding(3.dp)) {
                            listOf("system" to LineIcons.Monitor, "light" to LineIcons.Sun, "dark" to LineIcons.Moon).forEach { (m, icon) ->
                                Box(Modifier.size(34.dp).clip(RoundedCornerShape(9.dp))
                                    .background(if (vm.themeMode == m) P.selected else Color.Transparent)
                                    .clickable { vm.changeTheme(m) }, contentAlignment = Alignment.Center) {
                                    LIcon(icon, if (vm.themeMode == m) P.text else P.text3, 18.dp)
                                }
                            }
                        }
                    }
                    SettingsRow(null, S("set_oled"), if (vm.darkOled) S("set_oled_on") else S("set_oled_off"), subtitleIsTip = true) {
                        Switch(vm.darkOled, { vm.changeOled(it) })
                    }
                    SettingsRow(null, S("set_show_tips"), S("set_show_tips_desc"), subtitleIsTip = true, divider = false) {
                        Switch(vm.showTips, { vm.changeShowTips(it) })
                    }
                }
                SettingsGroup(S("set_group_fonts")) { FontRows(vm) }
            }
            if (secKey == "download") SettingsGroup { DownloadOptionRows(vm) }
            if (secKey == "pan") {
                LaunchedEffect(Unit) { vm.pan.refreshAccounts() }
                SettingsGroup("网盘账号") { PanAccountRows(vm) }
                SettingsGroup("Telegram 账号") { TgAccountRows(vm) }
                SettingsGroup("网盘下载") { PanSettingRows(vm) }
            }
            if (secKey == "cloud") SettingsGroup { CloudRows(vm) }
            if (secKey == "background") SettingsGroup { BackgroundRows(vm) }
            if (secKey == "core") SettingsGroup { CoreRows(vm) }
            if (secKey == "about") SettingsGroup {
                val rel = vm.appRelease
                SettingsRow(LineIcons.Info, S("about_version"), "${S("app_name")} ${vm.appVersion}" +
                        (if (vm.appCheckStatus.isNotEmpty()) " · ${vm.appCheckStatus}" else ""),
                    subtitleColor = if (rel != null) P.accent else null,
                    onClick = { if (rel != null) vm.showAppUpdate = true else vm.checkApp() }) {
                    if (vm.appCheckBusy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = P.text3)
                    else LIcon(LineIcons.ChevronRight, P.text3, 18.dp)
                }
                SettingsRow(null, S("about_check_on_launch"), subtitleIsTip = true) {
                    Switch(vm.checkAppUpdate, { vm.changeCheckAppUpdate(it) })
                }
                SettingsRow(LineIcons.Sparkle, S("about_rerun_wizard"), S("about_rerun_wizard_desc"), subtitleIsTip = true,
                    onClick = { vm.reopenOnboarding() }) {
                    LIcon(LineIcons.ChevronRight, P.text3, 18.dp)
                }
                SettingsRow(LineIcons.Github, S("about_github"), onClick = { openWeb(ctx, GITHUB_URL) }) {
                    LIcon(LineIcons.External, P.text3, 18.dp)
                }
                SettingsRow(LineIcons.Heart, S("about_credits"), divider = false,
                    onClick = { credits = true }) {
                    LIcon(LineIcons.ChevronRight, P.text3, 18.dp)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        TopBar(title, onBack = if (adaptive.isTablet) null else ({ if (section != null) section = null else back() }))
        if (adaptive.isTablet) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Box(Modifier.width(290.dp).fillMaxHeight()) { masterList() }
                Box(Modifier.width(1.dp).fillMaxHeight().background(P.border))
                Box(Modifier.weight(1f).fillMaxHeight()) { detailPane(activeSection ?: "personal") }
            }
        } else {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (section == null) masterList() else detailPane(section!!)
            }
        }
    }
    if (editName) {
        var name by remember { mutableStateOf(vm.nickname) }
        AlertDialog(onDismissRequest = { editName = false }, containerColor = P.surface, shape = RoundedCornerShape(22.dp),
            title = { Text("首页该怎么称呼你？", color = P.text, fontSize = 18.sp) },
            text = {
                Column {
                    Text("显示在首页的问候语里，比如「晚上好，Moyer」。留空就只打招呼。", fontSize = 13.sp, color = P.text3)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(name, { name = it.take(20) }, singleLine = true, placeholder = { Text("例如：Moyer") },
                        shape = RoundedCornerShape(12.dp))
                }
            },
            confirmButton = { TextButton(onClick = { vm.changeNickname(name); editName = false }) { Text("保存", color = P.accent) } },
            dismissButton = { TextButton(onClick = { editName = false }) { Text("取消", color = P.text2) } })
    }
    if (credits) VdAlert(title = "致谢与开源许可",
        text = "· yt-dlp：视频解析核心（Unlicense）\n· PanDL 网盘下载器：网盘解析与下载核心（同一作者，Go 编写，已合并进本软件）\n" +
            "· FFmpeg：音视频处理（电脑版内置，GPL）\n" +
            "· Media3 / Compose / Coil：安卓界面与视频处理（Apache 2.0）\n" +
            "· Chaquopy：在安卓上运行 Python\n· Hanken Grotesk、Source Serif 4：界面英文字体，截取拉丁字母后改名 VDSans / VDSerif（SIL Open Font License 1.1）\n" +
            "· B站、X、YouTube、抖音、快手、百度网盘、夸克网盘、123云盘、Mega 的 logo 是各自的商标，只用来标识对应的分区",
        confirm = "知道了", onConfirm = { credits = false }, onDismiss = { credits = false })
}

@Composable
private fun VdAlert(title: String, text: String, confirm: String, danger: Boolean = false, dismiss: String? = "取消",
                    onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, containerColor = P.surface, shape = RoundedCornerShape(22.dp),
        title = { Text(title, color = P.text, fontSize = 18.sp) },
        text = { Text(text, color = P.text2, fontSize = 14.sp, lineHeight = 21.sp, modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm, color = if (danger) P.err else P.accent) } },
        dismissButton = if (dismiss != null && confirm != "知道了") ({ TextButton(onClick = onDismiss) { Text(dismiss, color = P.text2) } }) else null)
}

// ================================================================ 登录信息 / 后台 / 封面 / 重复下载

@Composable
private fun CookieManagerDialog(vm: MainViewModel) {
    val ctx = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.importCookies(it) } }
    val login = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == android.app.Activity.RESULT_OK)
            vm.onSiteLoggedIn(it.data?.getStringExtra(SiteLoginActivity.RESULT_NAME) ?: "网站")
    }
    var other by remember { mutableStateOf("") }
    // 固定列出的几个常用网站 + 登录 / 导入过的其它网站
    val saved = vm.cookieSites.associateBy { it.site }
    val rows = LOGIN_SITES.map { it to saved[it.key] } +
        vm.cookieSites.filter { c -> LOGIN_SITES.none { it.key == c.site } }.map { c -> loginSiteFor(c.site) to c }
    AlertDialog(
        onDismissRequest = { vm.showCookieManager = false }, containerColor = P.surface, shape = RoundedCornerShape(22.dp),
        title = { Text("网站登录信息", color = P.text, fontSize = 18.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (LocalShowTips.current) Text("有些网站要登录才能下载。点「登录」在 App 里打开网站登录，登录信息加密保存在本机。",
                    fontSize = 12.sp, color = P.text3, lineHeight = 18.sp, modifier = Modifier.padding(bottom = 6.dp))
                rows.forEach { (site, s) ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(site?.name ?: s?.name ?: "", fontSize = 15.sp, color = P.text)
                            Text(if (s == null) "未登录" else (if (s.ageDays > 0) "${s.ageDays} 天前保存" else "今天保存") +
                                if (s.expired) " · 已过期" else "", fontSize = 12.sp, color = if (s?.expired == true) P.warn else P.text3)
                        }
                        if (site != null && site.key != "youtube.com") TextButton(onClick = { login.launch(SiteLoginActivity.intent(ctx, site)) }) {
                            Text(if (s == null) "登录" else "重新登录", color = P.accent)
                        }
                        if (s != null) TextButton(onClick = { vm.clearCookies(s) }) { Text("清除", color = P.err) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(other, { other = it }, singleLine = true, shape = RoundedCornerShape(12.dp),
                        placeholder = { Text("其它网址", fontSize = 14.sp) }, modifier = Modifier.weight(1f))
                    TextButton(onClick = {
                        val site = loginSiteFor(other)
                        if (site == null) vm.toast("请填要登录的网站网址，例如 www.example.com")
                        else { other = ""; login.launch(SiteLoginActivity.intent(ctx, site)) }
                    }) { Text("登录", color = P.accent) }
                }
                Text("YouTube 不能在 App 里登录（谷歌不允许），需要的话在电脑浏览器里导出 cookies.txt 再「导入」。",
                    fontSize = 12.sp, color = P.text3, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp))
            }
        },
        confirmButton = { TextButton(onClick = { vm.showCookieManager = false }) { Text("关闭", color = P.text2) } },
        dismissButton = {
            Row {
                TextButton(onClick = { vm.showCookieManager = false; vm.showCookieHelp = true }) { Text("导入说明", color = P.text2) }
                TextButton(onClick = { pick.launch(arrayOf("text/plain", "text/*", "application/octet-stream", "*/*")) }) {
                    Text("导入 cookies.txt", color = P.text2)
                }
            }
        },
    )
}

@Composable
private fun CookieHelpDialog(vm: MainViewModel) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { vm.showCookieHelp = false; vm.importCookies(it) }
    }
    AlertDialog(
        onDismissRequest = { vm.showCookieHelp = false }, containerColor = P.surface, shape = RoundedCornerShape(22.dp),
        title = { Text("导入网站登录信息", color = P.text, fontSize = 18.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("YouTube 不允许在 App 里登录（有时还会拦截 VPN 节点要求「人机验证」），个别网站在 App 里登录不上。" +
                    "这时可以借电脑浏览器导出登录信息：", fontSize = 14.sp, color = P.text2, lineHeight = 21.sp)
                Spacer(Modifier.height(8.dp))
                listOf(
                    "电脑浏览器（Chrome / Edge / Firefox）安装扩展「Get cookies.txt LOCALLY」",
                    "在浏览器里登录这个网站（YouTube 建议用小号、在无痕窗口里登录），打开网站首页",
                    "点扩展图标 → Export，得到类似 www.tiktok.com_cookies.txt 的文件",
                    "YouTube：导出后关掉无痕窗口（继续用它浏览会让导出的登录信息失效）",
                    "把文件传到手机（微信 / QQ 文件传输都行），点下面的「导入」选中它；也可以在文件管理器里把它「分享」给本应用",
                ).forEachIndexed { i, t ->
                    Text("${i + 1}. $t", fontSize = 14.sp, color = P.text2, lineHeight = 21.sp, modifier = Modifier.padding(vertical = 2.dp))
                }
                Spacer(Modifier.height(8.dp))
                Text("登录信息加密保存在本机这个 App 里，每个网站单独保存，可以随时在「网站登录信息」里清除。" +
                    "TikTok、X 等可以直接在「网站登录信息」里点「登录」；B站 在设置页顶部扫码登录。", fontSize = 12.sp, color = P.text3, lineHeight = 18.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = { pick.launch(arrayOf("text/plain", "text/*", "application/octet-stream", "*/*")) }) {
                Text("导入", color = P.accent)
            }
        },
        dismissButton = { TextButton(onClick = { vm.showCookieHelp = false }) { Text("关闭", color = P.text2) } },
    )
}

/** 系统弹窗：允许本 App 在后台不受电池优化限制 */
@android.annotation.SuppressLint("BatteryLife")
internal fun requestUnrestrictedBattery(ctx: Context, vm: MainViewModel) = requestUnrestricted(ctx, vm)

@android.annotation.SuppressLint("BatteryLife")
private fun requestUnrestricted(ctx: Context, vm: MainViewModel) {
    runCatching {
        ctx.startActivity(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${ctx.packageName}")))
    }.recoverCatching {
        ctx.startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }.onFailure { vm.toast("请在 设置 → 电池 → 应用耗电管理 里允许本应用后台运行") }
}

/** 设置 → 解析内核：版本、在线更新、自动更新、恢复内置版本 */
@Composable
private fun CoreRows(vm: MainViewModel) {
    val ctx = LocalContext.current
    val info = vm.coreInfo
    val ver = info?.version ?: "加载中"
    SettingsRow(LineIcons.Refresh, "yt-dlp $ver" + if (info?.active == true) "（已在线更新）" else "",
        vm.coreStatus.ifEmpty { "网站改版导致解析失败时，更新内核通常就能恢复，不用等新的 App" },
        subtitleColor = if (vm.coreStatus.startsWith("更新失败")) P.err else null,
        onClick = if (vm.coreBusy) null else ({ vm.updateCore() })) {
        if (vm.coreBusy) CircularProgressIndicator(progress = { vm.coreProgress }, modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp, color = P.accent)
        else Text("检查更新", fontSize = 13.sp, color = P.accent)
    }
    if (vm.corePending) {
        SettingsRow(null, "重启 App", if (vm.canRestart) (if (info?.downloaded.isNullOrEmpty()) "恢复为内置版本，重启后生效" else "新内核 ${info?.downloaded} 已下载，重启后生效") else "有下载正在进行，下载完再重启",
            onClick = if (vm.canRestart) ({ restartApp(ctx) }) else null) {
            Text("立即重启", fontSize = 13.sp, color = if (vm.canRestart) P.accent else P.text3)
        }
    }
    val canReset = info != null && info.downloaded.isNotEmpty()
    SettingsRow(null, "更新通道", "预览版每天更新，网站改版后修得最快，偶尔会有新问题；一般用稳定版就够了", subtitleIsTip = true) {
        Choice(listOf("stable" to "稳定版", "nightly" to "预览版"), vm.coreChannel) { vm.changeCoreChannel(it) }
    }
    SettingsRow(null, "自动更新内核", "连着 Wi-Fi 时每天检查一次；有新版就自动下载，下次打开 App 时用上。" +
            "解析失败、看起来像是内核过期时也会马上检查一次", subtitleIsTip = true, divider = canReset) {
        Switch(vm.autoCoreUpdate, { vm.changeAutoCoreUpdate(it) })
    }
    if (canReset) {
        SettingsRow(null, "恢复为内置版本", "更新后反而解析不了时用，回到 App 自带的 ${info?.bundled}", subtitleIsTip = true, divider = false,
            onClick = { vm.resetCore() }) {
            Text("恢复", fontSize = 13.sp, color = P.text2)
        }
    }
}

/** 重新打开 App（新内核要重启 Python 才能生效） */
fun restartApp(ctx: Context) {
    // 在前台直接启动新的任务再结束进程：系统发现界面所在的进程没了，会新开一个进程把它打开
    // （安卓 14 起不允许用定时器从后台拉起界面）
    val component = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.component ?: return
    ctx.startActivity(Intent.makeRestartActivityTask(component))
    Runtime.getRuntime().exit(0)
}

/** 更新内容里的一行：支持 **粗体** 和 `行内代码` */
@Composable
private fun richText(text: String): androidx.compose.ui.text.AnnotatedString = androidx.compose.ui.text.buildAnnotatedString {
    val rx = Regex("""\*\*(.+?)\*\*|`([^`]+)`""")
    var pos = 0
    for (m in rx.findAll(text)) {
        append(text.substring(pos, m.range.first))
        if (m.groupValues[1].isNotEmpty()) {
            pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.SemiBold, color = P.text))
            append(m.groupValues[1])
        } else {
            pushStyle(androidx.compose.ui.text.SpanStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                background = P.subtle, fontSize = 13.sp))
            append(m.groupValues[2])
        }
        pop()
        pos = m.range.last + 1
    }
    append(text.substring(pos))
}

/** 「2026-11-10T08:00:00Z」→「11 月 10 日」（按手机的时区） */
private fun fmtPublished(iso: String): String = runCatching {
    val t = java.time.Instant.parse(iso).atZone(java.time.ZoneId.systemDefault())
    "${t.monthValue} 月 ${t.dayOfMonth} 日"
}.getOrDefault("")

/**
 * 更新窗口（和电脑版同一个结构）：顶部星芒 + 「链接解析下载器 x.y.z」+ 一行灰色小字（当前版本 · 发布日期 · 安装包大小）；
 * 中间是按「新功能 / 改进 / 修复」分组的更新内容，内容多时在窗口里滚动，不截断；
 * 底部「下载」「以后再说」「跳过此版本」和「在 GitHub 查看完整说明」。
 */
@Composable
private fun AppUpdateDialog(vm: MainViewModel) {
    val ctx = LocalContext.current
    val rel = vm.appRelease ?: return
    Dialog(onDismissRequest = { vm.showAppUpdate = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val adaptive = LocalAdaptive.current
        Surface(shape = RoundedCornerShape(24.dp), color = P.surface, border = BorderStroke(1.dp, P.border),
            modifier = Modifier.padding(horizontal = 22.dp)
                .then(if (adaptive.isTablet) Modifier.widthIn(max = adaptive.dialogMaxWidth) else Modifier)
                .fillMaxWidth()) {
            Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spark(34.dp)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text("链接解析下载器 ${rel.version}", fontFamily = Serif, fontSize = 21.sp, color = P.text)
                        Text(listOf("当前 ${vm.appVersion}", fmtPublished(rel.published).let { if (it.isEmpty()) "" else "发布于 $it" },
                            if (rel.size > 0) "安装包 ${fmtSize(rel.size)}" else "").filter { it.isNotEmpty() }.joinToString(" · "),
                            fontSize = 12.sp, color = P.text3)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(P.border))
                Column(Modifier.weight(1f, fill = false).heightIn(max = 420.dp).verticalScroll(rememberScrollState())
                    .padding(vertical = 12.dp)) {
                    if (rel.sections.isEmpty()) Text("这个版本没有写更新内容，可以到 GitHub 查看完整说明。", fontSize = 14.sp, color = P.text3)
                    rel.sections.forEachIndexed { i, (title, items) ->
                        if (title.isNotEmpty()) Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = P.text,
                            modifier = Modifier.padding(top = if (i == 0) 0.dp else 12.dp, bottom = 4.dp))
                        items.forEach { item ->
                            Row(Modifier.padding(vertical = 3.dp)) {
                                Text("•", fontSize = 14.sp, color = P.text3, modifier = Modifier.width(16.dp))
                                Text(richText(item), fontSize = 14.sp, lineHeight = 21.sp, color = P.text2)
                            }
                        }
                    }
                    Text("在 GitHub 查看完整说明", fontSize = 13.sp, color = P.accent,
                        modifier = Modifier.padding(top = 12.dp).clickable { openWeb(ctx, rel.page) })
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(P.border))
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { vm.skipAppVersion() }) { Text("跳过此版本", color = P.text3, fontSize = 13.sp) }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { vm.showAppUpdate = false }) { Text("以后再说", color = P.text2) }
                    Spacer(Modifier.width(4.dp))
                    PrimaryButton("下载", icon = LineIcons.Download) {
                        vm.showAppUpdate = false
                        openWeb(ctx, rel.download.ifEmpty { rel.page })       // 用浏览器下载安装包，不另外申请「安装应用」权限
                    }
                }
            }
        }
    }
}

@Composable
private fun BatteryDialog(vm: MainViewModel) {
    val ctx = LocalContext.current
    VdAlert(title = "让后台下载不被限速？",
        text = "很多手机锁屏后会限制后台 App 的网速，下载会变得很慢。\n\n点「去开启」，在弹出的窗口里选「允许」即可。之后也可以在「设置」里开启。",
        confirm = "去开启", dismiss = "以后再说", onConfirm = { vm.askBattery = false; requestUnrestricted(ctx, vm) },
        onDismiss = { vm.askBattery = false })
}

@Composable
private fun CoverDialog(item: VideoItem, vm: MainViewModel) {
    Dialog(onDismissRequest = { vm.coverItem = null }) {
        Surface(shape = RoundedCornerShape(22.dp), color = P.surface) {
            Column(Modifier.padding(16.dp)) {
                Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, color = P.text, fontSize = 15.sp)
                Spacer(Modifier.height(12.dp))
                AsyncImage(item.thumbnail, "封面", contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).clip(RoundedCornerShape(12.dp)))
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("保存原图到相册（JPG）", fontSize = 12.sp, color = P.text3, modifier = Modifier.weight(1f))
                    TextButton(onClick = { vm.coverItem = null }) { Text("关闭", color = P.text2) }
                    PrimaryButton("保存封面", icon = LineIcons.Download) { vm.saveCoverNow(item); vm.coverItem = null }
                }
            }
        }
    }
}

@Composable
private fun DuplicateDialog(item: VideoItem, hit: HistoryHit, vm: MainViewModel) {
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = { vm.duplicate = null }, containerColor = P.surface, shape = RoundedCornerShape(22.dp),
        title = { Text("已经下载过了", color = P.text, fontSize = 18.sp) },
        text = { Text("「${item.title}」的「${hit.quality}」在 ${fmtTime(hit.ts)} 下载过，还要再下载一次吗？", color = P.text2, fontSize = 14.sp) },
        confirmButton = {
            TextButton(onClick = { vm.duplicate = null; vm.startDownload(item); vm.toast("✓ 已加入下载") }) { Text("重新下载", color = P.accent) }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { vm.duplicate = null }) { Text("取消", color = P.text2) }
                TextButton(onClick = { vm.duplicate = null; openUri(ctx, Uri.parse(hit.uri), "video/*", vm) }) { Text("打开已有文件", color = P.text) }
            }
        },
    )
}

// ================================================================ 选集

@Composable
private fun EpisodeDialog(sheet: EpisodeSheet, vm: MainViewModel) {
    // 勾选按链接记：B站 主页 / 收藏夹换来源后，之前勾的还在（一起加入解析）
    val picked = remember(sheet) { mutableStateMapOf<String, Episode>() }
    var search by remember { mutableStateOf("") }
    var autoDl by remember { mutableStateOf(true) }
    var res by remember { mutableIntStateOf(0) }
    var sourceMenu by remember { mutableStateOf(false) }
    val known = remember(sheet) { vm.items.map { it.url }.toSet() }
    val episodes = sheet.episodes
    val visible = episodes.filter { search.isBlank() || search.trim() in it.title }
    val count = picked.size
    val listState = remember(sheet, sheet.source) { LazyListState(maxOf(0, sheet.current - 2)) }
    fun ok(e: Episode) = e.url !in known && e.index != sheet.current && !e.invalid
    fun set(e: Episode, on: Boolean) { if (on) picked[e.url] = e else picked.remove(e.url) }

    Dialog(onDismissRequest = { vm.episodeSheet = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(P.bg).systemBarsPadding().padding(horizontal = 14.dp)) {
            TopBar("选集", { vm.episodeSheet = null })
            Text("${sheet.kind}：${sheet.title.ifEmpty { "未命名" }}" + if (sheet.sources.size <= 1) "（共 ${episodes.size} 个）" else "",
                fontSize = 13.sp, color = P.text3, maxLines = 2, modifier = Modifier.padding(horizontal = 6.dp))
            if (sheet.sources.size > 1) Box(Modifier.padding(top = 10.dp)) {
                val cur = sheet.sources.firstOrNull { it.key == sheet.source }
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(P.surface)
                    .border(1.dp, P.border, RoundedCornerShape(14.dp)).clickable(enabled = !sheet.switching) { sourceMenu = true }
                    .padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    LIcon(LineIcons.List, P.text3, 18.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(if (sheet.switching) "正在读取…" else (cur?.label ?: "选择列表") + "（${episodes.size} 个）",
                        fontSize = 15.sp, color = P.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    LIcon(LineIcons.ChevronDown, P.text3, 18.dp)
                }
                DropdownMenu(sourceMenu, { sourceMenu = false }, containerColor = P.surface, shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.heightIn(max = 520.dp)) {
                    sheet.sources.forEach { s ->
                        DropdownMenuItem(text = { Text(s.label + if (s.count > 0) "（${s.count}）" else "", fontSize = 14.sp, color = P.text) },
                            trailingIcon = { if (s.key == sheet.source) LIcon(LineIcons.Check, P.accent, 18.dp) },
                            onClick = { sourceMenu = false; vm.switchSource(sheet, s.key) })
                    }
                }
            }
            Row(Modifier.padding(vertical = 10.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(P.surface)
                .border(1.dp, P.border, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically) {
                LIcon(LineIcons.Search, P.text3, 19.dp)
                Spacer(Modifier.width(10.dp))
                BasicTextField(search, { search = it }, singleLine = true, textStyle = TextStyle(fontFamily = Sans, fontSize = 15.sp, color = P.text),
                    cursorBrush = SolidColor(P.accent), modifier = Modifier.weight(1f),
                    decorationBox = { inner -> Box { if (search.isEmpty()) Text("搜索标题…", color = P.text4, fontSize = 15.sp); inner() } })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallChip("全选") { visible.forEach { if (ok(it)) set(it, true) } }
                SmallChip("全不选") { picked.clear() }
                SmallChip("反选") { visible.forEach { if (ok(it)) set(it, it.url !in picked) } }
                if (sheet.current >= 0) SmallChip("当前之后") { episodes.forEach { if (ok(it)) set(it, it.index > sheet.current) } }
                Spacer(Modifier.weight(1f))
                Text("已选 $count", fontSize = 12.sp, color = P.text3)
            }
            LazyColumn(Modifier.weight(1f).padding(vertical = 6.dp), state = listState) {
                items(visible, key = { "${sheet.source}:${it.index}" }) { e ->
                    val have = e.url in known || e.index == sheet.current
                    val on = e.url in picked
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if (on) P.tintAccent else Color.Transparent)
                        .clickable(enabled = ok(e)) { set(e, !on) }
                        .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = on, onCheckedChange = { set(e, it) }, enabled = ok(e))
                        Column(Modifier.weight(1f)) {
                            Text("${e.index + 1}. ${e.title}", fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                color = if (have || e.invalid) P.text3 else P.text)
                            val meta = listOfNotNull(fmtDuration(e.duration).ifEmpty { null },
                                if (e.index == sheet.current) "▶ 当前" else null, if (e.url in known) "已在列表里" else null,
                                if (e.invalid) "已失效" else null)
                            if (meta.isNotEmpty()) Text(meta.joinToString(" · "), fontSize = 12.sp, color = P.text3)
                        }
                    }
                }
            }
            CardBox(Modifier.padding(bottom = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("解析完自动下载", fontSize = 15.sp, color = P.text, modifier = Modifier.weight(1f))
                    Switch(checked = autoDl, onCheckedChange = { autoDl = it })
                }
                if (autoDl) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf(0 to "最高", 1080 to "1080p", 720 to "720p", 480 to "480p").forEach { (v, name) ->
                        Text(name, fontSize = 13.sp, color = if (res == v) P.accent else P.text2,
                            modifier = Modifier.clip(CircleShape)
                                .background(if (res == v) P.tintAccent else Color.Transparent)
                                .border(1.dp, if (res == v) P.accent.copy(alpha = 0.4f) else P.borderStrong, CircleShape)
                                .clickable { res = v }.padding(horizontal = 12.dp, vertical = 6.dp))
                    }
                }
                Spacer(Modifier.height(10.dp))
                PrimaryButton(if (count > 0) "加入解析（$count）" else "请勾选要下载的视频", Modifier.fillMaxWidth(), enabled = count > 0) {
                    vm.addEpisodes(picked.values.toList(), autoDl, res)
                }
            }
        }
    }
}

@Composable
private fun SmallChip(text: String, onClick: () -> Unit) {
    Text(text, fontSize = 13.sp, color = P.text2, modifier = Modifier.clip(CircleShape).border(1.dp, P.borderStrong, CircleShape)
        .clickable(onClick = onClick).padding(horizontal = 11.dp, vertical = 5.dp))
}
