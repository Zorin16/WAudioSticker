package com.stiksound.studio.ui.screens

import android.graphics.BitmapFactory
import android.media.AudioAttributes
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as listItems
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntSize
import com.stiksound.studio.R
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.stiksound.studio.data.StickerFolder
import com.stiksound.studio.data.StickerItem
import com.stiksound.studio.data.StickerType
import com.stiksound.studio.engine.EngineStatus
import com.stiksound.studio.ui.theme.AppLanguage
import com.stiksound.studio.ui.theme.AppThemeMode
import com.stiksound.studio.ui.theme.StickerMetadata
import com.stiksound.studio.ui.theme.ThemeSettings
import com.stiksound.studio.ui.theme.tr

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    items: List<StickerItem>,
    folders: List<StickerFolder>,
    sendingPackProgress: String?,
    onCancelPackSend: () -> Unit,
    onCreateFolder: (String) -> Unit,
    onDeleteFolder: (String) -> Unit,
    onMoveToFolder: (String, String?) -> Unit,
    onMoveMultipleToFolder: (List<String>, String?) -> Unit,
    onSendFolder: (StickerFolder) -> Unit,
    onExportFolderStks: (StickerFolder) -> Unit,
    onImportStks: () -> Unit,
    onBatchImport: () -> Unit,
    onSendItem: (StickerItem) -> Unit,
    onDeleteItem: (StickerItem) -> Unit,
    onDeleteMultiple: (List<String>) -> Unit,
    onUpdateItemMetadata: (StickerItem, String, String, String) -> Unit
) {
    var selectedFolderId by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var filterMode by remember { mutableIntStateOf(0) } // 0 = Todos, 1 = Con audio, 2 = Animados
    val libContext = LocalContext.current
    val libPrefs = remember(libContext) { libContext.getSharedPreferences("waudiosticker_library_prefs", android.content.Context.MODE_PRIVATE) }
    // 0 = Compacto 3 col (por defecto al instalar), 1 = Cuadrícula 2 col, 2 = Lista
    var viewMode by remember { mutableIntStateOf(libPrefs.getInt("library_view_mode", 0).coerceIn(0, 2)) }
    fun cycleViewMode() {
        val next = (viewMode + 1) % 3
        viewMode = next
        libPrefs.edit().putInt("library_view_mode", next).apply()
    }
    var libSegment by remember { mutableIntStateOf(0) } // 0 = Stickers, 1 = Carpetas
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var moveDialogItem by remember { mutableStateOf<StickerItem?>(null) }
    var showBatchMoveDialog by remember { mutableStateOf(false) }
    var viewerItem by remember { mutableStateOf<StickerItem?>(null) }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var sheetItem by remember { mutableStateOf<StickerItem?>(null) }
    var sheetFolder by remember { mutableStateOf<StickerFolder?>(null) }

    // Estado del menú radial estilo Pinterest (Hold + Drag + Release)
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var rootTopLeft by remember { mutableStateOf(Offset.Zero) }
    var radialTarget by remember { mutableStateOf<StickerItem?>(null) }
    var radialAnchor by remember { mutableStateOf(Offset.Zero) }
    var radialPointer by remember { mutableStateOf(Offset.Zero) }
    var radialHoveredIdx by remember { mutableIntStateOf(-1) }
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val radialRadiusPx = with(density) { 96.dp.toPx() }
    val radialHitPx = with(density) { 44.dp.toPx() }

    val radialActions = listOf(
        RadialActionSpec("send", tr("Enviar", "Send"), Icons.Rounded.Send),
        RadialActionSpec("folder", tr("Carpeta", "Folder"), Icons.Rounded.DriveFileMove),
        RadialActionSpec("select", tr("Seleccionar", "Select"), Icons.Rounded.Checklist),
        RadialActionSpec("delete", tr("Eliminar", "Delete"), Icons.Rounded.DeleteOutline, destructive = true)
    )

    val selectedFolder = folders.firstOrNull { it.id == selectedFolderId }

    BackHandler(enabled = selectedIds.isNotEmpty() || selectedFolderId != null) {
        if (selectedIds.isNotEmpty()) {
            selectedIds = emptySet()
        } else if (selectedFolderId != null) {
            selectedFolderId = null
        }
    }

    val filtered = remember(items, selectedFolderId, filterMode, searchQuery) {
        val q = searchQuery.trim().lowercase()
        items.filter { item ->
            val folderMatch = if (selectedFolderId == null) true else item.folderId == selectedFolderId
            val modeMatch = when (filterMode) {
                1 -> item.audioPath != null
                2 -> item.type == StickerType.SOUND_VIDEO
                else -> true
            }
            val queryMatch = if (q.isEmpty()) true else {
                item.title.lowercase().contains(q) ||
                    (item.folderId?.let { fid -> folders.firstOrNull { it.id == fid }?.name?.lowercase()?.contains(q) } == true)
            }
            folderMatch && modeMatch && queryMatch
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                rootSize = coords.size
                rootTopLeft = coords.positionInRoot()
            }
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Cabecera superior minimalista estilo Pinterest: pestañas con subrayado limpio
            if (selectedFolder == null && selectedIds.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    listOf(
                        tr("Stickers", "Stickers") to 0,
                        tr("Carpetas", "Folders") to 1
                    ).forEach { (label, idx) ->
                        val active = libSegment == idx
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    libSegment = idx
                                    if (idx != 1) selectedFolderId = null
                                }
                                .padding(horizontal = 16.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(4.dp))
                            Box(
                                modifier = Modifier
                                    .width(if (active) 28.dp else 0.dp)
                                    .height(2.5.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                    }
                }
            }

            // Barra de selección múltiple (Glass pill elevada)
            if (selectedIds.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                    tonalElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IconButton(onClick = { selectedIds = emptySet() }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Rounded.Close, null, modifier = Modifier.size(18.dp))
                            }
                            Text("${selectedIds.size} ${tr("sel.", "sel.")}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            FilledTonalButton(
                                onClick = { showBatchMoveDialog = true },
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.height(34.dp)
                            ) {
                                Icon(Icons.Rounded.DriveFileMove, null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(tr("Mover", "Move"), style = MaterialTheme.typography.labelSmall)
                            }
                            IconButton(
                                onClick = {
                                    onDeleteMultiple(selectedIds.toList())
                                    selectedIds = emptySet()
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            } else if (selectedFolder != null) {
                // Cabecera interna de Carpeta con botón volver y acciones rápidas
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                            IconButton(onClick = { selectedFolderId = null }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.ArrowBack, null, modifier = Modifier.size(20.dp))
                            }
                            Column {
                                Text(selectedFolder.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${filtered.size} stickers", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            IconButton(onClick = { onSendFolder(selectedFolder) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.Send, tr("Enviar carpeta", "Send folder"), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(19.dp))
                            }
                            IconButton(onClick = { onExportFolderStks(selectedFolder) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.IosShare, tr("Exportar .stks", "Export .stks"), modifier = Modifier.size(19.dp))
                            }
                            IconButton(onClick = { sheetFolder = selectedFolder }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.MoreHoriz, null, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            } else {
                // Barra de búsqueda pill + botón + estilo Pinterest
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)),
                        modifier = Modifier.weight(1f).height(42.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            androidx.compose.foundation.text.BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                                modifier = Modifier.weight(1f),
                                decorationBox = { inner ->
                                    if (searchQuery.isEmpty()) {
                                        Text(
                                            tr("Buscar en tu biblioteca...", "Search your library..."),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                                        )
                                    }
                                    inner()
                                }
                            )
                            if (searchQuery.isNotEmpty()) {
                                Icon(
                                    Icons.Rounded.Close,
                                    null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp).clip(CircleShape).clickable { searchQuery = "" }
                                )
                            }
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.42f)),
                        modifier = Modifier.size(42.dp).clip(CircleShape).clickable { showNewFolderDialog = true }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Add, tr("Nueva carpeta", "New folder"), modifier = Modifier.size(22.dp))
                        }
                    }
                }

                // Fila de filtros rápidos + densidad + importar (estilo Pinterest)
                val filterChips = listOf(
                    0 to tr("Todos", "All"),
                    1 to tr("Con audio", "With audio"),
                    2 to tr("Animados", "Animated")
                )
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (libSegment == 0) {
                        item {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(34.dp).clip(CircleShape).clickable { cycleViewMode() }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = when (viewMode) {
                                            0 -> Icons.Rounded.Apps
                                            1 -> Icons.Rounded.GridView
                                            else -> Icons.Rounded.ViewAgenda
                                        },
                                        contentDescription = tr("Cambiar vista", "Switch view"),
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                        filterChips.forEach { (idx, lbl) ->
                            item {
                                val active = filterMode == idx
                                Surface(
                                    shape = CircleShape,
                                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.clip(CircleShape).clickable { filterMode = idx }
                                ) {
                                    Text(
                                        text = lbl,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                    }
                    item {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.clip(CircleShape).clickable { onImportStks() }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Rounded.FileOpen, null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(".stks", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    item {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.clip(CircleShape).clickable { onBatchImport() }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Rounded.Collections, null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(tr("Lote", "Batch"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            // Progreso de envío de pack
            if (sendingPackProgress != null) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StudioLottieBadge(R.raw.lottie_processing, MaterialTheme.colorScheme.primary, Modifier.size(22.dp))
                            Text(sendingPackProgress, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        }
                        TextButton(onClick = onCancelPackSend, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)) {
                            Text(tr("Cancelar", "Cancel"), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            // Contenido principal con transición suave entre Carpetas (Boards 3-en-1) y Stickers (Masonry)
            AnimatedContent(
                targetState = Triple(libSegment, selectedFolder?.id, viewMode),
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                modifier = Modifier.weight(1f),
                label = "pinterest_lib_content"
            ) { (seg, fldId, activeViewMode) ->
                val isCompact = activeViewMode == 0
                if (seg == 1 && fldId == null) {
                    val visibleFolders = remember(folders, searchQuery) {
                        val q = searchQuery.trim().lowercase()
                        if (q.isEmpty()) folders else folders.filter { it.name.lowercase().contains(q) }
                    }
                    if (visibleFolders.isEmpty()) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(24.dp)) {
                                StudioLottieBadge(R.raw.lottie_empty_gallery, MaterialTheme.colorScheme.primary, Modifier.size(110.dp))
                                Text(tr("Sin carpetas todavía", "No folders yet"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(tr("Organizá tus stickers en tableros visuales", "Organize your stickers into visual boards"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Button(shape = CircleShape, onClick = { showNewFolderDialog = true }) {
                                    Icon(Icons.Rounded.CreateNewFolder, null, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(tr("Crear carpeta", "Create folder"))
                                }
                            }
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 120.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            items(visibleFolders, key = { it.id }) { fld ->
                                val folderItems = remember(items, fld.id) { items.filter { it.folderId == fld.id } }
                                val audioCount = remember(folderItems) { folderItems.count { it.audioPath != null } }
                                val previewBmps = remember(folderItems) {
                                    folderItems.take(3).map { itm ->
                                        runCatching { BitmapFactory.decodeFile(itm.imagePath) }.getOrNull()
                                    }
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(20.dp))
                                        .clickable { selectedFolderId = fld.id }
                                ) {
                                    // Portada Collage 3-en-1 estilo Pinterest Board
                                    Surface(
                                        shape = RoundedCornerShape(20.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)),
                                        modifier = Modifier.fillMaxWidth().height(132.dp)
                                    ) {
                                        if (folderItems.isEmpty()) {
                                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.55f))) {
                                                Icon(Icons.Rounded.FolderOpen, null, tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f), modifier = Modifier.size(38.dp))
                                            }
                                        } else {
                                            Row(modifier = Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Box(
                                                    modifier = Modifier.weight(1.35f).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainerHighest),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    previewBmps.getOrNull(0)?.let { b ->
                                                        Image(b.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                                    }
                                                }
                                                Column(modifier = Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Box(
                                                        modifier = Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        previewBmps.getOrNull(1)?.let { b ->
                                                            Image(b.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                                        }
                                                    }
                                                    Box(
                                                        modifier = Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        previewBmps.getOrNull(2)?.let { b ->
                                                            Image(b.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 2.dp, top = 7.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(fld.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                if (audioCount > 0) "${folderItems.size} stickers · $audioCount ${tr("con audio", "audio")}" else "${folderItems.size} stickers",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1
                                            )
                                        }
                                        IconButton(onClick = { sheetFolder = fld }, modifier = Modifier.size(28.dp)) {
                                            Icon(Icons.Rounded.MoreHoriz, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (filtered.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(24.dp)) {
                            StudioLottieBadge(R.raw.lottie_empty_gallery, MaterialTheme.colorScheme.primary, Modifier.size(116.dp))
                            Text(
                                if (searchQuery.isNotBlank()) tr("Sin resultados", "No results") else tr("Tu galería está vacía", "Your gallery is empty"),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                tr("Creá tu primer sticker o importá un paquete .stks", "Create your first sticker or import a .stks pack"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else if (activeViewMode == 2) {
                    // MODO LISTA (tercera opción de vista, con envío rápido, selección múltiple y menú radial)
                    LazyColumn(
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 120.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        listItems(filtered, key = { it.id }) { item ->
                            val isSelected = item.id in selectedIds
                            val isRadialActive = radialTarget?.id == item.id
                            val bmp = remember(item.imagePath) { runCatching { BitmapFactory.decodeFile(item.imagePath) }.getOrNull() }
                            val folderName = remember(item.folderId, folders) {
                                item.folderId?.let { fid -> folders.firstOrNull { it.id == fid }?.name }
                            }
                            var rowTopLeftInRoot by remember { mutableStateOf(Offset.Zero) }
                            val rowScale by animateFloatAsState(
                                targetValue = if (isRadialActive || isSelected) 0.97f else 1f,
                                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                                label = "list_scale"
                            )
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer { scaleX = rowScale; scaleY = rowScale }
                                    .onGloballyPositioned { coords -> rowTopLeftInRoot = coords.positionInRoot() }
                                    .clip(RoundedCornerShape(18.dp))
                                    .clickable {
                                        if (selectedIds.isNotEmpty()) {
                                            selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                                        } else {
                                            viewerItem = item
                                        }
                                    }
                                    .pointerInput(item.id, selectedIds.isNotEmpty()) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { localOffset ->
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                val anchorInBox = rowTopLeftInRoot - rootTopLeft + localOffset
                                                radialTarget = item
                                                radialAnchor = anchorInBox
                                                radialPointer = anchorInBox
                                                radialHoveredIdx = -1
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                val nextPtr = radialPointer + dragAmount
                                                radialPointer = nextPtr
                                                val centers = computeRadialButtonCenters(radialAnchor, rootSize, radialActions.size, radialRadiusPx)
                                                val nextHover = findHoveredRadialIndex(nextPtr, centers, radialHitPx)
                                                if (nextHover != radialHoveredIdx && nextHover != -1) {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                }
                                                radialHoveredIdx = nextHover
                                            },
                                            onDragEnd = {
                                                val chosen = radialActions.getOrNull(radialHoveredIdx)
                                                val tgt = radialTarget
                                                radialTarget = null
                                                radialHoveredIdx = -1
                                                if (chosen != null && tgt != null) {
                                                    when (chosen.id) {
                                                        "send" -> onSendItem(tgt)
                                                        "folder" -> moveDialogItem = tgt
                                                        "select" -> selectedIds = selectedIds + tgt.id
                                                        "delete" -> onDeleteItem(tgt)
                                                    }
                                                }
                                            },
                                            onDragCancel = {
                                                radialTarget = null
                                                radialHoveredIdx = -1
                                            }
                                        )
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(58.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (bmp != null) {
                                            Image(
                                                bitmap = bmp.asImageBitmap(),
                                                contentDescription = item.title,
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.fillMaxSize().padding(4.dp)
                                            )
                                        }
                                        if (isSelected) {
                                            Surface(
                                                shape = CircleShape,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.align(Alignment.TopEnd).padding(3.dp).size(20.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(13.dp))
                                                }
                                            }
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            text = item.title.ifBlank { "Sticker" },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val tags = buildList {
                                            if (item.type == StickerType.SOUND_VIDEO) {
                                                add(if (item.durationSec > 0f) "0:%02d".format(item.durationSec.toInt().coerceAtLeast(1)) else "Animado")
                                            }
                                            if (item.audioPath != null) add(tr("Con audio", "Audio"))
                                            if (!folderName.isNullOrBlank()) add(folderName)
                                        }
                                        Text(
                                            text = if (tags.isEmpty()) tr("Estático", "Static") else tags.joinToString(" · "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(onClick = { onSendItem(item) }, modifier = Modifier.size(34.dp)) {
                                        Icon(Icons.Rounded.Send, tr("Enviar", "Send"), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { sheetItem = item }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Rounded.MoreHoriz, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                } else {
                    LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Fixed(if (isCompact) 3 else 2),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 120.dp),
                        verticalItemSpacing = 10.dp,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        staggeredItems(filtered, key = { it.id }) { item ->
                            val isSelected = item.id in selectedIds
                            val isRadialActive = radialTarget?.id == item.id
                            val bmp = remember(item.imagePath) { runCatching { BitmapFactory.decodeFile(item.imagePath) }.getOrNull() }
                            val cardScale by animateFloatAsState(
                                targetValue = when {
                                    isRadialActive -> 0.94f
                                    isSelected -> 0.95f
                                    else -> 1f
                                },
                                animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                                label = "pin_scale"
                            )
                            // Proporción sutil estilo Pinterest masonry
                            val ratio = remember(item.id, isCompact) {
                                if (isCompact) 1f else when (kotlin.math.abs(item.id.hashCode()) % 4) {
                                    0 -> 0.88f
                                    1 -> 1.04f
                                    2 -> 0.95f
                                    else -> 1.0f
                                }
                            }
                            var cardTopLeftInRoot by remember { mutableStateOf(Offset.Zero) }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .graphicsLayer {
                                        scaleX = cardScale
                                        scaleY = cardScale
                                    }
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(
                                        width = if (isSelected) 2.2.dp else 1.dp,
                                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f)
                                    ),
                                    shadowElevation = if (isRadialActive) 10.dp else 1.dp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(ratio)
                                        .onGloballyPositioned { coords ->
                                            cardTopLeftInRoot = coords.positionInRoot()
                                        }
                                        .clip(RoundedCornerShape(18.dp))
                                        .clickable {
                                            if (selectedIds.isNotEmpty()) {
                                                selectedIds = if (isSelected) selectedIds - item.id else selectedIds + item.id
                                            } else {
                                                viewerItem = item
                                            }
                                        }
                                        .pointerInput(item.id, selectedIds.isNotEmpty()) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = { localOffset ->
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    val anchorInBox = cardTopLeftInRoot - rootTopLeft + localOffset
                                                    radialTarget = item
                                                    radialAnchor = anchorInBox
                                                    radialPointer = anchorInBox
                                                    radialHoveredIdx = -1
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    val nextPtr = radialPointer + dragAmount
                                                    radialPointer = nextPtr
                                                    val centers = computeRadialButtonCenters(radialAnchor, rootSize, radialActions.size, radialRadiusPx)
                                                    val nextHover = findHoveredRadialIndex(nextPtr, centers, radialHitPx)
                                                    if (nextHover != radialHoveredIdx && nextHover != -1) {
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                    radialHoveredIdx = nextHover
                                                },
                                                onDragEnd = {
                                                    val chosen = radialActions.getOrNull(radialHoveredIdx)
                                                    val tgt = radialTarget
                                                    radialTarget = null
                                                    radialHoveredIdx = -1
                                                    if (chosen != null && tgt != null) {
                                                        when (chosen.id) {
                                                            "send" -> onSendItem(tgt)
                                                            "folder" -> moveDialogItem = tgt
                                                            "select" -> selectedIds = selectedIds + tgt.id
                                                            "delete" -> onDeleteItem(tgt)
                                                        }
                                                    }
                                                },
                                                onDragCancel = {
                                                    radialTarget = null
                                                    radialHoveredIdx = -1
                                                }
                                            )
                                        }
                                ) {
                                    Box(modifier = Modifier.fillMaxSize()) {
                                        if (bmp != null) {
                                            Image(
                                                bitmap = bmp.asImageBitmap(),
                                                contentDescription = item.title,
                                                contentScale = ContentScale.Fit,
                                                modifier = Modifier.fillMaxSize().padding(if (isCompact) 6.dp else 10.dp)
                                            )
                                        }
                                        // Badge discreto superior izquierdo (duración / audio) estilo Pinterest
                                        val hasAudio = item.audioPath != null
                                        val isAnim = item.type == StickerType.SOUND_VIDEO
                                        if (hasAudio || isAnim) {
                                            Surface(
                                                shape = CircleShape,
                                                color = Color.Black.copy(alpha = 0.56f),
                                                modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                                ) {
                                                    if (hasAudio) {
                                                        Icon(Icons.Rounded.VolumeUp, null, tint = Color.White, modifier = Modifier.size(11.dp))
                                                    }
                                                    if (isAnim) {
                                                        Text(
                                                            if (item.durationSec > 0f) "0:%02d".format(item.durationSec.toInt().coerceAtLeast(1)) else "GIF",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = Color.White
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        // Checkmark de selección múltiple
                                        if (isSelected) {
                                            Surface(
                                                shape = CircleShape,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp)
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(15.dp))
                                                }
                                            }
                                        }
                                    }
                                }

                                // Pie minimalista de tarjeta con botón ••• (como en Pinterest)
                                if (!isCompact) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 2.dp, top = 3.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = item.title.ifBlank { "Sticker" },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(onClick = { sheetItem = item }, modifier = Modifier.size(26.dp)) {
                                            Icon(Icons.Rounded.MoreHoriz, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Overlay Menú Radial Hold + Drag + Release estilo Pinterest
        PinterestRadialMenuOverlay(
            visible = radialTarget != null,
            anchor = radialAnchor,
            pointer = radialPointer,
            containerSize = rootSize,
            actions = radialActions,
            hoveredIndex = radialHoveredIdx
        )
    }

    // Bottom Sheet limpio de acciones rápidas al tocar ••• en un sticker
    sheetItem?.let { current ->
        ModalBottomSheet(
            onDismissRequest = { sheetItem = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(current.title.ifBlank { "Sticker" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 4.dp))
                listOf(
                    Triple(tr("Enviar a WhatsApp", "Send to WhatsApp"), Icons.Rounded.Send, { onSendItem(current) }),
                    Triple(tr("Mover a carpeta", "Move to folder"), Icons.Rounded.DriveFileMove, { moveDialogItem = current }),
                    Triple(tr("Seleccionar varios", "Select multiple"), Icons.Rounded.Checklist, { selectedIds = selectedIds + current.id }),
                    Triple(tr("Eliminar sticker", "Delete sticker"), Icons.Rounded.DeleteOutline, { onDeleteItem(current) })
                ).forEachIndexed { idx, (lbl, ic, act) ->
                    val isDel = idx == 3
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable {
                            sheetItem = null
                            act()
                        }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(ic, null, tint = if (isDel) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
                            Text(lbl, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = if (isDel) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    // Bottom Sheet de acciones rápidas para una carpeta
    sheetFolder?.let { fld ->
        ModalBottomSheet(
            onDismissRequest = { sheetFolder = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(fld.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 4.dp))
                listOf(
                    Triple(tr("Enviar carpeta a WhatsApp", "Send folder to WhatsApp"), Icons.Rounded.Send, { onSendFolder(fld) }),
                    Triple(tr("Exportar paquete .stks", "Export .stks pack"), Icons.Rounded.IosShare, { onExportFolderStks(fld) }),
                    Triple(tr("Eliminar carpeta", "Delete folder"), Icons.Rounded.DeleteOutline, {
                        onDeleteFolder(fld.id)
                        if (selectedFolderId == fld.id) selectedFolderId = null
                    })
                ).forEachIndexed { idx, (lbl, ic, act) ->
                    val isDel = idx == 2
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable {
                            sheetFolder = null
                            act()
                        }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(ic, null, tint = if (isDel) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(20.dp))
                            Text(lbl, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = if (isDel) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }

    // Diálogo nueva carpeta
    if (showNewFolderDialog) {
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text(tr("Nueva carpeta", "New folder")) },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    label = { Text(tr("Nombre", "Name")) },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(shape = CircleShape, onClick = {
                    if (newFolderName.isNotBlank()) {
                        onCreateFolder(newFolderName.trim())
                        newFolderName = ""
                        showNewFolderDialog = false
                    }
                }) { Text(tr("Crear", "Create")) }
            },
            dismissButton = { TextButton(onClick = { showNewFolderDialog = false }) { Text(tr("Cancelar", "Cancel")) } }
        )
    }

    // Diálogo mover 1 sticker a carpeta
    moveDialogItem?.let { target ->
        AlertDialog(
            onDismissRequest = { moveDialogItem = null },
            title = { Text(tr("Mover a carpeta", "Move to folder")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onMoveToFolder(target.id, null); moveDialogItem = null }
                    ) {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.FolderOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(tr("Sin carpeta", "No folder"))
                        }
                    }
                    folders.forEach { fld ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { onMoveToFolder(target.id, fld.id); moveDialogItem = null }
                        ) {
                            Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary)
                                Text(fld.name)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { moveDialogItem = null }) { Text(tr("Cerrar", "Close")) } }
        )
    }

    // Diálogo mover múltiples stickers a carpeta
    if (showBatchMoveDialog && selectedIds.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showBatchMoveDialog = false },
            title = { Text(tr("Mover ${selectedIds.size} stickers a...", "Move ${selectedIds.size} stickers to...")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable {
                            onMoveMultipleToFolder(selectedIds.toList(), null)
                            selectedIds = emptySet()
                            showBatchMoveDialog = false
                        }
                    ) {
                        Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.FolderOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(tr("Sin carpeta", "No folder"))
                        }
                    }
                    folders.forEach { fld ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable {
                                onMoveMultipleToFolder(selectedIds.toList(), fld.id)
                                selectedIds = emptySet()
                                showBatchMoveDialog = false
                            }
                        ) {
                            Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(Icons.Rounded.Folder, null, tint = MaterialTheme.colorScheme.primary)
                                Text(fld.name)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showBatchMoveDialog = false }) { Text(tr("Cancelar", "Cancel")) } }
        )
    }

    // VISOR PRO ESTILO WHATSAPP CON SINCRONIZACIÓN REAL DE ANIMACIÓN + AUDIO (Frame 0 + 0ms lockstep)
    viewerItem?.let { current ->
        val bmp = remember(current.imagePath) { runCatching { BitmapFactory.decodeFile(current.imagePath) }.getOrNull() }
        val isAnimatedFile = remember(current.imagePath, current.type) {
            current.type == StickerType.SOUND_VIDEO || runCatching {
                val bytes = java.io.File(current.imagePath).inputStream().use { inp -> ByteArray(64).also { inp.read(it) } }
                String(bytes, Charsets.ISO_8859_1).contains("ANIM")
            }.getOrDefault(false)
        }
        val hasAudio = current.audioPath != null && java.io.File(current.audioPath).exists()
        var playing by remember(current.id) { mutableStateOf(false) }
        var mpRef by remember(current.id) { mutableStateOf<android.media.MediaPlayer?>(null) }
        var animDrawableRef by remember(current.id) { mutableStateOf<android.graphics.drawable.AnimatedImageDrawable?>(null) }
        var editPack by remember(current.id) { mutableStateOf("WAudioSticker") }
        var editAuthor by remember(current.id) { mutableStateOf("WAudioSticker") }
        var editEmojis by remember(current.id) { mutableStateOf("") }
        var showMetaFields by remember(current.id) { mutableStateOf(false) }

        fun stopSyncedPlayback() {
            runCatching { mpRef?.stop(); mpRef?.release() }
            mpRef = null
            playing = false
        }

        fun startSyncedPlayback() {
            if (!hasAudio) return
            stopSyncedPlayback()
            runCatching {
                val mp = android.media.MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    setDataSource(current.audioPath)
                    setOnPreparedListener { readyMp ->
                        // Reinicia la animación desde el frame 0 en el MISMO instante que arranca el audio (0ms sync)
                        runCatching {
                            animDrawableRef?.stop()
                            animDrawableRef?.start()
                        }
                        readyMp.start()
                        playing = true
                    }
                    setOnCompletionListener { playing = false }
                    prepareAsync()
                }
                mpRef = mp
            }
        }

        DisposableEffect(current.id) {
            onDispose { stopSyncedPlayback() }
        }

        androidx.compose.ui.window.Dialog(
            onDismissRequest = { stopSyncedPlayback(); viewerItem = null },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = RoundedCornerShape(30.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                shadowElevation = 24.dp,
                modifier = Modifier.fillMaxWidth(0.92f).padding(vertical = 12.dp)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp).verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Header minimalista
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                                Text(
                                    tr(current.type.labelEs, current.type.labelEn),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                )
                            }
                            if (hasAudio) {
                                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                    Row(modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Icon(Icons.Rounded.VolumeUp, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                                        Text("Sync", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.size(34.dp).clip(CircleShape).clickable { stopSyncedPlayback(); viewerItem = null }
                        ) { Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Close, null, Modifier.size(18.dp)) } }
                    }

                    // Escenario tipo Chat de WhatsApp (muestra exactamente cómo se ve y suena en WhatsApp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .background(Color(0xFF0B141A))
                            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(24.dp))
                            .clickable(enabled = hasAudio) { if (playing) stopSyncedPlayback() else startSyncedPlayback() }
                            .padding(18.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Burbuja transparente con el sticker centrado exactamente como en WhatsApp (180x180dp)
                            Box(
                                modifier = Modifier.size(196.dp).align(Alignment.CenterHorizontally),
                                contentAlignment = Alignment.Center
                            ) {
                                if (isAnimatedFile && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                                    var decodedViewerDrawable by remember(current.imagePath) { mutableStateOf<android.graphics.drawable.Drawable?>(null) }
                                    LaunchedEffect(current.imagePath) {
                                        decodedViewerDrawable = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                            runCatching {
                                                val srcDec = android.graphics.ImageDecoder.createSource(java.io.File(current.imagePath))
                                                android.graphics.ImageDecoder.decodeDrawable(srcDec) { decoder, _, _ ->
                                                    decoder.setTargetSize(360, 360)
                                                }
                                            }.getOrNull()
                                        }
                                    }
                                    if (decodedViewerDrawable != null) {
                                        androidx.compose.ui.viewinterop.AndroidView(
                                            factory = { ctx ->
                                                android.widget.ImageView(ctx).apply {
                                                    layoutParams = android.view.ViewGroup.LayoutParams(
                                                        android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                                                        android.view.ViewGroup.LayoutParams.MATCH_PARENT
                                                    )
                                                    scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                                                    setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                                                }
                                            },
                                            update = { iv ->
                                                val dr = decodedViewerDrawable
                                                if (iv.drawable !== dr && dr != null) {
                                                    iv.setImageDrawable(dr)
                                                    if (dr is android.graphics.drawable.AnimatedImageDrawable) {
                                                        dr.repeatCount = android.graphics.drawable.AnimatedImageDrawable.REPEAT_INFINITE
                                                        dr.start()
                                                        animDrawableRef = dr
                                                    }
                                                }
                                            },
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else if (bmp != null) {
                                        Image(bitmap = bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                                    }
                                } else if (bmp != null) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                            // Píldora inferior de hora + audio estilo WhatsApp
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (hasAudio) {
                                    Surface(
                                        shape = CircleShape,
                                        color = if (playing) Color(0xFF00A884) else Color(0xFF1F2C34),
                                        modifier = Modifier.clip(CircleShape).clickable { if (playing) stopSyncedPlayback() else startSyncedPlayback() }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                if (playing) Icons.Rounded.Stop else Icons.Rounded.VolumeUp,
                                                null,
                                                tint = Color.White,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                if (playing) tr("Reproduciendo", "Playing") else tr("Escuchar sincronizado", "Play synced"),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = Color.White
                                            )
                                        }
                                    }
                                } else {
                                    Spacer(Modifier.width(1.dp))
                                }
                                Surface(shape = CircleShape, color = Color(0xFF1F2C34).copy(alpha = 0.85f)) {
                                    Text(
                                        "WA · ✓✓",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF53BDEB),
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (showMetaFields) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedTextField(value = editPack, onValueChange = { editPack = it }, label = { Text(tr("Paquete", "Pack")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = editAuthor, onValueChange = { editAuthor = it }, label = { Text(tr("Autor", "Author")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = editEmojis, onValueChange = { editEmojis = it }, label = { Text("Emojis") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            FilledTonalButton(shape = CircleShape, modifier = Modifier.fillMaxWidth(), onClick = {
                                onUpdateItemMetadata(current, editPack, editAuthor, editEmojis)
                                showMetaFields = false
                            }) { Text(tr("Guardar EXIF", "Save EXIF")) }
                        }
                    }

                    Button(
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        onClick = { stopSyncedPlayback(); onSendItem(current); viewerItem = null }
                    ) {
                        Icon(Icons.Rounded.Send, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Enviar a WhatsApp", "Send to WhatsApp"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f),
                            onClick = { stopSyncedPlayback(); moveDialogItem = current; viewerItem = null }
                        ) {
                            Icon(Icons.Rounded.DriveFileMove, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(tr("Carpeta", "Folder"), maxLines = 1, softWrap = false)
                        }
                        FilledTonalButton(
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f),
                            onClick = { showMetaFields = !showMetaFields }
                        ) {
                            Icon(Icons.Rounded.Edit, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("EXIF", maxLines = 1, softWrap = false)
                        }
                        FilledTonalIconButton(
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            ),
                            onClick = { stopSyncedPlayback(); onDeleteItem(current); viewerItem = null }
                        ) {
                            Icon(Icons.Rounded.Delete, null, Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun WhatsAppScreen(
    engineStatus: EngineStatus,
    botProcessState: com.stiksound.studio.engine.StickerProcessUiState,
    onDismissBotProcess: () -> Unit,
    targetJid: String,
    sendToSelfChat: Boolean,
    onTargetJidChange: (String) -> Unit,
    onToggleSelfChat: (Boolean) -> Unit,
    onStartServer: () -> Unit,
    onStopServer: () -> Unit,
    onResetSignal: () -> Unit,
    onToggleBotMode: (Boolean) -> Unit,
    onRefreshStatus: () -> Unit,
    onRequestPairing: (String) -> Unit,
    onUnlinkNumber: () -> Unit
) {
    var phoneInput by remember { mutableStateOf("") }
    var showUnlinkConfirmation by remember { mutableStateOf(false) }
    var showBotCommands by remember { mutableStateOf(false) }
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Hero Card de Conexión Minimalista
        item {
            Surface(
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            engineStatus.connected -> Color(0xFF30D158).copy(alpha = 0.18f)
                                            engineStatus.running -> Color(0xFFFF9F0A).copy(alpha = 0.18f)
                                            else -> MaterialTheme.colorScheme.surfaceContainerHigh
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier.size(14.dp).clip(CircleShape).background(
                                        when {
                                            engineStatus.connected -> Color(0xFF30D158)
                                            engineStatus.running -> Color(0xFFFF9F0A)
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                )
                            }
                            Column {
                                Text(
                                    when {
                                        engineStatus.connected -> tr("WhatsApp Conectado", "WhatsApp Connected")
                                        engineStatus.running -> tr("Motor Activo", "Engine Running")
                                        else -> tr("Motor Detenido", "Engine Stopped")
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    engineStatus.label.ifBlank { tr("Servidor local autónomo", "Autonomous local engine") },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        com.stiksound.studio.ui.theme.StudioTipBox(tooltip = tr("Actualizar estado", "Refresh status")) {
                            IconButton(onClick = onRefreshStatus, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.Refresh, null, Modifier.size(20.dp))
                            }
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            shape = CircleShape,
                            modifier = Modifier.weight(1f).height(44.dp),
                            onClick = if (engineStatus.running) onStopServer else onStartServer,
                            colors = if (engineStatus.running) ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            ) else ButtonDefaults.buttonColors()
                        ) {
                            Text(if (engineStatus.running) tr("Detener", "Stop") else tr("Iniciar motor", "Start engine"))
                        }
                        if (engineStatus.connected) {
                            FilledTonalButton(
                                shape = CircleShape,
                                modifier = Modifier.height(44.dp),
                                onClick = onResetSignal
                            ) {
                                Icon(Icons.Rounded.SyncLock, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Signal")
                            }
                        }
                    }

                    if (engineStatus.linked) {
                        OutlinedButton(
                            onClick = { showUnlinkConfirmation = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = CircleShape,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                        ) {
                            Text(tr("Desvincular número", "Unlink number"))
                        }
                    }

                    if (!engineStatus.connected && engineStatus.running) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = phoneInput,
                                onValueChange = { phoneInput = it },
                                placeholder = { Text("5493865...") },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.weight(1f)
                            )
                            Button(shape = CircleShape, modifier = Modifier.height(52.dp), onClick = { if (phoneInput.isNotBlank()) onRequestPairing(phoneInput.trim()) }) {
                                Text(tr("Código", "Pair"))
                            }
                        }
                    }

                    if (!engineStatus.pairingCode.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable {
                                clipboard.setText(androidx.compose.ui.text.AnnotatedString(engineStatus.pairingCode))
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(tr("Código de vinculación", "Pairing code"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                    Text(engineStatus.pairingCode, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                }
                                Icon(Icons.Rounded.ContentCopy, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }
                    }
                }
            }
        }

        // Bento Row: Destino Mi Chat + Modo Bot Público
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, if (sendToSelfChat) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(tr("Mi Chat", "Self Chat"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Switch(checked = sendToSelfChat, onCheckedChange = onToggleSelfChat)
                        }
                        Text(tr("Envío directo a vos", "Send directly to self"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, if (engineStatus.botModeEnabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Bot", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Switch(checked = engineStatus.botModeEnabled, onCheckedChange = onToggleBotMode)
                        }
                        Text("${engineStatus.botHandledCount} ${tr("creados", "created")}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        if (!sendToSelfChat) {
            item {
                OutlinedTextField(
                    value = targetJid,
                    onValueChange = onTargetJidChange,
                    label = { Text(tr("Número destino (ej. 549...)", "Target number")) },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Barra de procesos exclusiva del Bot (solo visible en pestaña WhatsApp)
        if (botProcessState.visible) {
            item {
                StickerProcessStatusCard(
                    state = botProcessState,
                    onDismiss = onDismissBotProcess,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Matriz limpia de comandos del Bot
        item {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { showBotCommands = !showBotCommands }
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(tr("Comandos del bot", "Bot commands"), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text("!s  ·  !sp  ·  !sa  ·  !mudo", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(if (showBotCommands) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val cmds = listOf(
                        "!s" to tr("Foto o video c/audio", "Photo or sound video"),
                        "!sp" to tr("Video en partes 10s", "Video in 10s parts"),
                        "!sa" to tr("Imagen + audio", "Image + audio"),
                        "!mudo" to tr("Video sin audio", "Muted video"),
                        "!sc" to tr("Sticker circular", "Circle sticker"),
                        "!ayuda" to tr("Lista de comandos", "Command list")
                    )
                    AnimatedVisibility(
                        visible = showBotCommands,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            cmds.chunked(2).forEach { pair ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    pair.forEach { (cmd, desc) ->
                                        Surface(
                                            shape = RoundedCornerShape(16.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                                Text(cmd, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                                Text(desc, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (showUnlinkConfirmation) {
        AlertDialog(
            onDismissRequest = { showUnlinkConfirmation = false },
            title = { Text(tr("¿Desvincular este número?", "Unlink this number?")) },
            text = {
                Text(tr(
                    "Se cerrará la sesión de WhatsApp en esta app y se borrará la vinculación guardada. Para volver a usar el bot tendrás que vincular el número otra vez.",
                    "This will log WhatsApp out of this app and remove the saved link. To use the bot again, you will need to link the number again."
                ))
            },
            confirmButton = {
                TextButton(onClick = {
                    showUnlinkConfirmation = false
                    onUnlinkNumber()
                }) { Text(tr("Desvincular", "Unlink"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showUnlinkConfirmation = false }) { Text(tr("Cancelar", "Cancel")) }
            }
        )
    }
}

@Composable
fun SettingsScreen(
    themeSettings: ThemeSettings,
    onSelectTheme: (AppThemeMode) -> Unit,
    onSelectAccent: (com.stiksound.studio.ui.theme.AccentPreset) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onToggleFloatingNav: (Boolean) -> Unit,
    onSelectNavLabelMode: (com.stiksound.studio.ui.theme.FloatingBarLabelMode) -> Unit,
    onSelectTabTransition: (com.stiksound.studio.ui.theme.TabTransitionStyle) -> Unit,
    onChangeNavAlpha: (Float) -> Unit,
    onChangeNavWidth: (Float) -> Unit,
    onChangeNavHeight: (Float) -> Unit,
    onUpdateMetadata: (StickerMetadata) -> Unit,
    onToggleExpressive: (Boolean) -> Unit,
    onToggleDynamicColor: (Boolean) -> Unit,
    onToggleMotorV2App: (Boolean) -> Unit,
    onToggleMotorV2Bot: (Boolean) -> Unit,
    logsText: String,
    onRefreshLogs: () -> Unit,
    onClearLogs: () -> Unit
) {
    var packName by remember(themeSettings.metadata.packName) { mutableStateOf(themeSettings.metadata.packName) }
    var author by remember(themeSettings.metadata.author) { mutableStateOf(themeSettings.metadata.author) }
    var emojis by remember(themeSettings.metadata.emojis) { mutableStateOf(themeSettings.metadata.emojis) }
    var showLogs by remember { mutableStateOf(false) }
    var showTransitionDialog by remember { mutableStateOf(false) }
    var showNavDetails by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Grupo Idioma (primero arriba de todo)
        item {
            Text(tr("IDIOMA", "LANGUAGE"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, bottom = 6.dp))
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AppLanguage.entries.forEach { lang ->
                        val active = themeSettings.language == lang
                        Surface(
                            shape = CircleShape,
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                            modifier = Modifier.weight(1f).clip(CircleShape).clickable { onSelectLanguage(lang) }
                        ) {
                            Box(modifier = Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    lang.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Grupo Apariencia Minimalista
        item {
            Text(tr("APARIENCIA", "APPEARANCE"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, bottom = 6.dp))
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AppThemeMode.entries.forEach { m ->
                            val active = themeSettings.mode == m
                            Surface(
                                shape = CircleShape,
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.weight(1f).clip(CircleShape).clickable { onSelectTheme(m) }
                            ) {
                                Box(modifier = Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                    Text(
                                        when (m) {
                                            AppThemeMode.SYSTEM -> "Auto"
                                            AppThemeMode.LIGHT -> tr("Claro", "Light")
                                            AppThemeMode.DARK -> tr("Oscuro", "Dark")
                                            AppThemeMode.AMOLED -> "AMOLED"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        com.stiksound.studio.ui.theme.AccentPreset.entries.forEach { preset ->
                            val selected = !themeSettings.dynamicColor && themeSettings.accent == preset
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color(preset.colorHex))
                                    .border(if (selected) 2.5.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    .clickable { onSelectAccent(preset) }
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("Colores del sistema (Material You)", "System colors (Material You)"), style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = themeSettings.dynamicColor, onCheckedChange = onToggleDynamicColor)
                    }
                }
            }
        }

        // Grupo Barra Cupertino
        item {
            Text(tr("BARRA DE NAVEGACIÓN", "NAVIGATION BAR"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, bottom = 6.dp))
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(tr("Barra flotante", "Floating bar"), style = MaterialTheme.typography.bodyMedium)
                        Switch(checked = themeSettings.floatingNavBar, onCheckedChange = onToggleFloatingNav)
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { showTransitionDialog = true }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.primary)
                                Text(tr("Animación", "Animation"), style = MaterialTheme.typography.bodyMedium, maxLines = 1, softWrap = false)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    tr(themeSettings.tabTransition.labelEs, themeSettings.tabTransition.labelEn),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                Icon(Icons.Rounded.ChevronRight, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    if (themeSettings.floatingNavBar) {
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { showNavDetails = !showNavDetails }.padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(tr("Personalizar barra", "Customize bar"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                Text(tr("Etiquetas, tamaño y opacidad", "Labels, size and opacity"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(if (showNavDetails) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        AnimatedVisibility(
                            visible = showNavDetails,
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            com.stiksound.studio.ui.theme.FloatingBarLabelMode.entries.forEach { lm ->
                                val active = themeSettings.navLabelMode == lm
                                Surface(
                                    shape = CircleShape,
                                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.weight(1f).clip(CircleShape).clickable { onSelectNavLabelMode(lm) }
                                ) {
                                    Box(modifier = Modifier.padding(vertical = 7.dp), contentAlignment = Alignment.Center) {
                                        Text(tr(lm.labelEs, lm.labelEn), style = MaterialTheme.typography.labelSmall, color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${tr("Ancho", "Width")}: ${(themeSettings.navBarWidthFraction * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            com.stiksound.studio.ui.theme.StudioTipBox(tooltip = tr("Restaurar ancho", "Reset width")) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.size(28.dp).clip(CircleShape).clickable { onChangeNavWidth(0.86f) }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.RestartAlt, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        Slider(value = themeSettings.navBarWidthFraction, onValueChange = onChangeNavWidth, valueRange = 0.68f..0.96f)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${tr("Altura", "Height")}: ${themeSettings.navBarHeightDp.toInt()} dp", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            com.stiksound.studio.ui.theme.StudioTipBox(tooltip = tr("Restaurar altura", "Reset height")) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.size(28.dp).clip(CircleShape).clickable { onChangeNavHeight(56f) }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.RestartAlt, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        Slider(value = themeSettings.navBarHeightDp, onValueChange = onChangeNavHeight, valueRange = 48f..74f)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("${tr("Opacidad", "Opacity")}: ${(themeSettings.navBarAlpha * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            com.stiksound.studio.ui.theme.StudioTipBox(tooltip = tr("Restaurar opacidad", "Reset opacity")) {
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.size(28.dp).clip(CircleShape).clickable { onChangeNavAlpha(0.94f) }
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Rounded.RestartAlt, null, Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        Slider(value = themeSettings.navBarAlpha, onValueChange = onChangeNavAlpha, valueRange = 0.60f..1.0f)
                            }
                        }
                    }
                }
            }
        }

        // Grupo Metadatos EXIF & Idioma
        item {
            Text(tr("METADATOS EXIF", "EXIF METADATA"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, bottom = 6.dp))
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = packName, onValueChange = { packName = it }, label = { Text(tr("Paquete", "Pack")) }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = author, onValueChange = { author = it }, label = { Text(tr("Autor", "Author")) }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = emojis, onValueChange = { emojis = it }, label = { Text(tr("Emojis (opcional)", "Emojis (optional)")) }, singleLine = true, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth())
                    Button(shape = CircleShape, modifier = Modifier.fillMaxWidth(), onClick = { onUpdateMetadata(StickerMetadata(packName, author, emojis)) }) {
                        Text(tr("Guardar metadatos", "Save metadata"))
                    }

                }
            }
        }

        // Motor de Stickers v2 (Simple-Sticker completo: apaga Motor v1 y activa Simple-Sticker)
        item {
            Text(tr("MOTOR DE STICKERS", "STICKER ENGINE"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, bottom = 6.dp))
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(tr("Motor v2 en Mi Chat", "Motor v2 in My Chat"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(tr("Apaga Motor v1 y usa Simple-Sticker completo (reglas y límites originales)", "Disables Motor v1 and runs full Simple-Sticker engine"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = themeSettings.useMotorV2App, onCheckedChange = onToggleMotorV2App)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(tr("Motor v2 en el Bot", "Motor v2 in Bot"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(tr("Reinicia el Bot usando únicamente Simple-Sticker (!s / !sp)", "Restarts Bot using only Simple-Sticker (!s / !sp)"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = themeSettings.useMotorV2Bot, onCheckedChange = onToggleMotorV2Bot)
                    }
                }
            }
        }

        // Diagnóstico colapsable
        item {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { showLogs = !showLogs; if (showLogs) onRefreshLogs() }.padding(horizontal = 4.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(tr("Registros del motor (v14.5)", "Engine logs (v14.5)"), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Icon(if (showLogs) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
                    }
                    AnimatedVisibility(visible = showLogs, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val clipMgr = androidx.compose.ui.platform.LocalClipboardManager.current
                        var copiedLogs by remember { mutableStateOf(false) }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            FilledTonalButton(
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                onClick = { copiedLogs = false; onRefreshLogs() }
                            ) {
                                Icon(Icons.Rounded.Refresh, null, Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(tr("Actualizar", "Refresh"), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                            FilledTonalButton(
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                onClick = {
                                    clipMgr.setText(androidx.compose.ui.text.AnnotatedString(logsText.ifBlank { "Sin registros." }))
                                    copiedLogs = true
                                }
                            ) {
                                Icon(if (copiedLogs) Icons.Rounded.Check else Icons.Rounded.ContentCopy, null, Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (copiedLogs) tr("Copiado", "Copied") else tr("Copiar", "Copy"), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                            TextButton(onClick = { copiedLogs = false; onClearLogs() }) {
                                Text(tr("Limpiar", "Clear"), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color(0xFF0A0C10),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 100.dp, max = 260.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .verticalScroll(rememberScrollState())
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = logsText.ifBlank { tr("Sin registros.", "No logs.") },
                                    color = Color(0xFFD6E2F0),
                                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                    style = MaterialTheme.typography.labelSmall,
                                    lineHeight = androidx.compose.ui.unit.TextUnit(16f, androidx.compose.ui.unit.TextUnitType.Sp)
                                )
                            }
                        }
                        }
                    }
                }
            }
        }
    }

    if (showTransitionDialog) {
        AlertDialog(
            onDismissRequest = { showTransitionDialog = false },
            title = { Text(tr("Animación de pestañas", "Tab animation")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.stiksound.studio.ui.theme.TabTransitionStyle.entries.forEach { st ->
                        val active = themeSettings.tabTransition == st
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = if (active) BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary) else null,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable {
                                onSelectTabTransition(st)
                                showTransitionDialog = false
                            }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        tr(st.labelEs, st.labelEn),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        tr(st.descEs, st.descEn),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (active) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (active) {
                                    Icon(Icons.Rounded.CheckCircle, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showTransitionDialog = false }) { Text(tr("Cerrar", "Close")) } }
        )
    }
}
