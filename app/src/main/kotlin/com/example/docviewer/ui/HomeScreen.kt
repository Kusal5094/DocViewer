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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val StarGold = Color(0xFFF59E0B)
private val StarGoldLightText = Color(0xFF92400E)
private val StarGoldDarkText = Color(0xFFFBBF24)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    recentFiles: List<DocumentItem>,
    selectedFilter: DocumentType?,
    isPro: Boolean,
    appLanguage: AppLanguage,
    proPriceText: String = BuildConfig.PAYMENT_AMOUNT,
    onSelectLanguage: (AppLanguage) -> Unit,
    onOpenPremium: () -> Unit,
    onOpenScanner: () -> Unit,
    onPickImagesToPdf: () -> Unit,
    onPickMergePdfs: () -> Unit,
    onCreateNewDocument: (DocumentType, String) -> Unit,
    onSelectFilter: (DocumentType?) -> Unit,
    onPickFile: () -> Unit,
    onOpenRecent: (DocumentItem) -> Unit,
    onToggleStar: (String) -> Unit,
    onRemoveRecent: (String) -> Unit,
    onClearRecents: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var recentSearch by rememberSaveable { mutableStateOf("") }
    var showCreateDocDialog by remember { mutableStateOf(false) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showClearRecentsConfirm by remember { mutableStateOf(false) }
    val strings = AppStrings.of(appLanguage, proPriceText)
    val goldLabelColor = if (isSystemInDarkTheme()) StarGoldDarkText else StarGoldLightText

    val matchingFiles = recentFiles.filter { item ->
        val matchesType = selectedFilter == null || item.type == selectedFilter
        val matchesQuery = recentSearch.isBlank() ||
            item.displayName.contains(recentSearch.trim(), ignoreCase = true)
        matchesType && matchesQuery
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
                        onClick = { onOpenPremium() },
                        enabled = !isPro,
                        shape = RoundedCornerShape(999.dp),
                        color = StarGold.copy(alpha = if (isPro) 0.16f else 0.22f),
                        border = BorderStroke(1.dp, StarGold),
                        modifier = Modifier.padding(end = 10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Icon(
                                imageVector = AppIcons.Crown,
                                contentDescription = if (isPro) "DocViewer Pro active" else null,
                                tint = goldLabelColor,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (isPro) strings.proBadge else strings.premium,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = goldLabelColor,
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

            // Quick Pro Tools 2x2 grid: Scan Doc/ID, Images -> PDF, Merge PDFs, + New Blank Document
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
                            locked = !isPro,
                            onClick = { if (isPro) onOpenScanner() else onOpenPremium() },
                            modifier = Modifier.weight(1f),
                        )
                        HomeQuickToolCard(
                            icon = AppIcons.Image,
                            label = strings.imagesToPdf,
                            accent = DocumentType.PDF.accentColor,
                            locked = !isPro,
                            onClick = { if (isPro) onPickImagesToPdf() else onOpenPremium() },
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
                            locked = !isPro,
                            onClick = { if (isPro) onPickMergePdfs() else onOpenPremium() },
                            modifier = Modifier.weight(1f),
                        )
                        HomeQuickToolCard(
                            icon = AppIcons.Add,
                            label = strings.newDoc,
                            accent = DocumentType.DOCX.accentColor,
                            locked = !isPro,
                            onClick = { if (isPro) showCreateDocDialog = true else onOpenPremium() },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            if (!isPro) {
                item {
                    Surface(
                        onClick = onOpenPremium,
                        shape = RoundedCornerShape(14.dp),
                        color = StarGold.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, StarGold.copy(alpha = 0.7f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(StarGold.copy(alpha = 0.22f)),
                            ) {
                                Icon(
                                    imageVector = AppIcons.Crown,
                                    contentDescription = null,
                                    tint = StarGold,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = strings.upgradeTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = strings.upgradeSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = StarGold,
                            ) {
                                Text(
                                    text = strings.buyPro,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF1C1917),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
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
                                Text("Show All")
                            }
                        }
                        if (hasUnstarredRecents) {
                            TextButton(onClick = { showClearRecentsConfirm = true }) {
                                Text("Clear")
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
            title = { Text("Clear recent files?") },
            text = { Text("This clears unstarred recent history. Your Starred documents will be kept.") },
            confirmButton = {
                Button(
                    onClick = {
                        showClearRecentsConfirm = false
                        onClearRecents()
                    },
                ) {
                    Text("Clear")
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
}

@Composable
private fun HomeQuickToolCard(
    icon: ImageVector,
    label: String,
    accent: Color,
    locked: Boolean,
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
            Box(contentAlignment = Alignment.TopEnd) {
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
                if (locked) {
                    Icon(
                        imageVector = AppIcons.Crown,
                        contentDescription = "Pro feature",
                        tint = StarGold,
                        modifier = Modifier.size(13.dp),
                    )
                }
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
private fun RecentDocumentRow(
    item: DocumentItem,
    onClick: () -> Unit,
    onToggleStar: () -> Unit,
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
