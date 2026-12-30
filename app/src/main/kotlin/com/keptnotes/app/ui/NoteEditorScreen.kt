package com.keptnotes.app.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.FormatIndentDecrease
import androidx.compose.material.icons.automirrored.outlined.FormatIndentIncrease
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.keptnotes.app.domain.model.ChecklistItem
import com.keptnotes.app.domain.model.KeptColorPalette
import com.keptnotes.app.domain.model.NoteImage
import kotlinx.coroutines.launch

private data class EditorSnapshot(
    val title: String,
    val bodyText: String,
    val bgColor: String,
    val isChecklist: Boolean,
    val checkBoxes: List<ChecklistItem>,
    val images: List<NoteImage>,
    val labels: List<String>,
    val binder: String,
    val pinned: Boolean,
    val archived: Boolean,
    val trashed: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun NoteEditorScreen(
    viewModel: NotesViewModel,
    localId: String?,
    initialChecklist: Boolean,
    prefillTitle: String,
    prefillBody: String,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var loaded by remember(localId) { mutableStateOf(localId == null) }
    var initialSnapshot by remember(localId) { mutableStateOf<EditorSnapshot?>(null) }
    var title by remember(localId) { mutableStateOf(prefillTitle) }
    var bodyText by remember(localId) { mutableStateOf(prefillBody) }
    var bgColor by remember(localId) { mutableStateOf("") }
    var isChecklist by remember(localId) { mutableStateOf(initialChecklist) }
    val checkBoxes = remember(localId) { mutableStateListOf<ChecklistItem>() }
    val images = remember(localId) { mutableStateListOf<NoteImage>() }
    val labels = remember(localId) { mutableStateListOf<String>() }
    var binder by remember(localId) { mutableStateOf("") }
    var pinned by remember(localId) { mutableStateOf(false) }
    var archived by remember(localId) { mutableStateOf(false) }
    var trashed by remember(localId) { mutableStateOf(false) }
    var locked by remember(localId) { mutableStateOf(false) }

    var showColorSheet by remember { mutableStateOf(false) }
    var showLabelDialog by remember { mutableStateOf(false) }
    var newLabelInput by remember { mutableStateOf("") }
    var fullScreenPhoto by remember { mutableStateOf<NoteImage?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                for (uri in uris) {
                    val imported = viewModel.importPickedPhoto(uri)
                    if (imported != null) {
                        images.add(imported)
                    }
                }
            }
        }
    }

    LaunchedEffect(localId) {
        if (localId != null) {
            val existing = viewModel.loadNoteForEditor(localId)
            if (existing != null) {
                title = existing.title
                bodyText = existing.bodyText
                bgColor = existing.bgColor
                isChecklist = existing.isChecklist
                checkBoxes.clear()
                checkBoxes.addAll(existing.checkBoxes)
                images.clear()
                images.addAll(existing.images)
                labels.clear()
                labels.addAll(existing.labels)
                binder = existing.binder
                pinned = existing.pinned
                archived = existing.archived
                trashed = existing.trashed
                locked = existing.locked
                initialSnapshot = EditorSnapshot(
                    title = existing.title,
                    bodyText = existing.bodyText,
                    bgColor = existing.bgColor,
                    isChecklist = existing.isChecklist,
                    checkBoxes = existing.checkBoxes,
                    images = existing.images,
                    labels = existing.labels,
                    binder = existing.binder,
                    pinned = existing.pinned,
                    archived = existing.archived,
                    trashed = existing.trashed,
                )
            }
            loaded = true
        } else if (initialChecklist && checkBoxes.isEmpty()) {
            checkBoxes.add(ChecklistItem(id = System.currentTimeMillis(), data = "", done = false, indentLevel = 0))
        }
    }

    fun currentSnapshot(): EditorSnapshot = EditorSnapshot(
        title = title,
        bodyText = bodyText,
        bgColor = bgColor,
        isChecklist = isChecklist,
        checkBoxes = checkBoxes.toList(),
        images = images.toList(),
        labels = labels.toList(),
        binder = binder,
        pinned = pinned,
        archived = archived,
        trashed = trashed,
    )

    fun persistAndClose() {
        if (loaded && !locked) {
            val snap = currentSnapshot()
            // Only save & mark dirty if this is a new note OR something actually changed!
            val changed = localId == null || initialSnapshot == null || snap != initialSnapshot
            if (changed) {
                viewModel.saveNote(
                    localId = localId,
                    title = snap.title,
                    bodyText = snap.bodyText,
                    bgColor = snap.bgColor,
                    isChecklist = snap.isChecklist,
                    checkBoxes = snap.checkBoxes,
                    images = snap.images,
                    labels = snap.labels,
                    binder = snap.binder,
                    pinned = snap.pinned,
                    archived = snap.archived,
                    trashed = snap.trashed,
                )
            }
        }
        onClose()
    }

    BackHandler { persistAndClose() }

    val customBg = KeptColorPalette.parseHexColor(bgColor)
    val screenBg = customBg ?: MaterialTheme.colorScheme.background
    val textColor = when {
        customBg != null && KeptColorPalette.isDarkColor(bgColor) -> Color(0xFFE8EAED)
        customBg != null -> Color(0xFF202124)
        else -> MaterialTheme.colorScheme.onBackground
    }
    val secondaryText = textColor.copy(alpha = 0.65f)

    Scaffold(
        containerColor = screenBg,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = screenBg,
                    navigationIconContentColor = textColor,
                    actionIconContentColor = textColor,
                ),
                navigationIcon = {
                    IconButton(onClick = { persistAndClose() }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Save and back")
                    }
                },
                title = {},
                actions = {
                    if (!trashed && !locked) {
                        IconButton(onClick = { pinned = !pinned }) {
                            Icon(
                                imageVector = if (pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                                contentDescription = if (pinned) "Unpin" else "Pin",
                            )
                        }
                        IconButton(onClick = {
                            archived = !archived
                            if (archived) pinned = false
                            persistAndClose()
                        }) {
                            Icon(
                                imageVector = if (archived) Icons.Outlined.Unarchive else Icons.Outlined.Archive,
                                contentDescription = if (archived) "Unarchive" else "Archive",
                            )
                        }
                    }
                    if (trashed && localId != null) {
                        IconButton(onClick = {
                            viewModel.restoreFromTrash(localId)
                            onClose()
                        }) {
                            Icon(Icons.Outlined.RestoreFromTrash, contentDescription = "Restore")
                        }
                        IconButton(onClick = {
                            viewModel.deletePermanently(localId)
                            onClose()
                        }) {
                            Icon(Icons.Outlined.DeleteForever, contentDescription = "Delete forever")
                        }
                    } else if (localId != null && !locked) {
                        IconButton(onClick = {
                            viewModel.moveToTrash(localId)
                            onClose()
                        }) {
                            Icon(Icons.Outlined.Delete, contentDescription = "Move to trash")
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (!locked && !trashed) {
                Surface(
                    color = screenBg,
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .imePadding(),
                ) {
                    Column {
                        HorizontalDivider(color = textColor.copy(alpha = 0.12f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                onClick = {
                                    photoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                },
                            ) {
                                Icon(Icons.Outlined.Image, contentDescription = "Attach photo", tint = textColor)
                            }
                            IconButton(onClick = {
                                if (!isChecklist) {
                                    val lines = bodyText.split("\n").filter { it.isNotBlank() }
                                    checkBoxes.clear()
                                    val baseId = System.currentTimeMillis()
                                    if (lines.isEmpty()) {
                                        checkBoxes.add(ChecklistItem(baseId, "", false, 0))
                                    } else {
                                        lines.forEachIndexed { idx, line ->
                                            checkBoxes.add(ChecklistItem(baseId + idx, line, false, 0))
                                        }
                                    }
                                    isChecklist = true
                                } else {
                                    bodyText = checkBoxes.joinToString("\n") { it.data }
                                    isChecklist = false
                                }
                            }) {
                                Icon(
                                    Icons.Outlined.CheckBox,
                                    contentDescription = "Toggle checklist",
                                    tint = if (isChecklist) MaterialTheme.colorScheme.primary else textColor,
                                )
                            }
                            IconButton(onClick = { showColorSheet = true }) {
                                Icon(Icons.Outlined.Palette, contentDescription = "Note color", tint = textColor)
                            }
                            IconButton(onClick = { showLabelDialog = true }) {
                                Icon(Icons.AutoMirrored.Outlined.Label, contentDescription = "Labels", tint = textColor)
                            }
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = {
                                val shareContent = buildString {
                                    if (title.isNotBlank()) appendLine(title)
                                    if (isChecklist) {
                                        checkBoxes.forEach {
                                            appendLine("${if (it.done) "[x]" else "[ ]"} ${it.data}")
                                        }
                                    } else {
                                        append(bodyText)
                                    }
                                }.trim()
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, title)
                                    putExtra(Intent.EXTRA_TEXT, shareContent)
                                }
                                context.startActivity(Intent.createChooser(intent, "Share note"))
                            }) {
                                Icon(Icons.Outlined.Share, contentDescription = "Share note", tint = textColor)
                            }
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            if (locked) {
                Text(
                    text = title.ifBlank { "Locked note" },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = textColor,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "This note is end-to-end encrypted with a Kept passcode. Open your Kept Web UI on your Synology NAS to unlock and edit it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = secondaryText,
                )
                return@Column
            }

            if (images.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp),
                ) {
                    items(images, key = { "${it.id}_${it.dataUrl}_${it.localPath}" }) { img ->
                        Box(
                            modifier = Modifier
                                .size(width = 220.dp, height = 165.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { fullScreenPhoto = img },
                        ) {
                            NotePhotoThumbnail(
                                image = img,
                                imageCache = viewModel.imageCache,
                                maxDimension = 960,
                                modifier = Modifier.fillMaxSize(),
                            )
                            if (!trashed && img.placement != "inline") {
                                IconButton(
                                    onClick = { images.remove(img) },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(6.dp)
                                        .size(28.dp)
                                        .background(Color.Black.copy(alpha = 0.58f), CircleShape),
                                ) {
                                    Icon(
                                        Icons.Outlined.Close,
                                        contentDescription = "Remove photo",
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Box(modifier = Modifier.fillMaxWidth()) {
                if (title.isEmpty()) {
                    Text(
                        text = "Title",
                        style = MaterialTheme.typography.headlineSmall,
                        color = secondaryText,
                    )
                }
                BasicTextField(
                    value = title,
                    onValueChange = { title = it },
                    textStyle = MaterialTheme.typography.headlineSmall.copy(
                        color = textColor,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.height(16.dp))

            if (isChecklist) {
                checkBoxes.forEachIndexed { index, item ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = (item.indentLevel * 20).dp, bottom = 4.dp),
                    ) {
                        Checkbox(
                            checked = item.done,
                            onCheckedChange = { checked ->
                                checkBoxes[index] = item.copy(done = checked)
                            },
                        )
                        Box(modifier = Modifier.weight(1f)) {
                            if (item.data.isEmpty()) {
                                Text(
                                    text = "List item",
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = secondaryText,
                                )
                            }
                            BasicTextField(
                                value = item.data,
                                onValueChange = { updated ->
                                    checkBoxes[index] = item.copy(data = updated)
                                },
                                textStyle = MaterialTheme.typography.bodyLarge.copy(
                                    color = if (item.done) secondaryText else textColor,
                                    textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None,
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (item.indentLevel > 0) {
                            IconButton(
                                onClick = {
                                    checkBoxes[index] = item.copy(indentLevel = (item.indentLevel - 1).coerceAtLeast(0))
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.FormatIndentDecrease,
                                    contentDescription = "Outdent",
                                    tint = secondaryText,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    checkBoxes[index] = item.copy(indentLevel = (item.indentLevel + 1).coerceAtMost(2))
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.FormatIndentIncrease,
                                    contentDescription = "Indent",
                                    tint = secondaryText,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        IconButton(
                            onClick = { checkBoxes.removeAt(index) },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                Icons.Outlined.Close,
                                contentDescription = "Remove item",
                                tint = secondaryText,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                TextButton(
                    onClick = {
                        val nextId = (checkBoxes.maxOfOrNull { it.id } ?: System.currentTimeMillis()) + 1L
                        checkBoxes.add(ChecklistItem(id = nextId, data = "", done = false, indentLevel = 0))
                    },
                ) {
                    Icon(Icons.Outlined.Add, contentDescription = null, tint = textColor)
                    Spacer(Modifier.width(6.dp))
                    Text("Add list item", color = textColor)
                }
            } else {
                Box(modifier = Modifier.fillMaxWidth()) {
                    if (bodyText.isEmpty()) {
                        Text(
                            text = "Note",
                            style = MaterialTheme.typography.bodyLarge,
                            color = secondaryText,
                        )
                    }
                    BasicTextField(
                        value = bodyText,
                        onValueChange = { bodyText = it },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = textColor),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(360.dp),
                    )
                }
            }

            if (labels.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    labels.forEach { label ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = textColor.copy(alpha = 0.1f),
                            border = BorderStroke(1.dp, textColor.copy(alpha = 0.15f)),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                            ) {
                                Text(label, style = MaterialTheme.typography.labelMedium, color = textColor)
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    Icons.Outlined.Close,
                                    contentDescription = "Remove label",
                                    tint = secondaryText,
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clickable { labels.remove(label) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    fullScreenPhoto?.let { img ->
        FullScreenPhotoDialog(
            image = img,
            imageCache = viewModel.imageCache,
            onDismiss = { fullScreenPhoto = null },
        )
    }

    if (showColorSheet) {
        ModalBottomSheet(onDismissRequest = { showColorSheet = false }) {
            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text(
                    text = "Note colour",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(14.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(bottom = 28.dp),
                ) {
                    items(KeptColorPalette.options) { option ->
                        val selected = bgColor.equals(option.hex, ignoreCase = true) ||
                            (bgColor.isBlank() && option.hex.isEmpty())
                        val swatchColor = if (option.hex.isEmpty()) {
                            MaterialTheme.colorScheme.surface
                        } else {
                            option.color
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(swatchColor)
                                .border(
                                    width = if (selected) 2.5.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    shape = CircleShape,
                                )
                                .clickable {
                                    bgColor = option.hex
                                    showColorSheet = false
                                },
                        ) {
                            if (selected) {
                                Icon(
                                    Icons.Outlined.Check,
                                    contentDescription = "Selected",
                                    tint = if (option.isDark) Color.White else Color(0xFF202124),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showLabelDialog) {
        AlertDialog(
            onDismissRequest = { showLabelDialog = false },
            title = { Text("Add Label") },
            text = {
                OutlinedTextField(
                    value = newLabelInput,
                    onValueChange = { newLabelInput = it },
                    label = { Text("Label name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val cleaned = newLabelInput.trim()
                        if (cleaned.isNotEmpty() && labels.none { it.equals(cleaned, ignoreCase = true) }) {
                            labels.add(cleaned)
                        }
                        newLabelInput = ""
                        showLabelDialog = false
                    },
                ) { Text("Add") }
            },
            dismissButton = {
                TextButton(onClick = { showLabelDialog = false }) { Text("Cancel") }
            },
        )
    }
}
