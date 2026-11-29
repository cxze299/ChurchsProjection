package org.churchpresenter.presentationengine.pptx

import org.apache.poi.ddf.EscherComplexProperty
import org.apache.poi.ddf.EscherPropertyTypes
import org.apache.poi.ddf.EscherTertiaryOptRecord
import org.apache.poi.hslf.usermodel.HSLFTextParagraph
import org.apache.poi.hslf.usermodel.HSLFTextShape
import org.apache.poi.sl.usermodel.TextParagraph
import org.apache.poi.sl.usermodel.TextShape
import org.apache.poi.util.Units
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.util.Collections
import java.util.WeakHashMap
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Extracts OOXML text layout properties preserved by PowerPoint 2007+ inside binary `.ppt`/`.pps`
 * shapes via `[MS-ODRAWXML]` `groupshape.metroBlob` (`0x03A9` inside `EscherTertiaryOptRecord`).
 *
 * Binary PowerPoint's legacy `StyleTextPropAtom` cannot encode modern per-character spacing
 * (`<a:rPr spc="..."/>`), `normAutofit`, or explicit OOXML tab stops. When PowerPoint saves a
 * presentation to `.pps`/`.ppt`, it stores a parallel placeholder `<p:txBody>` inside
 * `drs/shapexml.xml` whose character offsets align 1:1 with `HSLFTextShape`'s `TextCharsAtom`.
 * Reapplying these per-character spacing values prevents condensed hymn lyric lines from wrapping
 * onto musical notation staves and aligns expanded lyric characters directly beneath their notes.
 */
internal data class HslfMetroParagraphLayout(
    val charSpacingPt: DoubleArray,
    val tabStopsPt: List<Double>,
    val hangingPunct: Boolean = false,
)

internal data class HslfMetroTextLayout(
    val wrapNone: Boolean,
    val autofitFontScale: Double,
    val autofitLineSpacingReduction: Double,
    val paragraphs: List<HslfMetroParagraphLayout>,
)

private val EMPTY_METRO_LAYOUT = HslfMetroTextLayout(
    wrapNone = false,
    autofitFontScale = 1.0,
    autofitLineSpacingReduction = 0.0,
    paragraphs = emptyList(),
)

private val metroLayoutCache: MutableMap<HSLFTextShape, HslfMetroTextLayout> =
    Collections.synchronizedMap(WeakHashMap())

private const val METRO_AUTOFIT_PERCENT_BASE = 100_000.0
private const val METRO_MIN_AUTOFIT_SCALE = 0.2
private const val METRO_MAX_LINE_SPACING_REDUCTION = 0.5
private const val METRO_SPC_HUNDREDTHS_PER_PT = 100.0

internal fun hslfMetroTextLayout(shape: TextShape<*, *>?): HslfMetroTextLayout? {
    val hslfShape = shape as? HSLFTextShape ?: return null
    val cached = metroLayoutCache[hslfShape]
    if (cached != null) return if (cached === EMPTY_METRO_LAYOUT) null else cached
    val parsed = runCatching { parseHslfMetroTextLayout(hslfShape) }.getOrNull()
    metroLayoutCache[hslfShape] = parsed ?: EMPTY_METRO_LAYOUT
    return parsed
}

internal fun hslfMetroParagraphSpacings(paragraph: TextParagraph<*, *, *>): DoubleArray? {
    val hslfPara = paragraph as? HSLFTextParagraph ?: return null
    val shape = hslfPara.parentShape ?: return null
    val layout = hslfMetroTextLayout(shape) ?: return null
    val paragraphs = shape.textParagraphs
    if (layout.paragraphs.size != paragraphs.size) return null
    val paraIndex = paragraphs.indexOfFirst { it === hslfPara }
    if (paraIndex !in layout.paragraphs.indices) return null
    val spacings = layout.paragraphs[paraIndex].charSpacingPt
    val expectedLen = hslfParagraphCharCountWithoutTrailingCr(hslfPara)
    if (spacings.size != expectedLen) return null
    return if (spacings.any { it != 0.0 }) spacings else null
}

internal fun hslfMetroTabStopsPt(paragraph: TextParagraph<*, *, *>): List<Double> {
    val hslfPara = paragraph as? HSLFTextParagraph ?: return emptyList()
    val shape = hslfPara.parentShape ?: return emptyList()
    val layout = hslfMetroTextLayout(shape) ?: return emptyList()
    val paragraphs = shape.textParagraphs
    if (layout.paragraphs.size != paragraphs.size) return emptyList()
    val paraIndex = paragraphs.indexOfFirst { it === hslfPara }
    return layout.paragraphs.getOrNull(paraIndex)?.tabStopsPt.orEmpty()
}

internal fun hslfMetroHangingPunct(paragraph: TextParagraph<*, *, *>): Boolean {
    val hslfPara = paragraph as? HSLFTextParagraph ?: return false
    val shape = hslfPara.parentShape ?: return false
    val layout = hslfMetroTextLayout(shape) ?: return false
    val paragraphs = shape.textParagraphs
    if (layout.paragraphs.size != paragraphs.size) return false
    val paraIndex = paragraphs.indexOfFirst { it === hslfPara }
    return layout.paragraphs.getOrNull(paraIndex)?.hangingPunct == true
}

internal fun hslfMetroWrapNone(shape: TextShape<*, *>?): Boolean =
    hslfMetroTextLayout(shape)?.wrapNone == true

internal fun hslfMetroAutofitFontScale(shape: TextShape<*, *>?): Double =
    hslfMetroTextLayout(shape)?.autofitFontScale ?: 1.0

