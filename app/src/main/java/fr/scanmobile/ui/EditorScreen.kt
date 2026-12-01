package fr.scanmobile.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.clip
import fr.scanmobile.data.PageFilter
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyGridState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(vm: MainViewModel, snackbar: SnackbarHostState) {
    val pages = vm.pages
    val haptic = LocalHapticFeedback.current
    val gridState = rememberLazyGridState()
    val reorderState = rememberReorderableLazyGridState(gridState) { from, to ->
        vm.movePage(from.index, to.index)
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
    val selecting = vm.selectionMode
    val selected = vm.selected

    Scaffold(
        topBar = {
            if (selecting) {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { vm.endSelection() }) {
                            Icon(Icons.Default.Close, contentDescription = "Fin de la sélection")
                        }
                    },
                    title = {
                        Text(
                            when (selected.size) {
                                0 -> "Touche les pages"
                                1 -> "1 page"
                                else -> "${selected.size} pages"
                            },
                        )
                    },
                    actions = {
                        TextButton(onClick = { vm.selectAll() }) {
                            Text(if (selected.size == pages.size && pages.isNotEmpty()) "Aucune" else "Toutes")
                        }
                    },
                )
            } else {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { vm.back() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Accueil")
                        }
                    },
                    title = { Text("${pages.size} page${if (pages.size > 1) "s" else ""}") },
                    actions = {
                        TextButton(onClick = { vm.startSelection() }, enabled = pages.isNotEmpty()) { Text("Sélectionner") }
                        Button(
                            onClick = { vm.goTo(Screen.Export) },
                            enabled = pages.isNotEmpty(),
                            modifier = Modifier.padding(end = 8.dp),
                        ) {
                            Text("Terminer")
                        }
                    },
                )
            }
        },
        bottomBar = {
            if (selecting) {
                Surface(tonalElevation = 3.dp) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                    ) {
                        val any = selected.isNotEmpty()
                        ToolButton(Icons.Default.Refresh, "Tourner\n←", mirror = true, enabled = any) { vm.rotateSelected(-90) }
                        ToolButton(Icons.Default.Refresh, "Tourner\n→", enabled = any) { vm.rotateSelected(90) }
                        FilterButton(
                            current = pages.filter { it.id in selected }.map { it.filter }.distinct().singleOrNull(),
                            enabled = any,
                        ) { vm.applyFilter(selected, it) }
                        ToolButton(Icons.Default.Delete, "Supprimer", enabled = any) { vm.deleteSelected() }
                    }
                }
            }
        },
        floatingActionButton = {
            if (!selecting) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SmallFloatingActionButton(onClick = { vm.pickImport() }) {
                        Text("Importer", modifier = Modifier.padding(horizontal = 14.dp), style = MaterialTheme.typography.labelLarge)
                    }
                    ExtendedFloatingActionButton(
                        onClick = { vm.scanNew() },
                        icon = { Icon(Icons.Default.Add, contentDescription = null) },
                        text = { Text("Ajouter des pages") },
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Text(
                if (selecting) {
                    "Touche les pages à modifier, puis choisis une action en bas"
                } else {
                    "Appui long puis glisser pour changer l'ordre · Touche une page pour la retoucher · " +
                        "« Sélectionner » pour en modifier plusieurs d'un coup"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            vm.editingItem?.let { editing ->
                Text(
                    "Modification de « ${editing.name} »",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                state = gridState,
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 140.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(pages, key = { _, p -> p.id }) { index, page ->
                    ReorderableItem(reorderState, key = page.id) { isDragging ->
                        val elevation by animateDpAsState(if (isDragging) 10.dp else 1.dp, label = "elevation")
                        val isSelected = page.id in selected
                        Card(
                            onClick = {
                                if (selecting) vm.toggleSelected(page.id) else vm.goTo(Screen.PageView(index))
                            },
                            elevation = CardDefaults.cardElevation(defaultElevation = elevation),
                            border = if (isSelected) BorderStroke(3.dp, MaterialTheme.colorScheme.primary) else null,
                            modifier = Modifier.longPressDraggableHandle(
                                onDragStarted = { haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                            ),
                        ) {
                            Box {
                                AsyncImage(
                                    model = vm.pageFile(page),
                                    contentDescription = "Page ${index + 1}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(0.707f)
                                        .background(Color.White),
                                )
                                Surface(
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = RoundedCornerShape(bottomEnd = 10.dp),
                                ) {
                                    Text(
                                        "${index + 1}",
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        style = MaterialTheme.typography.labelLarge,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                                if (selecting) {
                                    Box(
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.8f))
                                            .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (isSelected) {
                                            Icon(
                                                Icons.Default.Check,
                                                contentDescription = "Sélectionnée",
                                                tint = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.size(18.dp),
                                            )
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

/** Bouton « Filtre » avec le choix Original / Amélioré / Gris / Noir & blanc. */
@Composable
fun FilterButton(current: PageFilter?, enabled: Boolean = true, onSelect: (PageFilter) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        ToolButton(AppIcons.Contrast, "Filtre", enabled = enabled) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            PageFilter.entries.forEach { f ->
                DropdownMenuItem(
                    text = { Text(f.label) },
                    leadingIcon = {
                        if (f == current) Icon(Icons.Default.Check, contentDescription = null) else Spacer(Modifier.size(24.dp))
                    },
                    onClick = {
                        open = false
                        onSelect(f)
                    },
                )
            }
        }
    }
}

/** Une page en grand, avec les outils de retouche. On glisse à gauche/droite pour changer de page. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PageViewScreen(vm: MainViewModel, snackbar: SnackbarHostState, startIndex: Int) {
    val pages = vm.pages
    if (pages.isEmpty()) return
    val pagerState = rememberPagerState(initialPage = startIndex.coerceIn(0, pages.lastIndex)) { pages.size }
    val current = pages.getOrNull(pagerState.currentPage) ?: pages.last()

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { vm.back() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Toutes les pages")
                    }
                },
                title = { Text("Page ${pagerState.currentPage + 1} / ${pages.size}") },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    FilterButton(current.filter) { vm.applyFilter(setOf(current.id), it) }
                    ToolButton(Icons.Default.Refresh, "Tourner\n←", mirror = true) { vm.rotatePage(current.id, -90) }
                    ToolButton(Icons.Default.Refresh, "Tourner\n→") { vm.rotatePage(current.id, 90) }
                    ToolButton(AppIcons.Crop, "Rogner") { vm.goTo(Screen.Crop(current.id)) }
                    ToolButton(Icons.Default.Add, "Insérer\naprès") { vm.insertAfter(current.id) }
                    ToolButton(AppIcons.Camera, "Remplacer") { vm.replacePage(current.id) }
                    ToolButton(Icons.Default.Delete, "Supprimer") { vm.deletePage(current.id) }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        HorizontalPager(
            state = pagerState,
            key = { pages.getOrNull(it)?.id ?: it },
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            pageSpacing = 16.dp,
        ) { i ->
            val page = pages.getOrNull(i) ?: return@HorizontalPager
            AsyncImage(
                model = vm.pageFile(page),
                contentDescription = "Page ${i + 1}",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
            )
        }
    }
}

@Composable
fun ToolButton(icon: ImageVector, label: String, mirror: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, contentPadding = PaddingValues(horizontal = 2.dp, vertical = 4.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, contentDescription = null, modifier = if (mirror) Modifier.scale(scaleX = -1f, scaleY = 1f) else Modifier)
            Text(label, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
        }
    }
}
