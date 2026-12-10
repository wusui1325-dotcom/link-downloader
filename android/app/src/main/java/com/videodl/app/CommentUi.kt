package com.videodl.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.ceil

// ================================================================ 数据

/** 抓评论的选项（和电脑版同一套，记在设置里） */
data class CommentOpts(
    val sort: String = "hot", val maxMain: Int = 500, val subMode: String = "all", val subLimit: Int = 20,
    val images: Boolean = true, val quality: String = "compressed", val avatars: Boolean = true,
    val html: Boolean = true, val xlsx: Boolean = false, val csv: Boolean = false,
) {
    fun toJson(): String = JSONObject().put("sort", sort).put("max_main", maxMain).put("sub_mode", subMode)
        .put("sub_limit", subLimit).put("images", images).put("image_quality", quality).put("avatars", avatars)
        .put("formats", JSONArray(listOfNotNull("html".takeIf { html }, "xlsx".takeIf { xlsx }, "csv".takeIf { csv })))
        .toString()

    companion object {
        fun fromJson(s: String?): CommentOpts = runCatching {
            val j = JSONObject(s ?: "")
            val f = j.optJSONArray("formats")?.let { a -> List(a.length()) { a.getString(it) } } ?: listOf("html")
            CommentOpts(j.optString("sort", "hot"), j.optInt("max_main", 500), j.optString("sub_mode", "all"),
                j.optInt("sub_limit", 20), j.optBoolean("images", true), j.optString("image_quality", "compressed"),
                j.optBoolean("avatars", true), "html" in f, "xlsx" in f, "csv" in f)
        }.getOrDefault(CommentOpts())
    }
}

/** 抓好的结果。fresh = 这次刚抓的；false = 以前抓的（重新打开窗口时显示「上次抓取」） */
class CommentResult(val title: String, val folder: String, val html: Uri?, val xlsx: Uri?, val csv: Uri?,
                    val summary: String, val notes: List<String>, val time: Long = System.currentTimeMillis(),
                    val fresh: Boolean = true) {
    fun toJson(): JSONObject = JSONObject().put("title", title).put("folder", folder).put("html", html?.toString() ?: "")
        .put("xlsx", xlsx?.toString() ?: "").put("csv", csv?.toString() ?: "").put("summary", summary).put("time", time)

    companion object {
        /** 以前抓的：文件都被删了就返回 null */
        fun fromJson(ctx: Context, j: JSONObject): CommentResult? {
            fun uri(k: String) = j.optString(k).takeIf { it.isNotEmpty() }?.let(Uri::parse)?.takeIf { exists(ctx, it) }
            val html = uri("html"); val xlsx = uri("xlsx"); val csv = uri("csv")
            if (html == null && xlsx == null && csv == null) return null
            return CommentResult(j.optString("title"), j.optString("folder"), html, xlsx, csv, j.optString("summary"),
                emptyList(), j.optLong("time"), fresh = false)
        }

        private fun exists(ctx: Context, uri: Uri): Boolean = runCatching {
            ctx.contentResolver.query(uri, arrayOf(android.provider.MediaStore.MediaColumns._ID), null, null, null)
                ?.use { it.moveToFirst() } == true
        }.getOrDefault(false)
    }
}

/** 一次抓评论：进度、结果。窗口关了也在后台继续（抓完弹提示） */
class CommentJob(val url: String, val title: String, val count: Int) {
    val youtube = commentPlatform(url) == "youtube"
    val pf = if (youtube) "YouTube" else "B站"
    var running by mutableStateOf(false)
    var status by mutableStateOf("")
    var frac by mutableStateOf(0f)
    var error by mutableStateOf("")
    var result by mutableStateOf<CommentResult?>(null)
    var shown by mutableStateOf(true)
    var stopping by mutableStateOf(false)
    var cb: CommentCallback? = null

