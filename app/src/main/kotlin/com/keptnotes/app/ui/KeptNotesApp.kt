package com.keptnotes.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Label
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.keptnotes.app.data.remote.NoteImageCache
import com.keptnotes.app.domain.model.KeptColorPalette
import com.keptnotes.app.domain.model.KeptNote
import com.keptnotes.app.ui.theme.KeptNotesTheme
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeptNotesApp(viewModel: NotesViewModel) {
    val state by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.statusBanner) {
        val msg = state.statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    KeptNotesTheme(themeMode = state.preferences.themeMode) {
        when (val dest = state.destination) {
            is AppDestination.Editor -> {
                NoteEditorScreen(
                    viewModel = viewModel,
                    localId = dest.localId,
                    initialChecklist = dest.initialChecklist,
                    prefillTitle = dest.prefillTitle,
                    prefillBody = dest.prefillBody,
                    onClose = { viewModel.navigateBackToList() },
                )
            }
            AppDestination.Settings -> {
                SettingsScreen(
                    state = state,
                    onBack = { viewModel.navigateBackToList() },
                    onSignIn = { lan, ts, user, pass, totp ->
                        viewModel.signInToNas(lan, ts, user, pass, totp)
                    },
                    onSignOut = { viewModel.signOut() },
                    onSyncNow = { viewModel.syncNow(silent = false) },
                    onAutoSyncChanged = { viewModel.setAutoSync(it) },
                    onThemeModeChanged = { viewModel.setThemeMode(it) },
                )
            }
            AppDestination.List -> {
                NotesListHome(
                    state = state,
                    snackbarHostState = snackbarHostState,
                    viewModel = viewModel,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotesListHome(
    state: NotesUiState,
    snackbarHostState: SnackbarHostState,
    viewModel: NotesViewModel,
) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(modifier = Modifier.width(290.dp)) {
                Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp)) {
                    Text(
                        text = "Kept Notes",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(4.dp))
                    val routeLabel = when {
                        !state.preferences.isSignedIn -> "Local device only"
                        state.preferences.activeRoute.isNotBlank() ->
                            "Synology NAS • ${state.preferences.activeRoute}"
                        else -> "Synology NAS • Offline"
                    }
                    Text(
                        text = routeLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))

                NavigationDrawerItem(
                    label = { Text("Notes") },
                    selected = state.section == NotesSection.NOTES && state.selectedLabel == null,
                    onClick = {
                        viewModel.selectSection(NotesSection.NOTES, null)
                        scope.launch { drawerState.close() }
                    },
                    icon = { Icon(Icons.Outlined.Lightbulb, contentDescription = null) },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
                )
                NavigationDrawerItem(
                    label = { Text("Archive") },
                    selected = state.section == NotesSection.ARCHIVE,
                    onClick = {
                        viewModel.selectSection(NotesSection.ARCHIVE, null)
                        scope.launch { drawerState.close() }
                    },
                    icon = { Icon(Icons.Outlined.Archive, contentDescription = null) },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
                )
                NavigationDrawerItem(
                    label = { Text("Trash") },
                    selected = state.section == NotesSection.TRASH,
                    onClick = {
                        viewModel.selectSection(NotesSection.TRASH, null)
                        scope.launch { drawerState.close() }
                    },
                    icon = { Icon(Icons.Outlined.Delete, contentDescription = null) },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
                )

                if (state.allLabels.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider()
                    Text(
                        text = "LABELS",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                    )
                    state.allLabels.forEach { label ->
                        NavigationDrawerItem(
                            label = { Text(label) },
                            selected = state.selectedLabel == label,
                            onClick = {
                                viewModel.selectSection(NotesSection.NOTES, label)
                                scope.launch { drawerState.close() }
                            },
                            icon = { Icon(Icons.Outlined.Label, contentDescription = null) },
                            modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding),
                        )
                    }
                }

                Spacer(Modifier.weight(1f))
                HorizontalDivider()
                NavigationDrawerItem(
                    label = { Text("Synology NAS & Settings") },
                    selected = false,
                    onClick = {
                        scope.launch { drawerState.close() }
                        viewModel.openSettings()
                    },
                    icon = { Icon(Icons.Outlined.Settings, contentDescription = null) },
                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 12.dp),
                )
            }
        },
    ) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                SearchTopBar(
                    state = state,
                    onMenuClick = { scope.launch { drawerState.open() } },
                    onQueryChange = { viewModel.setSearchQuery(it) },
                    onToggleGrid = { viewModel.toggleGridView() },
                    onSyncClick = {
                        if (state.preferences.isSignedIn) viewModel.syncNow(silent = false)
                        else viewModel.openSettings()
                    },
                )
            },
            floatingActionButton = {
                if (state.section != NotesSection.TRASH) {
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SmallFloatingActionButton(
                            onClick = { viewModel.openNewNote(isChecklist = true) },
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ) {
                            Icon(Icons.Outlined.CheckBox, contentDescription = "New checklist")
                        }
                        ExtendedFloatingActionButton(
                            onClick = { viewModel.openNewNote(isChecklist = false) },
                            icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                            text = { Text("New note") },
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            },
        ) { innerPadding ->
            PullToRefreshBox(
                isRefreshing = state.isSyncing,
                onRefresh = { viewModel.syncNow(silent = false) },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (state.notes.isEmpty()) {
                    EmptyNotesView(
                        section = state.section,
                        selectedLabel = state.selectedLabel,
                        isSignedIn = state.preferences.isSignedIn,
                        onOpenSettings = { viewModel.openSettings() },
                    )
                } else {
                    val pinned = state.notes.filter { it.pinned }
                    val others = state.notes.filter { !it.pinned }
                    val columns = if (state.preferences.isGridView) 2 else 1

                    LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Fixed(columns),
                        contentPadding = PaddingValues(
                            start = 12.dp,
                            end = 12.dp,
                            top = 8.dp,
                            bottom = 112.dp,
                        ),
                        verticalItemSpacing = 10.dp,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        if (state.section == NotesSection.TRASH) {
                            item(span = StaggeredGridItemSpan.FullLine) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        "Notes in Trash",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    TextButton(onClick = { viewModel.emptyTrash() }) {
                                        Text("Empty Trash")
                                    }
                                }
                            }
                        }

                        if (pinned.isNotEmpty() && state.section == NotesSection.NOTES) {
                            item(span = StaggeredGridItemSpan.FullLine) {
                                SectionHeader("PINNED")
                            }
                            items(pinned, key = { it.localId }) { note ->
                                NoteCard(
                                    note = note,
                                    imageCache = viewModel.imageCache,
                                    onClick = { viewModel.openNote(note.localId) },
                                    onToggleChecklistItem = { itemId ->
                                        viewModel.toggleChecklistItem(note.localId, itemId)
                                    },
                                )
                            }
                            if (others.isNotEmpty()) {
                                item(span = StaggeredGridItemSpan.FullLine) {
                                    SectionHeader("OTHERS")
                                }
                            }
                        }

                        val displayOthers = if (state.section == NotesSection.NOTES) others else state.notes
                        items(displayOthers, key = { it.localId }) { note ->
                            NoteCard(
                                note = note,
                                imageCache = viewModel.imageCache,
                                onClick = { viewModel.openNote(note.localId) },
                                onToggleChecklistItem = { itemId ->
                                    viewModel.toggleChecklistItem(note.localId, itemId)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchTopBar(
    state: NotesUiState,
    onMenuClick: () -> Unit,
    onQueryChange: (String) -> Unit,
    onToggleGrid: () -> Unit,
    onSyncClick: () -> Unit,
) {
    val placeholder = when {
        state.selectedLabel != null -> "Search in #${state.selectedLabel}"
        state.section == NotesSection.ARCHIVE -> "Search archive"
        state.section == NotesSection.TRASH -> "Search trash"
        else -> "Search your notes"
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        shadowElevation = 2.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onMenuClick) {
                Icon(Icons.Outlined.Menu, contentDescription = "Menu")
            }

            Box(modifier = Modifier.weight(1f)) {
                if (state.searchQuery.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = state.searchQuery,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (state.searchQuery.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Outlined.Close, contentDescription = "Clear search")
                }
            }

            IconButton(onClick = onToggleGrid) {
                Icon(
                    imageVector = if (state.preferences.isGridView) Icons.Outlined.ViewAgenda else Icons.Outlined.GridView,
                    contentDescription = "Toggle layout",
                )
            }

            IconButton(onClick = onSyncClick) {
                val (icon, tint) = when {
                    state.isSyncing -> Icons.Outlined.Sync to MaterialTheme.colorScheme.primary
                    state.preferences.isSignedIn && state.preferences.lastSyncError.isBlank() ->
                        Icons.Outlined.CloudDone to Color(0xFF1E8E3E)
                    else -> Icons.Outlined.CloudOff to MaterialTheme.colorScheme.onSurfaceVariant
                }
                Icon(icon, contentDescription = "Sync status", tint = tint)
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 2.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoteCard(
    note: KeptNote,
    imageCache: NoteImageCache,
    onClick: () -> Unit,
    onToggleChecklistItem: (Long) -> Unit,
) {
    val customBg = KeptColorPalette.parseHexColor(note.bgColor)
    val cardBg = customBg ?: MaterialTheme.colorScheme.surface
    val textColor = when {
        customBg != null && KeptColorPalette.isDarkColor(note.bgColor) -> Color(0xFFE8EAED)
        customBg != null -> Color(0xFF202124)
        else -> MaterialTheme.colorScheme.onSurface
    }
    val secondaryText = textColor.copy(alpha = 0.72f)
    val borderColor = if (customBg != null) {
        textColor.copy(alpha = 0.12f)
    } else {
        MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = cardBg,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column {
            if (!note.locked && note.images.isNotEmpty()) {
                val previewImages = note.images.take(3)
                if (previewImages.size == 1) {
                    NotePhotoThumbnail(
                        image = previewImages.first(),
                        imageCache = imageCache,
                        maxDimension = 640,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                    )
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(110.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        previewImages.forEach { img ->
                            NotePhotoThumbnail(
                                image = img,
                                imageCache = imageCache,
                                maxDimension = 480,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(110.dp),
                            )
                        }
                    }
                }
            }
            Column(modifier = Modifier.padding(14.dp)) {
            if (note.title.isNotBlank() || note.pinned || note.locked || note.dirty) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = note.title.ifBlank { if (note.locked) "Locked note" else "" },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = textColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (note.dirty) {
                        Box(
                            modifier = Modifier
                                .padding(start = 6.dp)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                        )
                    }
                    if (note.locked) {
                        Icon(
                            Icons.Outlined.Lock,
                            contentDescription = "Locked",
                            tint = secondaryText,
                            modifier = Modifier
                                .padding(start = 4.dp)
                                .size(15.dp),
                        )
                    }
                    if (note.pinned) {
                        Icon(
                            Icons.Outlined.PushPin,
                            contentDescription = "Pinned",
                            tint = secondaryText,
                            modifier = Modifier
                                .padding(start = 4.dp)
                                .size(15.dp),
                        )
                    }
                }
                if (note.title.isNotBlank()) Spacer(Modifier.height(6.dp))
            }

            if (note.locked) {
                Text(
                    text = "Encrypted note — open in Kept Web UI to unlock",
                    style = MaterialTheme.typography.bodySmall,
                    color = secondaryText,
                )
            } else if (note.isChecklist && note.checkBoxes.isNotEmpty()) {
                val visibleItems = note.checkBoxes.take(7)
                visibleItems.forEach { item ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (item.indentLevel * 12).dp, top = 2.dp, bottom = 2.dp)
                            .clickable { onToggleChecklistItem(item.id) },
                    ) {
                        Icon(
                            imageVector = if (item.done) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                            contentDescription = null,
                            tint = secondaryText,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = item.data,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (item.done) secondaryText else textColor,
                            textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (note.checkBoxes.size > visibleItems.size) {
                    Text(
                        text = "+${note.checkBoxes.size - visibleItems.size} more items",
                        style = MaterialTheme.typography.labelSmall,
                        color = secondaryText,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            } else if (note.bodyText.isNotBlank()) {
                Text(
                    text = note.bodyText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = secondaryText,
                    maxLines = 8,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (note.labels.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    note.labels.take(4).forEach { label ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = textColor.copy(alpha = 0.09f),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = textColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun EmptyNotesView(
    section: NotesSection,
    selectedLabel: String?,
    isSignedIn: Boolean,
    onOpenSettings: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(32.dp),
        ) {
            Icon(
                imageVector = when (section) {
                    NotesSection.NOTES -> Icons.Outlined.Lightbulb
                    NotesSection.ARCHIVE -> Icons.Outlined.Archive
                    NotesSection.TRASH -> Icons.Outlined.Delete
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.size(64.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = when {
                    selectedLabel != null -> "No notes with label \"$selectedLabel\""
                    section == NotesSection.ARCHIVE -> "Your archived notes appear here"
                    section == NotesSection.TRASH -> "Trash is empty"
                    else -> "Notes you add appear here"
                },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!isSignedIn && section == NotesSection.NOTES) {
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onOpenSettings) {
                    Text("Connect Synology NAS")
                }
            }
        }
    }
}
