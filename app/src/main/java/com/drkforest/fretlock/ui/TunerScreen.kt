package com.drkforest.fretlock.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drkforest.fretlock.audio.AudioEngineStatus
import com.drkforest.fretlock.audio.NoiseGateConfig
import com.drkforest.fretlock.audio.NoiseGateMode
import com.drkforest.fretlock.audio.NoteUtils
import com.drkforest.fretlock.audio.PitchResult
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin

private val BackgroundColor = Color(0xFF0D0D0D)
private val SurfaceColor = Color(0xFF121212)
private val MutedColor = Color(0xFF8A8A8A)
private val TrackColor = Color(0xFF2A2A2A)
private val TickColor = Color(0xFF4A4A4A)
private val InTuneColor = Color(0xFF4CAF50)
private val SignalColor = InTuneColor
private val CloseColor = Color(0xFFFFB300)
private val FarColor = Color(0xFFE53935)
private const val MUTED_SIGNAL_ALPHA = 0.35f
private const val MIN_SIGNAL_DBFS = -90f
private const val MAX_SIGNAL_DBFS = 0f
internal const val GATE_SETTINGS_CONTENT_DESCRIPTION = "Налаштування гейту"

internal fun signalDbfs(signalRms: Float): Float? {
    if (signalRms <= 0f) return null
    return 20f * log10(signalRms.coerceIn(1e-6f, 1f))
}

internal fun signalLevelFraction(signalRms: Float): Float {
    val dbfs = signalDbfs(signalRms) ?: return 0f
    return signalThresholdFraction(dbfs) ?: 0f
}

internal fun signalThresholdFraction(thresholdDb: Float?): Float? {
    if (thresholdDb == null || !thresholdDb.isFinite()) return null
    return ((thresholdDb - MIN_SIGNAL_DBFS) / (MAX_SIGNAL_DBFS - MIN_SIGNAL_DBFS))
        .coerceIn(0f, 1f)
}

internal enum class TuningAccuracy {
    IN_TUNE,
    CLOSE,
    FAR,
}

internal fun classifyTuning(cents: Double): TuningAccuracy {
    return when {
        abs(cents) <= 3.0 -> TuningAccuracy.IN_TUNE
        abs(cents) <= 15.0 -> TuningAccuracy.CLOSE
        else -> TuningAccuracy.FAR
    }
}

private fun colorFor(accuracy: TuningAccuracy): Color {
    return when (accuracy) {
        TuningAccuracy.IN_TUNE -> InTuneColor
        TuningAccuracy.CLOSE -> CloseColor
        TuningAccuracy.FAR -> FarColor
    }
}

@Composable
fun FretLockTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = InTuneColor,
            onPrimary = Color.Black,
            background = BackgroundColor,
            onBackground = Color.White,
            surface = SurfaceColor,
            onSurface = Color.White,
            surfaceVariant = TrackColor,
            onSurfaceVariant = MutedColor,
        ),
        content = content,
    )
}

@Composable
fun TunerScreen(
    pitch: PitchResult?,
    status: AudioEngineStatus,
    signalRms: Float,
    noiseGateConfig: NoiseGateConfig,
    effectiveThresholdDb: Float?,
    gateOpen: Boolean,
    permissionGranted: Boolean,
    permissionDenied: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onRetry: () -> Unit,
    onNoiseGateConfigChange: (NoiseGateConfig) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showGateSettings by rememberSaveable { mutableStateOf(false) }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = BackgroundColor,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 24.dp, vertical = 20.dp),
        ) {
            when {
                !permissionGranted || status is AudioEngineStatus.PermissionDenied -> {
                    PermissionRequiredContent(
                        permissionDenied = permissionDenied || status is AudioEngineStatus.PermissionDenied,
                        onRequestPermission = onRequestPermission,
                        onOpenSettings = onOpenSettings,
                    )
                }
                status is AudioEngineStatus.Error -> {
                    ErrorContent(
                        message = status.message,
                        onRetry = onRetry,
                    )
                }
                else -> {
                    ActiveTunerContent(
                        pitch = pitch,
                        status = status,
                        signalRms = signalRms,
                        noiseGateConfig = noiseGateConfig,
                        effectiveThresholdDb = effectiveThresholdDb,
                        gateOpen = gateOpen,
                        onOpenGateSettings = { showGateSettings = true },
                    )
                }
            }
            if (showGateSettings) {
                GateSettingsSheet(
                    config = noiseGateConfig,
                    effectiveThresholdDb = effectiveThresholdDb,
                    onConfigChange = onNoiseGateConfigChange,
                    onDismiss = { showGateSettings = false },
                )
            }
        }
    }
}

