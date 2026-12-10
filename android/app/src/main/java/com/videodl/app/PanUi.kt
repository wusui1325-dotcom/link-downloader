package com.videodl.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.io.File

// ================================================================ 小部件

/** 卡片左边的网盘「封面」：浅灰圆角底 + 网盘 logo（单色，跟着主题变）；打开分享时星芒在转 */
@Composable
fun ProviderTile(provider: String, w: Dp, h: Dp, busy: Boolean = false) {
    Box(Modifier.size(width = w, height = h).clip(RoundedCornerShape(10.dp)).background(P.subtle)
        .border(1.dp, P.border, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
        if (busy) Spark(30.dp, busy = true)
        else LIcon(LineIcons.named(PAN_LOGOS[provider] ?: "folder"), P.text3, h * 0.42f)
    }
}

@Composable
private fun PanMenuItem(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, color: Color = P.text, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text, color = color, fontSize = 15.sp) }, onClick = onClick,
        leadingIcon = { LIcon(icon, if (color == P.text) P.text2 else color, 19.dp) })
}

private fun fileIcon(name: String, isDir: Boolean = false) = when {
    isDir -> LineIcons.Folder
    else -> when (name.substringAfterLast('.', "").lowercase()) {
        "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "ts", "rmvb", "mpg" -> LineIcons.Film
        "mp3", "flac", "wav", "aac", "m4a", "ogg", "ape", "opus" -> LineIcons.Music
        "jpg", "jpeg", "png", "gif", "bmp", "webp", "heic", "psd" -> LineIcons.Image
        "zip", "rar", "7z", "tar", "gz", "iso", "exe", "apk", "dmg" -> LineIcons.Cube
        "pdf", "epub", "mobi", "azw3" -> LineIcons.Book
        else -> LineIcons.FileText
    }
}

/** 文字被省略了吗（一行放不下 / 超过最多行数） */
private fun TextLayoutResult.isCut() = hasVisualOverflow || (lineCount > 0 && isLineEllipsized(lineCount - 1))

/**
 * 文件名：收起时只占一行，放不下时用「…」省略；展开时显示完整的名字（换成几行，外面用 animateContentSize 让高度平滑变化）。
 * 文件 [middle]：省略中间，开头和结尾的编号（如「（一）」「第3章」）、扩展名都看得见；
 * 文件夹：省略结尾（文件夹名开头最要紧，结尾多是「官方简体中文」这类大家都一样的字）。
 * [onCut] 报告收起时是不是被省略了（被省略了才可以点开）。
 */
@Composable
private fun NameText(name: String, open: Boolean, onCut: (Boolean) -> Unit, modifier: Modifier = Modifier,
                     middle: Boolean = true, fontSize: TextUnit = 14.sp, lineHeight: TextUnit = 20.sp, color: Color = P.text) {
    Text(name, fontSize = fontSize, lineHeight = lineHeight, color = color,
        maxLines = if (open) Int.MAX_VALUE else 1,
        overflow = if (open) TextOverflow.Clip else if (middle) TextOverflow.MiddleEllipsis else TextOverflow.Ellipsis,
        onTextLayout = { if (!open) onCut(it.isCut()) },
        modifier = modifier)
}

/** 卡片标题：平时最多 [lines] 行；被省略了的话点一下展开成完整的，再点收起 */
@Composable
private fun FoldTitle(text: String, lines: Int, fontSize: TextUnit, lineHeight: TextUnit, color: Color,
                      fontWeight: FontWeight = FontWeight.Normal) {
    var open by remember(text) { mutableStateOf(false) }
    var cut by remember(text) { mutableStateOf(false) }
    Text(text, maxLines = if (open) Int.MAX_VALUE else lines, overflow = TextOverflow.Ellipsis, fontSize = fontSize,
        lineHeight = lineHeight, fontWeight = fontWeight, color = color,
        onTextLayout = { if (!open) cut = it.isCut() },
        modifier = Modifier.animateContentSize().clip(RoundedCornerShape(6.dp))
            .clickable(enabled = cut || open) { open = !open })
}

/** 文件树里一行的高度（勾选框的大小）；名字和大小上下各留一点，让第一行文字和勾选框对齐，展开后多出来的行往下排 */
private val ROW_H = 40.dp

@Composable
private fun rowPad(lineHeight: TextUnit): Dp = with(LocalDensity.current) { ((ROW_H - lineHeight.toDp()) / 2).coerceAtLeast(0.dp) }

