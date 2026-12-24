package com.photowidget.app

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import java.io.File
import android.widget.ImageView
import com.photowidget.app.data.WidgetStore
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import android.graphics.Color
import android.widget.ViewFlipper
import android.widget.FrameLayout
import android.widget.RemoteViews
import com.photowidget.app.data.Photo
import com.photowidget.app.data.Shortcut
import com.photowidget.app.data.ActionType
import com.photowidget.app.ui.TapActivity
import com.photowidget.app.ui.ConfigureActivity
import com.photowidget.app.ui.ConfigureViewModel
import com.photowidget.app.ui.RecentBorderColors
import com.photowidget.app.ui.addRecentColor
import com.photowidget.app.ui.cleanHex
import com.photowidget.app.ui.hexText
import com.photowidget.app.ui.parseHex
import com.photowidget.app.data.TapAction
import com.photowidget.app.data.WidgetConfig
import com.photowidget.app.data.cropRect
import com.photowidget.app.widget.PhotoWidget
import com.photowidget.app.widget.widgetComponent
import com.photowidget.app.widget.WidgetBox
import com.photowidget.app.widget.pickSize
import android.util.SizeF
import com.photowidget.app.data.Aspect
import com.photowidget.app.data.BackupManager
import com.photowidget.app.data.ImageStore
import com.photowidget.app.data.addSharedPhotos
import com.photowidget.app.data.cropTargetLongEdge
import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import com.photowidget.app.widget.renderPhoto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetTest {
    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun cropKeepsRatioAndStaysInside() {
        for (ratio in Aspect.entries.mapNotNull { it.ratio }) {
            for ((w, h) in listOf(1600f to 900f, 900f to 1600f, 1000f to 1000f)) {
                for (focus in listOf(0f, 0.5f, 1f)) {
                    for (zoom in listOf(1f, 2.5f, 10f)) {
                        val c = cropRect(w, h, ratio, focus, focus, zoom)
                        assertEquals(ratio, c.width / c.height, 0.001f)
                        assertTrue(c.left >= 0f && c.top >= 0f)
                        assertTrue(c.left + c.width <= w + 0.01f && c.top + c.height <= h + 0.01f)
                    }
                }
            }
        }
    }

    /** ย่อต่ำกว่า 1 เท่าได้จนเห็นทั้งใบและเล็กกว่ากรอบ โดยรูปไม่หลุดกรอบและไม่มีช่องโปร่งใส */
    @Test
    fun photoCanShrinkBelowFrame() {
        for (ratio in listOf(2f / 3f, 1f, 3f / 2f)) {
            for ((w, h) in listOf(1600f to 900f, 900f to 1600f, 1000f to 1000f, 1600f to 200f)) {
                for (focus in listOf(-1f, 0f, 0.5f, 1f, 2f)) {
                    val c = cropRect(w, h, ratio, focus, focus, 0.001f)
                    assertEquals(ratio, c.width / c.height, 0.001f)
                    assertTrue(c.width >= w * 2 - 0.5f && c.height >= h * 2 - 0.5f)
                    assertTrue(c.left <= 0.01f && c.top <= 0.01f)
                    assertTrue(c.left + c.width >= w - 0.01f && c.top + c.height >= h - 0.01f)
                }
            }
        }

        // รูป 2:1 ในกรอบจัตุรัส ซูม 0.5 = เห็นทั้งใบ: ขอบซ้าย-ขวาเดิมต้องอยู่ครบ
        val source = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.RED)
        for (y in 0 until 200) for (x in 0 until 40) {
            source.setPixel(x, y, Color.BLUE)
            source.setPixel(399 - x, y, Color.GREEN)
        }
        val whole = renderPhoto(source, Photo("x", zoom = 0.5f), 1f, 200, 0f, 0f, Color.WHITE)
        assertEquals(Color.BLUE, whole.getPixel(5, 100))
        assertEquals(Color.GREEN, whole.getPixel(194, 100))
        assertEquals(255, Color.alpha(whole.getPixel(100, 10)))

        // ย่อสุด (0.25) รูปกว้างครึ่งกรอบ และเลื่อนไปชิดขอบซ้ายได้
        val small = renderPhoto(source, Photo("x", zoom = 0.25f), 1f, 200, 0f, 0f, Color.WHITE)
        assertEquals(Color.BLUE, small.getPixel(55, 100))
        assertEquals(Color.GREEN, small.getPixel(144, 100))
        assertEquals(255, Color.alpha(small.getPixel(5, 5)))
        val moved = renderPhoto(source, Photo("x", focusX = 2f, zoom = 0.25f), 1f, 200, 0f, 0f, Color.WHITE)
        assertEquals(Color.BLUE, moved.getPixel(5, 100))
        assertEquals(Color.GREEN, moved.getPixel(94, 100))
    }

    /** รูปที่ไม่เต็มกรอบเลือกพื้นหลังใสหรือเบลอได้ และ PNG ที่ย่อลงเริ่มต้นเป็นใส */
    @Test
    fun gapBackgroundCanBeClearOrBlurred() {
        val source = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.RED)
        fun gapAlpha(photo: Photo, fit: Boolean): Int {
            val out = renderPhoto(source, photo, 1f, 200, 0f, 0f, Color.WHITE, fitWhole = fit)
            assertEquals(Color.RED, out.getPixel(100, 100))
            return Color.alpha(out.getPixel(100, 10))
        }
        val png = Photo("a.png", zoom = 0.5f)
        val jpg = Photo("a.jpg", zoom = 0.5f)
        assertEquals(0, gapAlpha(png, false))
        assertEquals(255, gapAlpha(jpg, false))
        assertEquals(255, gapAlpha(png, true))
        for (photo in listOf(png, jpg)) for (fit in listOf(false, true)) {
            assertEquals(0, gapAlpha(photo.copy(blurBackground = false), fit))
            assertEquals(255, gapAlpha(photo.copy(blurBackground = true), fit))
        }
    }

    @Test
    fun rendererMakesRoundedBitmapWithBorder() {
        val source = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.RED)
        val out = renderPhoto(source, Photo("x"), 2f / 3f, 200, 40f, 10f, Color.BLUE)
        assertEquals(200, out.width)
        assertEquals(300, out.height)
        assertEquals(0, Color.alpha(out.getPixel(0, 0)))
        assertEquals(Color.BLUE, out.getPixel(100, 3))
        assertEquals(Color.RED, out.getPixel(100, 150))
    }

    /** กลับภาพต้องได้ภาพสะท้อนของส่วนที่ crop ไว้เดิม ทั้งโหมด crop และโหมดพอดีกรอบ */
    @Test
    fun flippedPhotoIsMirrorOfSameCrop() {
        val colors = listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW)
        val source = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
        for (x in 0 until 400) for (y in 0 until 200) {
            source.setPixel(x, y, colors[x / 100] and if (y < 100) -1 else 0xFF7F7F7F.toInt())
        }
        for (fit in listOf(false, true)) {
            fun render(photo: Photo) = renderPhoto(source, photo, 1f, 200, 0f, 0f, Color.WHITE, fitWhole = fit)
            val base = Photo("x", focusX = 0.3f, focusY = 0.4f, zoom = 1.25f)
            val plain = render(base)
            val h = render(base.copy(flipX = true))
            val v = render(base.copy(flipY = true))
            val both = render(base.copy(flipX = true, flipY = true))
            // จุดห่างรอยต่อสี และอยู่ในรูปทั้งสองโหมด
            for (x in listOf(20, 75, 125, 180)) for (y in listOf(70, 130)) {
                val expected = plain.getPixel(x, y)
                assertEquals(expected, h.getPixel(199 - x, y))
                assertEquals(expected, v.getPixel(x, 199 - y))
                assertEquals(expected, both.getPixel(199 - x, 199 - y))
            }
            assertTrue(plain.getPixel(20, 70) != h.getPixel(20, 70))
            assertTrue(plain.getPixel(20, 70) != v.getPixel(20, 70))
        }
    }

    /** โหมดพอดีกรอบ (FIT) ต้องแสดงรูปเต็มใบไว้กลางกรอบและเติมพื้นหลังเบลอเต็มกรอบ (ไม่ใช้ RenderScript) */
    @Test
    fun fitWithBlurShowsFullImageAndStaysWithinMemoryLimit() {
        // รูปแนวนอนมีแถบสีน้ำเงินขอบซ้าย-ขวา และสีแดงตรงกลาง ถ้าถูก crop จะหาย
        val wide = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
        wide.eraseColor(Color.RED)
        for (x in 0 until 20) {
            for (y in 0 until 200) {
                wide.setPixel(x, y, Color.BLUE)
                wide.setPixel(399 - x, y, Color.BLUE)
            }
        }
        val out = renderPhoto(wide, Photo("x"), 1f, 200, 0f, 0f, Color.WHITE, fitWhole = true)
        assertEquals(200, out.width)
        assertEquals(200, out.height)
        // ขอบซ้ายและขวาของรูปเต็มใบยังอยู่ (ไม่โดน crop ทิ้ง)
        assertEquals(Color.BLUE, out.getPixel(4, 100))
        assertEquals(Color.BLUE, out.getPixel(195, 100))
        // พื้นหลังด้านบนและล่างไม่โปร่งใส
        assertEquals(255, Color.alpha(out.getPixel(100, 10)))
        assertEquals(255, Color.alpha(out.getPixel(100, 190)))

        // 15 รูปโหมด FIT ต้องไม่เกินเพดานหน่วยความจำของวิดเจ็ต
        writePhoto("fit.jpg")
        val id = placeWidget()
        val many = List(15) { Photo("fit.jpg") }
        WidgetStore(context).save(id, WidgetConfig(photos = many, aspect = Aspect.FIT))
        val bitmaps = renderedBitmaps(id)
        assertEquals(15, bitmaps.size)
        val screen = context.resources.displayMetrics
        val limit = screen.widthPixels.toLong() * screen.heightPixels * 4 * 3 / 2
        assertTrue(bitmaps.sumOf { it.byteCount.toLong() } <= limit)
    }

    @Test
    fun viewModelTracksUnsavedChanges() {
        val id = placeWidget()
        val initial = WidgetConfig(photos = listOf(Photo("a.jpg")), cornerDp = 12)
        WidgetStore(context).save(id, initial)
        val model = ConfigureViewModel(context)
        model.start(id)
        assertTrue(!model.hasUnsavedChanges)
        model.update { it.copy(cornerDp = 24) }
        assertTrue(model.hasUnsavedChanges)
        model.update { it.copy(cornerDp = 12) }
        assertTrue(!model.hasUnsavedChanges)
    }

    @Test
    fun hexColorParsesPastedCode() {
        assertEquals("FF8800", cleanHex("#ff8800"))
        assertEquals(0xFFFF8800.toInt(), parseHex("FF8800"))
        assertEquals("00000A", hexText(0xFF00000A.toInt()))
        assertNull(parseHex("FF8"))
    }

    @Test
    fun recentBorderColorsDedupeAndCapAtSix() {
        var list = emptyList<Int>()
        for (i in 1..8) list = addRecentColor(list, 0xFF000000.toInt() or i)
        assertEquals(6, list.size)
        assertEquals(0xFF000008.toInt(), list.first())
        // เลือกสีที่มีอยู่แล้ว ต้องเลื่อนขึ้นมาหน้าสุดโดยไม่ซ้ำ
        list = addRecentColor(list, 0xFF000004.toInt())
        assertEquals(6, list.size)
        assertEquals(0xFF000004.toInt(), list.first())
        assertEquals(list.distinct(), list)

        RecentBorderColors.record(context, Color.RED)
        RecentBorderColors.record(context, Color.BLUE)
        RecentBorderColors.record(context, Color.RED)
        assertEquals(listOf(Color.RED, Color.BLUE), RecentBorderColors.load(context))
    }

    @Test
    fun configSurvivesJson() {
        val config = WidgetConfig(
            photos = listOf(
                Photo("a.jpg", 0.25f, 0.75f, 2f),
                Photo("b.jpg", flipX = true),
                Photo("c.jpg", flipY = true, blurBackground = true),
                Photo("d.png", blurBackground = false),
            ),
            intervalSec = 60, cornerDp = 8, borderDp = 4,
            borderColor = Color.BLACK, paddingDp = 12,
            tapAction = TapAction.SHORTCUT, aspect = Aspect.PORTRAIT, shuffle = true,
            shortcut = Shortcut(ActionType.APP, "com.x", "X"),
        )
        assertEquals(config, WidgetConfig.fromJson(config.toJson()))
    }

    @Test
    fun copyStyleCopiesOnlyAppearanceAndInterval() {
        val source = WidgetConfig(
            photos = listOf(Photo("src.jpg")),
            aspect = Aspect.CIRCLE,
            cornerDp = 28,
            borderDp = 6,
            borderColor = Color.MAGENTA,
            paddingDp = 14,
            intervalSec = 30,
            shuffle = true,
            tapAction = TapAction.SHORTCUT,
            shortcut = Shortcut(ActionType.LINK, "https://a.example", "A"),
        )
        val target = WidgetConfig(
            photos = listOf(Photo("dst1.jpg"), Photo("dst2.jpg")),
            aspect = Aspect.FILL,
            cornerDp = 8,
            borderDp = 0,
            borderColor = Color.WHITE,
            paddingDp = 0,
            intervalSec = 0,
            shuffle = false,
            tapAction = TapAction.EDIT,
            shortcut = Shortcut(ActionType.DIAL, "0812345678", "Mom"),
        )
        val copied = target.copyStyleFrom(source)
        assertEquals(Aspect.CIRCLE, copied.aspect)
        assertEquals(28, copied.cornerDp)
        assertEquals(6, copied.borderDp)
        assertEquals(Color.MAGENTA, copied.borderColor)
        assertEquals(14, copied.paddingDp)
        assertEquals(30, copied.intervalSec)
        assertEquals(target.photos, copied.photos)
        assertEquals(target.shuffle, copied.shuffle)
        assertEquals(target.tapAction, copied.tapAction)
        assertEquals(target.shortcut, copied.shortcut)
    }

    @Test
    fun paddingShrinksSlideAndAppliesViewPadding() {
        writePhoto("a.jpg")
        val id = placeWidget()
        AppWidgetManager.getInstance(context).updateAppWidgetOptions(id, Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 180)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 180)
        })
        WidgetStore(context).save(id, WidgetConfig(photos = listOf(Photo("a.jpg")), paddingDp = 0))
        val unpadded = renderedBitmaps(id).single()

        WidgetStore(context).save(id, WidgetConfig(photos = listOf(Photo("a.jpg")), paddingDp = 20))
        val root = PhotoWidget.buildViews(context, id).apply(context, FrameLayout(context))
        val photoView = root.findViewById<ViewFlipper>(R.id.flipper).getChildAt(0).findViewById<ImageView>(R.id.photo)
        val padded = (photoView.drawable as BitmapDrawable).bitmap
        assertTrue(padded.width < unpadded.width)
        assertTrue(photoView.paddingLeft > 0 && photoView.paddingTop > 0)
    }

    /** RemoteViews รับเฉพาะ view บางชนิด ลอง inflate จริงทุก layout */
    @Test
    fun widgetLayoutsInflate() {
        val two = listOf(Photo("a"), Photo("b"))
        for (seconds in listOf(0, 5, 15, 30, 60, 300)) {
            val layout = PhotoWidget.layoutFor(WidgetConfig(photos = two, intervalSec = seconds))
            val view = RemoteViews(context.packageName, layout)
                .apply(context, FrameLayout(context))
            assertNotNull(view.findViewById<ViewFlipper>(R.id.flipper))
        }
        RemoteViews(context.packageName, R.layout.widget_empty).apply(context, FrameLayout(context))
        RemoteViews(context.packageName, R.layout.widget_item).apply(context, FrameLayout(context))
    }

    /** วาดวิดเจ็ตแบบที่ launcher ได้รับจริง แล้วคืนรูปทุกใบใน flipper */
    private fun renderedBitmaps(id: Int): List<Bitmap> {
        val root = PhotoWidget.buildViews(context, id).apply(context, FrameLayout(context))
        val flipper = root.findViewById<ViewFlipper>(R.id.flipper)
        return (0 until flipper.childCount).map {
            val photo = flipper.getChildAt(it).findViewById<ImageView>(R.id.photo)
            (photo.drawable as BitmapDrawable).bitmap
        }
    }

    @Test
    fun rendersEveryAspect() {
        writePhoto("a.jpg")
        val id = placeWidget()
        // จำลองการลากขยายเป็น 300x150 dp
        AppWidgetManager.getInstance(context).updateAppWidgetOptions(id, Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 300)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 150)
        })
        for (aspect in Aspect.entries) {
            WidgetStore(context).save(id, WidgetConfig(photos = listOf(Photo("a.jpg")), aspect = aspect))
            val bitmap = renderedBitmaps(id).single()
            assertEquals(aspect.ratio ?: 2f, bitmap.width.toFloat() / bitmap.height, 0.01f)
        }
    }

    /** วงกลมต้องกลมทุกขนาด 1x1 ถึง 6x6 รวมถึงกรอบที่ไม่จัตุรัส โดยไม่สนค่ามุมโค้งที่ตั้งไว้ */
    @Test
    fun circleStaysRoundAtEverySize() {
        writePhoto("a.jpg")
        val id = placeWidget()
        WidgetStore(context).save(
            id, WidgetConfig(photos = listOf(Photo("a.jpg")), aspect = Aspect.CIRCLE, cornerDp = 0),
        )
        for ((w, h) in listOf(50 to 50, 180 to 180, 400 to 400, 300 to 150)) {
            AppWidgetManager.getInstance(context).updateAppWidgetOptions(id, Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, w)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, h)
            })
            val bitmap = renderedBitmaps(id).single()
            val size = bitmap.width
            assertEquals(size, bitmap.height)
            // แนวทแยง: ขอบวงกลมอยู่ที่ 14.6% ของด้าน
            assertEquals(0, Color.alpha(bitmap.getPixel(size * 12 / 100, size * 12 / 100)))
            assertEquals(255, Color.alpha(bitmap.getPixel(size * 18 / 100, size * 18 / 100)))
            assertEquals(255, Color.alpha(bitmap.getPixel(size / 2, size * 2 / 100 + 1)))
        }
    }

    /** รูปเต็ม 15 ใบต้องรวมกันไม่เกินเพดานหน่วยความจำของวิดเจ็ต (1.5 เท่าของจอ) */
    @Test
    fun manyPhotosStayWithinBitmapLimit() {
        writePhoto("a.jpg")
        val id = placeWidget()
        val many = List(15) { Photo("a.jpg", focusX = it / 15f) }
        WidgetStore(context).save(id, WidgetConfig(photos = many, shuffle = true))
        val bitmaps = renderedBitmaps(id)
        assertEquals(15, bitmaps.size)
        val screen = context.resources.displayMetrics
        val limit = screen.widthPixels.toLong() * screen.heightPixels * 4 * 3 / 2
        assertTrue(bitmaps.sumOf { it.byteCount.toLong() } <= limit)
    }

    /** ค่า min/max อาจไม่ตรงกรอบจริง ต้องใช้ขนาดจาก OPTION_APPWIDGET_SIZES */
    @Test
    fun fillUsesExactSizesOverMinMax() {
        writePhoto("a.jpg")
        val id = placeWidget()
        AppWidgetManager.getInstance(context).updateAppWidgetOptions(id, Bundle().apply {
            putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 300)
            putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 300)
            putParcelableArrayList(
                AppWidgetManager.OPTION_APPWIDGET_SIZES,
                arrayListOf(SizeF(300f, 100f), SizeF(600f, 80f)),
            )
        })
        WidgetStore(context).save(id, WidgetConfig(photos = listOf(Photo("a.jpg"))))
        val bitmap = renderedBitmaps(id).single()
        assertEquals(3f, bitmap.width.toFloat() / bitmap.height, 0.02f)
    }

    @Test
    fun pickSizeFollowsOrientation() {
        val portrait = WidgetBox(150f, 300f)
        val landscape = WidgetBox(320f, 140f)
        assertEquals(portrait, pickSize(listOf(landscape, portrait), landscape = false))
        assertEquals(landscape, pickSize(listOf(portrait, landscape), landscape = true))
        assertNull(pickSize(emptyList(), landscape = false))
    }

    @Test
    fun sharedPhotosAreAppendedUpToTheLimit() {
        val id = placeWidget()
        WidgetStore(context).save(id, WidgetConfig(photos = List(13) { Photo("old$it") }))
        val jpeg = ByteArrayOutputStream().also {
            Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it)
        }.toByteArray()
        val uris = List(4) { Uri.parse("content://gallery/$it") }
        uris.forEach {
            shadowOf(context.contentResolver).registerInputStreamSupplier(it) { ByteArrayInputStream(jpeg) }
        }
        val blocked = Uri.parse("file:///data/data/com.photowidget.app/files/x.jpg")

        assertEquals(2, addSharedPhotos(context, id, listOf(blocked) + uris))
        assertEquals(15, WidgetStore(context).load(id).photos.size)
        assertEquals(2, File(context.filesDir, "photos").listFiles()!!.size)
        assertEquals(0, addSharedPhotos(context, id, uris))
    }

    @Test
    fun configFromVersion1StillLoads() {
        val old = """{"intervalSec":15,"cornerDp":16,"borderDp":0,"borderColor":-1,"tapAction":"NEXT","photos":[]}"""
        val loaded = WidgetConfig.fromJson(old)
        assertEquals(Aspect.FILL, loaded.aspect)
        assertEquals(0, loaded.paddingDp)
    }

    /** เวอร์ชันก่อนผูก shortcut กับรูป: ย้ายมาเป็นของทั้งวิดเจ็ต */
    @Test
    fun perPhotoShortcutMovesToWidget() {
        val old = """{"intervalSec":15,"cornerDp":16,"borderDp":0,"borderColor":-1,"tapAction":"NEXT","photos":[
            {"file":"a","focusX":0.5,"focusY":0.5,"zoom":1},
            {"file":"b","focusX":0.5,"focusY":0.5,"zoom":1,"action":{"type":"LINK","value":"x.com","label":""}}]}"""
        val config = WidgetConfig.fromJson(old)
        assertTrue(config.photos.none { it.flipX || it.flipY })
        assertEquals(TapAction.SHORTCUT, config.tapAction)
        assertEquals(Shortcut(ActionType.LINK, "x.com"), config.shortcut)
        assertEquals(config, WidgetConfig.fromJson(config.toJson()))
    }

    /** แตะเลื่อนรูปต้องวนครบทุกใบ และวาดใหม่แล้วกลับไปเริ่มรูปแรก */
    @Test
    fun tappingNextCyclesThroughEveryPhoto() {
        writePhoto("a.jpg")
        val id = placeWidget()
        val photos = List(4) { Photo("a.jpg", focusX = it / 4f) }
        WidgetStore(context).save(id, WidgetConfig(photos = photos, tapAction = TapAction.NEXT))
        PhotoWidget.update(context, id)
        val shown = List(5) {
            PhotoWidget.showNext(context, id)
            PhotoWidget.shownPhoto(context, id)
        }
        assertEquals(listOf(1, 2, 3, 0, 1), shown)
        PhotoWidget.update(context, id)
        assertEquals(0, PhotoWidget.shownPhoto(context, id))
    }

    /** แบบไม่สลับเองมีรูปเดียวในวิดเจ็ต launcher ที่ใช้ ViewFlipper เดิมต่อจึงสลับรูปเองไม่ได้ */
    @Test
    fun manualWidgetHoldsOnlyTheShownPhoto() {
        writePhoto("a.jpg")
        val id = placeWidget()
        val photos = List(3) { Photo("a.jpg", focusX = it / 3f) }
        WidgetStore(context).save(id, WidgetConfig(photos = photos, intervalSec = 0))
        PhotoWidget.update(context, id)
        assertEquals(1, renderedBitmaps(id).size)
        val shown = List(4) {
            PhotoWidget.showNext(context, id)
            PhotoWidget.shownPhoto(context, id)
        }
        assertEquals(listOf(1, 2, 0, 1), shown)
        // วาดใหม่ตอน resize ต้องคงรูปเดิมไว้
        PhotoWidget.update(context, id)
        assertEquals(1, PhotoWidget.shownPhoto(context, id))
        assertEquals(1, renderedBitmaps(id).size)
    }

    /** แบบไม่สลับเองไม่สุ่มลำดับ แม้เคยเปิดสุ่มไว้: แตะแล้วเรียงตามที่จัดไว้ และวาดใหม่แล้วรูปไม่เปลี่ยน */
    @Test
    fun manualWidgetIgnoresShuffle() {
        val colors = listOf(Color.RED, Color.GREEN, Color.BLUE, Color.BLACK, Color.WHITE, Color.YELLOW)
        colors.forEachIndexed { i, color -> writePhoto("$i.png", color) }
        val id = placeWidget()
        val photos = List(colors.size) { Photo("$it.png") }
        WidgetStore(context).save(id, WidgetConfig(photos = photos, intervalSec = 0, shuffle = true))
        PhotoWidget.update(context, id)
        fun shownColor() = renderedBitmaps(id).single().let { it.getPixel(it.width / 2, it.height / 2) }

        assertEquals(colors.first(), shownColor())
        val shown = List(colors.size + 1) {
            PhotoWidget.showNext(context, id)
            shownColor()
        }
        assertEquals(colors.drop(1) + colors.take(2), shown)
        // วาดใหม่ตอน resize ต้องคงรูปเดิมไว้
        PhotoWidget.update(context, id)
        assertEquals(shown.last(), shownColor())
    }

    /** รูป PNG ที่มีส่วนใสและส่วนโปร่งแสงครึ่งหนึ่งต้องเก็บเป็น .png และคงค่า alpha ส่วนรูปทึบต้องเป็น .jpg */
    @Test
    fun transparentPngKeepsAlphaAndOpaqueSavesAsJpeg() {
        val transparent = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888)
        transparent.eraseColor(Color.TRANSPARENT)
        for (x in 40 until 80) {
            for (y in 0 until 120) transparent.setPixel(x, y, Color.argb(128, 255, 0, 0))
        }
        for (x in 80 until 120) {
            for (y in 0 until 120) transparent.setPixel(x, y, Color.argb(255, 0, 255, 0))
        }
        val pngBytes = ByteArrayOutputStream().also {
            transparent.compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val pngUri = Uri.parse("content://gallery/alpha.png")
        shadowOf(context.contentResolver).registerInputStreamSupplier(pngUri) { ByteArrayInputStream(pngBytes) }

        val opaque = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888)
        opaque.eraseColor(Color.BLUE)
        val opaquePngBytes = ByteArrayOutputStream().also {
            opaque.compress(Bitmap.CompressFormat.PNG, 100, it)
        }.toByteArray()
        val opaqueUri = Uri.parse("content://gallery/opaque.png")
        shadowOf(context.contentResolver).registerInputStreamSupplier(opaqueUri) { ByteArrayInputStream(opaquePngBytes) }

        val store = ImageStore(context)
        val alphaName = store.import(pngUri)!!
        val opaqueName = store.import(opaqueUri)!!
        assertTrue(alphaName.endsWith(".png"))
        assertTrue(opaqueName.endsWith(".jpg"))

        val loaded = store.loadForCrop(alphaName, 1f, 120, 1f)!!
        assertEquals(0, Color.alpha(loaded.getPixel(10, 60)))
        assertEquals(128, Color.alpha(loaded.getPixel(60, 60)))
        assertEquals(255, Color.alpha(loaded.getPixel(100, 60)))

        val rendered = renderPhoto(loaded, Photo(alphaName), 1f, 120, 0f, 0f, Color.WHITE)
        assertEquals(0, Color.alpha(rendered.getPixel(10, 60)))
        assertEquals(128, Color.alpha(rendered.getPixel(60, 60)))
        assertEquals(255, Color.alpha(rendered.getPixel(100, 60)))
    }

    /** loadForCrop ต้องลดขนาด decode เมื่อรูปปลายทางเล็ก แต่ยังคงพิกเซลพอตามอัตราส่วนและ zoom */
    @Test
    fun loadForCropSubsamplesWithoutLosingDetail() {
        val dir = File(context.filesDir, "photos").apply { mkdirs() }
        val src = Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.RED)
        File(dir, "big.jpg").outputStream().use { src.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        val store = ImageStore(context)

        // กรอบจัตุรัส 300px, zoom 1x -> ต้องการด้านยาว 400px (inSampleSize = 4 -> 400×300)
        assertEquals(400, cropTargetLongEdge(1600, 1200, 1f, 300, 1f))
        val small = store.loadForCrop("big.jpg", 1f, 300, 1f)!!
        assertEquals(400, small.width)
        assertEquals(300, small.height)

        // กรอบจัตุรัส 300px, zoom 2x -> ต้องการด้านยาว 800px (inSampleSize = 2 -> 800×600)
        assertEquals(800, cropTargetLongEdge(1600, 1200, 1f, 300, 2f))
        val zoomed = store.loadForCrop("big.jpg", 1f, 300, 2f)!!
        assertEquals(800, zoomed.width)
        assertEquals(600, zoomed.height)

        // ไฟล์หาย ต้องคืน null โดยไม่ crash
        assertNull(store.loadForCrop("missing.jpg", 1f, 300, 1f))
        assertNull(store.load("missing.jpg", 300))
    }

    /** ไฟล์รูปที่หายไปต้องถูกข้าม ไม่สร้างสไลด์ว่าง และโหมดสลับเองต้องนับ/วนตรงกับรูปที่วาดได้จริง */
    @Test
    fun missingPhotoFileIsSkipped() {
        writePhoto("a.jpg")
        writePhoto("b.jpg")
        val id = placeWidget()
        WidgetStore(context).save(
            id,
            WidgetConfig(photos = listOf(Photo("a.jpg"), Photo("missing.jpg"), Photo("b.jpg")), intervalSec = 15),
        )
        assertEquals(2, renderedBitmaps(id).size)
        assertEquals(2, PhotoWidget.slideCount(context, id))
        val shown = List(3) {
            PhotoWidget.showNextLater(context, id)
            PhotoWidget.shownPhoto(context, id)
        }
        assertEquals(listOf(1, 0, 1), shown)
    }

    /** โหมดไม่สลับเมื่อมีรูปหาย ต้องข้ามรูปที่หายและวนเฉพาะรูปที่เปิดได้จริง ไม่ขึ้นวิดเจ็ตว่าง */
    @Test
    fun missingPhotoInManualModeCyclesValidSlides() {
        writePhoto("red.png", Color.RED)
        writePhoto("blue.png", Color.BLUE)
        val id = placeWidget()
        WidgetStore(context).save(
            id,
            WidgetConfig(
                photos = listOf(Photo("red.png"), Photo("missing.png"), Photo("blue.png")),
                intervalSec = 0,
            ),
        )
        fun shownColor() = renderedBitmaps(id).single().let { it.getPixel(it.width / 2, it.height / 2) }
        assertEquals(Color.RED, shownColor())
        assertEquals(2, PhotoWidget.slideCount(context, id))
        PhotoWidget.showNext(context, id)
        assertEquals(Color.BLUE, shownColor())
        PhotoWidget.showNext(context, id)
        assertEquals(Color.RED, shownColor())
    }

    /** โหมดไม่สลับถ้ามีรูปที่เปิดได้ไม่ถึง 2 รูป และวิดเจ็ตไม่ได้ว่างอยู่ ต้องไม่เรียก update() ซ้ำ */
    @Test
    fun manualSingleValidPhotoSkipsRedundantUpdate() {
        writePhoto("only.png", Color.RED)
        val id = placeWidget()
        WidgetStore(context).save(
            id,
            WidgetConfig(photos = listOf(Photo("only.png"), Photo("missing.png")), intervalSec = 0),
        )
        PhotoWidget.update(context, id)
        assertEquals(1, PhotoWidget.slideCount(context, id))

        val manager = AppWidgetManager.getInstance(context)
        fun displayedColor(): Int {
            val flipper = shadowOf(manager).getViewFor(id).findViewById<ViewFlipper>(R.id.flipper)
            val bitmap = (flipper.getChildAt(0).findViewById<ImageView>(R.id.photo).drawable as BitmapDrawable).bitmap
            return bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
        }
        assertEquals(Color.RED, displayedColor())

        // เขียนทับไฟล์ด้วยสีน้ำเงิน: ถ้า showNext ไม่เรียก update() ภาพที่แสดงอยู่ต้องยังเป็นสีแดง
        writePhoto("only.png", Color.BLUE)
        PhotoWidget.showNext(context, id)
        assertEquals(Color.RED, displayedColor())

        // ถ้าเดิมวิดเจ็ตว่างอยู่ (slideCount == 0) ต้องเรียก update() เพื่อวาดรูปที่เปิดได้ขึ้นมา
        context.getSharedPreferences("shown_photo", android.content.Context.MODE_PRIVATE)
            .edit().putInt("count_$id", 0).commit()
        PhotoWidget.showNext(context, id)
        assertEquals(Color.BLUE, displayedColor())
        assertEquals(1, PhotoWidget.slideCount(context, id))
    }

    /** ถ้ารูปหายหมดทั้งโหมดสลับเองและไม่สลับ ต้องแสดง widget_empty ที่แตะเปิดหน้าตั้งค่าได้ */
    @Test
    fun allMissingPhotosShowEmptyWidget() {
        val id = placeWidget()
        for (interval in listOf(0, 15)) {
            WidgetStore(context).save(
                id,
                WidgetConfig(photos = listOf(Photo("gone1.jpg"), Photo("gone2.jpg")), intervalSec = interval),
            )
            val view = PhotoWidget.buildViews(context, id).apply(context, FrameLayout(context))
            assertNull(view.findViewById<ViewFlipper>(R.id.flipper))
            assertEquals(0, PhotoWidget.slideCount(context, id))
        }
    }

    /** สำรองและกู้คืนไฟล์ .zip ต้องครบทั้งรูปและค่า และจับคู่ไปยังเลข id ใหม่ได้ */
    @Test
    fun backupExportImportRoundTripAndMapping() {
        writePhoto("pic1.jpg", Color.RED)
        writePhoto("pic2.png", Color.argb(128, 0, 255, 0))
        val originalId = placeWidget()
        val originalConfig = WidgetConfig(
            photos = listOf(Photo("pic1.jpg", 0.3f, 0.7f, 1.5f), Photo("pic2.png")),
            intervalSec = 30,
            cornerDp = 20,
            borderDp = 4,
            borderColor = Color.CYAN,
            paddingDp = 10,
            aspect = Aspect.FIT,
            shuffle = true,
            tapAction = TapAction.SHORTCUT,
            shortcut = Shortcut(ActionType.LINK, "https://example.com", "Ex"),
        )
        WidgetStore(context).save(originalId, originalConfig)

        val zipBytes = ByteArrayOutputStream().also { out ->
            assertEquals(1, BackupManager.exportBackup(context, out, listOf(originalId)))
        }.toByteArray()

        val imported = BackupManager.readBackup(context, ByteArrayInputStream(zipBytes))
        assertEquals(1, imported.widgets.size)
        assertEquals(originalId, imported.widgets[0].originalId)
        assertEquals(originalConfig, imported.widgets[0].config)

        val newId = 99
        shadowOf(AppWidgetManager.getInstance(context)).addBoundWidget(
            newId,
            AppWidgetProviderInfo().apply { provider = widgetComponent(context) },
        )
        assertEquals(1, BackupManager.applyMapping(context, imported, mapOf(newId to 0)))
        val restored = WidgetStore(context).load(newId)
        assertEquals(originalConfig.copy(photos = restored.photos), restored)
        assertEquals(2, restored.photos.size)
        assertTrue(restored.photos[0].file.endsWith(".jpg"))
        assertTrue(restored.photos[1].file.endsWith(".png"))
        assertTrue(ImageStore(context).isReadable(restored.photos[0].file))
        assertTrue(ImageStore(context).isReadable(restored.photos[1].file))
        // ไฟล์รูปของวิดเจ็ตใหม่ต้องไม่ทับชื่อเดิม
        assertTrue(restored.photos[0].file != "pic1.jpg")
    }

    /** ไฟล์สำรองที่พยายาม zip slip หรือเกินขนาดจำกัดต้องถูกปฏิเสธ */
    @Test
    fun backupRejectsZipSlipAndOversize() {
        assertNull(BackupManager.safePhotoName("photos/../evil.jpg"))
        assertNull(BackupManager.safePhotoName("photos/sub/evil.jpg"))
        assertNull(BackupManager.safePhotoName("other/a.jpg"))
        assertEquals("abc-123.png", BackupManager.safePhotoName("photos/abc-123.png"))

        val slipZip = ByteArrayOutputStream().also { out ->
            java.util.zip.ZipOutputStream(out).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("photos/../evil.jpg"))
                zip.write("bad".toByteArray())
                zip.closeEntry()
            }
        }.toByteArray()
        val slipFailed = runCatching {
            BackupManager.readBackup(context, ByteArrayInputStream(slipZip))
        }.isFailure
        assertTrue(slipFailed)

        val bigZip = ByteArrayOutputStream().also { out ->
            java.util.zip.ZipOutputStream(out).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("photos/big.jpg"))
                zip.write(ByteArray(2048))
                zip.closeEntry()
            }
        }.toByteArray()
        val sizeFailed = runCatching {
            BackupManager.readBackup(context, ByteArrayInputStream(bigZip), maxFileBytes = 1024L)
        }.isFailure
        assertTrue(sizeFailed)
    }

    @Test
    fun tappingAnyPhotoRunsTheWidgetShortcut() {
        val id = placeWidget()
        fun tap(shortcut: Shortcut?): Intent {
            WidgetStore(context).save(
                id,
                WidgetConfig(
                    photos = listOf(Photo("a"), Photo("b")),
                    tapAction = TapAction.SHORTCUT,
                    shortcut = shortcut,
                ),
            )
            val intent = Intent(context, TapActivity::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            val activity = Robolectric.buildActivity(TapActivity::class.java, intent).create().get()
            assertTrue(activity.isFinishing)
            return shadowOf(activity).nextStartedActivity
        }

        assertEquals("https://example.com/a", tap(Shortcut(ActionType.LINK, "example.com/a")).dataString)
        assertEquals(Intent.ACTION_DIAL, tap(Shortcut(ActionType.DIAL, "081-234 5678")).action)
        assertEquals("smsto", tap(Shortcut(ActionType.SMS, "0812345678")).data!!.scheme)
        // แอปถูกลบ หรือยังไม่ได้ตั้ง shortcut -> เปิดหน้าตั้งค่า
        for (shortcut in listOf(Shortcut(ActionType.APP, "no.such.app"), null)) {
            assertEquals(ConfigureActivity::class.java.name, tap(shortcut).component!!.className)
        }
    }

    private fun writePhoto(name: String, color: Int = Color.GREEN) {
        val dir = File(context.filesDir, "photos").apply { mkdirs() }
        val source = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888)
        source.eraseColor(color)
        val format = if (name.endsWith(".png")) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        File(dir, name).outputStream().use { source.compress(format, 90, it) }
    }

    private fun placeWidget(): Int {
        shadowOf(AppWidgetManager.getInstance(context)).addBoundWidget(1, AppWidgetProviderInfo().apply {
            provider = widgetComponent(context)
        })
        return 1
    }
}