@Composable
private fun ActiveTunerContent(
    pitch: PitchResult?,
    status: AudioEngineStatus,
    signalRms: Float,
    noiseGateConfig: NoiseGateConfig,
    effectiveThresholdDb: Float?,
    gateOpen: Boolean,
    onOpenGateSettings: () -> Unit,
) {
    val note = pitch?.let { NoteUtils.frequencyToNote(it.frequencyHz) }
    val cents = note?.cents
    val accuracy = cents?.let { classifyTuning(it) }
    val indicatorColor = accuracy?.let { colorFor(it) } ?: MutedColor

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "FRETLOCK",
                fontSize = 14.sp,
                letterSpacing = 4.sp,
                color = MutedColor,
                modifier = Modifier.align(Alignment.Center),
            )
            IconButton(
                onClick = onOpenGateSettings,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .semantics {
                        contentDescription = GATE_SETTINGS_CONTENT_DESCRIPTION
                    },
            ) {
                GearIcon(
                    tint = if (noiseGateConfig.enabled) SignalColor else MutedColor,
                )
            }
        }

        NoteDisplay(note = note, color = indicatorColor)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceColor, RoundedCornerShape(24.dp))
                .padding(horizontal = 16.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = cents?.let { String.format(Locale.US, "%+.1f ¢", it) } ?: "-- ¢",
                fontSize = 30.sp,
                fontWeight = FontWeight.SemiBold,
                color = indicatorColor,
            )
            Spacer(Modifier.height(12.dp))
            CentsScale(cents = cents, indicatorColor = indicatorColor)
            Spacer(Modifier.height(14.dp))
            Text(
                text = pitch?.let { String.format(Locale.US, "%.2f Hz", it.frequencyHz) } ?: "-- Hz",
                fontSize = 18.sp,
                color = MutedColor,
            )
            Spacer(Modifier.height(14.dp))
            SignalLevelIndicator(
                signalRms = signalRms,
                effectiveThresholdDb = effectiveThresholdDb,
                gateOpen = gateOpen,
            )
        }

        Text(
            text = statusHint(status = status, pitch = pitch, accuracy = accuracy),
            fontSize = 14.sp,
            color = MutedColor,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun NoteDisplay(
    note: NoteUtils.NoteInfo?,
    color: Color,
) {
    if (note == null) {
        Text(
            text = "--",
            fontSize = 124.sp,
            lineHeight = 132.sp,
            fontWeight = FontWeight.Bold,
            color = MutedColor,
            maxLines = 1,
        )
    } else {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = note.noteName,
                fontSize = 124.sp,
                lineHeight = 132.sp,
                fontWeight = FontWeight.Bold,
                color = color,
                maxLines = 1,
            )
            Text(
                text = note.octave.toString(),
                fontSize = 52.sp,
                lineHeight = 56.sp,
                fontWeight = FontWeight.SemiBold,
                color = color,
                maxLines = 1,
                modifier = Modifier.padding(start = 6.dp, bottom = 18.dp),
            )
        }
    }
}

