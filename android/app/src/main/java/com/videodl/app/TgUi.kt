package com.videodl.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val TG_PEER_KINDS = mapOf("channel" to I18n.t("u_b76dfd97"), "group" to I18n.t("u_4260caf1"), "chat" to I18n.t("u_4260caf1"))
private val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA)
private val shortDateFmt = SimpleDateFormat("MM-dd", Locale.CHINA)
private val yearFmt = SimpleDateFormat("yyyy", Locale.CHINA)

/** 今年的只写月-日，省地方 */
private fun tgDate(sec: Long): String {
    if (sec <= 0) return ""
    val d = Date(sec * 1000)
    return if (yearFmt.format(d) == yearFmt.format(Date())) shortDateFmt.format(d) else dateFmt.format(d)
}

private fun tgDur(sec: Int): String {
    if (sec <= 0) return ""
    val h = sec / 3600
    val m = sec % 3600 / 60
    val s = sec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

private fun kindIcon(kind: String, name: String) = when (kind) {
    "video", "round" -> LineIcons.Film
    "audio" -> LineIcons.Music
    "voice" -> LineIcons.Mic
    else -> when (name.substringAfterLast('.', "").lowercase()) {
        "mp4", "mkv", "avi", "mov", "webm", "ts", "flv", "m4v" -> LineIcons.Film
        "mp3", "flac", "m4a", "ogg", "wav", "opus", "aac" -> LineIcons.Music
        else -> LineIcons.FileText
    }
}

private fun copyText(ctx: Context, text: String) {
    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("link", text))
}