internal fun hslfMetroAutofitLineSpacingReduction(shape: TextShape<*, *>?): Double =
    hslfMetroTextLayout(shape)?.autofitLineSpacingReduction ?: 0.0

private fun hslfParagraphCharCountWithoutTrailingCr(paragraph: HSLFTextParagraph): Int {
    var total = 0
    var lastChar: Char? = null
    for (run in paragraph.textRuns) {
        val raw = run.rawText.orEmpty()
        if (raw.isNotEmpty()) {
            total += raw.length
            lastChar = raw.last()
        }
    }
    return if (lastChar == '\r') (total - 1).coerceAtLeast(0) else total
}

private fun parseHslfMetroTextLayout(shape: HSLFTextShape): HslfMetroTextLayout? {
    val tertiary = shape.spContainer?.getChildById<EscherTertiaryOptRecord>(EscherTertiaryOptRecord.RECORD_ID)
        ?: return null
    val metroProp = tertiary.lookup<EscherComplexProperty>(EscherPropertyTypes.GROUPSHAPE__METROBLOB)
        ?: return null
    val zipBytes = metroProp.complexData ?: return null
    if (zipBytes.size < 4 || zipBytes[0] != 'P'.code.toByte() || zipBytes[1] != 'K'.code.toByte()) return null

    val xmlBytes = extractShapeXmlBytes(zipBytes) ?: return null
    val factory = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
    }
    val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))
    val txBodyNodes = doc.getElementsByTagNameNS("*", "txBody")
    if (txBodyNodes.length == 0) return null
    val txBody = txBodyNodes.item(0) as? Element ?: return null

    var wrapNone = false
    var fontScale = 1.0
    var lnSpcReduction = 0.0
    val paragraphs = mutableListOf<HslfMetroParagraphLayout>()

    var child = txBody.firstChild
    while (child != null) {
        if (child.nodeType == Node.ELEMENT_NODE) {
            val el = child as Element
            when (el.localName) {
                "bodyPr" -> {
                    wrapNone = el.getAttribute("wrap").equals("none", ignoreCase = true)
                    val autofitNodes = el.getElementsByTagNameNS("*", "normAutofit")
                    if (autofitNodes.length > 0) {
                        val autofit = autofitNodes.item(0) as? Element
                        autofit?.getAttribute("fontScale")?.toDoubleOrNull()?.let { raw ->
                            val scale = raw / METRO_AUTOFIT_PERCENT_BASE
                            if (scale in METRO_MIN_AUTOFIT_SCALE..1.0) fontScale = scale
                        }
                        autofit?.getAttribute("lnSpcReduction")?.toDoubleOrNull()?.let { raw ->
                            val red = raw / METRO_AUTOFIT_PERCENT_BASE
                            if (red in 0.0..METRO_MAX_LINE_SPACING_REDUCTION) lnSpcReduction = red
                        }
                    }
                }
                "p" -> paragraphs += parseMetroParagraph(el)
            }
        }
        child = child.nextSibling
    }

    return HslfMetroTextLayout(
        wrapNone = wrapNone,
        autofitFontScale = fontScale,
        autofitLineSpacingReduction = lnSpcReduction,
        paragraphs = paragraphs,
    )
}

private fun parseMetroParagraph(pEl: Element): HslfMetroParagraphLayout {
    val spacings = mutableListOf<Double>()
    val tabStops = mutableListOf<Double>()
    var hangingPunct = false
    var child = pEl.firstChild
    while (child != null) {
        if (child.nodeType == Node.ELEMENT_NODE) {
            val el = child as Element
            when (el.localName) {
                "pPr" -> {
                    val hp = el.getAttribute("hangingPunct")
                    if (hp == "1" || hp.equals("true", ignoreCase = true)) {
                        hangingPunct = true
                    }
                    val tabNodes = el.getElementsByTagNameNS("*", "tab")
                    for (i in 0 until tabNodes.length) {
                        val tabEl = tabNodes.item(i) as? Element ?: continue
                        tabEl.getAttribute("pos").toLongOrNull()?.let { pos ->
                            tabStops += Units.toPoints(pos)
                        }
                    }
                }
                "r", "fld" -> {
                    var spacingPt = 0.0
                    var charCount = 0
                    var sub = el.firstChild
                    while (sub != null) {
                        if (sub.nodeType == Node.ELEMENT_NODE) {
                            val subEl = sub as Element
                            when (subEl.localName) {
                                "rPr" -> {
                                    subEl.getAttribute("spc").toDoubleOrNull()?.let { raw ->
                                        spacingPt = raw / METRO_SPC_HUNDREDTHS_PER_PT
                                    }
                                }
                                "t" -> charCount += subEl.textContent.length
                            }
                        }
                        sub = sub.nextSibling
                    }
                    repeat(charCount) { spacings += spacingPt }
                }
                "br" -> spacings += 0.0
            }
        }
        child = child.nextSibling
    }
    return HslfMetroParagraphLayout(
        charSpacingPt = spacings.toDoubleArray(),
        tabStopsPt = tabStops.sorted(),
        hangingPunct = hangingPunct,
    )
}

private fun extractShapeXmlBytes(zipBytes: ByteArray): ByteArray? {
    ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
        while (true) {
            val entry = zis.nextEntry ?: break
            if (!entry.isDirectory && entry.name.endsWith("shapexml.xml", ignoreCase = true)) {
                return zis.readBytes()
            }
        }
    }
    return null
}
