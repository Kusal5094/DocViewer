package com.example.docviewer

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.docviewer.model.DocumentType
import com.example.docviewer.parser.DocumentLoader
import com.example.docviewer.ui.AppStrings
import com.example.docviewer.ui.DocViewerViewModel
import com.example.docviewer.ui.HomeScreen
import com.example.docviewer.ui.ProPaywallSheet
import com.example.docviewer.ui.ViewerScreen
import com.example.docviewer.ui.ViewerUiState
import com.example.docviewer.ui.scanner.DocumentScannerDialog
import com.example.docviewer.ui.scanner.ScanOutputResult
import com.example.docviewer.ui.theme.DocViewerTheme

class MainActivity : ComponentActivity() {
    private val viewModel: DocViewerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }

        setContent {
            DocViewerTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    DocViewerApp(activity = this, viewModel = viewModel)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> {
                runCatching {
                    androidx.core.content.IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                }.getOrNull()
            }
            else -> null
        }
        if (uri != null) {
            if (DocumentLoader.isSafeExternalUri(this, uri)) {
                viewModel.openUri(uri, takePersistablePermission = false)
            } else {
                Toast.makeText(this, "Blocked access to internal application storage.", Toast.LENGTH_SHORT).show()
            }
        }
    }
}

private enum class PendingHomePdfTask { IMAGES_TO_PDF, MERGE_PDFS }

