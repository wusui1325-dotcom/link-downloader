package com.videodl.app

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class LangMeta(
    val code: String,
    val native: String,
    val english: String,
    val rtl: Boolean = false,
)

/**
 * Multi-language engine supporting 110+ languages bundled in assets/i18n/.
 * Switching languages updates Compose UI instantly without Activity recreation.
 */
object I18n {
    private var appCtx: Context? = null
    private val cache = ConcurrentHashMap<String, Map<String, String>>()
    private val rtlCodes = setOf("ar", "he", "fa", "ur", "ps", "sd", "yi", "ug", "ku", "dv")
    @Volatile private var fallbackEn: Map<String, String> = emptyMap()
    @Volatile private var currentMap: Map<String, String> = emptyMap()

    var languages: List<LangMeta> by mutableStateOf(emptyList())
        private set

    /** User preference: "system" or a code from [languages] (e.g. "zh-TW", "en", "ja"). */
    var selectedCode: String by mutableStateOf("system")
        private set

    /** Resolved active language code (never "system"). */
    var activeCode: String by mutableStateOf("zh-CN")
        private set

    var isRtl: Boolean by mutableStateOf(false)
        private set

    /** Incremented on every language switch so Composables reading [S] recompose immediately. */
    var revision: Int by mutableIntStateOf(0)
        private set

    fun init(ctx: Context, savedCode: String) {
        val app = ctx.applicationContext
        appCtx = app
        // Fast cold-start path: load ONLY the active language bundle synchronously.
        apply(savedCode)
        // Defer manifest (110 entries) and English fallback off the main thread.
        if (languages.isEmpty() || fallbackEn.isEmpty()) {
            Thread {
                val manifest = if (languages.isEmpty()) loadManifest(app) else languages
                val en = if (fallbackEn.isEmpty()) loadBundle(app, "en") else fallbackEn
                fallbackEn = en
                if (languages.isEmpty() && manifest.isNotEmpty()) {
                    languages = manifest
                }
            }.apply { isDaemon = true; start() }
        }
    }

    fun apply(code: String) {
        selectedCode = code.ifBlank { "system" }
        val resolved = if (selectedCode == "system") resolveSystemCode() else selectedCode
        val ctx = appCtx
        val loaded = if (ctx != null) loadBundle(ctx, resolved) else emptyMap()
        if (resolved == "en" && loaded.isNotEmpty()) fallbackEn = loaded
        activeCode = if (loaded.isNotEmpty()) resolved else "en"
        currentMap = loaded.ifEmpty { fallbackEn }
        isRtl = activeCode in rtlCodes || languages.firstOrNull { it.code == activeCode }?.rtl == true
        revision++
    }

    fun displayNameFor(code: String): String {
        if (code == "system") {
            val active = languages.firstOrNull { it.code == activeCode }
            val sys = t("set_language_system")
            return if (active != null) "$sys (${active.native})" else sys
        }
        val meta = languages.firstOrNull { it.code == code }
        return if (meta != null) "${meta.native} · ${meta.english}" else code
    }

    fun t(key: String, vararg args: Any?): String {
        @Suppress("UNUSED_VARIABLE") val rev = revision // subscribe Composables to live language changes
        var text = currentMap[key] ?: fallbackEn[key] ?: key
        args.forEachIndexed { idx, arg ->
            text = text.replace("{$idx}", arg?.toString() ?: "")
        }
        return text
    }

    private fun resolveSystemCode(): String {
        val loc = Locale.getDefault()
        val lang = loc.language.lowercase(Locale.ROOT)
        val country = loc.country.uppercase(Locale.ROOT)
        val script = loc.script
        val codes = languages.map { it.code }.toSet()

        if (lang == "zh") {
            return if (script == "Hant" || country in setOf("TW", "HK", "MO")) "zh-TW" else "zh-CN"
        }
        val mapped = when (lang) {
            "he" -> "iw"
            "jv" -> "jw"
            "fil" -> "tl"
            "nb", "nn" -> "no"
            else -> lang
        }
        if (codes.isEmpty()) return mapped.ifEmpty { "en" }
        return when {
            mapped in codes -> mapped
            "$lang-$country" in codes -> "$lang-$country"
            else -> "en"
        }
    }

