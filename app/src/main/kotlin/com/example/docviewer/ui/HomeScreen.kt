package com.example.docviewer.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.docviewer.BuildConfig
import com.example.docviewer.data.AppLanguage
import com.example.docviewer.model.DocumentItem
import com.example.docviewer.model.DocumentType
import com.example.docviewer.model.PRESET_DOCUMENT_TAGS
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val StarGold = Color(0xFFF59E0B)
private val HeartRose = Color(0xFFE11D48)
private val HeartRoseLightText = Color(0xFF9F1239)
private val HeartRoseDarkText = Color(0xFFFDA4AF)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    recentFiles: List<DocumentItem>,
    selectedFilter: DocumentType?,
    appLanguage: AppLanguage,
    donationGoalText: String = BuildConfig.DONATION_GOAL,
    onSelectLanguage: (AppLanguage) -> Unit,
    onOpenSupport: () -> Unit,
    onOpenScanner: () -> Unit,
    onPickImagesToPdf: () -> Unit,
    onPickMergePdfs: () -> Unit,
    onCreateNewDocument: (DocumentType, String) -> Unit,
    onSelectFilter: (DocumentType?) -> Unit,
    onPickFile: () -> Unit,
    onOpenRecent: (DocumentItem) -> Unit,
    onToggleStar: (String) -> Unit,
    onSetTag: (String, String) -> Unit,
    onRemoveRecent: (String) -> Unit,
    onClearRecents: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var recentSearch by rememberSaveable { mutableStateOf("") }
    var selectedTagFilter by rememberSaveable { mutableStateOf("") }
    var taggingItem by remember { mutableStateOf<DocumentItem?>(null) }
    var showCreateDocDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showClearRecentsConfirm by remember { mutableStateOf(false) }
    val strings = AppStrings.of(appLanguage, donationGoalText)
    val supportLabelColor = if (isSystemInDarkTheme()) HeartRoseDarkText else HeartRoseLightText

    val usedTags = remember(recentFiles) {
        recentFiles.map { it.tag }.filter { it.isNotBlank() }.distinct().sorted()
    }
    if (selectedTagFilter.isNotBlank() && selectedTagFilter !in usedTags) {
        selectedTagFilter = ""
    }

    val matchingFiles = recentFiles.filter { item ->
        val matchesType = selectedFilter == null || item.type == selectedFilter
        val matchesTag = selectedTagFilter.isBlank() || item.tag == selectedTagFilter
        val matchesQuery = recentSearch.isBlank() ||
            item.displayName.contains(recentSearch.trim(), ignoreCase = true) ||
            item.tag.contains(recentSearch.trim(), ignoreCase = true)
        matchesType && matchesTag && matchesQuery
    }

    val starredFiles = matchingFiles.filter { it.isStarred }
    val regularRecents = matchingFiles.filterNot { it.isStarred }
    val hasUnstarredRecents = recentFiles.any { !it.isStarred }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "DocViewer",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "PDF • Word • Excel • PPTX",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    Surface(
                        onClick = { showLanguageDialog = true },
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.padding(end = 6.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector = AppIcons.Language,
                                contentDescription = strings.chooseLanguage,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(15.dp),
                            )
                            Text(
                                text = appLanguage.shortLabel,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    Surface(
                        onClick = onOpenSupport,
                        shape = RoundedCornerShape(999.dp),
                        color = HeartRose.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, HeartRose.copy(alpha = 0.55f)),
                        modifier = Modifier.padding(end = 10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector = AppIcons.Heart,
                                contentDescription = "Support development",
                                tint = HeartRose,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = strings.support,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = supportLabelColor,
                            )
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onPickFile,
                icon = { Icon(AppIcons.FolderOpen, contentDescription = null) },
                text = { Text(strings.openFile) },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = innerPadding.calculateBottomPadding() + 92.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            if (recentFiles.isEmpty()) {
                item {
                    OpenDocumentHeroCard(strings = strings, onPickFile = onPickFile)
                }
            }

            // Quick Tools 2x2 grid (100% Free): Scan Doc/ID, Images -> PDF, Merge PDFs, + New Blank Document
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        HomeQuickToolCard(
                            icon = AppIcons.DocumentScanner,
                            label = strings.scanDocId,
                            accent = Color(0xFF0284C7),
                            onClick = onOpenScanner,
                            modifier = Modifier.weight(1f),
                        )
                        HomeQuickToolCard(
                            icon = AppIcons.Image,
                            label = strings.imagesToPdf,
                            accent = DocumentType.PDF.accentColor,
                            onClick = onPickImagesToPdf,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        HomeQuickToolCard(
                            icon = AppIcons.MergePdf,
                            label = strings.mergePdfs,
                            accent = DocumentType.PPTX.accentColor,
                            onClick = onPickMergePdfs,
                            modifier = Modifier.weight(1f),
                        )
                        HomeQuickToolCard(
                            icon = AppIcons.Add,
                            label = strings.newDoc,
                            accent = DocumentType.DOCX.accentColor,
                            onClick = { showCreateDocDialog = true },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            item {
                Surface(
                    onClick = onOpenSupport,
                    shape = RoundedCornerShape(14.dp),
                    color = HeartRose.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, HeartRose.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(HeartRose.copy(alpha = 0.16f)),
                        ) {
                            Icon(
                                imageVector = AppIcons.Heart,
                                contentDescription = null,
                                tint = HeartRose,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = strings.supportTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = strings.supportSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = HeartRose,
                        ) {
                            Text(
                                text = strings.donateBtn,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }

            // Search & format filters
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (recentFiles.size >= 3) {
                        OutlinedTextField(
                            value = recentSearch,
                            onValueChange = { recentSearch = it },
                            placeholder = { Text(strings.searchRecentsHint) },
                            leadingIcon = { Icon(AppIcons.Search, contentDescription = null) },
                            trailingIcon = {
                                if (recentSearch.isNotEmpty()) {
                                    IconButton(onClick = { recentSearch = "" }) {
                                        Icon(AppIcons.Close, contentDescription = "Clear search")
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = selectedFilter == null,
                                onClick = { onSelectFilter(null) },
                                label = { Text("All (${recentFiles.size})") },
                            )
                        }
                        items(DocumentType.supportedTypes) { type ->
                            val count = recentFiles.count { it.type == type }
                            FilterChip(
                                selected = selectedFilter == type,
                                onClick = { onSelectFilter(if (selectedFilter == type) null else type) },
                                label = { Text("${type.shortLabel} ($count)") },
                            )
                        }
                    }

                    if (usedTags.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                FilterChip(
                                    selected = selectedTagFilter.isBlank(),
                                    onClick = { selectedTagFilter = "" },
                                    label = { Text(strings.allTagsLabel) },
                                )
                            }
                            items(usedTags) { tag ->
                                FilterChip(
                                    selected = selectedTagFilter == tag,
                                    onClick = { selectedTagFilter = if (selectedTagFilter == tag) "" else tag },
                                    label = { Text("#$tag") },
                                )
                            }
                        }
                    }
                }
            }

            // Starred / Pinned documents section
            if (starredFiles.isNotEmpty()) {
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        Icon(
                            imageVector = AppIcons.Star,
                            contentDescription = null,
                            tint = StarGold,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = strings.starredTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                items(
                    items = starredFiles,
                    key = { "starred_${it.uriString}" },
                ) { item ->
                    RecentDocumentRow(
                        item = item,
                        onClick = { onOpenRecent(item) },
                        onToggleStar = { onToggleStar(item.uriString) },
                        onTapTag = { taggingItem = item },
                        onRemove = { onRemoveRecent(item.uriString) },
                    )
                }
            }

            // Recent Files header
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                ) {
                    Text(
                        text = strings.recentFilesTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (selectedFilter != null) {
                            TextButton(onClick = { onSelectFilter(null) }) {
                                Text(strings.showAllBtn)
                            }
                        }
                        if (hasUnstarredRecents) {
                            TextButton(onClick = { showClearRecentsConfirm = true }) {
                                Text(strings.clearBtn)
                            }
                        }
                    }
                }
            }

            if (regularRecents.isEmpty() && starredFiles.isEmpty()) {
                item {
                    EmptyRecentsCard(
                        strings = strings,
                        searchQuery = recentSearch.trim(),
                        hasFilter = selectedFilter != null,
                        filterLabel = selectedFilter?.shortLabel.orEmpty(),
                        onClearSearch = { recentSearch = "" },
                        onPickFile = onPickFile,
                    )
                }
            } else if (regularRecents.isEmpty()) {
                item {
                    Text(
                        text = "All matching files are pinned in Starred above.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            } else {
                items(
                    items = regularRecents,
                    key = { it.uriString },
                ) { item ->
                    RecentDocumentRow(
                        item = item,
                        onClick = { onOpenRecent(item) },
                        onToggleStar = { onToggleStar(item.uriString) },
                        onTapTag = { taggingItem = item },
                        onRemove = { onRemoveRecent(item.uriString) },
                    )
                }
            }
        }
    }

    if (showCreateDocDialog) {
        CreateNewDocumentDialog(
            strings = strings,
            onCreate = { docType, title ->
                showCreateDocDialog = false
                onCreateNewDocument(docType, title)
            },
            onDismiss = { showCreateDocDialog = false },
        )
    }

    if (showClearRecentsConfirm) {
        AlertDialog(
            onDismissRequest = { showClearRecentsConfirm = false },
            title = { Text(strings.clearRecentsTitle) },
            text = { Text(strings.clearRecentsBody) },
            confirmButton = {
                Button(
                    onClick = {
                        showClearRecentsConfirm = false
                        onClearRecents()
                    },
                ) {
                    Text(strings.clearBtn)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearRecentsConfirm = false }) {
                    Text(strings.cancelBtn)
                }
            },
        )
    }

    if (showLanguageDialog) {
        LanguagePickerDialog(
            current = appLanguage,
            title = strings.chooseLanguage,
            cancelLabel = strings.cancelBtn,
            onSelect = { lang ->
                showLanguageDialog = false
                onSelectLanguage(lang)
            },
            onDismiss = { showLanguageDialog = false },
        )
    }

    val tagTarget = taggingItem
    if (tagTarget != null) {
        DocumentTagPickerDialog(
            strings = strings,
            documentName = tagTarget.displayName,
            currentTag = tagTarget.tag,
            onSelectTag = { chosen ->
                onSetTag(tagTarget.uriString, chosen)
                taggingItem = null
            },
            onDismiss = { taggingItem = null },
        )
    }
}

@Composable
private fun HomeQuickToolCard(
    icon: ImageVector,
    label: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 12.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.14f)),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CreateNewDocumentDialog(
    strings: LocalizedStrings,
    onCreate: (DocumentType, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedType by remember { mutableStateOf(DocumentType.DOCX) }
    var docTitle by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.createDocTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    for (type in listOf(DocumentType.DOCX, DocumentType.XLSX, DocumentType.PPTX)) {
                        FilterChip(
                            selected = selectedType == type,
                            onClick = { selectedType = type },
                            label = {
                                Text(
                                    text = when (type) {
                                        DocumentType.DOCX -> "Word"
                                        DocumentType.XLSX -> "Excel"
                                        DocumentType.PPTX -> "PPTX"
                                        else -> type.shortLabel
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                OutlinedTextField(
                    value = docTitle,
                    onValueChange = { docTitle = it },
                    label = { Text(strings.docNameLabel) },
                    placeholder = { Text("My Document") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(onClick = { onCreate(selectedType, docTitle) }) {
                Text(strings.createBtn)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.cancelBtn) }
        },
    )
}

@Composable
private fun LanguagePickerDialog(
    current: AppLanguage,
    title: String,
    cancelLabel: String,
    onSelect: (AppLanguage) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (lang in AppLanguage.entries) {
                    val selected = lang == current
                    Surface(
                        onClick = { onSelect(lang) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            Text(
                                text = lang.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            )
                            Text(
                                text = lang.shortLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(cancelLabel) }
        },
    )
}

@Composable
private fun OpenDocumentHeroCard(strings: LocalizedStrings, onPickFile: () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(20.dp),
        ) {
            Text(
                text = strings.openAnyDoc,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                text = strings.openDocDesc,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f),
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(DocumentType.supportedTypes) { type ->
                    Surface(
                        color = type.containerColor,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = type.shortLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = type.accentColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            Button(
                onClick = onPickFile,
                shape = RoundedCornerShape(10.dp),
            ) {
                Icon(AppIcons.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(strings.browseStorage)
            }
        }
    }
}

@Composable
private fun DocumentTagPickerDialog(
    strings: LocalizedStrings,
    documentName: String,
    currentTag: String,
    onSelectTag: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.tagDialogTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = documentName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = currentTag.isBlank(),
                            onClick = { onSelectTag("") },
                            label = { Text(strings.tagNoneLabel) },
                        )
                    }
                    items(PRESET_DOCUMENT_TAGS) { preset ->
                        FilterChip(
                            selected = currentTag == preset,
                            onClick = { onSelectTag(preset) },
                            label = { Text("#$preset") },
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(strings.closeBtn) }
        },
    )
}

@Composable
private fun RecentDocumentRow(
    item: DocumentItem,
    onClick: () -> Unit,
    onToggleStar: () -> Unit,
    onTapTag: () -> Unit,
    onRemove: () -> Unit,
) {
    OutlinedCard(
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(item.type.containerColor),
            ) {
                Icon(
                    imageVector = item.type.icon(),
                    contentDescription = item.type.label,
                    tint = item.type.accentColor,
                    modifier = Modifier.size(24.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                val meta = buildList {
                    add(item.type.shortLabel)
                    if (item.sizeBytes >= 0) add(formatFileSize(item.sizeBytes))
                    if (item.lastOpenedMillis > 0) add(formatDate(item.lastOpenedMillis))
                }.joinToString("  •  ")
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Surface(
                    onClick = onTapTag,
                    shape = RoundedCornerShape(999.dp),
                    color = if (item.tag.isNotBlank()) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                    },
                ) {
                    Text(
                        text = if (item.tag.isNotBlank()) "#${item.tag}" else LocalAppStrings.current.addTagLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = if (item.tag.isNotBlank()) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            IconButton(onClick = onToggleStar) {
                Icon(
                    imageVector = if (item.isStarred) AppIcons.Star else AppIcons.StarOutline,
                    contentDescription = if (item.isStarred) "Unstar document" else "Star document",
                    tint = if (item.isStarred) StarGold else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onRemove) {
                Icon(
                    imageVector = AppIcons.Close,
                    contentDescription = "Remove from list",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun EmptyRecentsCard(
    strings: LocalizedStrings,
    searchQuery: String,
    hasFilter: Boolean,
    filterLabel: String,
    onClearSearch: () -> Unit,
    onPickFile: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(24.dp),
        ) {
            Text(
                text = when {
                    searchQuery.isNotEmpty() -> "No matching files for \"$searchQuery\""
                    hasFilter -> "No recent $filterLabel files"
                    else -> strings.noRecentDocs
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = if (searchQuery.isNotEmpty()) {
                    "Try a different filename or clear the search filter."
                } else {
                    strings.emptyRecentsHint
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (searchQuery.isNotEmpty()) {
                TextButton(onClick = onClearSearch) {
                    Text("Clear Search")
                }
            } else {
                TextButton(onClick = onPickFile) {
                    Text(strings.browseFiles)
                }
            }
        }
    }
}

fun DocumentType.icon(): ImageVector = when (this) {
    DocumentType.PDF -> AppIcons.Pdf
    DocumentType.DOCX -> AppIcons.Description
    DocumentType.XLSX -> AppIcons.Spreadsheet
    DocumentType.XLS -> AppIcons.Spreadsheet
    DocumentType.PPTX -> AppIcons.Slideshow
    DocumentType.UNKNOWN -> AppIcons.Description
}

private fun formatFileSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.getDefault(), "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.getDefault(), "%.1f MB", mb)
}

private fun formatDate(epochMillis: Long): String {
    val formatter = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
    return formatter.format(Date(epochMillis))
}