/** 打开下载好的网盘文件：先让系统登记到媒体库，再用对应的 App 打开 */
fun openPanFile(ctx: Context, path: String, vm: MainViewModel) {
    if (!File(path).exists()) { vm.toast(I18n.t("u_b89574ef")); return }
    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(path.substringAfterLast('.', "").lowercase()) ?: "*/*"
    val main = Handler(Looper.getMainLooper())
    MediaScannerConnection.scanFile(ctx, arrayOf(path), arrayOf(mime)) { _, uri ->
        main.post {
            if (uri == null) { vm.toast("文件在「下载/${path.substringAfter("/Download/")}」"); return@post }
            runCatching {
                ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure { vm.toast(I18n.t("toast_no_opener")) }
        }
    }
}

/** 打开系统的「下载」文件夹（网盘文件在「下载/链接解析下载器/网盘」里） */
fun openDownloads(ctx: Context, vm: MainViewModel) {
    runCatching {
        ctx.startActivity(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { vm.toast(I18n.t("u_9b4ed32f", Storage.FOLDER)) }
}

// ================================================================ 首页：一个网盘分享

@Composable
fun PanShareCard(s: PanShare, vm: MainViewModel) {
    val pan = vm.pan
    CardBox(padding = 12.dp) {
        Row {
            ProviderTile(s.provider, 124.dp, 70.dp, busy = s.state == "opening")
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                FoldTitle(s.title, 2, 15.sp, 20.sp, if (s.state == "list") P.text else P.text3,
                    if (s.state == "list") FontWeight.SemiBold else FontWeight.Normal)
                Spacer(Modifier.height(5.dp))
                when (s.state) {
                    "opening" -> Text(I18n.t("u_bb79962b"), color = P.text3, fontSize = 13.sp)
                    "error" -> Row {
                        LIcon(LineIcons.Alert, P.err, 15.dp, Modifier.padding(top = 2.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(s.error, color = P.err, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    "password" -> Text(if (s.pwdWrong) I18n.t("u_b76f2339", s.pwdLabel) else I18n.t("u_7000a02d", s.pwdLabel),
                        color = if (s.pwdWrong) P.err else P.text3, fontSize = 13.sp)
                    else -> Row(verticalAlignment = Alignment.CenterVertically) {
                        PlatformTag(s.name)
                        val files = s.roots.filter { !it.isDir }
                        val dirs = s.roots.size - files.size
                        val size = files.sumOf { maxOf(0L, it.size) }
                        Text("  " + listOfNotNull(if (dirs > 0) I18n.t("u_1fc432c5", dirs) else null,
                            if (files.isNotEmpty()) I18n.t("u_a0f5ce04", files.size) else null, fmtSize(size).ifEmpty { null })
                            .joinToString(" · ").ifEmpty { I18n.t("u_71967a14") },
                            color = P.text3, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        when (s.state) {
            "password" -> {
                var pwd by remember(s) { mutableStateOf("") }
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(pwd, { pwd = it.take(64) }, singleLine = true, shape = RoundedCornerShape(12.dp),
                        placeholder = { Text(s.pwdLabel) }, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    PrimaryButton(I18n.t("u_f526c899"), enabled = pwd.isNotBlank()) { pan.open(s, pwd.trim()) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { pan.remove(s) }) { Text(I18n.t("action_remove"), color = P.text3) }
                }
            }
            "error" -> Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { pan.remove(s) }) { Text(I18n.t("action_remove"), color = P.text3) }
                OutlineButton(I18n.t("action_retry"), icon = LineIcons.Refresh) { pan.open(s) }
            }
            "opening" -> Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { pan.remove(s) }) { Text(I18n.t("action_remove"), color = P.text3) }
            }
            "list" -> PanShareBody(s, vm)
        }
        // 这个分享的下载进度（每点一次下载一行）
        s.batchIds.mapNotNull { id -> pan.batches.firstOrNull { it.id == id } }.forEach { PanBatchLine(it, vm) }
    }
}

@Composable
private fun PanShareBody(s: PanShare, vm: MainViewModel) {
    val pan = vm.pan
    if (s.note.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
            LIcon(LineIcons.Alert, P.warn, 15.dp, Modifier.padding(top = 2.dp))
            Spacer(Modifier.width(6.dp))
            Text(s.note, color = P.text2, fontSize = 13.sp, lineHeight = 18.sp)
        }
        if (s.provider in PAN_LOGIN_PROVIDERS) Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
            PrimaryButton(I18n.t("u_6612cac6", s.name), icon = LineIcons.User) { pan.startLogin(s.provider) }
        }
    }
    val single = s.roots.size == 1 && !s.roots[0].isDir
    val picked = pan.picked(s)
    if (!single && s.roots.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        // 文件多 / 有文件夹时可以按文件名搜（没点开过的文件夹第一次搜的时候一起读出来）
        val searching = s.q.isNotEmpty()
        if (s.roots.any { it.isDir } || s.roots.size > 15) {
            SearchField(s.query, { pan.search(s, it) }, I18n.t("u_f278077d"), Modifier.fillMaxWidth())
            if (searching) {
                val n = pan.hitCount(s)
                Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (s.treeLoading) I18n.t("u_466a08c4", n, s.treeNote)
                         else (if (n > 0) I18n.t("u_b78934fb", n) else I18n.t("u_c5d3aa44")) + if (s.treeNote.isNotEmpty()) "（${s.treeNote}）" else "",
                        fontSize = 12.sp, color = P.text3, lineHeight = 16.sp, modifier = Modifier.weight(1f))
                    if (n > 0) TextButton(onClick = { pan.selectOnly(s) }) { Text(I18n.t("u_25d7cb9a"), color = P.brand, fontSize = 13.sp) }
                }
            } else Spacer(Modifier.height(4.dp))
        }
        val hits = if (searching) pan.matches(s) else emptyList()
        val allOn = if (searching) hits.isNotEmpty() && hits.all { it.state == androidx.compose.ui.state.ToggleableState.On }
            else s.roots.all { it.state == androidx.compose.ui.state.ToggleableState.On }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable { pan.setAll(s, !allOn) }.padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Checkbox(allOn, { pan.setAll(s, it) }, colors = checkColors())
                Text(if (searching) I18n.t("u_226797c2") else I18n.t("dlg_ep_all"), fontSize = 14.sp, color = P.text)
            }
            Spacer(Modifier.weight(1f))
            val files = picked.filter { !it.isDir }
            val dirs = picked.size - files.size
            val size = files.sumOf { maxOf(0L, it.size) }
            Text(if (picked.isEmpty()) I18n.t("u_152d1256") else I18n.t("u_17f3287f") + listOfNotNull(
                if (files.isNotEmpty()) I18n.t("u_a0f5ce04", files.size) + (if (size > 0) "（${fmtSize(size)}）" else "") else null,
                if (dirs > 0) I18n.t("u_1fc432c5", dirs) else null).joinToString("、"), fontSize = 12.sp, color = P.text3)
        }
        val rows = pan.visible(s)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, P.border, RoundedCornerShape(12.dp))
            .padding(vertical = 4.dp)) {
            var limit by remember(s) { mutableIntStateOf(200) }
            rows.take(limit).forEach { n -> key(n) { PanTreeRow(s, n, vm) } }
            if (rows.size > limit) TextButton(onClick = { limit += 500 }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(I18n.t("u_1ef6b5e2", rows.size - limit), color = P.text2)
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(LineIcons.X, { pan.remove(s) }, size = 38.dp, iconSize = 19.dp)
        Spacer(Modifier.width(6.dp))
        Text(if (s.adding) s.addNote else "", fontSize = 12.sp, color = P.brand, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f))
        Spacer(Modifier.width(6.dp))
        PrimaryButton(I18n.t("set_cat_download"), icon = LineIcons.Download, enabled = picked.isNotEmpty() && !s.adding && s.note.isEmpty()) {
            pan.download(s)
        }
    }
}

