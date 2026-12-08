package com.stiksound.studio.ui.screens

import android.media.AudioAttributes
import android.media.MediaPlayer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.stiksound.studio.engine.AudioTools
import com.stiksound.studio.engine.ExtractedAudioItem
import com.stiksound.studio.ui.theme.tr
import kotlinx.coroutines.delay
import java.io.File

@Composable
fun AudioScreen(
    selectedAudio: File?,
    savedAudios: List<File>,
    lastExtracted: ExtractedAudioItem?,
    isVideoMode: Boolean,
    onToggleVideoMode: (Boolean) -> Unit,
    onExtractFromVideo: () -> Unit,
    onImportAudio: () -> Unit,
    onSelectSavedAudio: (File) -> Unit,
    onDeleteSavedAudio: (File) -> Unit,
    onRecordedAudio: (File) -> Unit,
    onUseInEditor: () -> Unit
) {
    val context = LocalContext.current
    var isRecording by remember { mutableStateOf(false) }
    var recSec by remember { mutableIntStateOf(0) }
    var playingPath by remember { mutableStateOf<String?>(null) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }

    val maxLimit = 10

    LaunchedEffect(isRecording) {
        if (isRecording) {
            recSec = 0
            while (isRecording && recSec < maxLimit) {
                delay(1000)
                recSec++
            }
            if (isRecording) {
                isRecording = false
                AudioTools.stopRecording()?.let(onRecordedAudio)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { player?.stop(); player?.release() }
            if (isRecording) runCatching { AudioTools.stopRecording() }
        }
    }

    fun togglePlay(file: File) {
        if (playingPath == file.absolutePath) {
            runCatching { player?.stop(); player?.release() }
            player = null
            playingPath = null
        } else {
            runCatching { player?.stop(); player?.release() }
            runCatching {
                val mp = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    setDataSource(file.absolutePath)
                    setOnPreparedListener { it.start() }
                    setOnCompletionListener { playingPath = null }
                    prepareAsync()
                }
                player = mp
                playingPath = file.absolutePath
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Segmented pill de límite de duración (Estático 10s vs Animado 5s)
        item {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(false to tr("Estático · 10s máx", "Static · 10s max"), true to tr("Video · 10s máx", "Video · 10s max")).forEach { (vid, label) ->
                        val active = isVideoMode == vid
                        Surface(
                            shape = CircleShape,
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerLow,
                            modifier = Modifier.weight(1f).clip(CircleShape).clickable { onToggleVideoMode(vid) }
                        ) {
                            Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bento Grid de 2 tarjetas (inspirado en ToyCad) + Grabar voz
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                    modifier = Modifier.weight(1f).height(118.dp).clip(RoundedCornerShape(24.dp)).clickable { onExtractFromVideo() }
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(16.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            modifier = Modifier.size(38.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.Movie, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(20.dp))
                        }
                        Column {
                            Text(tr("Extraer audio", "Extract audio"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(tr("Audio original de video", "Original video audio"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                    modifier = Modifier.weight(1f).height(118.dp).clip(RoundedCornerShape(24.dp)).clickable { onImportAudio() }
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(16.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            modifier = Modifier.size(38.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.AudioFile, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
                        }
                        Column {
                            Text(tr("Importar clip", "Import clip"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text("MP3, OGG, M4A, WAV", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        // Tarjeta minimalista de grabación de voz
        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = if (isRecording) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, if (isRecording) MaterialTheme.colorScheme.error.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).clickable {
                    if (isRecording) {
                        isRecording = false
                        AudioTools.stopRecording()?.let(onRecordedAudio)
                    } else {
                        runCatching { AudioTools.startRecording(context); isRecording = true }
                    }
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            modifier = Modifier.size(40.dp).clip(CircleShape).background(
                                if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.surfaceContainerHigh
                            ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                null,
                                tint = if (isRecording) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Column {
                            Text(
                                if (isRecording) tr("Grabando... ${recSec}s / ${maxLimit}s", "Recording... ${recSec}s / ${maxLimit}s")
                                else tr("Grabar nota de voz", "Record voice note"),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                if (isRecording) tr("Tocá para detener y guardar", "Tap to stop and save")
                                else tr("Hasta ${maxLimit}s directo al sticker", "Up to ${maxLimit}s straight to sticker"),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Icon(
                        if (isRecording) Icons.Rounded.GraphicEq else Icons.Rounded.ChevronRight,
                        null,
                        tint = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Pista activa seleccionada (si existe)
        if (selectedAudio != null && selectedAudio.exists()) {
            item {
                val isPlaying = playingPath == selectedAudio.absolutePath
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(38.dp).clip(CircleShape).clickable { togglePlay(selectedAudio) }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, null, tint = MaterialTheme.colorScheme.onPrimary)
                                    }
                                }
                                Column {
                                    Text(tr("Audio activo", "Active audio"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    Text(selectedAudio.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Button(shape = CircleShape, onClick = onUseInEditor) {
                                Text(tr("Usar", "Use"))
                            }
                        }
                        if (lastExtracted != null) {
                            Text(
                                "${lastExtracted.mimeType} · ${lastExtracted.sampleRate} Hz · ${lastExtracted.file.length() / 1024} KB",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Lista limpia estilo iOS Inset de pistas guardadas
        if (savedAudios.isNotEmpty()) {
            item {
                Text(
                    tr("PISTAS GUARDADAS", "SAVED CLIPS"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 6.dp, top = 4.dp)
                )
            }
            itemsIndexed(savedAudios, key = { _, f -> f.absolutePath }) { _, file ->
                val active = selectedAudio?.absolutePath == file.absolutePath
                val isPlaying = playingPath == file.absolutePath
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable { onSelectSavedAudio(file) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            IconButton(onClick = { togglePlay(file) }, modifier = Modifier.size(36.dp)) {
                                Icon(
                                    if (isPlaying) Icons.Rounded.StopCircle else Icons.Rounded.PlayCircle,
                                    null,
                                    tint = if (active || isPlaying) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(file.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${file.length() / 1024} KB", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        IconButton(onClick = { onDeleteSavedAudio(file) }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}