    /** Python 端的进度（和电脑版一样的字段）→ 文字和进度条 */
    fun apply(d: JSONObject) {
        val stage = d.optString("stage")
        val main = d.optInt("main"); val mainTarget = d.optInt("main_target"); val mainTotal = d.optInt("main_total")
        val sub = d.optInt("sub"); val subTarget = d.optInt("sub_target")
        val media = d.optInt("media"); val mediaTotal = d.optInt("media_total")
        val count = d.optInt("count"); val countGoal = d.optInt("count_goal")
        val parts = mutableListOf<String>()
        if (stage == "all") {             // YouTube 内置方式：主评论和回复一起来
            parts += I18n.t("u_a16ed71b", count)
            if (main > 0) parts += I18n.t("u_82414e4a", main) + (if (mainTarget > 0) " / $mainTarget" else "") + I18n.t("u_f441a83c")
        } else if (mainTarget > 0 && stage == "main") parts += I18n.t("u_4ee10e07", main, mainTarget)
        else if (stage != "start" && main > 0) parts += I18n.t("u_71cd3cc1", main)
        if (stage in setOf("sub", "media", "export") && subTarget > 0) parts += I18n.t("u_88da131c", sub, subTarget)
        if (stage in setOf("media", "export") && mediaTotal > 0) parts += I18n.t("u_aab3ba41", media, mediaTotal)
        if (stage == "export") parts += I18n.t("u_db899f8b")
        if (d.optInt("wait") > 0) parts += "$pf 说太频繁了，等 ${d.optInt("waitI18n.t("u_5a52be21")
        status = parts.joinToString(" · ").ifEmpty { I18n.t("u_95cca8c6") }
        val mainGoal = (if (mainTarget > 0) mainTarget.toFloat() else mainTotal * 0.35f).coerceAtLeast(1f)
        frac = when (stage) {
            "all" -> 0.8f * (if (mainTarget > 0 && main > 0) main.toFloat() / mainTarget else count.toFloat() / countGoal.coerceAtLeast(1))
                .coerceAtMost(1f)
            "main" -> 0.35f * (main / mainGoal).coerceAtMost(1f)
            "sub" -> 0.35f + 0.45f * (sub / subTarget.coerceAtLeast(1).toFloat()).coerceAtMost(1f)
            "media" -> 0.8f + 0.17f * (media / mediaTotal.coerceAtLeast(1).toFloat()).coerceAtMost(1f)
            "export" -> 0.97f
            else -> frac
        }
    }
}

/** Python 抓评论时回调：汇报进度、询问是否停止（方法名要和 Python 端一致） */
@Suppress("FunctionName")
class CommentCallback(private val onProgress: (JSONObject) -> Unit) {
    @Volatile var cancelled = false
    fun on_progress(json: String) { runCatching { onProgress(JSONObject(json)) } }
    fun is_cancelled(): Boolean = cancelled
}

private val BILI_RE = Regex("(bilibili\\.com/(video|bangumi/play|list/)|b23\\.tv/|bili2233\\.cn/|\\bBV[0-9A-Za-z]{10}\\b|\\bav\\d+\\b|\\bep\\d+\\b)",
    RegexOption.IGNORE_CASE)
private val YT_RE = Regex("(?:youtube\\.com/(?:watch\\?(?:.*&)?v=|shorts/|live/|embed/)|youtu\\.be/)([0-9A-Za-z_-]{11})")

/** 和 Python 端 comments.platform_of 一致：youtube / bili / "" */
fun commentPlatform(url: String): String = when {
    YT_RE.containsMatchIn(url) -> "youtube"
    BILI_RE.containsMatchIn(url) -> "bili"
    else -> ""
}

/** 能抓评论的链接：B站视频、番剧的某一集、b23.tv 短链；YouTube 视频 */
fun commentSupported(url: String): Boolean = commentPlatform(url).isNotEmpty()

/** 同一个视频不同写法的链接 → 同一个键（和 Python 端 comments.video_key 一致），记住上次抓的结果用 */
fun commentKey(url: String): String {
    YT_RE.find(url)?.let { return "yt:" + it.groupValues[1] }
    Regex("\\b(BV[0-9A-Za-z]{10})").find(url)?.let { return "bili:" + it.groupValues[1] }
    Regex("\\bav(\\d+)", RegexOption.IGNORE_CASE).find(url)?.let { return "bili:av" + it.groupValues[1] }
    Regex("\\bep(\\d+)", RegexOption.IGNORE_CASE).find(url)?.let { return "bili:ep" + it.groupValues[1] }
    return url.substringBefore('#')
}

