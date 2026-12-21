package com.zero.assistant

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Tab
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.roundToInt
import android.widget.Toast
import com.zero.assistant.core.MobileActionBrainState
import com.zero.assistant.core.HumanoidVoiceCatalog
import com.zero.assistant.core.HumanoidVoiceGender
import com.zero.assistant.core.HumanoidVoiceSpec
import com.zero.assistant.core.KokoroSpeakerCatalog
import com.zero.assistant.core.VoiceLibraryCategory
import com.zero.assistant.core.VoiceModelCatalog
import com.zero.assistant.core.VoiceModelTransferState
import com.zero.assistant.core.ModelTransferState
import com.zero.assistant.core.SpeechOutputStatus
import com.zero.assistant.data.HumanoidTtsManager
import com.zero.assistant.data.ModelDownloadManager
import com.zero.assistant.data.MobileActionBrainEngine
import com.zero.assistant.stt.ZeroSttManager
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job

@Composable
@OptIn(ExperimentalMaterial3Api::class)
internal fun VoiceLibraryScreen(
    modifier: Modifier,
    sttManager: ZeroSttManager,
    voiceModelManager: ModelDownloadManager,
    humanoidTtsManager: HumanoidTtsManager,
    actionBrainEngine: MobileActionBrainEngine,
    refreshTtsVoices: () -> Unit,
    prepareForVoiceModelRemoval: (() -> Unit) -> Unit,
    onModelRemoved: () -> Unit,
    prepareForHumanoidVoiceRemoval: (String, () -> Unit) -> Unit,
    onHumanoidVoiceRemoved: (String) -> Unit,
    onHumanoidVoiceInstalled: () -> Unit,
    selectedTtsVoiceId: String?,
    speechOutputStatus: SpeechOutputStatus,
    wakeWordEnabled: Boolean,
    wakeWordActive: Boolean,
    wakeWordError: String?,
    wakeWordLastDetection: Long,
    microphonePermissionGranted: Boolean,
    onWakeWordEnabled: (Boolean) -> Unit,
    onSelectTtsVoice: (String) -> Boolean,
    onPreviewTtsVoice: (String) -> Unit,
) {
    val context = LocalContext.current
    val sttStates by sttManager.states.collectAsState()
    val activeSttModelId by sttManager.activeModelId.collectAsState()
    val voiceModelState by voiceModelManager.state.collectAsState()
    val activeVoiceModelId by voiceModelManager.activeModelId.collectAsState()
    val activeHumanoidVoiceId by humanoidTtsManager.activeVoiceId.collectAsState()
    val preferredGender by humanoidTtsManager.preferredGender.collectAsState()
    val actionBrainState by actionBrainEngine.state.collectAsState()
    val voiceListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val headerCollapsePx = remember { mutableFloatStateOf(0f) }
    var headerContentHeightPx by remember { mutableIntStateOf(0) }
    var headerSettleJob by remember { mutableStateOf<Job?>(null) }
    val minVoiceListHeightPx = (112.dp.value * LocalDensity.current.density).roundToInt()

    fun voiceListIsAtStart(): Boolean =
        voiceListState.firstVisibleItemIndex == 0 && voiceListState.firstVisibleItemScrollOffset == 0

    fun cancelHeaderSettle() {
        headerSettleJob?.cancel()
        headerSettleJob = null
    }

    fun settleHeader(target: Float, scrollVelocity: Float) {
        cancelHeaderSettle()
        val start = headerCollapsePx.floatValue
        if (start == target) return
        headerSettleJob = coroutineScope.launch {
            animate(
                initialValue = start,
                targetValue = target.coerceIn(0f, headerContentHeightPx.toFloat()),
                initialVelocity = -scrollVelocity,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            ) { value, _ ->
                headerCollapsePx.floatValue = value.coerceIn(0f, headerContentHeightPx.toFloat())
            }
        }
    }

    val scrollConnection = remember(voiceListState, coroutineScope, minVoiceListHeightPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y == 0f) return Offset.Zero
                cancelHeaderSettle()
                if (available.y > 0f || headerContentHeightPx == 0) return Offset.Zero
                val remainingHeader = (headerContentHeightPx - headerCollapsePx.floatValue).coerceAtLeast(0f)
                val collapse = minOf(-available.y, remainingHeader)
                headerCollapsePx.floatValue += collapse
                return Offset(0f, -collapse)
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (available.y == 0f) return Offset.Zero
                cancelHeaderSettle()
                if (available.y < 0f || !voiceListIsAtStart()) return Offset.Zero
                val expand = minOf(available.y, headerCollapsePx.floatValue)
                headerCollapsePx.floatValue -= expand
                return Offset(0f, expand)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                val collapseTarget = headerContentHeightPx.toFloat()
                if (available.y < 0f && headerCollapsePx.floatValue < collapseTarget) {
                    settleHeader(collapseTarget, available.y)
                    return Velocity(0f, available.y)
                }
                if (available.y > 0f && voiceListIsAtStart() && headerCollapsePx.floatValue > 0f) {
                    settleHeader(0f, available.y)
                    return Velocity(0f, available.y)
                }
                if (available.y == 0f && headerCollapsePx.floatValue > 0f) {
                    val target = if (
                        !voiceListIsAtStart() ||
                        headerCollapsePx.floatValue >= headerContentHeightPx / 2f
                    ) {
                        headerContentHeightPx.toFloat()
                    } else {
                        0f
                    }
                    settleHeader(target, 0f)
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val downVelocity = (consumed.y + available.y).coerceAtLeast(0f)
                if (downVelocity > 0f && voiceListIsAtStart() && headerCollapsePx.floatValue > 0f) {
                    settleHeader(0f, downVelocity)
                    return Velocity(0f, available.y)
                }
                return Velocity.Zero
            }
        }
    }
    var selectedCategory by remember {
        mutableStateOf(
            when (humanoidTtsManager.preferredGender.value) {
                HumanoidVoiceGender.Male -> VoiceLibraryCategory.HumanoidMale
                else -> VoiceLibraryCategory.HumanoidFemale
            },
        )
    }
    var confirmVoiceDownload by remember { mutableStateOf(false) }
    var confirmVoiceUninstall by remember { mutableStateOf(false) }
    var confirmBrainDownload by remember { mutableStateOf(false) }
    var confirmBrainUninstall by remember { mutableStateOf(false) }
    var pendingHumanoidRemoval by remember { mutableStateOf<HumanoidVoiceSpec?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var previewPending by remember { mutableStateOf(false) }

    LaunchedEffect(speechOutputStatus) {
        when (speechOutputStatus) {
            SpeechOutputStatus.SpeakFailed -> if (previewPending) {
                Toast.makeText(context, "Voice preview playback failed.", Toast.LENGTH_SHORT).show()
                feedback = "Voice preview playback failed."
                previewPending = false
            }
            SpeechOutputStatus.Speaking -> Unit
            else -> if (previewPending && speechOutputStatus is SpeechOutputStatus.ReadyWithVoice) {
                previewPending = false
            }
        }
    }
    LaunchedEffect(selectedCategory) {
        voiceListState.scrollToItem(0)
    }

    Column(
        modifier = modifier.fillMaxSize().nestedScroll(scrollConnection),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .layout { measurable, constraints ->
                    val content = measurable.measure(
                        constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity),
                    )
                    val collapse = headerCollapsePx.floatValue.roundToInt().coerceIn(0, content.height)
                    val maxVisibleHeight = (constraints.maxHeight - minVoiceListHeightPx).coerceAtLeast(0)
                    val visibleHeight = (content.height - collapse).coerceAtMost(maxVisibleHeight)
                    layout(constraints.maxWidth, visibleHeight) {
                        content.placeRelative(0, -collapse)
                    }
                }
                .clipToBounds(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .onSizeChanged { size ->
                        headerContentHeightPx = size.height
                        headerCollapsePx.floatValue =
                            headerCollapsePx.floatValue.coerceIn(0f, size.height.toFloat())
                    },
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Voice Library", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                LiveWakeTelemetryPanel(
                    wakeWordEnabled = wakeWordEnabled,
                    wakeWordActive = wakeWordActive,
                    wakeWordError = wakeWordError,
                    wakeWordLastDetection = wakeWordLastDetection,
                    microphonePermissionGranted = microphonePermissionGranted,
                    onWakeWordEnabled = onWakeWordEnabled,
                )
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Offline speech models", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Download and switch models. Only the selected model is loaded into RAM.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        sttManager.catalog.forEach { model ->
                            val state = sttStates[model.id]
                            val installed = state is ModelTransferState.Installed
                            val active = activeSttModelId == model.id
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(model.name, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            "${model.language} · ${model.sizeLabel}",
                                            style = MaterialTheme.typography.bodySmall,
                                        )
                                    }
                                    if (!installed) {
                                        Button(
                                            onClick = { sttManager.download(model.id) },
                                            enabled = state != ModelTransferState.Queued &&
                                                state !is ModelTransferState.Downloading &&
                                                state !is ModelTransferState.Extracting,
                                        ) {
                                            Text(
                                                when (state) {
                                                    ModelTransferState.Queued -> "Queued"
                                                    is ModelTransferState.Downloading -> "Downloading"
                                                    is ModelTransferState.Extracting -> "Extracting"
                                                    else -> "Download"
                                                },
                                            )
                                        }
                                    } else {
                                        Button(
                                            onClick = {
                                                coroutineScope.launch(Dispatchers.IO) {
                                                    sttManager.activate(model.id)
                                                }
                                            },
                                            enabled = !active,
                                        ) {
                                            Text(if (active) "Active" else "Use")
                                        }
                                    }
                                }
                                if (state is ModelTransferState.Downloading) {
                                    val progress = if (state.totalBytes > 0L) {
                                        (state.receivedBytes.toFloat() / state.totalBytes * 0.85f)
                                            .coerceIn(0f, 0.85f)
                                    } else 0f
                                    LinearProgressIndicator(
                                        progress = { progress },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                    Text(
                                        "Downloading... ${(progress * 100).toInt()}% · ${formatMegabytes(state.receivedBytes)} / ${formatMegabytes(state.totalBytes)} MB",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                } else if (state is ModelTransferState.Extracting) {
                                    val progress =
                                        (0.85f + state.extractedBytes / (700f * 1024f * 1024f) * 0.14f)
                                            .coerceIn(0.85f, 0.99f)
                                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                                    Text(
                                        "Extracting... ${(progress * 100).toInt()}% · entry ${state.entriesProcessed}",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                } else if (state == ModelTransferState.Queued) {
                                    Text("Queued · will start after the current model transfer.")
                                }
                                if (state is ModelTransferState.Failed) {
                                    Text(
                                        "Download failed: ${state.message}",
                                        color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                } else if (state == ModelTransferState.Cancelled) {
                                    Text("Download cancelled.", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        }
        ScrollableTabRow(selectedTabIndex = VoiceLibraryCategory.entries.indexOf(selectedCategory)) {
            VoiceLibraryCategory.entries.forEach { category ->
                Tab(
                    selected = selectedCategory == category,
                    onClick = {
                        selectedCategory = category
                        when (category) {
                            VoiceLibraryCategory.HumanoidFemale ->
                                if (!humanoidTtsManager.setPreferredGender(HumanoidVoiceGender.Female)) {
                                    feedback = "Your voice preference could not be saved."
                                } else {
                                    com.zero.assistant.tts.ZeroTtsManager.setGender(
                                        context,
                                        com.zero.assistant.tts.ZeroVoiceGender.FEMALE,
                                    )
                                }
                            VoiceLibraryCategory.HumanoidMale ->
                                if (!humanoidTtsManager.setPreferredGender(HumanoidVoiceGender.Male)) {
                                    feedback = "Your voice preference could not be saved."
                                } else {
                                    com.zero.assistant.tts.ZeroTtsManager.setGender(
                                        context,
                                        com.zero.assistant.tts.ZeroVoiceGender.MALE,
                                    )
                                }
                            else -> Unit
                        }
                    },
                    text = { Text(category.label) },
                )
            }
        }
        LazyColumn(
            state = voiceListState,
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            feedback?.let { message ->
                item(key = "voice-library-feedback") {
                    Text(
                        message,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            when (selectedCategory) {
                VoiceLibraryCategory.HumanoidFemale -> {
                    item { Text("Humanoid female voices", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
                    items(HumanoidVoiceCatalog.female, key = { it.voiceId }) { voice ->
                        val state by humanoidTtsManager.state(voice.voiceId).collectAsState()
                        HumanoidVoiceCard(
                            voice = voice,
                            state = state,
                            active = activeHumanoidVoiceId == voice.voiceId,
                            selected = selectedTtsVoiceId == voice.voiceId,
                            onDownload = {
                                feedback = if (humanoidTtsManager.download(voice.voiceId)) null
                                else "This voice could not be queued for download."
                            },
                            onCancel = { humanoidTtsManager.cancel(voice.voiceId) },
                            onInstalled = onHumanoidVoiceInstalled,
                            onPreview = {
                                previewPending = true
                                onPreviewTtsVoice(voice.voiceId)
                            },
                            onSelect = {
                                if (onSelectTtsVoice(voice.voiceId)) {
                                    refreshTtsVoices()
                                    feedback = "Selected ${voice.name}."
                                    previewPending = true
                                    onPreviewTtsVoice(voice.voiceId)
                                } else {
                                    feedback = "Download ${voice.name} before selecting it."
                                }
                            },
                            onRemove = { pendingHumanoidRemoval = voice },
                        )
                    }
                    item {
                        KokoroModelCard(
                            gender = HumanoidVoiceGender.Female,
                            state = voiceModelState,
                            active = activeVoiceModelId == VoiceModelCatalog.KOKORO_ID,
                            selectedVoiceId = selectedTtsVoiceId,
                            manager = voiceModelManager,
                            onDownload = { confirmVoiceDownload = true },
                            onActivate = {
                                feedback = if (voiceModelManager.activate()) {
                                    refreshTtsVoices()
                                    "Kokoro is active."
                                } else "Kokoro could not be activated."
                            },
                            onResume = {
                                if (!voiceModelManager.resume()) feedback = "Kokoro download could not resume."
                            },
                            onSelectVoice = { voiceId ->
                                feedback = if (onSelectTtsVoice(voiceId)) {
                                    previewPending = true
                                    onPreviewTtsVoice(voiceId)
                                    "Selected $voiceId."
                                } else "This Kokoro voice is not ready."
                            },
                            onPreviewVoice = { voiceId ->
                                previewPending = true
                                onPreviewTtsVoice(voiceId)
                            },
                            onUninstall = { confirmVoiceUninstall = true },
                        )
                    }
                }
                VoiceLibraryCategory.HumanoidMale -> {
                    item { Text("Humanoid male voices", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
                    items(HumanoidVoiceCatalog.male, key = { it.voiceId }) { voice ->
                        val state by humanoidTtsManager.state(voice.voiceId).collectAsState()
                        HumanoidVoiceCard(
                            voice = voice,
                            state = state,
                            active = activeHumanoidVoiceId == voice.voiceId,
                            selected = selectedTtsVoiceId == voice.voiceId,
                            onDownload = {
                                feedback = if (humanoidTtsManager.download(voice.voiceId)) null
                                else "This voice could not be queued for download."
                            },
                            onCancel = { humanoidTtsManager.cancel(voice.voiceId) },
                            onInstalled = onHumanoidVoiceInstalled,
                            onPreview = {
                                previewPending = true
                                onPreviewTtsVoice(voice.voiceId)
                            },
                            onSelect = {
                                if (onSelectTtsVoice(voice.voiceId)) {
                                    refreshTtsVoices()
                                    feedback = "Selected ${voice.name}."
                                    previewPending = true
                                    onPreviewTtsVoice(voice.voiceId)
                                } else {
                                    feedback = "Download ${voice.name} before selecting it."
                                }
                            },
                            onRemove = { pendingHumanoidRemoval = voice },
                        )
                    }
                    item {
                        KokoroModelCard(
                            gender = HumanoidVoiceGender.Male,
                            state = voiceModelState,
                            active = activeVoiceModelId == VoiceModelCatalog.KOKORO_ID,
                            selectedVoiceId = selectedTtsVoiceId,
                            manager = voiceModelManager,
                            onDownload = { confirmVoiceDownload = true },
                            onActivate = {
                                feedback = if (voiceModelManager.activate()) {
                                    refreshTtsVoices()
                                    "Kokoro is active."
                                } else "Kokoro could not be activated."
                            },
                            onResume = {
                                if (!voiceModelManager.resume()) feedback = "Kokoro download could not resume."
                            },
                            onSelectVoice = { voiceId ->
                                feedback = if (onSelectTtsVoice(voiceId)) {
                                    previewPending = true
                                    onPreviewTtsVoice(voiceId)
                                    "Selected $voiceId."
                                } else "This Kokoro voice is not ready."
                            },
                            onPreviewVoice = { voiceId ->
                                previewPending = true
                                onPreviewTtsVoice(voiceId)
                            },
                            onUninstall = { confirmVoiceUninstall = true },
                        )
                    }
                }
                VoiceLibraryCategory.OnlineEdgeTts -> {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Online Free Edge-TTS voices", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Internet is required. RyanNeural uses -8% pitch for the J.A.R.V.I.S. voice.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            listOf(
                                "edge:hi-IN-SwaraNeural" to "Hindi Female · hi-IN-SwaraNeural",
                                "edge:hi-IN-MadhurNeural" to "Hindi Male · hi-IN-MadhurNeural",
                                "edge:en-GB-RyanNeural" to
                                    "J.A.R.V.I.S. British Male · en-GB-RyanNeural · -8% pitch",
                                "edge:en-US-AvaMultilingualNeural" to
                                    "Ava (Siri-Style Warm Female) · en-US-AvaMultilingualNeural",
                                "edge:en-US-EmmaMultilingualNeural" to
                                    "Emma (Expressive Conversational Female) · en-US-EmmaMultilingualNeural",
                                "edge:en-IN-NeerjaNeural" to
                                    "Neerja (Indian English Soft Female) · en-IN-NeerjaNeural",
                            ).forEach { (voiceId, label) ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    FilterChip(
                                        modifier = Modifier.weight(1f),
                                        selected = selectedTtsVoiceId == voiceId,
                                        onClick = {
                                            if (onSelectTtsVoice(voiceId)) {
                                                previewPending = true
                                                feedback = "Selected $label."
                                                onPreviewTtsVoice(voiceId)
                                            } else {
                                                feedback = "$label is unavailable."
                                            }
                                        },
                                        label = { Text(label, maxLines = 2) },
                                    )
                                    OutlinedButton(onClick = {
                                        previewPending = true
                                        onPreviewTtsVoice(voiceId)
                                    }) {
                                        Text("Preview")
                                    }
                                }
                            }
                        }
                    }
                }
                VoiceLibraryCategory.OfflineAI -> {
                    item { Text("Offline AI Action Brain", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
                    item {
                        MobileActionBrainCard(
                            state = actionBrainState,
                            manager = actionBrainEngine,
                            onDownload = { confirmBrainDownload = true },
                            onActivate = {
                                coroutineScope.launch {
                                    val result = actionBrainEngine.activate()
                                    feedback = result.exceptionOrNull()?.message
                                        ?: "The offline action brain is active."
                                }
                            },
                            onResume = {
                                if (!actionBrainEngine.resume()) feedback = "Action brain download could not resume."
                            },
                            onUninstall = { confirmBrainUninstall = true },
                        )
                    }
                }
            }
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Wake detection · Included", fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                        Text("Sherpa KWS · English built-ins · Apache-2.0", maxLines = 1, softWrap = false)
                        Text(
                            "16 kHz mono · custom/Hindi wake phrases are unsupported",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }

    if (preferredGender == null) {
        ModalBottomSheet(onDismissRequest = {}) {
            Column(
                Modifier.fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "Choose Your Assistant Voice",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Choose a preferred voice group first. You can switch groups using the tabs and select any downloaded voice.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(
                    onClick = {
                        if (humanoidTtsManager.setPreferredGender(HumanoidVoiceGender.Female)) {
                            selectedCategory = VoiceLibraryCategory.HumanoidFemale
                            com.zero.assistant.tts.ZeroTtsManager.setGender(
                                context,
                                com.zero.assistant.tts.ZeroVoiceGender.FEMALE,
                            )
                        } else {
                            feedback = "Your voice preference could not be saved."
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Humanoid Female · English & Hindi")
                }
                OutlinedButton(
                    onClick = {
                        if (humanoidTtsManager.setPreferredGender(HumanoidVoiceGender.Male)) {
                            selectedCategory = VoiceLibraryCategory.HumanoidMale
                            com.zero.assistant.tts.ZeroTtsManager.setGender(
                                context,
                                com.zero.assistant.tts.ZeroVoiceGender.MALE,
                            )
                        } else {
                            feedback = "Your voice preference could not be saved."
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Humanoid Male · English & Hindi")
                }
                Spacer(Modifier.height(8.dp))
            }
        }
    }

    if (confirmVoiceDownload) {
        val model = VoiceModelCatalog.models.first()
        AlertDialog(
            onDismissRequest = { confirmVoiceDownload = false },
            title = { Text("Download Kokoro v1.1 INT8?") },
            text = {
                Text(
                    "Downloads a ${formatMegabytes(model.archiveSizeBytes)} MB verified Sherpa-ONNX archive " +
                        "with 103 English/Chinese speakers. This catalog exposes four English voices; " +
                        "Hindi is unsupported by this Kokoro pack. Allow about 900 MiB of free space for installation.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmVoiceDownload = false
                    feedback = if (voiceModelManager.download()) null else "Kokoro download could not start."
                }) { Text("Download") }
            },
            dismissButton = { TextButton(onClick = { confirmVoiceDownload = false }) { Text("Cancel") } },
        )
    }

    if (confirmBrainDownload) {
        val model = VoiceModelCatalog.actionBrain
        AlertDialog(
            onDismissRequest = { confirmBrainDownload = false },
            title = { Text("Download offline action brain?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${model.subtitle} · ${formatMegabytes(model.sizeBytes)} MB")
                    Text("This is a third-party FunctionGemma fine-tune, not a Google-hosted model. Source: ${model.source}.")
                    Text("Gemma Terms of Use apply: ${model.licenseUrl}")
                    if (!actionBrainEngine.meetsRecommendedMemory) {
                        Text("This device has less than 4 GB RAM; the download and activation are disabled.")
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmBrainDownload = false
                        feedback = if (actionBrainEngine.download()) null else "Action brain download could not start."
                    },
                    enabled = actionBrainEngine.meetsRecommendedMemory,
                ) { Text("Accept terms & download", maxLines = 1, softWrap = false) }
            },
            dismissButton = { TextButton(onClick = { confirmBrainDownload = false }) { Text("Cancel") } },
        )
    }

    if (confirmBrainUninstall) {
        AlertDialog(
            onDismissRequest = { confirmBrainUninstall = false },
            title = { Text("Remove offline action brain?") },
            text = { Text("ZERO will unload the LiteRT-LM engine before deleting the downloaded model and cache.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmBrainUninstall = false
                    coroutineScope.launch {
                        feedback = if (actionBrainEngine.uninstall()) {
                            "Offline action brain removed."
                        } else {
                            "Offline action brain could not be removed."
                        }
                    }
                }) { Text("Unload & remove") }
            },
            dismissButton = { TextButton(onClick = { confirmBrainUninstall = false }) { Text("Keep model") } },
        )
    }

    if (confirmVoiceUninstall) {
        AlertDialog(
            onDismissRequest = { confirmVoiceUninstall = false },
            title = { Text("Remove Kokoro?") },
            text = { Text("ZERO will stop Kokoro playback before removing its downloaded model files.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmVoiceUninstall = false
                    prepareForVoiceModelRemoval {
                        if (!voiceModelManager.uninstall { removed ->
                                if (removed) {
                                    onModelRemoved()
                                    feedback = "Kokoro model removed."
                                } else {
                                    feedback = "Kokoro could not be removed."
                                }
                            }
                        ) {
                            feedback = "Kokoro removal could not start."
                        }
                    }
                }) { Text("Switch and remove") }
            },
            dismissButton = { TextButton(onClick = { confirmVoiceUninstall = false }) { Text("Keep model") } },
        )
    }

    pendingHumanoidRemoval?.let { voice ->
        AlertDialog(
            onDismissRequest = { pendingHumanoidRemoval = null },
            title = { Text("Remove ${voice.name}?") },
            text = { Text("ZERO will stop using this voice, then delete its downloaded model files from app storage.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingHumanoidRemoval = null
                    prepareForHumanoidVoiceRemoval(voice.voiceId) {
                        if (!humanoidTtsManager.remove(voice.voiceId) { removed ->
                                if (removed) {
                                    onHumanoidVoiceRemoved(voice.voiceId)
                                    feedback = "${voice.name} removed."
                                } else {
                                    feedback = "${voice.name} could not be removed."
                                }
                            }
                        ) {
                            feedback = "${voice.name} could not be removed."
                        }
                    }
                }) { Text("Stop and remove") }
            },
            dismissButton = { TextButton(onClick = { pendingHumanoidRemoval = null }) { Text("Keep voice") } },
        )
    }

}

@Composable
private fun HumanoidVoiceCard(
    voice: HumanoidVoiceSpec,
    state: VoiceModelTransferState,
    active: Boolean,
    selected: Boolean,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onInstalled: () -> Unit,
    onPreview: () -> Unit,
    onSelect: () -> Unit,
    onRemove: () -> Unit,
) {
    LaunchedEffect(state) {
        if (state == VoiceModelTransferState.Installed) onInstalled()
    }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(voice.name, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                    Text(
                        "${voice.accent} · ${voice.style}",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        voice.gender.label.uppercase(),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            Text(
                "${voice.languageLabel} · INT8 · ${formatMegabytes(voice.archiveSizeBytes)} MB",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                softWrap = false,
            )
            when (state) {
                VoiceModelTransferState.Idle -> Text("Not downloaded")
                VoiceModelTransferState.Queued -> Text("Queued · waiting for the current model transfer")
                is VoiceModelTransferState.Downloading -> {
                    val progress = if (state.totalBytes > 0) {
                        state.receivedBytes.toFloat() / state.totalBytes * 0.85f
                    } else 0f
                    LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    Text(
                        "Downloading... ${(progress * 100).toInt()}% · ${formatMegabytes(state.receivedBytes)} / ${formatMegabytes(state.totalBytes)} MB",
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                is VoiceModelTransferState.Extracting -> {
                    val progress = (0.85f + state.extractedBytes / (256f * 1024f * 1024f) * 0.14f)
                        .coerceIn(0.85f, 0.99f)
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Text("Extracting... ${(progress * 100).toInt()}% · entry ${state.entriesProcessed}")
                }
                VoiceModelTransferState.Paused -> Text("Download paused")
                VoiceModelTransferState.Installing -> Text("Verifying and installing")
                VoiceModelTransferState.Removing -> Text("Removing voice files")
                VoiceModelTransferState.Installed -> Text(
                    when {
                        selected -> "Downloaded · Selected"
                        active -> "Downloaded · Active"
                        else -> "Downloaded · Ready to select"
                    },
                )
                is VoiceModelTransferState.Failed -> Text(
                    "Download failed: ${state.message}",
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                )
                is VoiceModelTransferState.RemoveFailed -> Text(state.message, color = MaterialTheme.colorScheme.error, maxLines = 2)
                VoiceModelTransferState.Cancelled -> Text("Download cancelled")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (state) {
                    VoiceModelTransferState.Queued, is VoiceModelTransferState.Downloading ->
                        OutlinedButton(onClick = onCancel) { Text("Cancel") }
                    is VoiceModelTransferState.Extracting,
                    VoiceModelTransferState.Installing,
                    VoiceModelTransferState.Removing -> Unit
                    VoiceModelTransferState.Installed -> {
                        OutlinedButton(onClick = onPreview) { Text("Preview") }
                        if (!selected) Button(onClick = onSelect) { Text("Use voice") }
                        OutlinedButton(onClick = onRemove) { Text("Delete") }
                    }
                    is VoiceModelTransferState.RemoveFailed -> OutlinedButton(onClick = onRemove) { Text("Retry delete") }
                    else -> Button(onClick = onDownload) {
                        Text(if (state is VoiceModelTransferState.Failed || state == VoiceModelTransferState.Cancelled) "Retry" else "Download")
                    }
                }
            }
        }
    }
}

@Composable
private fun KokoroModelCard(
    gender: HumanoidVoiceGender,
    state: VoiceModelTransferState,
    active: Boolean,
    selectedVoiceId: String?,
    manager: ModelDownloadManager,
    onDownload: () -> Unit,
    onActivate: () -> Unit,
    onResume: () -> Unit,
    onSelectVoice: (String) -> Unit,
    onPreviewVoice: (String) -> Unit,
    onUninstall: () -> Unit,
) {
    val model = VoiceModelCatalog.models.first()
    val genderSpeakers = KokoroSpeakerCatalog.english.filter { it.gender == gender }
    val speakers = manager.availableVoices().filter { (name, _) ->
        KokoroSpeakerCatalog.speaker(name)?.gender == gender
    }
    val selectedSpeaker = speakers.firstOrNull { "kokoro:${it.first}" == selectedVoiceId } ?: speakers.firstOrNull()
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(model.name, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            Text(model.summary, style = MaterialTheme.typography.bodySmall, maxLines = 2)
            Text(
                "${model.language} · ${formatMegabytes(model.archiveSizeBytes)} MB · ${model.license}",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                softWrap = false,
            )
            Text(
                "Kokoro ${gender.label}: ${genderSpeakers.joinToString { "${it.displayName} · ${it.name}" }}",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
            )
            Text("Sherpa-ONNX · English only · Hindi unsupported", style = MaterialTheme.typography.bodySmall)
            when (state) {
                VoiceModelTransferState.Idle -> Text("Not installed")
                VoiceModelTransferState.Queued -> Text("Queued · waiting for the current model transfer")
                is VoiceModelTransferState.Downloading -> {
                    val progress = if (state.totalBytes > 0) {
                        state.receivedBytes.toFloat() / state.totalBytes * 0.85f
                    } else 0f
                    LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    Text(
                        "Downloading... ${(progress * 100).toInt()}% · ${formatMegabytes(state.receivedBytes)} / ${formatMegabytes(state.totalBytes)} MB",
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                is VoiceModelTransferState.Extracting -> {
                    val progress = (0.85f + state.extractedBytes / (700f * 1024f * 1024f) * 0.14f)
                        .coerceIn(0.85f, 0.99f)
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    Text("Extracting... ${(progress * 100).toInt()}% · entry ${state.entriesProcessed}")
                }
                VoiceModelTransferState.Paused -> Text("Download paused")
                VoiceModelTransferState.Installing -> Text("Verifying and installing")
                VoiceModelTransferState.Removing -> Text("Switching engine and removing files")
                VoiceModelTransferState.Installed -> Text(if (active) "Installed · Active" else "Installed")
                is VoiceModelTransferState.Failed -> Text("Install failed: ${state.message}", maxLines = 2)
                is VoiceModelTransferState.RemoveFailed -> Text(state.message, maxLines = 2)
                VoiceModelTransferState.Cancelled -> Text("Download cancelled")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (state) {
                    VoiceModelTransferState.Queued -> Unit
                    is VoiceModelTransferState.Downloading -> {
                        OutlinedButton(onClick = manager::pause) { Text("Pause", maxLines = 1, softWrap = false) }
                        OutlinedButton(onClick = manager::cancel) { Text("Cancel", maxLines = 1, softWrap = false) }
                    }
                    VoiceModelTransferState.Paused -> {
                        Button(onClick = onResume) { Text("Resume", maxLines = 1, softWrap = false) }
                        OutlinedButton(onClick = manager::cancel) { Text("Cancel", maxLines = 1, softWrap = false) }
                    }
                    is VoiceModelTransferState.Extracting,
                    VoiceModelTransferState.Installing,
                    VoiceModelTransferState.Removing -> Unit
                    VoiceModelTransferState.Installed -> {
                        if (!active) Button(onClick = onActivate) { Text("Activate", maxLines = 1, softWrap = false) }
                        if (active) {
                            speakers.forEach { (name, _) ->
                                FilterChip(
                                    modifier = Modifier.fillMaxWidth(),
                                    selected = selectedVoiceId == "kokoro:$name",
                                    onClick = { onSelectVoice("kokoro:$name") },
                                    label = { Text(kokoroSpeakerLabel(name)) },
                                )
                            }
                            if (selectedSpeaker != null) {
                                OutlinedButton(onClick = { onPreviewVoice("kokoro:${selectedSpeaker.first}") }) {
                                    Text("Preview selected")
                                }
                            }
                        }
                        OutlinedButton(onClick = onUninstall) { Text("Remove", maxLines = 1, softWrap = false) }
                    }
                    is VoiceModelTransferState.Failed, VoiceModelTransferState.Cancelled ->
                        Button(onClick = onDownload) { Text("Retry", maxLines = 1, softWrap = false) }
                    is VoiceModelTransferState.RemoveFailed ->
                        Button(onClick = onUninstall) { Text("Retry removal", maxLines = 1, softWrap = false) }
                    VoiceModelTransferState.Idle ->
                        Button(onClick = onDownload) { Text("Download", maxLines = 1, softWrap = false) }
                }
            }
        }
    }
}

private fun kokoroSpeakerLabel(name: String): String =
    KokoroSpeakerCatalog.speaker(name)?.let {
        "Kokoro ${it.displayName}${it.style?.let { style -> " · $style" }.orEmpty()} · ${it.languageLabel}"
    }
        ?: name

@Composable
private fun MobileActionBrainCard(
    state: MobileActionBrainState,
    manager: MobileActionBrainEngine,
    onDownload: () -> Unit,
    onActivate: () -> Unit,
    onResume: () -> Unit,
    onUninstall: () -> Unit,
) {
    val model = VoiceModelCatalog.actionBrain
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(model.title, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
            Text(model.subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
            Text(
                "${formatMegabytes(model.sizeBytes)} MB · INT8 · ${model.license}",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                softWrap = false,
            )
            Text("Third-party fine-tune · ${model.source}", style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
            Text("Gemma terms: ${model.licenseUrl}", style = MaterialTheme.typography.bodySmall, maxLines = 1, softWrap = false)
            if (!manager.meetsRecommendedMemory) {
                Text(
                    "At least 4 GB device RAM is recommended; download and activation are disabled.",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            when (state) {
                MobileActionBrainState.Idle -> Text("Not downloaded", maxLines = 1, softWrap = false)
                is MobileActionBrainState.Downloading -> {
                    val progress = if (state.totalBytes > 0) state.receivedBytes.toFloat() / state.totalBytes else 0f
                    LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    Text(
                        "${formatMegabytes(state.receivedBytes)} / ${formatMegabytes(state.totalBytes)} MB",
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                MobileActionBrainState.Paused -> Text("Download paused", maxLines = 1, softWrap = false)
                MobileActionBrainState.Loading -> Text("Loading on-device model…", maxLines = 1, softWrap = false)
                MobileActionBrainState.Installed -> Text("Downloaded · not active", maxLines = 1, softWrap = false)
                MobileActionBrainState.Active -> Text("Downloaded · active", maxLines = 1, softWrap = false)
                MobileActionBrainState.Removing -> Text("Unloading and removing…", maxLines = 1, softWrap = false)
                is MobileActionBrainState.Failed -> Text(
                    "Unavailable: ${state.message}",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    softWrap = false,
                )
                is MobileActionBrainState.RemoveFailed -> Text(state.message, maxLines = 1, softWrap = false)
                MobileActionBrainState.Cancelled -> Text("Download cancelled", maxLines = 1, softWrap = false)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (state) {
                    is MobileActionBrainState.Downloading -> {
                        OutlinedButton(onClick = manager::pause) { Text("Pause", maxLines = 1, softWrap = false) }
                        OutlinedButton(onClick = manager::cancel) { Text("Cancel", maxLines = 1, softWrap = false) }
                    }
                    MobileActionBrainState.Paused -> {
                        Button(onClick = onResume) { Text("Resume", maxLines = 1, softWrap = false) }
                        OutlinedButton(onClick = manager::cancel) { Text("Cancel", maxLines = 1, softWrap = false) }
                    }
                    MobileActionBrainState.Loading, MobileActionBrainState.Removing -> Unit
                    MobileActionBrainState.Installed, MobileActionBrainState.Active -> {
                        if (manager.meetsRecommendedMemory && state != MobileActionBrainState.Active) {
                            Button(onClick = onActivate) { Text("Activate", maxLines = 1, softWrap = false) }
                        }
                        OutlinedButton(onClick = onUninstall) { Text("Remove", maxLines = 1, softWrap = false) }
                    }
                    is MobileActionBrainState.Failed -> {
                        if (manager.isInstalled()) {
                            Button(onClick = onActivate, enabled = manager.meetsRecommendedMemory) {
                                Text("Retry activation", maxLines = 1, softWrap = false)
                            }
                            OutlinedButton(onClick = onUninstall) { Text("Remove", maxLines = 1, softWrap = false) }
                        } else {
                            Button(onClick = onDownload, enabled = manager.meetsRecommendedMemory) {
                                Text("Retry download", maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    is MobileActionBrainState.RemoveFailed ->
                        Button(onClick = onUninstall) { Text("Retry removal", maxLines = 1, softWrap = false) }
                    MobileActionBrainState.Idle, MobileActionBrainState.Cancelled ->
                        Button(onClick = onDownload, enabled = manager.meetsRecommendedMemory) {
                            Text(if (state == MobileActionBrainState.Idle) "Download" else "Retry download", maxLines = 1, softWrap = false)
                        }
                }
            }
        }
    }
}

private fun formatMegabytes(bytes: Long): String = "%.1f".format(bytes / 1_000_000.0)