@Composable
private fun checkColors() = CheckboxDefaults.colors(checkedColor = P.primary, checkmarkColor = P.onPrimary,
    uncheckedColor = P.borderStrong)

/**
 * 文件树的一行。名字太长时只占一行、中间用「…」省略；
 * 点被省略了的文件名 → 展开显示完整的名字（再点收起），勾选用左边的勾选框；名字没被省略时点一下就是勾选。
 * 文件夹点一下是展开 / 收起，展开的文件夹显示完整的名字（它就是下面这些文件的标题）。
 */
@Composable
private fun PanTreeRow(s: PanShare, n: PanNode, vm: MainViewModel) {
    val pan = vm.pan
    val open = n.nameOpen || (n.isDir && n.expanded)
    val pad = rowPad(20.sp)
    Row(Modifier.fillMaxWidth().clickable {
            when {
                n.isDir -> pan.expand(s, n)
                n.nameCut || n.nameOpen -> n.nameOpen = !n.nameOpen
                else -> pan.toggle(n)
            }
        }.padding(start = (2 + n.depth * 14).dp, end = 10.dp), verticalAlignment = Alignment.Top) {
        // 缩进、箭头、勾选框都比以前窄一点，把地方让给名字（深一层的文件以前只剩六七个字的位置）
        Box(Modifier.width(22.dp).height(ROW_H), contentAlignment = Alignment.Center) {
            if (n.isDir) LIcon(if (n.expanded) LineIcons.ChevronDown else LineIcons.ChevronRight, P.text3, 16.dp)
        }
        TriStateCheckbox(n.state, { pan.toggle(n) }, colors = checkColors(), modifier = Modifier.width(34.dp).height(ROW_H))
        Box(Modifier.height(ROW_H), contentAlignment = Alignment.Center) { LIcon(fileIcon(n.name, n.isDir), P.text3, 18.dp) }
        Spacer(Modifier.width(6.dp))
        val info = when {         // 右边那一列：文件大小 / 文件夹的读取进度
            n.loading -> n.loadNote.ifEmpty { I18n.t("u_f950213a") }
            n.isDir && n.loaded && n.children.isEmpty() -> I18n.t("u_dca73648")
            n.isDir -> ""
            else -> fmtSize(n.size)
        }
        // 展开了全名的文件：名字占满整行（右边那一列让出来），大小挪到名字下面，免得只差一两个字也折成两行
        val below = open && !n.isDir
        Column(Modifier.weight(1f).padding(vertical = pad).animateContentSize()) {
            NameText(n.name, open, { n.nameCut = it }, middle = !n.isDir)
            if (below && info.isNotEmpty()) Text(info, fontSize = 12.sp, lineHeight = 18.sp, color = P.text3)
        }
        if (!below) {
            Spacer(Modifier.width(6.dp))
            Text(info, fontSize = 12.sp, lineHeight = 20.sp, color = P.text3, maxLines = 1, modifier = Modifier.padding(vertical = pad))
        }
    }
}

