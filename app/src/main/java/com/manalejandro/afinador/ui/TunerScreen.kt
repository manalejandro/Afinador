package com.manalejandro.afinador.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.manalejandro.afinador.R
import com.manalejandro.afinador.music.NoteUtils
import com.manalejandro.afinador.music.Tunings
import com.manalejandro.afinador.ui.components.TunerGauge
import com.manalejandro.afinador.ui.theme.TunerGreen
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TunerScreen(viewModel: TunerViewModel) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    var showSettings by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> viewModel.onPermissionResult(granted) }

    LaunchedEffect(Unit) {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        viewModel.onPermissionResult(granted)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.app_name),
                        fontWeight = FontWeight.SemiBold,
                    )
                },
                actions = {
                    TextButton(onClick = { showSettings = true }) {
                        val customized = state.a4.roundToInt() != NoteUtils.DEFAULT_A4.toInt() ||
                            state.offsetCents != 0
                        Text(
                            text = if (state.offsetCents != 0) {
                                stringResource(
                                    R.string.a4_chip_offset,
                                    state.a4.roundToInt(),
                                    state.offsetCents,
                                )
                            } else {
                                stringResource(R.string.a4_chip, state.a4.roundToInt())
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (customized) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    IconButton(onClick = { viewModel.playReference() }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_play),
                            contentDescription = stringResource(R.string.play_reference_tone),
                        )
                    }
                    IconButton(onClick = { showSettings = true }) {
                        Icon(
                            painter = painterResource(R.drawable.ic_settings),
                            contentDescription = stringResource(R.string.settings),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (!state.hasPermission) {
            PermissionCard(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                onRequest = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                onOpenSettings = {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        )
                    )
                },
            )
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val detected = state.detected
            TuningSelector(
                selectedId = state.tuning.id,
                onSelect = { viewModel.setTuning(it) },
            )

            Spacer(Modifier.height(8.dp))

            ModeSelector(
                mode = state.mode,
                onSelect = { viewModel.setMode(it) },
            )

            Spacer(Modifier.height(16.dp))

            TunerGauge(
                cents = detected?.cents,
                inTune = detected?.inTune == true,
            )

            Spacer(Modifier.height(8.dp))

            NoteDisplay(state = state)

            Spacer(Modifier.height(24.dp))

            StringRow(
                state = state,
                onSelect = { viewModel.selectString(it) },
            )

            Spacer(Modifier.height(24.dp))

            Text(
                text = when {
                    detected == null -> stringResource(R.string.hint_play_string)
                    detected.inTune -> stringResource(R.string.in_tune)
                    detected.cents < 0 -> stringResource(R.string.too_low)
                    else -> stringResource(R.string.too_high)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (detected?.inTune == true) {
                    TunerGreen
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(16.dp))
        }
    }

    if (showSettings) {
        ModalBottomSheet(onDismissRequest = { showSettings = false }) {
            SettingsSheet(
                a4 = state.a4,
                offsetCents = state.offsetCents,
                onA4Change = { viewModel.setA4(it) },
                onOffsetChange = { viewModel.setOffsetCents(it) },
            )
        }
    }
}

@Composable
private fun PermissionCard(
    modifier: Modifier = Modifier,
    onRequest: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Column(
        modifier = modifier.padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_mic),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(64.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.permission_title),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.permission_rationale),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRequest) {
            Text(stringResource(R.string.allow_microphone))
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onOpenSettings) {
            Text(stringResource(R.string.open_app_settings))
        }
    }
}

@Composable
private fun TuningSelector(selectedId: String, onSelect: (com.manalejandro.afinador.music.Tuning) -> Unit) {
    // FlowRow wraps onto extra lines on narrow screens so every tuning stays
    // visible instead of overflowing off the right edge.
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Tunings.ALL.forEach { tuning ->
            FilterChip(
                selected = tuning.id == selectedId,
                onClick = { onSelect(tuning) },
                label = { Text(tuning.displayName) },
            )
        }
    }
}

@Composable
private fun ModeSelector(mode: TunerMode, onSelect: (TunerMode) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = mode == TunerMode.AUTO,
            onClick = { onSelect(TunerMode.AUTO) },
            label = { Text(stringResource(R.string.mode_auto)) },
        )
        FilterChip(
            selected = mode == TunerMode.MANUAL,
            onClick = { onSelect(TunerMode.MANUAL) },
            label = { Text(stringResource(R.string.mode_manual)) },
        )
    }
}

@Composable
private fun NoteDisplay(state: TunerUiState) {
    val detected = state.detected
    val noteColor = when {
        detected == null -> MaterialTheme.colorScheme.onSurfaceVariant
        detected.inTune -> TunerGreen
        else -> MaterialTheme.colorScheme.onBackground
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = detected?.label ?: "–",
            fontSize = 72.sp,
            fontWeight = FontWeight.Bold,
            color = noteColor,
        )
        if (detected != null) {
            Text(
                text = String.format(Locale.US, "%.1f Hz", detected.frequency),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (detected.inTune) {
                    stringResource(R.string.in_tune)
                } else {
                    String.format(Locale.US, "%+.0f cents", detected.cents)
                },
                style = MaterialTheme.typography.titleMedium,
                color = if (detected.inTune) TunerGreen else MaterialTheme.colorScheme.primary,
            )
            detected.suggestionLabel?.let { other ->
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.manual_suggestion, other),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            Text(
                text = stringResource(R.string.listening),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StringRow(state: TunerUiState, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        state.tuning.strings.forEachIndexed { index, string ->
            val isTarget = state.mode == TunerMode.MANUAL &&
                index == state.selectedStringIndex
            val isDetected = state.detected?.stringIndex == index
            val borderColor = when {
                isDetected && state.detected.inTune -> TunerGreen
                isTarget -> MaterialTheme.colorScheme.primary
                isDetected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                else -> MaterialTheme.colorScheme.surfaceVariant
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { onSelect(index) }
                    .padding(4.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surface)
                        .border(2.dp, borderColor, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = string.shortLabel,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 18.sp,
                        color = if (isDetected && state.detected.inTune) {
                            TunerGreen
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${string.number}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SettingsSheet(
    a4: Float,
    offsetCents: Int,
    onA4Change: (Float) -> Unit,
    onOffsetChange: (Int) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(bottom = 32.dp),
    ) {
        Text(
            text = stringResource(R.string.settings),
            style = MaterialTheme.typography.titleLarge,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.a4_calibration, a4.roundToInt()),
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            text = stringResource(R.string.a4_calibration_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Slider(
            value = a4,
            onValueChange = onA4Change,
            valueRange = TunerViewModel.MIN_A4..TunerViewModel.MAX_A4,
            steps = (TunerViewModel.MAX_A4 - TunerViewModel.MIN_A4).toInt() - 1,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.fine_offset, offsetCents),
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            text = stringResource(R.string.fine_offset_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Slider(
            value = offsetCents.toFloat(),
            onValueChange = { onOffsetChange(it.roundToInt()) },
            valueRange = -TunerViewModel.MAX_OFFSET_CENTS.toFloat()..
                TunerViewModel.MAX_OFFSET_CENTS.toFloat(),
            steps = TunerViewModel.MAX_OFFSET_CENTS * 2 - 1,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = {
                onA4Change(NoteUtils.DEFAULT_A4)
                onOffsetChange(0)
            }
        ) {
            Text(stringResource(R.string.reset_calibration))
        }
    }
}
