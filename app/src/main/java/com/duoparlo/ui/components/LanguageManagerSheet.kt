package com.duoparlo.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.duoparlo.assets.ModelCatalog
import com.duoparlo.domain.DownloadState
import com.duoparlo.domain.Language
import com.duoparlo.domain.LanguagePackSpec
import com.duoparlo.domain.SpeechEngineType
import com.duoparlo.domain.TranslatorUiState
import com.duoparlo.ui.theme.DuoParloColors
import kotlin.math.roundToInt

@Composable
fun LanguageManagerSheet(
    uiState: TranslatorUiState,
    onSelectSpeechEngine: (SpeechEngineType) -> Unit,
    onDownloadSpeechEngine: (SpeechEngineType) -> Unit,
    onCancelSpeechDownload: (SpeechEngineType) -> Unit,
    onDeleteSpeechEngine: (SpeechEngineType) -> Unit,
    onSelectLanguagePair: (Language) -> Unit,
    onDownloadLanguagePack: (Language) -> Unit,
    onCancelLanguageDownload: (Language) -> Unit,
    onDeleteLanguagePack: (Language) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val paneColors = DuoParloColors.pane

    Surface(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {},
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Offline Languages & Voice",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Storage used: ${formatSizeMb(uiState.totalStorageBytes)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = paneColors.mutedText,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close language manager",
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                    ) {
                        Text(
                            text = "Download 1 Speech Engine + any Language Pack below. Once downloaded, recognition and translation work 100% offline.",
                            modifier = Modifier.padding(14.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }

                // Section 1: Speech Recognition Engines
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = paneColors.userAccent,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "1. Speech Recognition Engine",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                }

                items(
                    items = SpeechEngineType.entries,
                    key = { it.id },
                ) { engine ->
                    val state = uiState.speechDownloads[engine] ?: DownloadState.NotDownloaded
                    val isSelected = uiState.selectedSpeechEngine == engine &&
                        state is DownloadState.Downloaded
                    SpeechEnginePackCard(
                        engine = engine,
                        downloadState = state,
                        isSelected = isSelected,
                        onSelect = { onSelectSpeechEngine(engine) },
                        onDownload = { onDownloadSpeechEngine(engine) },
                        onCancel = { onCancelSpeechDownload(engine) },
                        onDelete = { onDeleteSpeechEngine(engine) },
                    )
                }

                // Section 2: Downloadable Translation Language Packs
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Translate,
                            contentDescription = null,
                            tint = paneColors.localAccent,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "2. Translation Language Packs (with English)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                    }
                }

                items(
                    items = ModelCatalog.languagePacks,
                    key = { it.id },
                ) { pack ->
                    val state = uiState.languageDownloads[pack.language] ?: DownloadState.NotDownloaded
                    val isSelected = uiState.activeNonEnglishLanguage == pack.language
                    LanguagePackCard(
                        pack = pack,
                        downloadState = state,
                        isSelected = isSelected,
                        onSelect = {
                            onSelectLanguagePair(pack.language)
                            if (state is DownloadState.Downloaded && uiState.downloadedSpeechEngines.isNotEmpty()) {
                                onDismiss()
                            }
                        },
                        onDownload = { onDownloadLanguagePack(pack.language) },
                        onCancel = { onCancelLanguageDownload(pack.language) },
                        onDelete = { onDeleteLanguagePack(pack.language) },
                    )
                }

                item {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun SpeechEnginePackCard(
    engine: SpeechEngineType,
    downloadState: DownloadState,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val paneColors = DuoParloColors.pane

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) paneColors.userAccent else paneColors.cardBorder,
        ),
        tonalElevation = if (isSelected) 2.dp else 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = engine.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${engine.subtitle} • ~${engine.approximateSizeMb} MB",
                        style = MaterialTheme.typography.bodyMedium,
                        color = paneColors.mutedText,
                    )
                }
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Active speech engine",
                        tint = paneColors.userAccent,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            DownloadActionRow(
                downloadState = downloadState,
                isSelected = isSelected,
                selectLabel = "Use Engine",
                onSelect = onSelect,
                onDownload = onDownload,
                onCancel = onCancel,
                onDelete = onDelete,
            )
        }
    }
}

@Composable
private fun LanguagePackCard(
    pack: LanguagePackSpec,
    downloadState: DownloadState,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val paneColors = DuoParloColors.pane

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isSelected) 2.dp else 1.dp,
            color = if (isSelected) paneColors.localAccent else paneColors.cardBorder,
        ),
        tonalElevation = if (isSelected) 2.dp else 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "English ⇄ ${pack.language.englishName} (${pack.language.nativeName})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Bidirectional offline pack • ~${pack.approximateSizeMb} MB",
                        style = MaterialTheme.typography.bodyMedium,
                        color = paneColors.mutedText,
                    )
                }
                if (isSelected && downloadState is DownloadState.Downloaded) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Active language pack",
                        tint = paneColors.localAccent,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            DownloadActionRow(
                downloadState = downloadState,
                isSelected = isSelected,
                selectLabel = "Use Language",
                onSelect = onSelect,
                onDownload = onDownload,
                onCancel = onCancel,
                onDelete = onDelete,
            )
        }
    }
}

@Composable
private fun DownloadActionRow(
    downloadState: DownloadState,
    isSelected: Boolean,
    selectLabel: String,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val paneColors = DuoParloColors.pane

    when (downloadState) {
        is DownloadState.NotDownloaded -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Button(onClick = onDownload) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Download")
                }
            }
        }

        is DownloadState.Downloading -> {
            val pct = (downloadState.progress.coerceIn(0f, 1f) * 100f).roundToInt()
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = downloadState.detail,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "$pct% (${formatSizeMb(downloadState.downloadedBytes)} / ${formatSizeMb(downloadState.totalBytes)})",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                LinearProgressIndicator(
                    progress = { downloadState.progress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(CircleShape),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    OutlinedButton(onClick = onCancel) {
                        Text("Cancel")
                    }
                }
            }
        }

        is DownloadState.Downloaded -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete downloaded pack",
                        tint = paneColors.mutedText,
                    )
                }
                if (isSelected) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = "Active",
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                } else {
                    FilledTonalButton(onClick = onSelect) {
                        Text(selectLabel)
                    }
                }
            }
        }

        is DownloadState.Failed -> {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = downloadState.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Button(onClick = onDownload) {
                        Text("Retry Download")
                    }
                }
            }
        }
    }
}

private fun formatSizeMb(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return if (mb >= 100.0) {
        "${mb.roundToInt()} MB"
    } else {
        String.format("%.1f MB", mb)
    }
}