// ================================================================ 下载进度

@Composable
private fun batchStatus(st: BatchStats): Pair<String, Color> = when {
    st.total == 0 -> (if (PanEngine.alive) I18n.t("u_1ae6b19f") else I18n.t("status_queued")) to P.text3
    st.active > 0 -> ("${(st.progress * 100).toInt()}%" + if (st.phase.isNotEmpty()) " · ${st.phase}" else "") to P.brand
    st.failed > 0 -> (if (st.total > 1) I18n.t("u_4e3efcde", st.failed) else I18n.t("u_e0dab22b")) to P.err
    st.paused > 0 -> I18n.t("u_fcbae46b") to P.text3
    else -> (if (st.verified == st.total) I18n.t("u_ebbe43e3") else I18n.t("status_done")) to P.ok
}

private fun batchDetail(st: BatchStats) = listOfNotNull(
    if (st.total > 1) I18n.t("u_ea6ce7b5", st.done, st.total) else null,      // 一个任务（单个文件 / 一个种子）时不说「0/1 个文件」
    if (st.size > 0 && st.active > 0) "${fmtSize(st.downloaded).ifEmpty { "0 MB" }} / ${fmtSize(st.size)}"
    else if (st.size > 0) fmtSize(st.size) else null,
    if (st.speed > 0) "${fmtSize(st.speed)}/s" else null,
).joinToString(" · ")

@Composable
private fun batchColor(st: BatchStats) = when {
    st.active > 0 -> P.brand
    st.failed > 0 -> P.err
    st.paused > 0 -> P.text4
    else -> P.ok
}

/** 网盘卡片里的一行下载进度 */
@Composable
fun PanBatchLine(b: PanBatch, vm: MainViewModel) {
    val ctx = LocalContext.current
    val st = vm.pan.stats(b)
    Column(Modifier.padding(top = 10.dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(P.border))
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val (status, color) = batchStatus(st)
            Text(status, fontSize = 13.sp, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(6.dp))
            Text(batchDetail(st), fontSize = 12.sp, color = P.text3, maxLines = 1, modifier = Modifier.weight(1f))
            BatchPrimaryButton(b, st, vm, ctx)
        }
        Spacer(Modifier.height(4.dp))
        ProgressLine(st.progress, batchColor(st))
    }
}