/** Python 导出到缓存目录的文件 → 「下载/链接解析下载器/评论/<视频标题> 的评论 <时间>/」 */
fun saveCommentFiles(ctx: Context, r: JSONObject): CommentResult {
    val dir = File(r.getString("out_dir"))
    val folder = r.getString("folder")
    val sub = I18n.t("u_87ad6bfb", folder)
    val files = r.getJSONObject("files")
    fun save(key: String, mime: String): Uri? = files.optString(key).takeIf { it.isNotEmpty() }?.let { name ->
        Storage.saveToDownloads(ctx, File(dir, name), name, mime, sub)
    }
    val html = save("html", "text/html")
    val xlsx = save("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    val csv = save("csv", "text/csv")
    // 评论里的图片也单独存一份（网页里已经嵌了；Excel 的「图片」一列指向这里）
    val pics = r.optJSONArray("pics")
    for (i in 0 until (pics?.length() ?: 0)) {
        val f = File(dir, pics!!.getString(i))
        if (f.isFile) runCatching { Storage.saveToDownloads(ctx, f, f.name, Storage.mimeOf(f.extension), I18n.t("u_ecb66d7f", sub)) }
    }
    val nPics = r.optInt("n_pics")
    var summary = "主评论 ${r.optInt("n_main")} 条、楼中楼 ${r.optInt("n_subI18n.t("u_a95d32e4") + if (nPics > 0) I18n.t("u_0d411e1d", nPics) else ""
    r.optString("stopped").takeIf { it.isNotEmpty() }?.let { summary = I18n.t("u_1e14e354", it, summary) }
    val notes = r.optJSONArray("notes")?.let { a -> List(a.length()) { a.getString(it) } } ?: emptyList()
    return CommentResult(r.optString("title"), folder, html, xlsx, csv, summary, notes)
}

// ================================================================ 「抓取评论」窗口

@Composable
fun CommentScreen(job: CommentJob, vm: MainViewModel) {
    val ctx = LocalContext.current
    var o by remember { mutableStateOf(vm.commentOpts) }
    val presets = listOf(100, 500, 1000, 0)
    var customMain by remember { mutableStateOf(o.maxMain !in presets) }
    val locked = job.running             // 抓完了也能改设置，再点「重新抓取」
    var editKey by remember { mutableStateOf(false) }
    BackHandler { vm.closeComments() }

    Dialog(onDismissRequest = { vm.closeComments() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(P.bg).systemBarsPadding().imePadding()) {
            TopBar(I18n.t("u_206ff65c", job.pf), { vm.closeComments() })
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Text(job.title.ifEmpty { job.url }, fontSize = 16.sp, color = P.text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 4.dp))
                Text(if (job.count > 0) I18n.t("u_f908644c", job.pf, job.count) else I18n.t("u_b8805f35"),
                    fontSize = 13.sp, color = P.text3, modifier = Modifier.padding(4.dp, 4.dp, 4.dp, 12.dp))

                Column {
                        if (job.youtube) SettingsGroup(I18n.t("u_6a14b213")) {
                            val key = vm.ytApiKey
                            SettingsRow(null, if (key.isEmpty()) I18n.t("u_acdc6a51") else I18n.t("u_984ee01c", key.takeLast(4)),
                                if (key.isEmpty()) I18n.t("u_333047ef")
                                else I18n.t("u_8fae5c6d"),
                                divider = false, onClick = { if (!locked) editKey = true }) {
                                LIcon(LineIcons.ChevronRight, P.text3, 18.dp)
                            }
                        }
                        SettingsGroup(I18n.t("u_ed5808f9")) {
                            SettingsRow(null, I18n.t("u_dc35af8d"), if (o.sort == "hot") I18n.t("u_f6cff3bc", job.pf) else I18n.t("u_2453cb09")) {
                                Pills(listOf("hot" to I18n.t("u_296adf95"), "time" to I18n.t("u_7e805a12")), o.sort, !locked) { o = o.copy(sort = it) }
                            }
                            SettingsRow(null, I18n.t("u_aae8038d"), when {
                                o.maxMain == 0 -> I18n.t("u_447feb5c")
                                else -> I18n.t("u_5c63777d", o.maxMain)
                            }) {
                                Pills(listOf(100 to "100", 500 to "500", 1000 to "1000", 0 to I18n.t("u_778fc8f9"), -1 to I18n.t("u_c493338e")),
                                    if (customMain) -1 else o.maxMain, !locked) {
                                    if (it == -1) customMain = true else { customMain = false; o = o.copy(maxMain = it) }
                                }
                            }
                            if (customMain) NumberRow(I18n.t("u_d67cef51"), o.maxMain.takeIf { it > 0 } ?: 300, !locked) { o = o.copy(maxMain = it) }
                            SettingsRow(null, I18n.t("u_dc2cf3bb"), when (o.subMode) {
                                "all" -> I18n.t("u_c8ebcaca")
                                "limit" -> I18n.t("u_0ff567e1", o.subLimit)
                                else -> I18n.t("u_d466431b")
                            }, divider = o.subMode != "limit") {
                                Pills(listOf("all" to I18n.t("u_778fc8f9"), "limit" to I18n.t("u_40684e8d"), "none" to I18n.t("u_adbe2468")), o.subMode, !locked) { o = o.copy(subMode = it) }
                            }
                            if (o.subMode == "limit") NumberRow(I18n.t("u_40684e8d"), o.subLimit, !locked, divider = false) { o = o.copy(subLimit = it) }
                        }
                        if (job.youtube) SettingsGroup(I18n.t("set_avatar")) {
                            SettingsRow(null, I18n.t("u_95f96c7b"), I18n.t("u_d279d4a8"), divider = false) {
                                Switch(o.avatars, { o = o.copy(avatars = it) }, enabled = !locked)
                            }
                        } else SettingsGroup(I18n.t("u_be8da62e")) {
                            SettingsRow(null, I18n.t("u_85460dde"), I18n.t("u_b0a86a4f"), divider = true) {
                                Switch(o.images, { o = o.copy(images = it) }, enabled = !locked)
                            }
                            if (o.images) SettingsRow(null, I18n.t("u_7696dfdb"), if (o.quality == "compressed") I18n.t("u_de1ad96a") else I18n.t("u_9f02961d")) {
                                Pills(listOf("compressed" to I18n.t("u_4b8163f5"), "original" to I18n.t("u_cd0f3ad8")), o.quality, !locked) { o = o.copy(quality = it) }
                            }
                            SettingsRow(null, I18n.t("u_95f96c7b"), I18n.t("u_d279d4a8"), divider = false) {
                                Switch(o.avatars, { o = o.copy(avatars = it) }, enabled = !locked)
                            }
                        }
                        SettingsGroup(I18n.t("u_18889679")) {
                            SettingsRow(null, I18n.t("u_06caf5dc"), I18n.t("u_999806fa")) {
                                Switch(o.html, { o = o.copy(html = it) }, enabled = !locked)
                            }
                            SettingsRow(null, "Excel", I18n.t("u_1cd68adb")) {
                                Switch(o.xlsx, { o = o.copy(xlsx = it) }, enabled = !locked)
                            }
                            SettingsRow(null, "CSV", I18n.t("u_fc79dc99"), divider = false) {
                                Switch(o.csv, { o = o.copy(csv = it) }, enabled = !locked)
                            }
                        }
                }
                Text(I18n.t("u_a9c54318") + estimate(job, o, vm.ytApiKey.isNotEmpty()),
                    fontSize = 12.sp, color = P.text3, lineHeight = 18.sp, modifier = Modifier.padding(6.dp, 0.dp, 6.dp, 6.dp))
                if (!job.youtube && vm.bili?.loggedIn != true) Text(I18n.t("u_88560d4d"),
                    fontSize = 12.sp, color = P.err, lineHeight = 18.sp, modifier = Modifier.padding(6.dp, 0.dp, 6.dp, 6.dp))
                Spacer(Modifier.height(12.dp))
            }

            if (editKey) YtKeyDialog(vm) { editKey = false }
            // 底部：开始 / 进度 / 结果
            CardBox(Modifier.padding(12.dp)) {
                val res = job.result
                when {
                    job.running -> {
                        LinearProgressIndicator(progress = { job.frac }, Modifier.fillMaxWidth().clip(CircleShape),
                            color = P.brand, trackColor = P.subtle)
                        Text(if (job.stopping) I18n.t("u_fdff6a8c") else job.status, fontSize = 13.sp, color = P.text2,
                            modifier = Modifier.padding(top = 8.dp, bottom = 10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                            OutlineButton(I18n.t("u_560843a8")) { vm.closeComments() }
                            OutlineButton(I18n.t("u_d9ddaa24"), color = if (job.stopping) P.text4 else P.text) { if (!job.stopping) vm.stopComments(job) }
                        }
                    }
                    res != null -> {
                        Text((if (res.fresh) I18n.t("u_6f6311c2") else I18n.t("u_fba1cbf6") + java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA)
                            .format(java.util.Date(res.time)) + "）：") + res.summary, fontSize = 14.sp, color = P.text)
                        res.notes.forEach { Text(it, fontSize = 12.sp, color = P.text3, modifier = Modifier.padding(top = 4.dp)) }
                        Text(I18n.t("u_e6882b5c", res.folder), fontSize = 12.sp, color = P.text3,
                            modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            res.html?.let { uri ->
                                OutlineButton(I18n.t("u_7a924341"), icon = LineIcons.External) { shareFile(ctx, uri, "text/html", vm) }
                                PrimaryButton(I18n.t("u_67203395"), Modifier.weight(1f), icon = LineIcons.Chat) {
                                    ctx.startActivity(CommentViewerActivity.intent(ctx, uri, res.title))
                                }
                            }
                            if (res.html == null) (res.xlsx ?: res.csv)?.let { uri ->
                                PrimaryButton(I18n.t("u_c402c1e6"), Modifier.weight(1f)) {
                                    openUri(ctx, uri, if (uri == res.xlsx) "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" else "text/csv", vm)
                                }
                            }
                        }
                        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (res.html != null) {
                                res.xlsx?.let { u -> TextButton(onClick = { openUri(ctx, u, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", vm) }) { Text(I18n.t("u_f80e2395"), color = P.text2) } }
                                res.csv?.let { u -> TextButton(onClick = { openUri(ctx, u, "text/csv", vm) }) { Text(I18n.t("u_94cf5bfc"), color = P.text2) } }
                            }
                            Spacer(Modifier.weight(1f))
                            val ok = o.html || o.xlsx || o.csv
                            TextButton(onClick = { if (ok) vm.startComments(job, o) else vm.toast(I18n.t("u_2a102ccb")) }) {
                                LIcon(LineIcons.Refresh, P.accent, 16.dp)
                                Text(I18n.t("u_b8ddc678"), color = P.accent)
                            }
                        }
                    }
                    else -> {
                        if (job.error.isNotEmpty()) Text(job.error, fontSize = 13.sp, color = P.err, modifier = Modifier.padding(bottom = 10.dp))
                        val ok = o.html || o.xlsx || o.csv
                        PrimaryButton(when { !ok -> I18n.t("u_2a102ccb"); job.error.isNotEmpty() -> I18n.t("action_retry"); else -> I18n.t("u_7782eb43") },
                            Modifier.fillMaxWidth(), icon = LineIcons.Download, enabled = ok) { vm.startComments(job, o) }
                    }
                }
            }
        }
    }
}

@Composable
private fun YtKeyDialog(vm: MainViewModel, onDone: () -> Unit) {
    var text by remember { mutableStateOf(vm.ytApiKey) }
    androidx.compose.material3.AlertDialog(onDismissRequest = onDone, containerColor = P.surface, shape = RoundedCornerShape(22.dp),
        title = { Text(I18n.t("u_d804d84f"), color = P.text, fontSize = 18.sp) },
        text = {
            Column {
                Text(I18n.t("u_8001cea9") +
                    I18n.t("u_4f2d6414") +
                    I18n.t("u_e91a24b3"),
                    fontSize = 13.sp, color = P.text3, lineHeight = 19.sp)
                Spacer(Modifier.height(10.dp))
                androidx.compose.material3.OutlinedTextField(text, { text = it.trim() }, singleLine = true, shape = RoundedCornerShape(12.dp),
                    placeholder = { Text("AIza…") })
            }
        },
        confirmButton = { TextButton(onClick = { vm.changeYtApiKey(text); onDone() }) { Text(I18n.t("action_save"), color = P.accent) } },
        dismissButton = { TextButton(onClick = onDone) { Text(I18n.t("action_cancel"), color = P.text2) } })
}

private fun estimate(job: CommentJob, o: CommentOpts, hasKey: Boolean): String {
    val count = job.count
    if (count <= 0) return if (job.youtube) "" else I18n.t("u_a31200cb")
    val mains = count * 0.35
    val want = if (o.maxMain > 0) minOf(mains, o.maxMain.toDouble()) else mains
    val share = if (mains > 0) want / mains else 0.0
    var reqs = ceil(want / 20) + 1
    if (o.subMode != "none") {
        var subs = (count - mains) * share
        if (o.subMode == "limit") subs = minOf(subs, want * minOf(o.subLimit, 8))
        reqs += want * 0.18 + subs / 20
    }
    var sec = reqs * 0.9 + (want + (count - mains) * share) * 0.01 + 3
    if (job.youtube) {
        val subs = if (o.subMode == "none") 0.0 else (count - mains) * share
        sec = if (hasKey) 3 + want / 100 + (if (o.subMode == "none") 0.0 else want * 0.04)
              else 10 + want / 20 * 1.2 + (if (o.subMode == "none") 0.0 else want * 0.3 + subs / 10 * 1.2)
        return (if (sec < 60) I18n.t("u_5fd0d88d") else I18n.t("u_d171805d", ceil(sec / 60).toInt())) + I18n.t("u_bec2ef87")
    }
    return (if (sec < 60) I18n.t("u_5fd0d88d") else I18n.t("u_d171805d", ceil(sec / 60).toInt())) + I18n.t("u_59807f39")
}

/** 一排小胶囊（单选） */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Pills(options: List<Pair<T, String>>, value: T, enabled: Boolean, onChange: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (v, name) ->
            val on = v == value
            Text(name, fontSize = 13.sp, color = if (on) P.accent else if (enabled) P.text2 else P.text4,
                modifier = Modifier.clip(CircleShape)
                    .background(if (on) P.tintAccent else androidx.compose.ui.graphics.Color.Transparent)
                    .border(1.dp, if (on) P.accent.copy(alpha = 0.4f) else P.borderStrong, CircleShape)
                    .clickable(enabled = enabled) { onChange(v) }.padding(horizontal = 12.dp, vertical = 6.dp))
        }
    }
}