    private fun loadManifest(ctx: Context): List<LangMeta> = runCatching {
        val raw = ctx.assets.open("i18n/manifest.json").bufferedReader().use { it.readText() }
        val arr = JSONArray(raw)
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            LangMeta(
                code = o.getString("code"),
                native = o.getString("native"),
                english = o.getString("english"),
                rtl = o.optBoolean("rtl", false),
            )
        }
    }.getOrDefault(emptyList())

    private fun loadBundle(ctx: Context, code: String): Map<String, String> {
        cache[code]?.let { return it }
        val map = runCatching {
            val raw = ctx.assets.open("i18n/$code.json").bufferedReader().use { it.readText() }
            val obj = JSONObject(raw)
            val out = HashMap<String, String>(obj.length())
            val it = obj.keys()
            while (it.hasNext()) {
                val k = it.next()
                out[k] = obj.optString(k, "")
            }
            out
        }.getOrDefault(emptyMap())
        if (map.isNotEmpty()) cache[code] = map
        return map
    }
}

/** Composable string lookup that automatically recomposes when language changes. */
@Composable
fun S(key: String, vararg args: Any): String {
    @Suppress("UNUSED_VARIABLE")
    val rev = I18n.revision
    return I18n.t(key, *args)
}

/** Quick-pick popular language codes shown at the top of the language selector. */
val POPULAR_LANG_CODES = listOf("system", "zh-TW", "zh-CN", "en", "ja", "ko", "es", "fr", "de", "ar")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LanguagePickerContent(
    selectedCode: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    showQuickChips: Boolean = true,
) {
    var query by remember { mutableStateOf("") }
    val all = I18n.languages
    val q = query.trim().lowercase(Locale.ROOT)
    val filtered = remember(all, q) {
        if (q.isEmpty()) all
        else all.filter {
            q in it.native.lowercase(Locale.ROOT) ||
                q in it.english.lowercase(Locale.ROOT) ||
                q in it.code.lowercase(Locale.ROOT)
        }
    }

    Column(modifier) {
        SearchField(
            value = query,
            onChange = { query = it },
            hint = S("set_language_search"),
            modifier = Modifier.fillMaxWidth(),
        )
        if (showQuickChips && q.isEmpty()) {
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                POPULAR_LANG_CODES.forEach { code ->
                    val on = selectedCode == code
                    val label = if (code == "system") S("set_language_system")
                    else all.firstOrNull { it.code == code }?.native ?: code
                    Text(
                        label,
                        fontSize = 13.sp,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (on) P.accent else P.text2,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (on) P.tintAccent else P.chip)
                            .border(1.dp, if (on) P.accent.copy(alpha = 0.45f) else P.border, CircleShape)
                            .clickable { onSelect(code) }
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.weight(1f)) {
            if (q.isEmpty()) {
                item(key = "lang-system") {
                    val on = selectedCode == "system"
                    LanguageRow(
                        primary = S("set_language_system"),
                        secondary = all.firstOrNull { it.code == I18n.activeCode }?.let { "${it.native} · ${it.english}" } ?: "",
                        selected = on,
                        onClick = { onSelect("system") },
                    )
                }
            }
            items(filtered, key = { "lang-${it.code}" }) { item ->
                LanguageRow(
                    primary = item.native,
                    secondary = "${item.english} (${item.code})",
                    selected = selectedCode == item.code,
                    onClick = { onSelect(item.code) },
                )
            }
        }
    }
}

@Composable
private fun LanguageRow(primary: String, secondary: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) P.selected else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(primary, fontSize = 15.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = P.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (secondary.isNotEmpty()) {
                Text(secondary, fontSize = 12.sp, color = P.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (selected) LIcon(LineIcons.Check, P.accent, 18.dp)
    }
}

@Composable
fun LanguagePickerDialog(
    selectedCode: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val adaptive = LocalAdaptive.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = P.surface,
            border = BorderStroke(1.dp, P.border),
            modifier = Modifier
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .then(if (adaptive.isTablet) Modifier.widthIn(max = 520.dp) else Modifier)
                .fillMaxWidth()
                .heightIn(max = 620.dp),
        ) {
            Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LIcon(LineIcons.Globe, P.accent, 22.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(S("set_language"), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = P.text)
                        Text(S("set_language_tip"), fontSize = 12.sp, color = P.text3)
                    }
                }
                Spacer(Modifier.height(12.dp))
                LanguagePickerContent(
                    selectedCode = selectedCode,
                    onSelect = { code -> onSelect(code); onDismiss() },
                    modifier = Modifier.weight(1f),
                )
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(S("action_close"), color = P.text2) }
                }
            }
        }
    }
}