@Composable
private fun SignalLevelIndicator(
    signalRms: Float,
    effectiveThresholdDb: Float?,
    gateOpen: Boolean,
) {
    val levelFraction = signalLevelFraction(signalRms.coerceIn(0f, 1f))
    val thresholdFraction = signalThresholdFraction(effectiveThresholdDb)
    val levelColor = if (gateOpen) SignalColor else SignalColor.copy(alpha = MUTED_SIGNAL_ALPHA)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp),
    ) {
        val stroke = 4.dp.toPx()
        val inset = stroke / 2f
        val usableWidth = size.width - stroke
        val centerY = size.height / 2f

        drawLine(
            color = TrackColor,
            start = Offset(inset, centerY),
            end = Offset(size.width - inset, centerY),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        if (levelFraction > 0f) {
            drawLine(
                color = levelColor,
                start = Offset(inset, centerY),
                end = Offset(inset + usableWidth * levelFraction, centerY),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
        if (thresholdFraction != null) {
            val x = inset + usableWidth * thresholdFraction
            drawLine(
                color = Color.White.copy(alpha = 0.55f),
                start = Offset(x, centerY - 4.dp.toPx()),
                end = Offset(x, centerY + 4.dp.toPx()),
                strokeWidth = 1.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun GearIcon(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(22.dp)) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val bodyRadius = size.minDimension * 0.25f
        val toothInnerRadius = size.minDimension * 0.20f
        val toothOuterRadius = size.minDimension * 0.38f
        val teeth = 8

        repeat(teeth) { index ->
            val angle = 2.0 * PI * index / teeth
            val directionX = cos(angle).toFloat()
            val directionY = sin(angle).toFloat()
            drawLine(
                color = tint,
                start = Offset(
                    center.x + toothInnerRadius * directionX,
                    center.y + toothInnerRadius * directionY,
                ),
                end = Offset(
                    center.x + toothOuterRadius * directionX,
                    center.y + toothOuterRadius * directionY,
                ),
                strokeWidth = 2.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        drawCircle(
            color = tint,
            radius = bodyRadius,
            center = center,
        )
        drawCircle(
            color = BackgroundColor,
            radius = size.minDimension * 0.09f,
            center = center,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GateSettingsSheet(
    config: NoiseGateConfig,
    effectiveThresholdDb: Float?,
    onConfigChange: (NoiseGateConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SurfaceColor,
        contentColor = Color.White,
        dragHandle = { BottomSheetDefaults.DragHandle(color = TickColor) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
        ) {
            Text(
                text = "Шумовий гейт",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Гейт",
                        fontSize = 15.sp,
                        color = Color.White,
                    )
                    Text(
                        text = if (config.enabled) {
                            "Відсікає сигнал нижче порогу"
                        } else {
                            "Сигнал проходить без відсікання"
                        },
                        fontSize = 12.sp,
                        color = MutedColor,
                    )
                }
                Switch(
                    checked = config.enabled,
                    onCheckedChange = { enabled ->
                        onConfigChange(config.copy(enabled = enabled))
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.Black,
                        checkedTrackColor = SignalColor,
                    ),
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = "Режим",
                fontSize = 13.sp,
                color = MutedColor,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                GateModeButton(
                    label = "Авто",
                    selected = config.mode == NoiseGateMode.AUTO,
                    enabled = config.enabled,
                    onClick = { onConfigChange(config.copy(mode = NoiseGateMode.AUTO)) },
                    modifier = Modifier.weight(1f),
                )
                GateModeButton(
                    label = "Вручну",
                    selected = config.mode == NoiseGateMode.MANUAL,
                    enabled = config.enabled,
                    onClick = { onConfigChange(config.copy(mode = NoiseGateMode.MANUAL)) },
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Поріг",
                    fontSize = 13.sp,
                    color = MutedColor,
                )
                Text(
                    text = gateThresholdLabel(config, effectiveThresholdDb),
                    fontSize = 13.sp,
                    color = if (config.enabled) MutedColor else TickColor,
                )
            }
            Slider(
                value = config.manualThresholdDb,
                onValueChange = { value ->
                    onConfigChange(
                        config.copy(
                            manualThresholdDb = value.coerceIn(
                                NoiseGateConfig.MIN_MANUAL_THRESHOLD_DB,
                                NoiseGateConfig.MAX_MANUAL_THRESHOLD_DB,
                            ),
                        ),
                    )
                },
                valueRange = NoiseGateConfig.MIN_MANUAL_THRESHOLD_DB..
                    NoiseGateConfig.MAX_MANUAL_THRESHOLD_DB,
                steps = 12,
                enabled = config.enabled && config.mode == NoiseGateMode.MANUAL,
                colors = SliderDefaults.colors(
                    thumbColor = SignalColor,
                    activeTrackColor = SignalColor,
                    inactiveTrackColor = TrackColor,
                ),
            )
            Text(
                text = "У ручному режимі поріг задається в dBFS; в авто — за шумовим фоном.",
                fontSize = 11.sp,
                color = MutedColor.copy(alpha = 0.8f),
            )
        }
    }
}

@Composable
private fun GateModeButton(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (selected) {
        Button(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            colors = ButtonDefaults.buttonColors(
                containerColor = SignalColor,
                contentColor = Color.Black,
                disabledContainerColor = TrackColor,
                disabledContentColor = MutedColor,
            ),
        ) {
            Text(text = label, fontSize = 13.sp)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            colors = ButtonDefaults.outlinedButtonColors(
                contentColor = Color.White,
                disabledContentColor = MutedColor,
            ),
        ) {
            Text(text = label, fontSize = 13.sp)
        }
    }
}

private fun gateThresholdLabel(
    config: NoiseGateConfig,
    effectiveThresholdDb: Float?,
): String {
    return when {
        !config.enabled -> "Вимкнено"
        config.mode == NoiseGateMode.MANUAL ->
            String.format(Locale.US, "%.0f dBFS", config.manualThresholdDb)
        effectiveThresholdDb != null ->
            String.format(Locale.US, "Авто · %.1f dBFS", effectiveThresholdDb)
        else -> "Авто"
    }
}

@Composable
private fun CentsScale(
    cents: Double?,
    indicatorColor: Color,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp),
        ) {
            val horizontalPadding = 18.dp.toPx()
            val left = horizontalPadding
            val right = size.width - horizontalPadding
            val centerY = size.height / 2f
            val trackWidth = right - left

            drawLine(
                color = TrackColor,
                start = Offset(left, centerY),
                end = Offset(right, centerY),
                strokeWidth = 8.dp.toPx(),
                cap = StrokeCap.Round,
            )

            val inTuneHalfWidth = trackWidth * 0.03f
            drawLine(
                color = InTuneColor.copy(alpha = 0.55f),
                start = Offset(left + trackWidth / 2f - inTuneHalfWidth, centerY),
                end = Offset(left + trackWidth / 2f + inTuneHalfWidth, centerY),
                strokeWidth = 8.dp.toPx(),
                cap = StrokeCap.Round,
            )

            for (tick in -50..50 step 25) {
                val x = left + trackWidth * ((tick + 50) / 100.0).toFloat()
                val halfHeight = (if (tick == 0) 14.dp else 8.dp).toPx()
                drawLine(
                    color = if (tick == 0) MutedColor else TickColor,
                    start = Offset(x, centerY - halfHeight),
                    end = Offset(x, centerY + halfHeight),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            if (cents != null) {
                val clamped = cents.coerceIn(-50.0, 50.0)
                val x = left + trackWidth * ((clamped + 50.0) / 100.0).toFloat()
                drawCircle(
                    color = indicatorColor.copy(alpha = 0.25f),
                    radius = 18.dp.toPx(),
                    center = Offset(x, centerY),
                )
                drawCircle(
                    color = indicatorColor,
                    radius = 8.dp.toPx(),
                    center = Offset(x, centerY),
                )
                drawCircle(
                    color = BackgroundColor,
                    radius = 3.dp.toPx(),
                    center = Offset(x, centerY),
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            listOf("-50", "-25", "0", "+25", "+50").forEach { label ->
                Text(
                    text = label,
                    fontSize = 12.sp,
                    color = MutedColor,
                )
            }
        }
    }
}

private fun statusHint(
    status: AudioEngineStatus,
    pitch: PitchResult?,
    accuracy: TuningAccuracy?,
): String {
    return when {
        status is AudioEngineStatus.Starting || status is AudioEngineStatus.Idle -> "Запуск мікрофона…"
        pitch == null -> "Тиша — слухаю ноту"
        accuracy == TuningAccuracy.IN_TUNE -> "Точно"
        accuracy == TuningAccuracy.CLOSE -> "Майже"
        else -> "Налаштуй"
    }
}

@Composable
private fun PermissionRequiredContent(
    permissionDenied: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "Потрібен мікрофон",
            fontSize = 26.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = if (permissionDenied) {
                "Доступ до RECORD_AUDIO заборонено. Дозвольте його в налаштуваннях або надішліть запит ще раз."
            } else {
                "FretLock потребує доступ до мікрофона, щоб визначати висоту тону."
            },
            color = MutedColor,
            fontSize = 16.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRequestPermission) {
            Text(if (permissionDenied) "Запитати ще раз" else "Надати дозвіл")
        }
        if (permissionDenied) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onOpenSettings) {
                Text("Відкрити налаштування")
            }
        }
    }
}

@Composable
private fun ErrorContent(
    message: String,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "Помилка аудіо",
            fontSize = 26.sp,
            fontWeight = FontWeight.SemiBold,
            color = FarColor,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = message.ifBlank { "Не вдалося запустити мікрофон." },
            color = MutedColor,
            fontSize = 16.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRetry) {
            Text("Повторити")
        }
    }
}