@Composable
private fun BatchPrimaryButton(b: PanBatch, st: BatchStats, vm: MainViewModel, ctx: Context) {
    when {
        st.active > 0 -> RoundIcon(LineIcons.Pause, { vm.pan.pause(b) }, size = 32.dp, iconSize = 17.dp)
        st.failed > 0 -> RoundIcon(LineIcons.Refresh, { vm.pan.resume(b) }, size = 32.dp, iconSize = 17.dp)
        st.paused > 0 -> RoundIcon(LineIcons.Play, { vm.pan.resume(b) }, size = 32.dp, iconSize = 17.dp)
        st.total > 0 -> RoundIcon(LineIcons.PlayCircle, { openBatch(b, ctx, vm) }, size = 32.dp, iconSize = 19.dp, tint = P.ok)
    }
}

private fun openBatch(b: PanBatch, ctx: Context, vm: MainViewModel) {
    val done = b.tasks().filter { it.status == "completed" && it.filePath.isNotEmpty() }
    // BT 种子下下来常常是一个文件夹：打开系统的「下载」
    if (done.size == 1 && File(done[0].filePath).isFile) openPanFile(ctx, done[0].filePath, vm) else openDownloads(ctx, vm)
}

/** 下载页里的一批网盘文件 */
@Composable
fun PanBatchCard(b: PanBatch, vm: MainViewModel) {
    val ctx = LocalContext.current
    val st = vm.pan.stats(b)
    var showFiles by remember(b.id) { mutableStateOf(false) }
    var confirm by remember(b.id) { mutableStateOf(false) }
    CardBox(padding = 12.dp) {
        Row {
            ProviderTile(b.provider, 96.dp, 54.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                FoldTitle(b.title, 2, 14.sp, 19.sp, P.text, FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PlatformTag(b.name)
                    Text(I18n.t("u_9311ff5e", st.files) + if (st.size > 0) " · ${fmtSize(st.size)}" else "", color = P.text3, fontSize = 12.sp,
                        maxLines = 1)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        ProgressLine(st.progress, batchColor(st), height = 6.dp)
        val (status, color) = batchStatus(st)
        Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(status, color = color, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val detail = if (st.active == 0 && st.failed == 0 && st.paused == 0 && st.total > 0)
                    "已保存到「下载/${b.saveDir.substringAfter("/Download/")}」" else batchDetail(st)
                if (detail.isNotEmpty()) Text(detail, color = P.text3, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val cloud = vm.cloud.status("batch:${b.id}")
                    ?: if (vm.cloud.isFlagged(b.id) && st.active > 0) I18n.t("status_upload_after") to P.text3 else null
                cloud?.let { (t, col) -> Text(t, color = col, fontSize = 12.sp) }
                // 「传到云盘」放在状态下面（和「移除」「打开」挤在一行时，状态文字会被挤成很窄的一条）
                val cloudAction = when {
                    vm.cloud.groups["batch:${b.id}"]?.state == "failed" -> Triple<String, Color, () -> Unit>(I18n.t("u_956058c4"), P.err, { vm.cloud.retry("batch:${b.id}") })
                    vm.cloud.loggedIn && st.total > 0 && st.active == 0 && st.done > 0 && vm.cloud.groups["batch:${b.id}"] == null ->
                        Triple<String, Color, () -> Unit>(I18n.t("u_01797f1b"), P.accent, { vm.cloud.uploadBatch(b) })
                    else -> null
                }
                cloudAction?.let { (t, col, go) ->
                    Text(t, color = col, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp).clip(RoundedCornerShape(6.dp))
                        .clickable(onClick = go).padding(vertical = 4.dp))
                }
            }
            TextButton(onClick = { confirm = true }) { Text(if (st.active > 0) I18n.t("action_delete") else I18n.t("action_remove"), color = P.text3) }
            when {
                st.active > 0 -> OutlineButton(I18n.t("u_130448bc")) { vm.pan.pause(b) }
                st.failed > 0 -> OutlineButton(I18n.t("action_retry"), icon = LineIcons.Refresh) { vm.pan.resume(b) }
                st.paused > 0 -> OutlineButton(I18n.t("u_1fc1afc5"), icon = LineIcons.Play) { vm.pan.resume(b) }
                st.total > 0 -> PrimaryButton(I18n.t("action_open"), icon = LineIcons.PlayCircle) { openBatch(b, ctx, vm) }
            }
        }
        if (st.total > 1 || st.failed > 0) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { showFiles = !showFiles }
            .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (showFiles) I18n.t("u_5d581564") else I18n.t("u_f0ca8aae"), fontSize = 13.sp, color = P.text2)
            LIcon(if (showFiles) LineIcons.ChevronUp else LineIcons.ChevronDown, P.text3, 15.dp)
        }
        if (showFiles) {
            val order = mapOf("failed" to 0, "running" to 1, "queued" to 2, "paused" to 3, "completed" to 4)
            val ts = b.tasks().sortedWith(compareBy({ order[it.status] ?: 5 }, { it.name }))
            ts.take(100).forEach { t -> key(t.id) { PanFileRow(t, vm, ctx) } }
            if (ts.size > 100) Text(I18n.t("u_fa279141", ts.size - 100), fontSize = 12.sp, color = P.text3)
        }
    }
    if (confirm) {
        AlertDialog(onDismissRequest = { confirm = false }, containerColor = P.surface, shape = RoundedCornerShape(22.dp),
            title = { Text(if (st.active > 0 || st.total > st.done) I18n.t("u_38ef1ade") else I18n.t("u_169ee711"), color = P.text, fontSize = 18.sp) },
            text = { Text(I18n.t("u_9374ce90", b.title, st.files),
                color = P.text2, fontSize = 14.sp, lineHeight = 21.sp) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(onClick = { confirm = false; vm.pan.delete(b, false) }) { Text(I18n.t("u_26627e94"), color = P.accent) }
                    TextButton(onClick = { confirm = false; vm.pan.delete(b, true) }) { Text(I18n.t("u_d8b0970b"), color = P.err) }
                    TextButton(onClick = { confirm = false }) { Text(I18n.t("action_cancel"), color = P.text2) }
                }
            })
    }
}

