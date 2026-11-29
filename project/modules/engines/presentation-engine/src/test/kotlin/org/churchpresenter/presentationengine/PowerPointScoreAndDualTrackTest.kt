package org.churchpresenter.presentationengine

import org.apache.poi.ddf.EscherClientAnchorRecord
import org.apache.poi.ddf.EscherComplexProperty
import org.apache.poi.ddf.EscherPropertyTypes
import org.apache.poi.ddf.EscherTertiaryOptRecord
import org.apache.poi.hslf.usermodel.HSLFSlideShow
import org.apache.poi.sl.draw.DrawFactory
import org.apache.poi.sl.draw.DrawTextShape
import org.apache.poi.sl.draw.Drawable
import org.apache.poi.util.Units
import org.apache.poi.xslf.usermodel.XMLSlideShow
import org.apache.xmlbeans.XmlObject
import org.churchpresenter.presentationengine.fonts.SlideFontRegistry
import org.churchpresenter.presentationengine.pptx.EmbeddedPowerPointFonts
import org.churchpresenter.presentationengine.pptx.KernedParagraph
import org.churchpresenter.presentationengine.pptx.PowerPointDeckSupport
import org.churchpresenter.presentationengine.pptx.SlideDrawFactory
import org.churchpresenter.presentationengine.pptx.preferEquationFallbacks
import org.openxmlformats.schemas.presentationml.x2006.main.CTShape
import java.awt.Color
import java.awt.Font
import java.awt.Rectangle
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.Charset
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.xml.namespace.QName
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PowerPointScoreAndDualTrackTest {

    private lateinit var temp: File
    private lateinit var originalCacheBase: File
    private val externalPdfProperty = "churchpresenter.pptx.externalPdf"
    private var originalExternalPdfPreference: String? = null

    @BeforeTest
    fun setUp() {
        temp = Files.createTempDirectory("cp-dual-track-score").toFile()
        originalCacheBase = PowerPointDocumentPdf.cacheBaseDir
        originalExternalPdfPreference = System.getProperty(externalPdfProperty)
        PowerPointDocumentPdf.cacheBaseDir = File(temp, "pdf-cache")
        PowerPointDocumentPdf.clearFailureCache()
        PowerPointDocumentPdf.converterOverride = null
    }

    @AfterTest
    fun tearDown() {
        PowerPointDocumentPdf.converterOverride = null
        PowerPointDocumentPdf.cacheBaseDir = originalCacheBase
        PowerPointDocumentPdf.clearFailureCache()
        originalExternalPdfPreference?.let { System.setProperty(externalPdfProperty, it) }
            ?: System.clearProperty(externalPdfProperty)
        temp.deleteRecursively()
    }

    @Test
    fun `Track A uses cached native PDF for static PPS decks and falls back on mismatch`() {
        System.setProperty(externalPdfProperty, "true")
        val pps = File(temp, "hymn.pps")
        HSLFSlideShow().use { ppt ->
            ppt.createSlide().createAutoShape().apply {
                anchor = Rectangle(20, 20, 120, 80)
                fillColor = Color.BLUE
            }
            pps.outputStream().use(ppt::write)
        }

        val converterCalls = AtomicInteger(0)
        PowerPointDocumentPdf.converterOverride = { _, workDir ->
            converterCalls.incrementAndGet()
            Fixtures.createPdf(workDir, pages = 1, name = "exported.pdf")
        }

        val deck = assertIs<LoadResult.Success>(PresentationLoader.load(pps)).deck
        DeckRasterizer(deck, targetWidthPx = 320).use { rasterizer ->
            assertEquals(320, rasterizer.renderFinalFrame(0).width)
        }
        // Second open must hit the disk PDF cache without calling the converter again.
        DeckRasterizer(deck, targetWidthPx = 320).use { rasterizer ->
            assertEquals(320, rasterizer.renderFinalFrame(0).width)
        }
        assertEquals(1, converterCalls.get(), "cached PDF should avoid repeated Office conversions")

        if (System.getProperty("os.name").startsWith("Mac", ignoreCase = true)) {
            System.clearProperty(externalPdfProperty)
            PowerPointDocumentPdf.cacheBaseDir = File(temp, "mac-native-first")
            DeckRasterizer(deck, targetWidthPx = 320).use { rasterizer ->
                assertEquals(Color.BLUE.rgb, rasterizer.renderFinalFrame(0).getRGB(20, 20))
            }
            assertEquals(1, converterCalls.get(), "a renderable Mac slide must not invoke Office conversion")
            System.setProperty(externalPdfProperty, "true")
        }

        // A mismatched PDF page count must fall back seamlessly to the in-JVM POI renderer.
        PowerPointDocumentPdf.cacheBaseDir = File(temp, "pdf-cache-mismatch")
        PowerPointDocumentPdf.converterOverride = { _, workDir ->
            Fixtures.createPdf(workDir, pages = 3, name = "wrong-count.pdf")
        }
        DeckRasterizer(deck, targetWidthPx = 320).use { rasterizer ->
            assertEquals(320, rasterizer.renderFinalFrame(0).width)
        }
    }

    @Test
    fun `macOS does not reuse PDFs produced before the renderer change`() {
        if (!System.getProperty("os.name").startsWith("Mac", ignoreCase = true)) return

        val pps = File(temp, "old-export.pps").apply { writeText("presentation") }
        val cache = PowerPointDocumentPdf.cacheFile(pps)
        val legacyDirectory = File(PowerPointDocumentPdf.cacheBaseDir, cache.parentFile.name)
        Fixtures.createPdf(legacyDirectory.apply { mkdirs() }, pages = 3, name = "deck.pdf")

        val calls = AtomicInteger()
        PowerPointDocumentPdf.converterOverride = { _, workDir ->
            calls.incrementAndGet()
            Fixtures.createPdf(workDir, pages = 1, name = "exported.pdf")
        }

        assertEquals(cache, PowerPointDocumentPdf.convertOrNull(pps))
        assertEquals(cache, PowerPointDocumentPdf.convertOrNull(pps))
        assertEquals(1, calls.get())
    }

    @Test
    fun `OOXML odttf GUID obfuscated embedded fonts are decoded and indexed per deck`() {
        val fontBytes = checkNotNull(javaClass.getResourceAsStream("/fonts/OpenSans-Regular.ttf")).use { it.readBytes() }
        val guid = "12345678-9ABC-DEF0-1234-56789ABCDEF0"
        val obfuscated = checkNotNull(EmbeddedPowerPointFonts.deobfuscateOdttf("$guid.odttf", fontBytes))
        // XOR obfuscation is symmetric: applying deobfuscation twice restores the original bytes.
        val restored = checkNotNull(EmbeddedPowerPointFonts.deobfuscateOdttf("/ppt/fonts/{$guid}.odttf", obfuscated))
        assertTrue(fontBytes.contentEquals(restored))

        val pptx = Fixtures.createPptx(temp, listOf("1 3 5 5" to ""))
        Fixtures.addEmbeddedFontPart(pptx, "$guid.odttf", obfuscated)
        PowerPointDeckSupport.open(pptx).use { show ->
            val deckFonts = PowerPointDeckSupport.embeddedFontsFor(show)
            assertTrue(deckFonts.containsKey("open sans"), "per-deck map must contain decoded odttf font")
        }
    }

    @Test
    fun `explicit horizontal tab stops advance text past the configured tab coordinate`() {
        fun rightmostInkX(withExplicitTab: Boolean): Int {
            XMLSlideShow().use { ppt ->
                val box = ppt.createSlide().createTextBox()
                box.anchor = Rectangle(0, 0, 500, 80)
                box.leftInset = 0.0
                box.rightInset = 0.0
                box.clearText()
                val paragraph = box.addNewTextParagraph()
                if (withExplicitTab) {
                    val pPr = paragraph.xmlObject.pPr ?: paragraph.xmlObject.addNewPPr()
                    val tab = pPr.addNewTabLst().addNewTab()
                    tab.pos = Units.toEMU(260.0)
                }
                val run = paragraph.addNewTextRun()
                run.setText(if (withExplicitTab) "1\t5" else "1 5")
                run.fontSize = 20.0
                run.fontFamily = Font.SANS_SERIF

                val canvas = BufferedImage(500, 80, BufferedImage.TYPE_INT_ARGB)
                val graphics = canvas.createGraphics()
                try {
                    graphics.setRenderingHint(Drawable.DRAW_FACTORY, SlideDrawFactory)
                    DrawFactory.getInstance(graphics).getDrawable(box).draw(graphics)
                } finally {
                    graphics.dispose()
                }
                return (canvas.width - 1 downTo 0).firstOrNull { x ->
                    (0 until canvas.height).any { y -> canvas.getRGB(x, y) ushr 24 != 0 }
                } ?: -1
            }
        }

        val plainX = rightmostInkX(withExplicitTab = false)
        val tabbedX = rightmostInkX(withExplicitTab = true)
        assertTrue(tabbedX >= 255, "tabbed glyph should align near 260pt tab stop (got $tabbedX)")
        assertTrue(tabbedX > plainX + 180, "tabbed text ($tabbedX) should advance well past plain ($plainX)")
    }

    @Test
    fun `normAutofit fontScale and lnSpcReduction shrink lyric text height`() {
        fun measureHeight(applyAutofit: Boolean): Double {
            XMLSlideShow().use { ppt ->
                val box = ppt.createSlide().createTextBox()
                box.anchor = Rectangle(0, 0, 400, 200)
                box.clearText()
                repeat(3) {
                    box.addNewTextParagraph().addNewTextRun().apply {
                        setText("奇异恩典何等甘甜")
                        fontSize = 24.0
                        fontFamily = Font.SANS_SERIF
                    }
                }
                if (applyAutofit) {
                    val bodyPr = (box.xmlObject as CTShape).txBody.bodyPr
                    val autofit = bodyPr.addNewNormAutofit()
                    autofit.fontScale = 60_000
                    autofit.lnSpcReduction = 20_000
                }
                val graphics = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics()
                try {
                    graphics.setRenderingHint(Drawable.DRAW_FACTORY, SlideDrawFactory)
                    val drawable = DrawFactory.getInstance(graphics).getDrawable(box) as DrawTextShape
                    return drawable.getTextHeight(graphics)
                } finally {
                    graphics.dispose()
                }
            }
        }

        val normal = measureHeight(applyAutofit = false)
        val shrunk = measureHeight(applyAutofit = true)
        assertTrue(shrunk < normal * 0.65, "autofit shrunk height ($shrunk) must be well below normal ($normal)")
    }

    @Test
    fun `legacy binary PPT notation accent box lifts baseline inside tight overlay anchor`() {
        HSLFSlideShow().use { ppt ->
            val slide = ppt.createSlide()
            val box = slide.createTextBox()
            box.anchor = Rectangle(10, 40, 120, 14)
            box.topInset = 0.0
            box.bottomInset = 0.0
            box.text = "A"
            val run = box.textParagraphs.single().textRuns.single()
            run.fontSize = 36.0
            run.fontFamily = "SimpMusic Accent"

            val canvas = BufferedImage(160, 100, BufferedImage.TYPE_INT_ARGB)
            val graphics = canvas.createGraphics()
            try {
                graphics.setRenderingHint(Drawable.DRAW_FACTORY, SlideDrawFactory)
                DrawFactory.getInstance(graphics).getDrawable(box).draw(graphics)
            } finally {
                graphics.dispose()
            }
            val topInk = (0 until canvas.height).firstOrNull { y ->
                (0 until canvas.width).any { x -> canvas.getRGB(x, y) ushr 24 != 0 }
            }
            assertNotNull(topInk, "notation glyph should render")
            assertTrue(topInk < 40, "lifted baseline should draw above the tight box bottom (topInk=$topInk)")
        }
    }

    @Test
    fun `WMF GB18030 mojibake Chinese font names are recovered cleanly`() {
        val gb18030 = Charset.forName("GB18030")
        val mojibakeSong = String("宋体".toByteArray(gb18030), Charsets.ISO_8859_1)
        val mojibakeYahei = String("微软雅黑".toByteArray(gb18030), Charsets.ISO_8859_1)
        assertEquals("宋体", SlideFontRegistry.cleanTypeface(mojibakeSong))
        assertEquals("微软雅黑", SlideFontRegistry.cleanTypeface(mojibakeYahei))
    }

    @Test
    fun `equation fallback also promotes grouped shapes for fractional time signatures`() {
        val xml = XmlObject.Factory.parse(
            """
            <p:spTree xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                      xmlns:m="http://schemas.openxmlformats.org/officeDocument/2006/math"
                      xmlns:mc="http://schemas.openxmlformats.org/markup-compatibility/2006">
                <mc:AlternateContent>
                    <mc:Choice Requires="m"><p:sp><m:oMath/></p:sp></mc:Choice>
                    <mc:Fallback><p:grpSp id="time-sig"/></mc:Fallback>
                </mc:AlternateContent>
            </p:spTree>
            """.trimIndent()
        )
        preferEquationFallbacks(xml)
        xml.newCursor().use { cursor ->
            cursor.toFirstChild()
            cursor.toFirstChild()
            assertEquals("grpSp", cursor.name.localPart)
            assertEquals("time-sig", cursor.getAttributeText(QName("id")))
        }
    }

    @Test
    fun `16-byte HSLF OfficeArtClientAnchor RectStruct restores full-slide coordinates`() {
        val pptFile = File(temp, "large-anchor.ppt")
        HSLFSlideShow().use { ppt ->
            val shape = ppt.createSlide().createAutoShape()
            shape.anchor = Rectangle(10, 10, 50, 50)
            shape.fillColor = Color.BLUE
            val ca = checkNotNull(shape.spContainer.getChildById(EscherClientAnchorRecord.RECORD_ID) as? EscherClientAnchorRecord)
            val payload = java.nio.ByteBuffer.allocate(24).order(java.nio.ByteOrder.LITTLE_ENDIAN).apply {
                putShort(0) // version/instance
                putShort(EscherClientAnchorRecord.RECORD_ID)
                putInt(16) // 16-byte RectStruct payload
                putInt(-24) // left = -3.0pt
                putInt(0) // top = 0.0pt
                putInt(5760) // right = 720.0pt
                putInt(3240) // bottom = 405.0pt
            }.array()
            ca.fillFields(payload, 0, org.apache.poi.ddf.DefaultEscherRecordFactory())
            pptFile.outputStream().use(ppt::write)
        }

        PowerPointDeckSupport.open(pptFile).use { opened ->
            val anchor = opened.slides.single().shapes.single().anchor
            assertEquals(-3.0, anchor.x, 0.01)
            assertEquals(0.0, anchor.y, 0.01)
            assertEquals(723.0, anchor.width, 0.01)
            assertEquals(405.0, anchor.height, 0.01)
        }
    }

    @Test
    fun `companion Fonts folder next to presentation library is discovered automatically`() {
        val libRoot = File(temp, "hymn-library").apply { mkdirs() }
        val fontsDir = File(libRoot, "Fonts").apply { mkdirs() }
        val deckDir = File(libRoot, "01 Hymns").apply { mkdirs() }
        val fontBytes = checkNotNull(javaClass.getResourceAsStream("/fonts/OpenSans-Regular.ttf")).use { it.readBytes() }
        File(fontsDir, "CompanionScoreTest.ttf").writeBytes(fontBytes)
        val deckFile = File(deckDir, "001.pps").apply { writeText("placeholder") }

        SlideFontRegistry.registerDeckDirectoryFonts(deckFile)
        assertNotNull(SlideFontRegistry.findSystemFontFile("CompanionScoreTest", wantBold = false))
    }

    @Test
    fun `binary PPS metroBlob applies per-character spacing across CR-terminated paragraphs`() {
        fun zipShapeXml(xml: String): ByteArray {
            val out = ByteArrayOutputStream()
            ZipOutputStream(out).use { zos ->
                zos.putNextEntry(ZipEntry("drs/shapexml.xml"))
                zos.write(xml.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            return out.toByteArray()
        }

        fun layoutSingleLine(attachMetroBlob: Boolean, spcHundredths: Int): Boolean {
            HSLFSlideShow().use { ppt ->
                val box = ppt.createSlide().createTextBox()
                box.anchor = Rectangle(0, 0, 100, 100)
                box.leftInset = 0.0
                box.rightInset = 0.0
                // Two paragraphs so paragraph 0 terminates with `\r` in TextCharsAtom.
                box.setText("ABCDEFGH\rXY")
                box.textParagraphs.forEach { p ->
                    p.textRuns.forEach { r ->
                        r.fontSize = 24.0
                        r.fontFamily = Font.MONOSPACED
                    }
                }
                if (attachMetroBlob) {
                    val xml = """
                        <p:sp xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                              xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                          <p:txBody>
                            <a:bodyPr/>
                            <a:lstStyle/>
                            <a:p><a:pPr hangingPunct="1"/><a:r><a:rPr spc="$spcHundredths"/><a:t>        </a:t></a:r></a:p>
                            <a:p><a:pPr hangingPunct="1"/><a:r><a:rPr spc="0"/><a:t>  </a:t></a:r></a:p>
                          </p:txBody>
                        </p:sp>
                    """.trimIndent()
                    val tertiary = (box.spContainer.getChildById(EscherTertiaryOptRecord.RECORD_ID) as? EscherTertiaryOptRecord)
                        ?: EscherTertiaryOptRecord().also {
                            it.recordId = EscherTertiaryOptRecord.RECORD_ID
                            box.spContainer.addChildRecord(it)
                        }
                    val zipBytes = zipShapeXml(xml)
                    val metroProp = EscherComplexProperty(EscherPropertyTypes.GROUPSHAPE__METROBLOB, false, zipBytes.size).apply {
                        setComplexData(zipBytes)
                    }
                    tertiary.addEscherProperty(metroProp)
                }
                val graphics = BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB).createGraphics()
                try {
                    graphics.setRenderingHint(Drawable.DRAW_FACTORY, SlideDrawFactory)
                    val kp = KernedParagraph(box.textParagraphs[0])
                    kp.layOut(graphics)
                    return kp.isSingleLine
                } finally {
                    graphics.dispose()
                }
            }
        }

        assertTrue(
            !layoutSingleLine(attachMetroBlob = false, spcHundredths = 0),
            "uncondensed text should wrap inside 100pt box",
        )
        assertTrue(
            layoutSingleLine(attachMetroBlob = true, spcHundredths = -600),
            "metroBlob condensed spacing (-6pt) must keep CR-terminated paragraph on a single line",
        )
    }

    @Test
    fun `OOXML lstStyle hangingPunct keeps trailing CJK punctuation on the same line`() {
        fun isSingleLine(enableHangingPunct: Boolean): Boolean {
            XMLSlideShow().use { ppt ->
                val box = ppt.createSlide().createTextBox()
                box.leftInset = 0.0
                box.rightInset = 0.0
                box.clearText()
                val ct = box.xmlObject as CTShape
                val lstStyle = ct.txBody.lstStyle ?: ct.txBody.addNewLstStyle()
                val lvl1 = lstStyle.lvl1PPr ?: lstStyle.addNewLvl1PPr()
                lvl1.hangingPunct = enableHangingPunct

                val para = box.addNewTextParagraph()
                val run = para.addNewTextRun()
                run.setText("一二三四五，")
                run.fontSize = 32.0
                run.fontFamily = Font.SANS_SERIF

                // Five 32pt chars = 160pt; with `，` total is ~192pt, so 170pt forces wrap unless hangingPunct allows `，` to hang.
                box.anchor = Rectangle(0, 0, 170, 120)

                val graphics = BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB).createGraphics()
                try {
                    graphics.setRenderingHint(Drawable.DRAW_FACTORY, SlideDrawFactory)
                    val kp = KernedParagraph(para)
                    kp.layOut(graphics)
                    return kp.isSingleLine
                } finally {
                    graphics.dispose()
                }
            }
        }

        assertTrue(!isSingleLine(enableHangingPunct = false), "without hangingPunct, trailing CJK comma should wrap")
        assertTrue(isSingleLine(enableHangingPunct = true), "with lstStyle hangingPunct=1, trailing CJK comma must hang on one line")
    }
}