/** 填数字（自定义条数） */
@Composable
private fun NumberRow(title: String, value: Int, enabled: Boolean, divider: Boolean = true, onChange: (Int) -> Unit) {
    var text by remember { mutableStateOf(value.toString()) }
    SettingsRow(null, title, null, divider = divider) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicTextField(text, { t ->
                text = t.filter { it.isDigit() }.take(6)
                text.toIntOrNull()?.takeIf { it > 0 }?.let(onChange)
            }, enabled = enabled, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                textStyle = TextStyle(fontFamily = Sans, fontSize = 15.sp, color = P.text, textAlign = TextAlign.End),
                cursorBrush = SolidColor(P.accent),
                modifier = Modifier.width(96.dp).clip(RoundedCornerShape(10.dp)).border(1.dp, P.borderStrong, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp))
            Text(I18n.t("u_eb8c2d5a"), fontSize = 14.sp, color = P.text3)
        }
    }
}

fun shareFile(ctx: Context, uri: Uri, mime: String, vm: MainViewModel) {
    runCatching {
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), I18n.t("u_43d20363")))
    }.onFailure { vm.toast(I18n.t("u_a7d7ad02")) }
}

// ================================================================ App 里看评论存档网页

/**
 * 用系统 WebView 打开导出的评论网页（图片都嵌在网页里）。跟随 App 的浅色 / 深色；网页里的链接用浏览器打开；
 * 返回键先关掉网页里的大图、对话窗口。
 */