@Composable
private fun DocViewerApp(activity: Activity, viewModel: DocViewerViewModel) {
    val context = LocalContext.current
    val recentFiles by viewModel.recentFiles.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.selectedFilter.collectAsStateWithLifecycle()
    val viewerState by viewModel.viewerState.collectAsStateWithLifecycle()
    val readingSettings by viewModel.readingSettings.collectAsStateWithLifecycle()
    val isPro by viewModel.isPro.collectAsStateWithLifecycle()
    val isStoreReady by viewModel.isStoreReady.collectAsStateWithLifecycle()
    val proPlans by viewModel.proPlans.collectAsStateWithLifecycle()
    val billingNotice by viewModel.billingNotice.collectAsStateWithLifecycle()
    val exportStatus by viewModel.exportStatus.collectAsStateWithLifecycle()
    val sharePayload by viewModel.sharePayload.collectAsStateWithLifecycle()
    var showHomePaywall by remember { mutableStateOf(false) }
    var showHomeScanner by rememberSaveable { mutableStateOf(false) }
    var pendingHomeScan by remember { mutableStateOf<ScanOutputResult?>(null) }
    var pendingHomeScanAsImage by remember { mutableStateOf(false) }
    var pendingHomeUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var pendingHomeTask by remember { mutableStateOf<PendingHomePdfTask?>(null) }
    var showHomeSaveOrShareDialog by remember { mutableStateOf(false) }

    val effectivePriceText = if (isStoreReady) {
        proPlans.firstOrNull()?.priceText.orEmpty().ifBlank { BuildConfig.PAYMENT_AMOUNT }
    } else {
        BuildConfig.PAYMENT_AMOUNT
    }
    val strings = AppStrings.of(readingSettings.language, effectivePriceText)

    // Launch native Android Share sheet whenever a converted/merged/signed export is ready to share
    LaunchedEffect(sharePayload) {
        val payload = sharePayload ?: return@LaunchedEffect
        viewModel.clearSharePayload()
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = payload.mimeType
            putExtra(Intent.EXTRA_STREAM, payload.uri)
            putExtra(Intent.EXTRA_SUBJECT, payload.fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(Intent.createChooser(shareIntent, "Share ${payload.fileName}"))
        }.onFailure {
            Toast.makeText(context, "No app available to share this file.", Toast.LENGTH_SHORT).show()
        }
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.openUri(uri, takePersistablePermission = true)
        }
    }

    val pickImagesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            pendingHomeUris = uris
            pendingHomeTask = PendingHomePdfTask.IMAGES_TO_PDF
            showHomeSaveOrShareDialog = true
        }
    }

    val pickPdfsToMergeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris: List<Uri> ->
        if (uris.size >= 2) {
            pendingHomeUris = uris
            pendingHomeTask = PendingHomePdfTask.MERGE_PDFS
            showHomeSaveOrShareDialog = true
        } else if (uris.size == 1) {
            Toast.makeText(context, "Please select at least 2 PDF files to merge.", Toast.LENGTH_SHORT).show()
        }
    }

    val createHomeScanFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { outUri: Uri? ->
        val scan = pendingHomeScan
        val asImg = pendingHomeScanAsImage
        pendingHomeScan = null
        if (outUri != null && scan != null) {
            if (asImg) viewModel.saveScanAsImageToUri(scan, outUri) else viewModel.saveScanAsPdfToUri(scan, outUri)
        }
    }

    val createHomePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
    ) { outUri: Uri? ->
        val task = pendingHomeTask
        val uris = pendingHomeUris
        pendingHomeTask = null
        pendingHomeUris = emptyList()
        if (outUri != null && uris.isNotEmpty()) {
            when (task) {
                PendingHomePdfTask.IMAGES_TO_PDF -> viewModel.convertImagesToPdfToUri(uris, outUri)
                PendingHomePdfTask.MERGE_PDFS -> viewModel.mergePdfsToUri(uris, outUri)
                null -> Unit
            }
        }
    }

    if (viewerState is ViewerUiState.Idle) {
        LaunchedEffect(billingNotice) {
            val msg = billingNotice
            if (!msg.isNullOrBlank()) {
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                viewModel.billingManager.clearNotice()
            }
        }
        LaunchedEffect(exportStatus) {
            val msg = exportStatus
            if (!msg.isNullOrBlank()) {
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                viewModel.clearExportStatus()
            }
        }

        HomeScreen(
            recentFiles = recentFiles,
            selectedFilter = selectedFilter,
            isPro = isPro,
            appLanguage = readingSettings.language,
            proPriceText = effectivePriceText,
            onSelectLanguage = viewModel::setAppLanguage,
            onOpenPremium = { showHomePaywall = true },
            onOpenScanner = { showHomeScanner = true },
            onPickImagesToPdf = { pickImagesLauncher.launch(arrayOf("image/*")) },
            onPickMergePdfs = { pickPdfsToMergeLauncher.launch(arrayOf("application/pdf")) },
            onCreateNewDocument = viewModel::createNewDocument,
            onSelectFilter = viewModel::setFilter,
            onPickFile = { openDocumentLauncher.launch(DocumentType.pickerMimeTypes) },
            onOpenRecent = viewModel::openRecent,
            onToggleStar = viewModel::toggleStar,
            onRemoveRecent = viewModel::removeRecent,
            onClearRecents = viewModel::clearRecents,
        )

        if (showHomeSaveOrShareDialog && pendingHomeTask != null) {
            val isImages = pendingHomeTask == PendingHomePdfTask.IMAGES_TO_PDF
            AlertDialog(
                onDismissRequest = {
                    showHomeSaveOrShareDialog = false
                    pendingHomeTask = null
                    pendingHomeUris = emptyList()
                },
                title = { Text(strings.pdfReadyTitle) },
                text = {
                    Text(
                        if (isImages) {
                            "(${pendingHomeUris.size}) ${strings.imagesSelectedBody}"
                        } else {
                            "(${pendingHomeUris.size}) ${strings.pdfsSelectedBody}"
                        }
                    )
                },
                confirmButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(
                            onClick = {
                                val uris = pendingHomeUris
                                val task = pendingHomeTask
                                showHomeSaveOrShareDialog = false
                                pendingHomeTask = null
                                pendingHomeUris = emptyList()
                                if (task == PendingHomePdfTask.IMAGES_TO_PDF) {
                                    viewModel.shareImagesAsPdf(uris)
                                } else {
                                    viewModel.shareMergedPdfs(uris)
                                }
                            },
                        ) {
                            Text(strings.shareNow)
                        }
                        Button(
                            onClick = {
                                showHomeSaveOrShareDialog = false
                                val defaultName = if (isImages) "Images_to_PDF.pdf" else "Merged_Document.pdf"
                                createHomePdfLauncher.launch(defaultName)
                            },
                        ) {
                            Text(strings.saveToFiles)
                        }
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            showHomeSaveOrShareDialog = false
                            pendingHomeTask = null
                            pendingHomeUris = emptyList()
                        },
                    ) { Text(strings.cancelBtn) }
                },
            )
        }

        if (showHomeScanner) {
            DocumentScannerDialog(
                attachTargetLabel = null,
                onSaveAsPdf = { result ->
                    showHomeScanner = false
                    pendingHomeScan = result
                    pendingHomeScanAsImage = false
                    createHomeScanFileLauncher.launch("${result.title}.pdf")
                },
                onSaveAsImage = { result ->
                    showHomeScanner = false
                    pendingHomeScan = result
                    pendingHomeScanAsImage = true
                    createHomeScanFileLauncher.launch("${result.title}.png")
                },
                onShareAsPdf = { result ->
                    showHomeScanner = false
                    viewModel.shareScanAsPdf(result)
                },
                onShareAsImage = { result ->
                    showHomeScanner = false
                    viewModel.shareScanAsImage(result)
                },
                onDismiss = { showHomeScanner = false },
            )
        }

        if (showHomePaywall) {
            ProPaywallSheet(
                plans = proPlans,
                isStoreReady = isStoreReady,
                deviceId = viewModel.billingManager.deviceId,
                onPurchase = { plan -> viewModel.billingManager.launchPurchase(activity, plan) },
                onRedeemActivationCode = { code ->
                    val ok = viewModel.billingManager.redeemActivationCode(code)
                    if (ok) showHomePaywall = false
                    ok
                },
                onRestore = viewModel.billingManager::restorePurchases,
                onEnablePreviewUnlock = {
                    viewModel.billingManager.enablePreviewUnlock()
                    showHomePaywall = false
                },
                onDismiss = { showHomePaywall = false },
            )
        }
    } else {
        ViewerScreen(
            state = viewerState,
            readingSettings = readingSettings,
            isPro = isPro,
            isStoreReady = isStoreReady,
            deviceId = viewModel.billingManager.deviceId,
            proPlans = proPlans,
            billingNotice = billingNotice,
            exportStatus = exportStatus,
            onClearBillingNotice = viewModel.billingManager::clearNotice,
            onClearExportStatus = viewModel::clearExportStatus,
            onPurchasePlan = viewModel.billingManager::launchPurchase,
            onRedeemActivationCode = viewModel.billingManager::redeemActivationCode,
            onRestorePurchases = viewModel.billingManager::restorePurchases,
            onEnablePreviewUnlock = viewModel.billingManager::enablePreviewUnlock,
            onSetReadingTheme = viewModel::setReadingTheme,
            onSetDefaultTextScale = viewModel::setDefaultTextScale,
            onSetRelaxedLineSpacing = viewModel::setRelaxedLineSpacing,
            onSetKeepScreenOn = viewModel::setKeepScreenOn,
            onSavePosition = viewModel::savePosition,
            onDismissResumeOffer = viewModel::dismissResumeOffer,
            onToggleBookmark = viewModel::toggleBookmark,
            onRemoveBookmark = viewModel::removeBookmark,
            onToggleStar = viewModel::toggleStar,
            onUpdateDocxParagraph = viewModel::updateDocxParagraphText,
            onAddDocxBlock = viewModel::addDocxBlock,
            onDeleteDocxBlock = viewModel::deleteDocxBlock,
            onUpdateDocxTableCell = viewModel::updateDocxTableCell,
            onAddDocxTableRow = viewModel::addDocxTableRow,
            onUpdateSpreadsheetCell = viewModel::updateSpreadsheetCell,
            onAddSpreadsheetRow = viewModel::addSpreadsheetRow,
            onUpdatePptxSlide = viewModel::updatePptxSlide,
            onUpdatePptxTableCell = viewModel::updatePptxTableCell,
            onAddPptxTableRow = viewModel::addPptxTableRow,
            onAddPptxSlide = viewModel::addPptxSlide,
            onUndoEdit = viewModel::undoEdit,
            onRedoEdit = viewModel::redoEdit,
            onExportToUri = viewModel::exportDocumentToUri,
            onShareExport = viewModel::shareExportedDocument,
            onSaveScanAsPdf = viewModel::saveScanAsPdfToUri,
            onSaveScanAsImage = viewModel::saveScanAsImageToUri,
            onShareScanAsPdf = viewModel::shareScanAsPdf,
            onShareScanAsImage = viewModel::shareScanAsImage,
            onAttachScanToDocument = viewModel::attachScanToCurrentDocument,
            onClose = viewModel::closeDocument,
            onRetry = viewModel::retryCurrent,
        )
    }
}