private fun openUrl(ctx: Context, url: String) = runCatching {
    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** 卡片左边的「封面」：浅灰圆角底 + 圆形的频道头像（没有时是 Telegram 的 logo）；打开时星芒在转 */
@Composable
private fun TgTile(s: TgShare, w: Dp, h: Dp) {
    Box(Modifier.size(width = w, height = h).clip(RoundedCornerShape(10.dp)).background(P.subtle)
        .border(1.dp, P.border, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
        val av = s.avatar
        when {
            s.state == "opening" -> Spark(30.dp, busy = true)
            av != null -> Image(av, null, Modifier.size(h - 16.dp).clip(CircleShape), contentScale = ContentScale.Crop)
            else -> LIcon(LineIcons.BrandTelegram, P.text3, h * 0.42f)
        }
    }
}

@Composable
private fun TgChip(text: String, on: Boolean, onClick: () -> Unit) {
    Text(text, fontSize = 13.sp, color = if (on) P.accent else P.text2, maxLines = 1,
        modifier = Modifier.clip(CircleShape)
            .border(1.dp, if (on) P.accent.copy(alpha = 0.35f) else P.borderStrong, CircleShape)
            .background(if (on) P.accent.copy(alpha = 0.10f) else Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp))
}

@Composable
private fun tgChecks() = CheckboxDefaults.colors(checkedColor = P.primary, checkmarkColor = P.onPrimary, uncheckedColor = P.borderStrong)

// ================================================================ 首页：频道卡片

@Composable
fun TgShareCard(s: TgShare, vm: MainViewModel) {
    val tg = vm.tg
    CardBox(padding = 12.dp) {
        Row {
            TgTile(s, 124.dp, 70.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(s.title, fontSize = 15.sp, lineHeight = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (s.state == "list") P.text else P.text3,
                    fontWeight = if (s.state == "list") FontWeight.SemiBold else FontWeight.Normal)
                Spacer(Modifier.height(5.dp))
                when (s.state) {
                    "opening" -> Text(I18n.t("u_e82601e5"), color = P.text3, fontSize = 13.sp)
                    "login" -> Text(I18n.t("u_f2fdc75c"), color = P.text3, fontSize = 13.sp, lineHeight = 18.sp)
                    "error" -> Row {
                        LIcon(LineIcons.Alert, P.err, 15.dp, Modifier.padding(top = 2.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(s.error, color = P.err, fontSize = 13.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                    else -> Column {
                        PlatformTag("Telegram")
                        val r = s.res
                        val kind = r?.optString("kind").orEmpty()
                        val bits = mutableListOf((if (r?.optString("username").isNullOrEmpty()) I18n.t("u_6858674b") else "") +
                            (TG_PEER_KINDS[kind] ?: I18n.t("u_b76dfd97")))
                        val members = r?.optInt("members") ?: 0
                        if (members > 0) bits.add("${TgModel.fmtCount(members)} " + if (kind == "channel") I18n.t("u_ea93bf29") else I18n.t("u_c1ee9f01"))
                        r?.optString("username")?.takeIf { it.isNotEmpty() }?.let { bits.add("@$it") }
                        Spacer(Modifier.height(4.dp))
                        Text(bits.joinToString(" · "), color = P.text3, fontSize = 12.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        when (s.state) {
            "opening" -> Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { tg.remove(s) }) { Text(I18n.t("action_remove"), color = P.text3) }
            }
            "login" -> Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { tg.remove(s) }) { Text(I18n.t("action_remove"), color = P.text3) }
                PrimaryButton(I18n.t("u_161f7245"), icon = LineIcons.User) { tg.startLogin() }
            }
            "error" -> Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { tg.remove(s) }) { Text(I18n.t("action_remove"), color = P.text3) }
                OutlineButton(I18n.t("action_retry"), icon = LineIcons.Refresh) { tg.open(s) }
            }
            "list" -> TgShareBody(s, vm)
        }
        // 这个频道的下载进度（每点一次下载一行）
        s.batchIds.mapNotNull { id -> vm.pan.batches.firstOrNull { it.id == id } }.forEach { PanBatchLine(it, vm) }
    }
}

@Composable
private fun TgShareBody(s: TgShare, vm: MainViewModel) {
    val tg = vm.tg
    val counts = TG_KINDS.filter { (s.counts[it] ?: 0) > 0 }
    val r = s.res
    val about = r?.optString("about").orEmpty()
    if (about.isNotEmpty()) Text(about, fontSize = 12.sp, lineHeight = 17.sp, color = P.text3, maxLines = 2,
        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
    r?.optString("postError")?.takeIf { it.isNotEmpty() }?.let {
        Text(I18n.t("u_14f4401e", it), fontSize = 13.sp, color = P.err, modifier = Modifier.padding(top = 8.dp))
    }
    val tabs = (if (s.list("post").isNotEmpty()) listOf("post") else emptyList()) + counts
    if (tabs.isEmpty()) {
        Text(I18n.t("u_51ba659f"), fontSize = 13.sp, color = P.text3, modifier = Modifier.padding(top = 10.dp))
    } else {
        Row(Modifier.fillMaxWidth().padding(top = 10.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            tabs.forEach { k ->
                val n = if (k == "post") s.list("post").size else s.counts[k] ?: 0
                TgChip("${TG_KIND_NAMES[k]} ${TgModel.fmtCount(n)}", s.kind == k) { tg.switchKind(s, k) }
            }
        }
    }
    val list = s.list()
    val scan = s.scans[s.kind]
    val busy = s.scanning.isNotEmpty()
    if (list.size > 30) {
        OutlinedTextField(s.filter, { s.filter = it }, singleLine = true, shape = RoundedCornerShape(12.dp),
            placeholder = { Text(I18n.t("u_539194f9"), fontSize = 14.sp) },
            leadingIcon = { LIcon(LineIcons.Search, P.text3, 18.dp) },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
    }
    val rows = s.visible()
    val picked = s.picked()
    if (list.isNotEmpty()) {
        val allOn = rows.isNotEmpty() && rows.all { it.checked || it.state == "done" } && rows.any { it.checked }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Row(Modifier.clip(RoundedCornerShape(8.dp)).clickable { tg.setAll(s, !allOn) }.padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Checkbox(allOn, { tg.setAll(s, it) }, colors = tgChecks())
                Text(I18n.t("dlg_ep_all"), fontSize = 14.sp, color = P.text)
            }
            Spacer(Modifier.weight(1f))
            val size = picked.sumOf { maxOf(0L, it.size) }
            Text(if (picked.isEmpty()) I18n.t("u_c51952c4") else I18n.t("u_007eddd6", picked.size, fmtSize(size)), fontSize = 12.sp, color = P.text3)
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, P.border, RoundedCornerShape(12.dp))
            .padding(vertical = 4.dp)) {
            var limit by remember(s, s.kind) { mutableIntStateOf(100) }
            rows.take(limit).forEach { item -> key(item.id) { TgItemRow(s, item, vm) } }
            if (rows.size > limit) TextButton(onClick = { limit += 300 }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text(I18n.t("u_7f219af4", rows.size - limit), color = P.text2)
            }
        }
    } else if (s.kind != "post") {
        Text(when {
            busy -> I18n.t("u_4a5e035e")
            scan?.done == true -> I18n.t("u_5e7c40fa", TG_KIND_NAMES[s.kind])
            else -> ""
        }, fontSize = 13.sp, color = P.text3, modifier = Modifier.padding(top = 10.dp))
    }
    // 扫描：先扫最新的 100 个，不够再继续
    if (s.kind != "post" && (s.counts[s.kind] ?: 0) > 0) {
        val total = scan?.total?.takeIf { it > 0 } ?: s.counts[s.kind] ?: 0
        val loaded = scan?.loaded ?: 0
        val left = maxOf(0, total - loaded)
        val done = scan?.done == true || (scan != null && left == 0)
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (busy) {
                Spark(16.dp, busy = true)
                Spacer(Modifier.width(8.dp))
                Text(s.scanNote.ifEmpty { I18n.t("u_7fd6e4e3", TG_KIND_NAMES[s.scanning]) }, fontSize = 13.sp, color = P.text2,
                    modifier = Modifier.weight(1f))
                TextButton(onClick = { tg.stopScan(s) }) { Text(I18n.t("u_a17f70a8"), color = P.text2) }
            } else if (!done) {
                Column(Modifier.weight(1f)) {
                    Text(I18n.t("u_0354810d", loaded, total), fontSize = 12.sp, color = P.text3)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlineButton(I18n.t("u_77d800db", minOf(TG_BATCH, left).takeIf { it > 0 } ?: TG_BATCH)) { tg.scan(s, s.kind, TG_BATCH) }
                        if (left > TG_BATCH) OutlineButton(I18n.t("u_e7db0f66", left)) { tg.scan(s, s.kind, 0) }
                    }
                }
            } else if (loaded > 0) {
                Text(I18n.t("u_566b598f", loaded), fontSize = 12.sp, color = P.text3)
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundIcon(LineIcons.X, { tg.remove(s) }, size = 38.dp, iconSize = 19.dp)
        Spacer(Modifier.width(6.dp))
        Text(if (s.adding) I18n.t("u_12c5c83f") else I18n.t("u_91a2b170", Storage.FOLDER), fontSize = 12.sp,
            color = if (s.adding) P.brand else P.text4, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(6.dp))
        PrimaryButton(if (picked.size > 1) I18n.t("u_926302cf", picked.size) else I18n.t("set_cat_download"), icon = LineIcons.Download,
            enabled = picked.isNotEmpty() && !s.adding) { tg.download(s) }
    }
}

/** 文件列表的一行：勾选框 + 缩略图 + 标题（两行）+ 时长 · 分辨率 · 大小 · 日期。点一下勾选，长按有更多操作 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TgItemRow(s: TgShare, it: TgItem, vm: MainViewModel) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val dim = it.state == "done" || it.state == "queued"
    Box {
        Row(Modifier.fillMaxWidth().combinedClickable(onClick = { it.checked = !it.checked }, onLongClick = { menu = true })
            .padding(end = 10.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(it.checked, { v -> it.checked = v }, colors = tgChecks())
            val thumb = it.thumb
            Box(Modifier.size(width = 72.dp, height = 42.dp).clip(RoundedCornerShape(6.dp)).background(P.subtle),
                contentAlignment = Alignment.Center) {
                if (thumb != null) Image(thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.Low)
                else LIcon(kindIcon(it.kind, it.name), P.text3, 20.dp)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(if (it.open && it.caption.isNotEmpty()) it.caption else it.title, fontSize = 14.sp, lineHeight = 19.sp,
                    color = if (dim) P.text3 else P.text, maxLines = if (it.open) 12 else 2, overflow = TextOverflow.Ellipsis)
                val res = if (it.height > 0 && it.kind in setOf("video", "round", "file")) "${minOf(it.height, it.width.takeIf { w -> w > 0 } ?: it.height)}p" else ""
                val bits = listOf(tgDur(it.duration), res, fmtSize(it.size),
                    tgDate(it.date)).filter { b -> b.isNotEmpty() }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(bits.joinToString(" · "), fontSize = 12.sp, color = P.text3, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                    when (it.state) {
                        "done" -> Text(I18n.t("u_46705e3c"), fontSize = 12.sp, color = P.ok, maxLines = 1)
                        "queued" -> Text(I18n.t("u_cba11d07"), fontSize = 12.sp, color = P.brand, maxLines = 1)
                    }
                }
            }
        }
        DropdownMenu(menu, { menu = false }, containerColor = P.surface, shape = RoundedCornerShape(14.dp)) {
            val url = s.messageUrl(it)
            DropdownMenuItem(text = { Text(I18n.t("u_cadcf320"), color = P.text, fontSize = 15.sp) },
                leadingIcon = { LIcon(LineIcons.Check, P.text2, 19.dp) }, onClick = { menu = false; vm.tg.only(s, it) })
            if (it.caption.isNotEmpty()) DropdownMenuItem(text = { Text(if (it.open) I18n.t("u_e9df20df") else I18n.t("u_905f76d2"), color = P.text, fontSize = 15.sp) },
                leadingIcon = { LIcon(LineIcons.FileText, P.text2, 19.dp) }, onClick = { menu = false; it.open = !it.open })
            DropdownMenuItem(text = { Text(I18n.t("u_c0aab1cb"), color = P.text, fontSize = 15.sp) },
                leadingIcon = { LIcon(LineIcons.Copy, P.text2, 19.dp) },
                onClick = { menu = false; copyText(ctx, url); vm.toast(I18n.t("u_e381a576")) })
            DropdownMenuItem(text = { Text(I18n.t("u_6a1ec812"), color = P.text, fontSize = 15.sp) },
                leadingIcon = { LIcon(LineIcons.External, P.text2, 19.dp) }, onClick = { menu = false; openUrl(ctx, url) })
        }
    }
}

// ================================================================ 登录

@Composable
fun TgLoginDialog(l: TgLogin, vm: MainViewModel) {
    val ctx = LocalContext.current
    val tg = vm.tg
    LaunchedEffect(l) {
        while (true) {
            delay(1000)
            tg.poll(l)
        }
    }
    var phone by remember(l) { mutableStateOf("") }
    var code by remember(l) { mutableStateOf("") }
    var pw by remember(l) { mutableStateOf("") }
    var apiId by remember(l) { mutableStateOf("") }
    var apiHash by remember(l) { mutableStateOf("") }
    AlertDialog(onDismissRequest = { tg.cancelLogin() }, containerColor = P.surface, shape = RoundedCornerShape(22.dp),
        title = { Text(I18n.t("u_161f7245"), color = P.text, fontSize = 18.sp) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                when {
                    l.stage == "password" -> {
                        Text(I18n.t("u_a7756a65") + (if (l.hint.isNotEmpty()) I18n.t("u_599fc394", l.hint) else "") + "。",
                            fontSize = 14.sp, color = P.text2, lineHeight = 20.sp)
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(pw, { pw = it }, singleLine = true, shape = RoundedCornerShape(12.dp),
                            placeholder = { Text(I18n.t("u_4e69e7dd")) }, visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                    }
                    l.mode == "api" -> {
                        val st = tg.status
                        Text((if (st.optBoolean("builtinApi")) I18n.t("u_16ecd1e1")
                            else I18n.t("u_08984dfe")) +
                            I18n.t("u_28d61e78") +
                            I18n.t("u_01163519"),
                            fontSize = 13.sp, color = P.text2, lineHeight = 19.sp)
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(apiId, { apiId = it.filter { c -> c.isDigit() }.take(12) }, singleLine = true,
                            shape = RoundedCornerShape(12.dp), placeholder = { Text(I18n.t("u_53eb2f1b")) },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(apiHash, { apiHash = it.trim().take(40) }, singleLine = true, shape = RoundedCornerShape(12.dp),
                            placeholder = { Text(I18n.t("u_a560c21c")) }, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(onClick = { openUrl(ctx, "https://my.telegram.org/apps") }) { Text(I18n.t("u_756f0e9f"), color = P.accent) }
                            if (st.optBoolean("builtinApi") && st.optBoolean("customApi"))
                                TextButton(onClick = { tg.setApi(l, "", "", reset = true) }) { Text(I18n.t("u_c0a1ed49"), color = P.text2) }
                        }
                    }
                    l.mode == "qr" -> {
                        Box(Modifier.size(220.dp).align(Alignment.CenterHorizontally).clip(RoundedCornerShape(14.dp))
                            .background(Color.White), contentAlignment = Alignment.Center) {
                            val img = l.qr
                            if (img != null) Image(img, I18n.t("u_c78c5405"), Modifier.size(200.dp), contentScale = ContentScale.Fit,
                                filterQuality = FilterQuality.None)
                            else Spark(34.dp, busy = true)
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(I18n.t("u_9c4f2468") +
                            I18n.t("u_d66aa5b7"), fontSize = 13.sp, color = P.text3, lineHeight = 19.sp)
                    }
                    else -> {
                        Text(I18n.t("u_c2078f08"), fontSize = 13.sp, color = P.text3)
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(phone, { phone = it.take(24) }, singleLine = true, shape = RoundedCornerShape(12.dp),
                            placeholder = { Text("+86 138 0000 0000") }, enabled = l.stage != "code",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
                        if (l.stage == "code") {
                            Spacer(Modifier.height(10.dp))
                            Text(when (l.codeVia) {
                                "sms" -> I18n.t("u_261b4ea0")
                                "call" -> I18n.t("u_988c5757")
                                "email" -> I18n.t("u_83839af6")
                                "fragment" -> I18n.t("u_d481a06b")
                                else -> I18n.t("u_993257e1")
                            } + if (l.codeLen > 0) I18n.t("u_7deb47eb", l.codeLen) else "", fontSize = 13.sp, color = P.text2, lineHeight = 19.sp)
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(code, { code = it.filter { c -> c.isLetterOrDigit() }.take(16) }, singleLine = true,
                                shape = RoundedCornerShape(12.dp), placeholder = { Text(I18n.t("u_3e3d59a2")) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                            if (l.nextVia.isNotEmpty()) TextButton(onClick = { tg.resendCode(l) }) {
                                Text(when (l.nextVia) { "sms" -> I18n.t("u_ef1a35f5"); "call" -> I18n.t("u_ce6dd23c"); else -> I18n.t("u_a4e6f10b") }, color = P.text2)
                            }
                        }
                    }
                }
                if (l.status.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(l.status, fontSize = 13.sp, color = if (l.error) P.err else P.text2, lineHeight = 18.sp)
                }
                Spacer(Modifier.height(8.dp))
                Text(I18n.t("u_c7cefc1b") +
                    I18n.t("u_a55a204a"), fontSize = 12.sp, color = P.text4, lineHeight = 17.sp)
                if (l.stage != "password") Row {
                    if (l.mode != "phone") TextButton(onClick = { tg.setMode(l, "phone") }) { Text(I18n.t("u_8e3a1c5e"), color = P.text2, fontSize = 13.sp) }
                    if (l.mode != "qr") TextButton(onClick = { tg.setMode(l, "qr") }) { Text(I18n.t("u_22e398e5"), color = P.text2, fontSize = 13.sp) }
                    if (l.mode != "api") TextButton(onClick = { tg.setMode(l, "api") }) { Text(I18n.t("u_ec4aaa77"), color = P.text2, fontSize = 13.sp) }
                }
            }
        },
        confirmButton = {
            when {
                l.stage == "password" -> TextButton(enabled = pw.isNotEmpty() && !l.busy, onClick = { tg.password(l, pw) }) {
                    Text(I18n.t("u_f526c899"), color = P.accent) }
                l.mode == "api" -> TextButton(enabled = apiId.isNotEmpty() && apiHash.length >= 32, onClick = { tg.setApi(l, apiId, apiHash) }) {
                    Text(I18n.t("action_save"), color = P.accent) }
                l.mode == "qr" -> if (l.error) TextButton(onClick = { tg.requestQr(l) }) { Text(I18n.t("action_retry"), color = P.accent) }
                l.stage == "code" -> TextButton(enabled = code.isNotEmpty() && !l.busy, onClick = { tg.signIn(l, code) }) {
                    Text(I18n.t("action_login"), color = P.accent) }
                else -> TextButton(enabled = phone.isNotBlank() && !l.busy, onClick = { tg.sendCode(l, phone) }) {
                    Text(I18n.t("u_42e8edb2"), color = P.accent) }
            }
        },
        dismissButton = { TextButton(onClick = { tg.cancelLogin() }) { Text(I18n.t("action_cancel"), color = P.text2) } })
}

// ================================================================ 我加入的频道和群组

@Composable
fun TgPickerDialog(p: TgPicker, vm: MainViewModel) {
    Dialog(onDismissRequest = { vm.tg.picker = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = P.bg) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                TopBar(I18n.t("u_b6c66d28"), { vm.tg.picker = null })
                OutlinedTextField(p.search, { p.search = it }, singleLine = true, shape = RoundedCornerShape(12.dp),
                    placeholder = { Text(I18n.t("u_c1b4c6d6")) }, leadingIcon = { LIcon(LineIcons.Search, P.text3, 18.dp) },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp))
                val list = p.dialogs
                val q = p.search.trim().lowercase().removePrefix("@")
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        p.error.isNotEmpty() -> Text(p.error, color = P.err, fontSize = 14.sp, modifier = Modifier.padding(20.dp))
                        list == null -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                            Spark(30.dp, busy = true)
                            Spacer(Modifier.height(10.dp))
                            Text(I18n.t("u_fcabadb2"), color = P.text3, fontSize = 14.sp)
                        }
                        list.isEmpty() -> Text(I18n.t("u_2ef9c312"), color = P.text3, fontSize = 14.sp,
                            modifier = Modifier.padding(20.dp))
                        else -> LazyColumn(contentPadding = PaddingValues(vertical = 8.dp)) {
                            val shown = if (q.isEmpty()) list else list.filter {
                                q in (it.optString("title") + " " + it.optString("username")).lowercase()
                            }
                            items(shown, key = { it.optString("url") }) { d ->
                                val url = d.optString("url")
                                val on = url in p.checked
                                val avatar = remember(url) { dataUriBitmap(d.optString("avatar")) }
                                Row(Modifier.fillMaxWidth().clickable { if (on) p.checked.remove(url) else p.checked.add(url) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(on, { v -> if (v) p.checked.add(url) else p.checked.remove(url) }, colors = tgChecks())
                                    Box(Modifier.size(40.dp).clip(CircleShape).background(P.subtle), contentAlignment = Alignment.Center) {
                                        if (avatar != null) Image(avatar, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                        else LIcon(LineIcons.BrandTelegram, P.text3, 22.dp)
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(d.optString("title"), fontSize = 15.sp, color = P.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        val user = d.optString("username")
                                        val bits = listOfNotNull((if (user.isEmpty()) I18n.t("u_6858674b") else "") + (TG_PEER_KINDS[d.optString("kind")] ?: I18n.t("u_b76dfd97")),
                                            d.optInt("members").takeIf { it > 0 }?.let { I18n.t("u_2c67aad5", TgModel.fmtCount(it)) },
                                            if (user.isNotEmpty()) "@$user" else null)
                                        Text(bits.joinToString(" · "), fontSize = 12.sp, color = P.text3, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (list != null) I18n.t("u_0eeb3d9c", list.size) else "", fontSize = 13.sp, color = P.text3, modifier = Modifier.weight(1f))
                    PrimaryButton(if (p.checked.size > 1) I18n.t("u_8432e06e", p.checked.size) else I18n.t("action_open"), enabled = p.checked.isNotEmpty()) {
                        vm.tg.openPicked(p)
                    }
                }
            }
        }
    }
}

// ================================================================ 设置：Telegram 账号

@Composable
fun TgAccountRows(vm: MainViewModel) {
    val tg = vm.tg
    val st = tg.status
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { tg.refreshStatus() }
    val user = st.optJSONObject("user")
    val logged = st.optBoolean("loggedIn") && user != null
    SettingsRow(LineIcons.BrandTelegram, "Telegram", when {
        !PanEngine.alive -> PanEngine.error.ifEmpty { I18n.t("u_db9ca00c") }
        logged -> I18n.t("u_2d5ec680") + listOf(user!!.optString("name"), user.optString("username").let { if (it.isNotEmpty()) "@$it" else "" },
            user.optString("phone"), if (user.optBoolean("premium")) I18n.t("u_270464f7") else "").filter { it.isNotEmpty() }.joinToString(" · ")
        else -> I18n.t("u_a1ab51bf")
    }, subtitleColor = if (logged) P.ok else null, divider = logged,
        onClick = { if (logged) confirm = true else tg.startLogin() }) {
        Text(if (logged) I18n.t("u_feecb1e6") else I18n.t("action_login"), color = if (logged) P.text3 else P.accent, fontSize = 14.sp)
    }
    if (logged) SettingsRow(LineIcons.List, I18n.t("u_b6c66d28"), I18n.t("u_80ec1881"), divider = false,
        subtitleIsTip = true, onClick = { tg.openPicker() }) {
        LIcon(LineIcons.ChevronRight, P.text3, 18.dp)
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false }, containerColor = P.surface, shape = RoundedCornerShape(22.dp),
        title = { Text(I18n.t("u_12d5c0cb"), color = P.text, fontSize = 18.sp) },
        text = { Text(I18n.t("u_ade357ca") +
            I18n.t("u_462e771d"), color = P.text2, fontSize = 14.sp) },
        confirmButton = { TextButton(onClick = { confirm = false; tg.logout() }) { Text(I18n.t("u_feecb1e6"), color = P.err) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(I18n.t("action_cancel"), color = P.text2) } })
}