@Composable
private fun PanFileRow(t: PanTask, vm: MainViewModel, ctx: Context) {
    var open by remember { mutableStateOf(false) }
    var cut by remember { mutableStateOf(false) }
    // 名字被省略了：点名字展开成完整的，再点收起
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = cut || open) { open = !open }
        .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        LIcon(fileIcon(t.name), P.text3, 16.dp)
        Spacer(Modifier.width(8.dp))
        NameText(t.name, open, { cut = it }, Modifier.weight(1f).animateContentSize(), fontSize = 13.sp, lineHeight = 18.sp,
            color = P.text2)
        Spacer(Modifier.width(6.dp))
        val (text, color) = when (t.status) {
            "completed" -> I18n.t("u_33246f6a") to P.ok
            "failed" -> I18n.t("u_3e3c8068") to P.err
            "running" -> (if (t.size > 0) "${(t.downloaded * 100 / t.size)}%" else I18n.t("u_327d59b5")) to P.brand
            "paused" -> I18n.t("u_fcbae46b") to P.text3
            else -> I18n.t("status_queued") to P.text3
        }
        Text(text, fontSize = 12.sp, color = color)
        when (t.status) {
            "failed" -> RoundIcon(LineIcons.Refresh, { vm.pan.retryTask(t) }, size = 30.dp, iconSize = 15.dp)
            "completed" -> RoundIcon(LineIcons.PlayCircle, { openPanFile(ctx, t.filePath, vm) }, size = 30.dp, iconSize = 16.dp)
        }
    }
    if (t.status == "failed" && t.error.isNotEmpty()) Text(t.error, fontSize = 11.sp, color = P.err, maxLines = 2,
        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 24.dp))
}

// ================================================================ 扫码登录 / 凭证 / 验证码

private fun saveQr(ctx: Context, png: ByteArray, name: String): Boolean = runCatching {
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, I18n.t("u_d54920f8", name, System.currentTimeMillis() / 1000))
        put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/${Storage.FOLDER}")
    }
    val uri: Uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
    ctx.contentResolver.openOutputStream(uri)!!.use { it.write(png) }
    true
}.getOrDefault(false)

