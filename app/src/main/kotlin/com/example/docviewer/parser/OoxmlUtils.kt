package com.example.docviewer.parser

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.StringReader
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

object OoxmlUtils {
    private const val MAX_TOTAL_BYTES = 120L * 1024L * 1024L // 120 MB uncompressed cap
    private const val MAX_ENTRY_BYTES = 40L * 1024L * 1024L // 40 MB per entry cap
    private const val MAX_ENTRY_COUNT = 5_000 // Guard against zip entry-count bombs

    private val SKIPPED_BINARY_EXTENSIONS = setOf(
        "mp4", "mov", "avi", "wmv", "mkv", "mp3", "wav", "m4a", "ogg",
        "ttf", "otf", "woff", "woff2", "odttf", "bin", "ole",
    )

    fun readZipEntries(inputStream: InputStream): Map<String, ByteArray> {
        val entries = LinkedHashMap<String, ByteArray>()
        var totalBytes = 0L
        var entryCount = 0
        val buffer = ByteArray(16384)

        ZipInputStream(inputStream).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entryCount++
                if (entryCount > MAX_ENTRY_COUNT) {
                    throw IllegalArgumentException(
                        "This archive contains too many entries to open safely on mobile (exceeds $MAX_ENTRY_COUNT entries)."
                    )
                }
                if (!entry.isDirectory) {
                    val normalizedName = normalizePath(entry.name)
                    val ext = normalizedName.substringAfterLast('.', "").lowercase()
                    if (ext in SKIPPED_BINARY_EXTENSIONS || normalizedName.contains("/embeddings/", ignoreCase = true)) {
                        // Drain skipped entries with byte counting so a crafted .bin/.ole ZIP bomb cannot spin CPU
                        while (true) {
                            val read = zis.read(buffer)
                            if (read <= 0) break
                            totalBytes += read
                            if (totalBytes > MAX_TOTAL_BYTES) {
                                throw IllegalArgumentException(
                                    "This file is too large to unpack safely on mobile (exceeds 120 MB uncompressed)."
                                )
                            }
                        }
                        zis.closeEntry()
                        continue
                    }
                    val baos = ByteArrayOutputStream()
                    var entryBytes = 0L
                    while (true) {
                        val read = zis.read(buffer)
                        if (read <= 0) break
                        entryBytes += read
                        totalBytes += read
                        if (entryBytes > MAX_ENTRY_BYTES || totalBytes > MAX_TOTAL_BYTES) {
                            throw IllegalArgumentException(
                                "This file is too large to unpack safely on mobile (exceeds 120 MB uncompressed)."
                            )
                        }
                        baos.write(buffer, 0, read)
                    }
                    entries[normalizedName] = baos.toByteArray()
                }
                zis.closeEntry()
            }
        }
        return entries
    }

    fun getEntry(entries: Map<String, ByteArray>, path: String): ByteArray? {
        entries[path]?.let { return it }
        return entries.entries.firstOrNull { it.key.equals(path, ignoreCase = true) }?.value
    }

    fun parseXml(bytes: ByteArray): Document {
        // Reject DTD/ENTITY across full prolog (handles >8 KB comment padding and UTF-16 BOMs)
        rejectXmlDoctypeOrEntity(bytes)
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { isExpandEntityReferences = false }
            // Do not call isXIncludeAware = false: Android's Harmony
            // DocumentBuilderFactoryImpl does not override setXIncludeAware
            // and throws UnsupportedOperationException ("This parser does not
            // support specification \"Unknown\" version \"0.0\"").
            setFeatureSafely("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeatureSafely("http://xml.org/sax/features/external-general-entities", false)
            setFeatureSafely("http://xml.org/sax/features/external-parameter-entities", false)
        }
        val builder = factory.newDocumentBuilder().apply {
            setEntityResolver { _, _ -> InputSource(StringReader("")) }
        }
        return builder.parse(ByteArrayInputStream(bytes))
    }

    private fun rejectXmlDoctypeOrEntity(bytes: ByteArray) {
        if (bytes.size >= 4) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            val b2 = bytes[2].toInt() and 0xFF
            val b3 = bytes[3].toInt() and 0xFF
            if ((b0 == 0x00 && b1 == 0x00 && b2 == 0xFE && b3 == 0xFF) ||
                (b0 == 0xFF && b1 == 0xFE && b2 == 0x00 && b3 == 0x00)
            ) {
                throw SecurityException("Unsupported UTF-32 XML encoding.")
            }
        }
        val charset = when {
            bytes.size >= 2 && (bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xFF) == 0xFE -> Charsets.UTF_16LE
            bytes.size >= 2 && (bytes[0].toInt() and 0xFF) == 0xFE && (bytes[1].toInt() and 0xFF) == 0xFF -> Charsets.UTF_16BE
            else -> Charsets.UTF_8
        }
        val text = String(bytes, charset)
        var i = if (text.isNotEmpty() && text[0] == '\uFEFF') 1 else 0
        val len = text.length
        while (i < len) {
            while (i < len && text[i].isWhitespace()) i++
            if (i >= len || text[i] != '<') break
            if (i + 1 >= len) break
            when (text[i + 1]) {
                '?' -> {
                    val end = text.indexOf("?>", i + 2)
                    if (end < 0) break
                    i = end + 2
                }
                '!' -> {
                    if (text.startsWith("<!--", i)) {
                        val end = text.indexOf("-->", i + 4)
                        if (end < 0) break
                        i = end + 3
                    } else {
                        // Any non-comment <! declaration in XML prolog (<!DOCTYPE, <!ENTITY, etc.) is blocked
                        throw SecurityException("XML DTD/ENTITY declarations are blocked for security.")
                    }
                }
                else -> break // Reached root start element
            }
        }
    }

    private fun DocumentBuilderFactory.setFeatureSafely(feature: String, value: Boolean) {
        try {
            setFeature(feature, value)
        } catch (_: Throwable) {
            // Some XML features are not supported by Android's built-in Expat/Harmony parser
        }
    }

    fun parseRelationships(relsBytes: ByteArray?, baseDir: String): Map<String, String> {
        if (relsBytes == null) return emptyMap()
        val doc = parseXml(relsBytes)
        val result = HashMap<String, String>()
        val relNodes = doc.getElementsByTagName("*")
        for (i in 0 until relNodes.length) {
            val el = relNodes.item(i) as? Element ?: continue
            if (el.localTag() == "Relationship") {
                val id = el.attr("Id") ?: continue
                val target = el.attr("Target") ?: continue
                val targetMode = el.attr("TargetMode")
                if (targetMode.equals("External", ignoreCase = true)) continue
                result[id] = resolveRelativePath(baseDir, target)
            }
        }
        return result
    }

    /**
     * Extracts external relationship URLs (e.g. web hyperlinks with TargetMode="External").
     */
    fun parseExternalRelationships(relsBytes: ByteArray?): Map<String, String> {
        if (relsBytes == null) return emptyMap()
        val doc = parseXml(relsBytes)
        val result = HashMap<String, String>()
        val relNodes = doc.getElementsByTagName("*")
        for (i in 0 until relNodes.length) {
            val el = relNodes.item(i) as? Element ?: continue
            if (el.localTag() == "Relationship") {
                val id = el.attr("Id") ?: continue
                val target = el.attr("Target")?.trim() ?: continue
                // Only allow safe web/email hyperlink schemes (reject file://, content://, intent://, javascript:)
                val isSafeScheme = target.startsWith("http://", ignoreCase = true) ||
                    target.startsWith("https://", ignoreCase = true) ||
                    target.startsWith("mailto:", ignoreCase = true)
                if (isSafeScheme) {
                    result[id] = target
                }
            }
        }
        return result
    }

    fun normalizePath(path: String): String {
        val parts = path.replace('\\', '/').trimStart('/').split('/')
        val stack = ArrayDeque<String>()
        for (part in parts) {
            when {
                part.isEmpty() || part == "." -> continue
                part == ".." -> if (stack.isNotEmpty()) stack.removeLast()
                else -> stack.addLast(part)
            }
        }
        return stack.joinToString("/")
    }

    fun resolveRelativePath(baseDir: String, target: String): String {
        val cleanTarget = target.replace('\\', '/')
        return if (cleanTarget.startsWith("/")) {
            normalizePath(cleanTarget)
        } else if (baseDir.isEmpty()) {
            normalizePath(cleanTarget)
        } else {
            normalizePath("$baseDir/$cleanTarget")
        }
    }

    fun Element.localTag(): String = localName ?: nodeName.substringAfter(':')

    fun Element.attr(localName: String): String? {
        val attrs = attributes
        for (i in 0 until attrs.length) {
            val a = attrs.item(i)
            val name = a.localName ?: a.nodeName.substringAfter(':')
            if (name == localName) return a.nodeValue
        }
        return null
    }

    fun Element.relIdAttr(): String? {
        val attrs = attributes
        var fallback: String? = null
        for (i in 0 until attrs.length) {
            val a = attrs.item(i)
            val name = a.localName ?: a.nodeName.substringAfter(':')
            if (name == "id") {
                val ns = a.namespaceURI.orEmpty()
                if (ns.contains("relationships") || a.nodeName.endsWith(":id")) {
                    return a.nodeValue
                }
                if (fallback == null) fallback = a.nodeValue
            }
        }
        return fallback
    }

    fun Element.childElements(): List<Element> {
        val result = ArrayList<Element>()
        var node: Node? = firstChild
        while (node != null) {
            if (node is Element) result.add(node)
            node = node.nextSibling
        }
        return result
    }

    fun Element.childElements(localTag: String): List<Element> =
        childElements().filter { it.localTag() == localTag }

    fun Element.firstChildElement(localTag: String): Element? {
        var node: Node? = firstChild
        while (node != null) {
            if (node is Element && node.localTag() == localTag) return node
            node = node.nextSibling
        }
        return null
    }

    fun Element.descendantElements(localTag: String): List<Element> {
        val result = ArrayList<Element>()
        val all = getElementsByTagName("*")
        for (i in 0 until all.length) {
            val el = all.item(i) as? Element ?: continue
            if (el.localTag() == localTag) result.add(el)
        }
        return result
    }

    fun isValidHexColor(hex: String?): Boolean {
        if (hex.isNullOrBlank()) return false
        if (hex.equals("auto", ignoreCase = true)) return false
        return hex.length == 6 && hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
    }
}
