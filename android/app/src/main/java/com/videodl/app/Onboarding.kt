package com.videodl.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * First-time interactive onboarding wizard (4 steps).
 * Adapts to both phones (full-screen flow) and Android tablets (centered elevated sheet).
 */
@Composable
fun OnboardingWizard(vm: MainViewModel, onFinish: () -> Unit) {
    val adaptive = LocalAdaptive.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    val totalSteps = 4

    Box(
        Modifier
            .fillMaxSize()
            .background(P.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        val containerMod = if (adaptive.isTablet) {
            Modifier
                .padding(24.dp)
                .widthIn(max = 640.dp)
                .heightIn(max = 720.dp)
                .fillMaxWidth()
        } else {
            Modifier.fillMaxSize()
        }

        Surface(
            shape = if (adaptive.isTablet) RoundedCornerShape(26.dp) else RoundedCornerShape(0.dp),
            color = if (adaptive.isTablet) P.surface else P.bg,
            border = if (adaptive.isTablet) BorderStroke(1.dp, P.border) else null,
            shadowElevation = if (adaptive.isTablet) 6.dp else 0.dp,
            modifier = containerMod,
        ) {
            Column(Modifier.fillMaxSize().padding(horizontal = if (adaptive.isTablet) 28.dp else 18.dp, vertical = 14.dp)) {
                // Header: step indicator + skip
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Spark(22.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        S("ob_step_of", step + 1, totalSteps),
                        fontSize = 13.sp,
                        color = P.text3,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.weight(1f))
                    // Progress dots
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        repeat(totalSteps) { i ->
                            val dotW by animateDpAsState(
                                targetValue = if (i == step) 22.dp else 6.dp,
                                animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
                                label = "obDotW",
                            )
                            val dotColor by animateColorAsState(
                                targetValue = if (i <= step) P.accent else P.track,
                                animationSpec = tween(220),
                                label = "obDotC",
                            )
                            Box(
                                Modifier
                                    .height(6.dp)
                                    .width(dotW)
                                    .clip(CircleShape)
                                    .background(dotColor),
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    if (step < totalSteps - 1) {
                        TextButton(onClick = onFinish, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                            Text(S("action_skip"), color = P.text3, fontSize = 13.sp)
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Body
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    AnimatedContent(
                        targetState = step,
                        transitionSpec = { Motion.horizontalTransition(forward = targetState > initialState) },
                        label = "onboarding-step",
                    ) { current ->
                        when (current) {
                            0 -> StepWelcomeLanguage(vm)
                            1 -> StepAppearanceName(vm)
                            2 -> StepDownloadPrefs(vm)
                            else -> StepReadyTips()
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(P.border))
                Spacer(Modifier.height(10.dp))

                // Footer navigation
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (step > 0) {
                        OutlineButton(S("action_back"), icon = LineIcons.ArrowLeft) { step-- }
                    }
                    Spacer(Modifier.weight(1f))
                    if (step < totalSteps - 1) {
                        PrimaryButton(S("action_next"), icon = LineIcons.ChevronRight) { step++ }
                    } else {
                        PrimaryButton(S("action_start"), icon = LineIcons.Check, color = P.accent) { onFinish() }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepWelcomeLanguage(vm: MainViewModel) {
    Column(Modifier.fillMaxSize()) {
        Text(
            S("ob_welcome_title"),
            fontFamily = Serif,
            fontSize = 26.sp,
            lineHeight = 32.sp,
            color = P.text,
        )
        Spacer(Modifier.height(6.dp))
        Text(S("ob_welcome_sub"), fontSize = 13.sp, lineHeight = 19.sp, color = P.text3)
        Spacer(Modifier.height(12.dp))
        Text(S("ob_lang_title"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = P.text2)
        Spacer(Modifier.height(8.dp))
        LanguagePickerContent(
            selectedCode = vm.languageCode,
            onSelect = { vm.changeLanguage(it) },
            modifier = Modifier.weight(1f),
            showQuickChips = true,
        )
    }
}

@Composable
private fun StepAppearanceName(vm: MainViewModel) {
    var nameInput by remember(vm.nickname) { mutableStateOf(vm.nickname) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(S("ob_appear_title"), fontFamily = Serif, fontSize = 25.sp, color = P.text)
        Text(S("ob_appear_sub"), fontSize = 13.sp, lineHeight = 19.sp, color = P.text3)

        // Live preview card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = P.subtle,
            border = BorderStroke(1.dp, P.border),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Spark(28.dp)
                Spacer(Modifier.width(12.dp))
                Text(
                    Greetings.preview(nameInput),
                    fontFamily = Serif,
                    fontSize = 19.sp,
                    color = P.text,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Theme selector cards
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                Triple("system", S("set_theme_system"), LineIcons.Monitor),
                Triple("light", S("set_theme_light"), LineIcons.Sun),
                Triple("dark", S("set_theme_dark"), LineIcons.Moon),
            ).forEach { (mode, label, icon) ->
                val on = vm.themeMode == mode
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (on) P.tintAccent else P.chip)
                        .border(1.dp, if (on) P.accent else P.border, RoundedCornerShape(14.dp))
                        .clickable { vm.changeTheme(mode) }
                        .padding(vertical = 12.dp, horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    LIcon(icon, if (on) P.accent else P.text2, 22.dp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        label,
                        fontSize = 13.sp,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (on) P.accent else P.text,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }
        }

        SettingsGroup {
            SettingsRow(null, S("set_oled"), if (vm.darkOled) S("set_oled_on") else S("set_oled_off"), divider = false) {
                Switch(vm.darkOled, { vm.changeOled(it) })
            }
        }

        Column {
            Text(S("ob_nickname_label"), fontSize = 13.sp, fontWeight = FontWeight.Medium, color = P.text2)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = nameInput,
                onValueChange = {
                    nameInput = it.take(20)
                    vm.changeNickname(nameInput)
                },
                singleLine = true,
                placeholder = { Text(S("ob_nickname_placeholder"), color = P.text4) },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun StepDownloadPrefs(vm: MainViewModel) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(S("ob_dl_title"), fontFamily = Serif, fontSize = 25.sp, color = P.text)
        Text(S("ob_dl_sub"), fontSize = 13.sp, lineHeight = 19.sp, color = P.text3)

        SettingsGroup {
            SettingsRow(
                LineIcons.Monitor,
                S("opt_codec"),
                when (vm.codecPref) {
                    "quality" -> S("opt_codec_size_desc")
                    "best" -> S("opt_codec_best_desc")
                    else -> S("opt_codec_compat_desc")
                },
            ) {
                ChoiceRow(
                    listOf("compat" to S("opt_codec_compat"), "quality" to S("opt_codec_size"), "best" to S("opt_codec_best")),
                    vm.codecPref,
                ) { vm.chooseCodecPref(it) }
            }
            SettingsRow(LineIcons.Subtitles, S("opt_subs"), S("opt_subs_desc")) {
                Switch(vm.wantSubs, { vm.toggleSubs(it) })
            }
            SettingsRow(LineIcons.Image, S("opt_cover"), S("opt_cover_desc")) {
                Switch(vm.wantCover, { vm.toggleCover(it) })
            }
            SettingsRow(
                LineIcons.Bell,
                S("bg_unrestricted"),
                if (vm.bgUnrestricted) S("bg_unrestricted_on") else S("bg_unrestricted_off"),
                subtitleColor = if (vm.bgUnrestricted) P.ok else P.warn,
                divider = false,
                onClick = if (vm.bgUnrestricted) null else ({ requestUnrestrictedBattery(ctx, vm) }),
            ) {
                if (!vm.bgUnrestricted) Text(S("action_enable"), color = P.accent, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                else LIcon(LineIcons.CheckCircle, P.ok, 20.dp)
            }
        }
    }
}

@Composable
private fun StepReadyTips() {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(S("ob_ready_title"), fontFamily = Serif, fontSize = 25.sp, color = P.text)
        Text(S("ob_ready_sub"), fontSize = 13.sp, lineHeight = 19.sp, color = P.text3)

        TipCard(LineIcons.Clipboard, S("ob_tip1_title"), S("ob_tip1_desc"))
        TipCard(LineIcons.External, S("ob_tip2_title"), S("ob_tip2_desc"))
        TipCard(LineIcons.Sidebar, S("ob_tip3_title"), S("ob_tip3_desc"))
    }
}

@Composable
private fun TipCard(icon: ImageVector, title: String, desc: String) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = P.subtle,
        border = BorderStroke(1.dp, P.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(P.tintAccent),
                contentAlignment = Alignment.Center,
            ) {
                LIcon(icon, P.accent, 20.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = P.text)
                Spacer(Modifier.height(3.dp))
                Text(desc, fontSize = 13.sp, lineHeight = 18.sp, color = P.text3)
            }
        }
    }
}

@Composable
internal fun <T> ChoiceRow(options: List<Pair<T, String>>, value: T, onChange: (T) -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(10.dp)).background(P.subtle).padding(3.dp)) {
        for ((v, label) in options) {
            val on = value == v
            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (on) P.surface else Color.Transparent)
                    .clickable { if (!on) onChange(v) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(
                    label,
                    fontSize = 12.sp,
                    color = if (on) P.text else P.text3,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                )
            }
        }
    }
}