class CommentViewerActivity : ComponentActivity() {
    companion object {
        fun intent(ctx: Context, uri: Uri, title: String): Intent = Intent(ctx, CommentViewerActivity::class.java)
            .setData(uri).putExtra("title", title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private var web: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.data ?: run { finish(); return }
        val title = intent.getStringExtra("title") ?: "评论"
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        val mode = prefs.getString("theme", "system") ?: "system"
        setContent {
            val dark = isDarkMode(mode)
            LaunchedEffect(dark) {
                val style = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                            else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            VdTheme(mode, prefs.getBoolean("dark_oled", false)) {
                val bg = P.bg.toArgb()
                Column(Modifier.fillMaxSize().background(P.bg).systemBarsPadding()) {
                    TopBar(title, { finish() })
                    AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
                        WebView(c).apply {
                            fillParent()
                            setBackgroundColor(bg)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowContentAccess = true
                            settings.allowFileAccess = false
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: android.webkit.WebResourceRequest): Boolean {
                                    val s = request.url.scheme?.lowercase()
                                    if (s == "http" || s == "https") { openWeb(c, request.url.toString()); return true }
                                    return s != "content" && s != "data" && s != "about"
                                }
                                override fun onPageFinished(view: WebView, url: String?) {
                                    view.evaluateJavascript("window.vdSetTheme && vdSetTheme('${if (dark) "dark" else "light"}')", null)
                                }
                            }
                            web = this
                            loadUrl(uri.toString())
                        }
                    })
                }
                BackHandler {
                    val w = web
                    if (w == null) finish()
                    else w.evaluateJavascript("window.vdBack ? vdBack() : false") { r -> if (r != "true") finish() }
                }
            }
        }
    }

    override fun onDestroy() {
        web?.destroy()
        web = null
        super.onDestroy()
    }
}
