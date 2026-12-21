package com.example.docviewer.ui

import com.example.docviewer.data.AppLanguage

data class LocalizedStrings(
    val openFile: String,
    val openAnyDoc: String,
    val openDocDesc: String,
    val browseStorage: String,
    val searchRecentsHint: String,
    val starredTitle: String,
    val recentFilesTitle: String,
    val noRecentDocs: String,
    val emptyRecentsHint: String,
    val browseFiles: String,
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
    val imagesSelectedBody: String,
    val pdfsSelectedBody: String,
)

object AppStrings {
    fun of(language: AppLanguage, amountText: String): LocalizedStrings = when (language) {
        AppLanguage.ENGLISH -> LocalizedStrings(
            openFile = "Open File",
            openAnyDoc = "Open any document",
            openDocDesc = "View PDF, DOCX, XLSX, XLS, and PPTX files right on your device — fast, clean, and 100% offline.",
            browseStorage = "Browse Device Storage",
            searchRecentsHint = "Search starred & recent files...",
            starredTitle = "Starred",
            recentFilesTitle = "Recent Files",
            noRecentDocs = "No recent documents yet",
            emptyRecentsHint = "Tap 'Open File' to browse your device, or open any supported document from your Files app.",
            browseFiles = "Browse Files",
            premium = "Premium",
            proBadge = "PRO",
            upgradeTitle = "Upgrade to DocViewer Premium",
            upgradeSubtitle = if (amountText.isNotBlank()) {
                "Scan, edit, sign & convert all docs offline • $amountText permanent"
            } else {
                "Scan, edit, sign & convert all docs offline • One-time permanent unlock"
            },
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
            imagesSelectedBody = "Save the new PDF to your device or share it directly (WhatsApp / Email)?",
            pdfsSelectedBody = "Save the merged PDF to your device or share it directly?",
        )
        AppLanguage.SINHALA -> LocalizedStrings(
            openFile = "ගොනුව විවෘත කරන්න",
            openAnyDoc = "ඕනෑම ලේඛනයක් විවෘත කරන්න",
            openDocDesc = "PDF, Word, Excel සහ PowerPoint ගොනු අන්තර්ජාලය නොමැතිව ඔබගේ දුරකථනයෙන් කියවන්න.",
            browseStorage = "ගොනු තෝරන්න",
            searchRecentsHint = "ගොනු සොයන්න...",
            starredTitle = "තරු ලකුණු කළ ගොනු",
            recentFilesTitle = "මෑත ගොනු",
            noRecentDocs = "තවම මෑත ගොනු නොමැත",
            emptyRecentsHint = "ලේඛනයක් විවෘත කිරීමට 'ගොනුව විවෘත කරන්න' ඔබන්න.",
            browseFiles = "ගොනු පිරික්සන්න",
            premium = "Pro",
            proBadge = "PRO",
            upgradeTitle = "DocViewer Premium වෙත යන්න",
            upgradeSubtitle = if (amountText.isNotBlank()) {
                "ස්කෑන්, සංස්කරණය, අත්සන් හා PDF පරිවර්තනය • $amountText ස්ථිරවම"
            } else {
                "ස්කෑන්, සංස්කරණය, අත්සන් හා PDF පරිවර්තනය • එක් වරක් ගෙවා ස්ථිරවම"
            },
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
            imagesSelectedBody = "නව PDF ගොනුව දුරකථනයේ සුරකින්නද නැතහොත් කෙලින්ම බෙදාගන්නද?",
            pdfsSelectedBody = "එක්කළ PDF ගොනුව දුරකථනයේ සුරකින්නද නැතහොත් කෙලින්ම බෙදාගන්නද?",
        )
        AppLanguage.TAMIL -> LocalizedStrings(
            openFile = "கோப்பைத் திற",
            openAnyDoc = "எந்த ஆவணத்தையும் திற",
            openDocDesc = "PDF, Word, Excel மற்றும் PowerPoint கோப்புகளை இணையம் இன்றி உங்கள் தொலைபேசியில் படிக்கவும்.",
            browseStorage = "கோப்புகளைத் தேடு",
            searchRecentsHint = "கோப்புகளைத் தேடு...",
            starredTitle = "நட்சத்திரமிட்டவை",
            recentFilesTitle = "சமீபத்திய கோப்புகள்",
            noRecentDocs = "சமீபத்திய ஆவணங்கள் இல்லை",
            emptyRecentsHint = "ஆவணத்தைத் திறக்க 'கோப்பைத் திற' என்பதைத் தட்டவும்.",
            browseFiles = "கோப்புகளைப் பார்",
            premium = "Pro",
            proBadge = "PRO",
            upgradeTitle = "DocViewer Premium பெறவும்",
            upgradeSubtitle = if (amountText.isNotBlank()) {
                "ஸ்கேன், திருத்தம், கையொப்பம் & PDF மாற்றம் • $amountText நிரந்தரம்"
            } else {
                "ஸ்கேன், திருத்தம், கையொப்பம் & PDF மாற்றம் • ஒருமுறை நிரந்தர அணுகல்"
            },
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
            imagesSelectedBody = "புதிய PDF கோப்பைச் சேமிக்கவா அல்லது நேரடியாகப் பகிரவா?",
            pdfsSelectedBody = "இணைத்த PDF கோப்பைச் சேமிக்கவா அல்லது நேரடியாகப் பகிரவா?",
        )
    }
}