@Composable
fun PanLoginDialog(l: PanLogin, vm: MainViewModel) {
    val ctx = LocalContext.current
    var token by remember(l) { mutableStateOf<String?>(null) }
    LaunchedEffect(l) {
        while (true) {
            delay(2000)
            vm.pan.pollQr(l)
        }
    }
    AlertDialog(onDismissRequest = { vm.pan.login = null }, containerColor = P.surface, shape = RoundedCornerShape(22.dp),
        title = { Text(I18n.t("u_b3ee1291", l.name), color = P.text, fontSize = 18.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(220.dp).clip(RoundedCornerShape(14.dp)).background(Color.White), contentAlignment = Alignment.Center) {
                    val img = l.image
                    if (img != null) Image(img, I18n.t("u_c78c5405"), Modifier.size(200.dp), contentScale = ContentScale.Fit,
                        filterQuality = FilterQuality.None)
                    else Spark(34.dp, busy = true)
                }
                Spacer(Modifier.height(10.dp))
                Text(l.status, fontSize = 14.sp, color = if (l.expired) P.err else P.text2)
                Spacer(Modifier.height(8.dp))
                Text((l.hint.ifEmpty { I18n.t("u_c0b2bb82", l.name) }) + I18n.t("u_3e55b0d7") +
                    I18n.t("u_b8c0cf84", l.name),
                    fontSize = 13.sp, color = P.text3, lineHeight = 19.sp)
                Spacer(Modifier.height(6.dp))
                Text(I18n.t("u_445b642d"), fontSize = 12.sp, color = P.text4)
                TextButton(onClick = { token = "" }) { Text(I18n.t("u_915b41aa"), color = P.text2, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            if (l.expired) TextButton(onClick = { vm.pan.requestQr(l) }) { Text(I18n.t("u_1f27cb18"), color = P.accent) }
            else TextButton(enabled = l.png != null, onClick = {
                val ok = l.png?.let { saveQr(ctx, it, l.name) } ?: false
                vm.toast(if (ok) I18n.t("u_8c0bc7a0", Storage.FOLDER, l.name) else I18n.t("u_74370fd6"))
            }) { Text(I18n.t("u_ef5b10db"), color = P.accent) }
        },
        dismissButton = { TextButton(onClick = { vm.pan.login = null }) { Text(I18n.t("action_cancel"), color = P.text2) } })
    token?.let { t ->
        var value by remember { mutableStateOf(t) }
        val help = mapOf(
            "pan123" to I18n.t("u_b1acf0d7"),
            "baidu" to I18n.t("u_e62d09b2"),
            "quark" to I18n.t("u_5143f8c8"))
        AlertDialog(onDismissRequest = { token = null }, containerColor = P.surface, shape = RoundedCornerShape(22.dp),
            title = { Text(I18n.t("u_fe2e2446", l.name), color = P.text, fontSize = 18.sp) },
            text = {
                Column {
                    Text(help[l.provider] ?: I18n.t("u_cd6cd3a8"), fontSize = 13.sp, color = P.text3, lineHeight = 19.sp)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(value, { value = it }, shape = RoundedCornerShape(12.dp), maxLines = 4)
                }
            },
            confirmButton = { TextButton(enabled = value.isNotBlank(), onClick = { token = null; vm.pan.loginToken(l.provider, value) }) {
                Text(I18n.t("action_login"), color = P.accent) } },
            dismissButton = { TextButton(onClick = { token = null }) { Text(I18n.t("action_cancel"), color = P.text2) } })
    }
}

@Composable
fun PanCaptchaDialog(c: org.json.JSONObject, vm: MainViewModel) {
    var code by remember(c.optString("id")) { mutableStateOf("") }
    val img = remember(c.optString("id")) {
        runCatching {
            val bytes = android.util.Base64.decode(c.optString("image").substringAfter(","), android.util.Base64.DEFAULT)
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }
    val name = PAN_PROVIDERS[c.optString("provider")] ?: "网盘"
    AlertDialog(onDismissRequest = {}, containerColor = P.surface, shape = RoundedCornerShape(22.dp),
        title = { Text(I18n.t("u_984dcd73", name), color = P.text, fontSize = 18.sp) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                if (c.optString("prompt").isNotEmpty()) Text(c.optString("prompt"), fontSize = 13.sp, color = P.text3)
                if (img != null) Image(img, I18n.t("u_3e3d59a2"), Modifier.padding(vertical = 10.dp).height(70.dp), contentScale = ContentScale.Fit)
                OutlinedTextField(code, { code = it.take(32) }, singleLine = true, shape = RoundedCornerShape(12.dp),
                    placeholder = { Text(I18n.t("u_9c4731b4")) })
            }
        },
        confirmButton = { TextButton(enabled = code.isNotBlank(), onClick = { vm.pan.answerCaptcha(code) }) { Text(I18n.t("u_09cbc97a"), color = P.accent) } },
        dismissButton = { TextButton(onClick = { vm.pan.answerCaptcha(null) }) { Text(I18n.t("action_cancel"), color = P.text2) } })
}

// ================================================================ 设置：网盘账号 / 网盘下载

@Composable
fun PanAccountRows(vm: MainViewModel) {
    var confirmLogout by remember { mutableStateOf<String?>(null) }
    PAN_LOGIN_PROVIDERS.forEach { p ->
        val a = vm.pan.accounts.firstOrNull { it.provider == p }
        val name = PAN_PROVIDERS[p] ?: p
        SettingsRow(LineIcons.named(PAN_LOGOS[p] ?: "folder"), name, when {
            !PanEngine.alive -> PanEngine.error.ifEmpty { I18n.t("u_c17753ff") }
            a?.loggedIn == true -> I18n.t("u_2d5ec680") + listOf(a.nickname.ifEmpty { I18n.t("u_00e69bd1") }, a.vip).filter { it.isNotEmpty() }.joinToString(" · ")
            else -> a?.note ?: I18n.t("u_64807372")
        }, subtitleColor = if (a?.loggedIn == true) P.ok else null,
            onClick = { if (a?.loggedIn == true) confirmLogout = p else vm.pan.startLogin(p) }) {
            Text(if (a?.loggedIn == true) I18n.t("u_feecb1e6") else I18n.t("u_22e398e5"), color = if (a?.loggedIn == true) P.text3 else P.accent, fontSize = 14.sp)
        }
    }
    SettingsRow(LineIcons.named("brand_mega"), "Mega", I18n.t("u_727a0aa6"), divider = false)
    confirmLogout?.let { p ->
        val name = PAN_PROVIDERS[p] ?: p
        AlertDialog(onDismissRequest = { confirmLogout = null }, containerColor = P.surface, shape = RoundedCornerShape(22.dp),
            title = { Text(I18n.t("u_da2ff1fb", name), color = P.text, fontSize = 18.sp) },
            text = { Text(I18n.t("u_a129a073", name), color = P.text2, fontSize = 14.sp) },
            confirmButton = { TextButton(onClick = { confirmLogout = null; vm.pan.logout(p) }) { Text(I18n.t("u_feecb1e6"), color = P.err) } },
            dismissButton = { TextButton(onClick = { confirmLogout = null }) { Text(I18n.t("action_cancel"), color = P.text2) } })
    }
}

@Composable
private fun Stepper(value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(12.dp)).border(1.dp, P.borderStrong, RoundedCornerShape(12.dp)),
        verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(LineIcons.ChevronLeft, { if (value > range.first) onChange(value - 1) },
            size = 36.dp, iconSize = 16.dp, enabled = value > range.first)
        Text("$value", fontSize = 15.sp, color = P.text, modifier = Modifier.widthIn(min = 26.dp))
        RoundIcon(LineIcons.ChevronRight, { if (value < range.last) onChange(value + 1) }, size = 36.dp, iconSize = 16.dp,
            enabled = value < range.last)
    }
}

