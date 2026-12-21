package com.example.docviewer.ui

import com.example.docviewer.data.AppLanguage

data class LocalizedStrings(
    val openFile: String,
    val premium: String,
    val proBadge: String,
    val upgradeTitle: String,
    val upgradeSubtitle: String,
    val buyPro: String,
    val scanDocId: String,
    val imagesToPdf: String,
    val mergePdfs: String,
    val newDoc: String,
    val createDocTitle: String,
    val docNameLabel: String,
    val createBtn: String,
    val cancelBtn: String,
    val chooseLanguage: String,
    val saveToFiles: String,
    val shareNow: String,
    val pdfReadyTitle: String,
)

object AppStrings {
    fun of(language: AppLanguage, amountText: String): LocalizedStrings = when (language) {
        AppLanguage.ENGLISH -> LocalizedStrings(
            openFile = "Open File",
            premium = "Premium",
            proBadge = "PRO",
            upgradeTitle = "Upgrade to DocViewer Premium",
            upgradeSubtitle = "Edit, sign & convert all docs offline • $amountText permanent",
            buyPro = "Buy Pro",
            scanDocId = "Scan Doc / ID",
            imagesToPdf = "Images → PDF",
            mergePdfs = "Merge PDFs",
            newDoc = "New Doc",
            createDocTitle = "Create New Document",
            docNameLabel = "Document Name",
            createBtn = "Create",
            cancelBtn = "Cancel",
            chooseLanguage = "App Language",
            saveToFiles = "Save to Files",
            shareNow = "Share Now",
            pdfReadyTitle = "Choose Action",
        )
        AppLanguage.SINHALA -> LocalizedStrings(
            openFile = "ගොනුව විවෘත කරන්න",
            premium = "Pro",
            proBadge = "PRO",
            upgradeTitle = "DocViewer Premium වෙත යන්න",
            upgradeSubtitle = "සංස්කරණය, අත්සන් හා PDF පරිවර්තනය • $amountText ස්ථිරවම",
            buyPro = "ගන්න",
            scanDocId = "ස්කෑන් / ID",
            imagesToPdf = "පින්තූර → PDF",
            mergePdfs = "PDF එක්කරන්න",
            newDoc = "නව ගොනුව",
            createDocTitle = "නව ලේඛනයක් සාදන්න",
            docNameLabel = "ලේඛනයේ නම",
            createBtn = "සාදන්න",
            cancelBtn = "අවලංගු කරන්න",
            chooseLanguage = "භාෂාව තෝරන්න",
            saveToFiles = "සුරකින්න",
            shareNow = "බෙදාගන්න",
            pdfReadyTitle = "ක්‍රියාව තෝරන්න",
        )
        AppLanguage.TAMIL -> LocalizedStrings(
            openFile = "கோப்பைத் திற",
            premium = "Pro",
            proBadge = "PRO",
            upgradeTitle = "DocViewer Premium பெறவும்",
            upgradeSubtitle = "திருத்தம், கையொப்பம் & PDF மாற்றம் • $amountText நிரந்தரம்",
            buyPro = "வாங்கு",
            scanDocId = "ஸ்கேன் / ID",
            imagesToPdf = "படம் → PDF",
            mergePdfs = "PDF இணை",
            newDoc = "புதிய கோப்பு",
            createDocTitle = "புதிய ஆவணம் உருவாக்கு",
            docNameLabel = "ஆவணத்தின் பெயர்",
            createBtn = "உருவாக்கு",
            cancelBtn = "ரத்து",
            chooseLanguage = "மொழியைத் தேர்ந்தெடு",
            saveToFiles = "சேமி",
            shareNow = "பகிர்",
            pdfReadyTitle = "செயலைத் தேர்ந்தெடு",
        )
    }
}
