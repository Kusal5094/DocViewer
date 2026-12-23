package com.example.docviewer.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.docviewer.BuildConfig

private val HeartRose = Color(0xFFE11D48)
private val HeartRoseLightText = Color(0xFF9F1239)
private val HeartRoseDarkText = Color(0xFFFDA4AF)
private val GitHubUrl = "https://github.com/Kusal5094/DocViewer"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DonationSheet(
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isDark = isSystemInDarkTheme()
    val accentText = if (isDark) HeartRoseDarkText else HeartRoseLightText

    val goalText = BuildConfig.DONATION_GOAL.ifBlank { "\$25" }
    val bankName = BuildConfig.DONATION_BANK_NAME
    val branch = BuildConfig.DONATION_BRANCH
    val accountName = BuildConfig.DONATION_ACCOUNT_NAME
    val accountNumber = BuildConfig.DONATION_ACCOUNT_NUMBER
    val whatsapp = BuildConfig.DONATION_WHATSAPP.filter { it.isDigit() }
    val donationLink = BuildConfig.DONATION_LINK.trim()
    val hasBankDetails = bankName.isNotBlank() && accountNumber.isNotBlank()
    val hasSafeLink = donationLink.startsWith("https://", ignoreCase = true)

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
    }

    fun openSafeUrl(url: String) {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }.onFailure {
            Toast.makeText(context, "Could not open link on this device.", Toast.LENGTH_SHORT).show()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        ) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(HeartRose.copy(alpha = 0.16f)),
                ) {
                    Icon(
                        imageVector = AppIcons.Heart,
                        contentDescription = null,
                        tint = HeartRose,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Support DocViewer",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        Text(
                            text = "100% Free • Open Source • No Ads",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            // Google Play Publishing Goal card
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = HeartRose.copy(alpha = if (isDark) 0.14f else 0.08f),
                border = BorderStroke(1.dp, HeartRose.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(14.dp),
                ) {
                    Text(
                        text = "Goal: $goalText Google Play Publishing Fund",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = accentText,
                    )
                    Text(
                        text = "Every feature — Smart Scanner, ID Card mode, Editing, PDF Signing, Merge, Split, and Conversions — is completely free forever with zero ads or paywalls.\n\nIf DocViewer helps your work or studies, any voluntary donation helps fund future updates and cover the one-time $goalText Google Play Developer registration fee.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            // Optional Online Donation Link (e.g. Buy Me a Coffee / Ko-fi / GitHub Sponsors)
            if (hasSafeLink) {
                Button(
                    onClick = { openSafeUrl(donationLink) },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = HeartRose,
                        contentColor = Color.White,
                    ),
                    contentPadding = PaddingValues(vertical = 13.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(AppIcons.Heart, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.size(8.dp))
                    Text("Donate Online", fontWeight = FontWeight.Bold)
                }
            }

            // Optional Local Bank Transfer Details (loaded from gitignored donation.properties)
            if (hasBankDetails) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(14.dp),
                    ) {
                        Text(
                            text = "Bank Transfer (Optional — Any Amount)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        SelectionContainer {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                BankDetailRow("Bank", bankName)
                                if (branch.isNotBlank()) BankDetailRow("Branch", branch)
                                if (accountName.isNotBlank()) BankDetailRow("Account Name", accountName)
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = "Account No.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = accountNumber,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            FilledTonalButton(
                                onClick = { copyToClipboard("Account number", accountNumber) },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(AppIcons.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("Copy Acc. No.", style = MaterialTheme.typography.labelMedium)
                            }
                            OutlinedButton(
                                onClick = {
                                    val summary = buildString {
                                        appendLine("DocViewer Support Donation")
                                        appendLine("Bank: $bankName")
                                        if (branch.isNotBlank()) appendLine("Branch: $branch")
                                        if (accountName.isNotBlank()) appendLine("Name: $accountName")
                                        append("Account No: $accountNumber")
                                    }
                                    copyToClipboard("Bank details", summary)
                                },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Copy All", style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        if (whatsapp.isNotBlank()) {
                            Button(
                                onClick = {
                                    val msg = Uri.encode(
                                        "Hi! I sent a donation to support DocViewer development and the Google Play publishing fund. Thank you for keeping it free!"
                                    )
                                    openSafeUrl("https://wa.me/$whatsapp?text=$msg")
                                },
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF15803D),
                                    contentColor = Color.White,
                                ),
                                contentPadding = PaddingValues(vertical = 11.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(AppIcons.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.size(8.dp))
                                Text("Send Receipt / Say Hi on WhatsApp", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            } else if (!hasSafeLink) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "This build has no local donation details configured. You can support the project by starring DocViewer, sharing it with friends, or contributing on GitHub!",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }

            // Always show open-source GitHub & manual update check links
            OutlinedButton(
                onClick = { openSafeUrl(GitHubUrl) },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(AppIcons.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.size(8.dp))
                Text("Star or Inspect Source on GitHub")
            }

            TextButton(
                onClick = { openSafeUrl("$GitHubUrl/releases/latest") },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text("Check for Updates (Current: v${com.example.docviewer.BuildConfig.VERSION_NAME})")
            }

            TextButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text("Maybe Later")
            }
        }
    }
}

@Composable
private fun BankDetailRow(label: String, value: String) {
    Row(
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