@Composable
fun PanSettingRows(vm: MainViewModel) {
    val st = PanEngine.settings
    SettingsRow(LineIcons.Download, I18n.t("u_eac14716"), I18n.t("u_a5a2609e")) {
        Stepper(st.optInt("maxConcurrent", 3), 1..10) { vm.pan.changeSetting("maxConcurrent", it) }
    }
    SettingsRow(LineIcons.Link, I18n.t("opt_connections"), I18n.t("u_9a87e8fd")) {
        Stepper(st.optInt("connsPerTask", 8), 1..16) { vm.pan.changeSetting("connsPerTask", it) }
    }
    var open by remember { mutableStateOf(false) }
    val limits = listOf(0, 1024, 2048, 5120, 10240, 20480)
    val cur = st.optInt("speedLimitKB", 0)
    SettingsRow(LineIcons.Clock, I18n.t("u_b1ec28cc"), if (cur == 0) I18n.t("u_142ff5c0") else I18n.t("u_9ae9db80", fmtSize(cur * 1024L)),
        divider = false, onClick = { open = true }) {
        Box {
            Text(if (cur == 0) I18n.t("u_142ff5c0") else "${fmtSize(cur * 1024L)}/s", color = P.text2, fontSize = 14.sp)
            DropdownMenu(open, { open = false }, containerColor = P.surface, shape = RoundedCornerShape(14.dp)) {
                limits.forEach { kb ->
                    DropdownMenuItem(text = { Text(if (kb == 0) I18n.t("u_142ff5c0") else "${fmtSize(kb * 1024L)}/s", color = P.text) },
                        onClick = { open = false; vm.pan.changeSetting("speedLimitKB", kb) })
                }
            }
        }
    }
}
