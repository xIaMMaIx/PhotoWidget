package com.photowidget.app

import android.app.Application
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import com.photowidget.app.data.Aspect
import com.photowidget.app.data.Photo
import com.photowidget.app.data.WidgetConfig
import com.photowidget.app.data.WidgetStore
import com.photowidget.app.ui.ConfigureActivity
import com.photowidget.app.ui.MainActivity
import com.photowidget.app.widget.widgetComponent
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w400dp-h860dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConfigureScreenTest {
    @get:Rule
    val compose = createEmptyComposeRule()
    private val context: Application = RuntimeEnvironment.getApplication()
    private lateinit var activity: ActivityScenario<out ComponentActivity>

    private fun open(photos: Int) {
        val names = List(photos) { "p$it.png" }
        val dir = File(context.filesDir, "photos").apply { mkdirs() }
        names.forEachIndexed { i, name ->
            val bitmap = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.HSVToColor(floatArrayOf(i * 40f, .7f, .8f)))
            for (x in 0 until 80) for (y in 0 until 200) bitmap.setPixel(x, y, Color.BLACK)
            File(dir, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        shadowOf(AppWidgetManager.getInstance(context)).addBoundWidget(
            1, AppWidgetProviderInfo().apply { provider = widgetComponent(context) },
        )
        WidgetStore(context).save(1, WidgetConfig(photos = names.map { Photo(it) }))
        // factory เก็บ Application ของเทสต์แรกไว้แบบ static ถ้าไม่ล้าง ViewModel จะอ่านรูปของเทสต์ก่อนหน้า
        ViewModelProvider.AndroidViewModelFactory::class.java.declaredFields
            .single { it.type == ViewModelProvider.AndroidViewModelFactory::class.java }
            .apply { isAccessible = true }
            .set(null, null)
        activity = ActivityScenario.launch(
            Intent(context, ConfigureActivity::class.java).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 1),
        )
        compose.waitForIdle()
    }

    @After
    fun close() {
        if (::activity.isInitialized) activity.close()
    }

    /** เก็บภาพไว้ดูด้วยตาที่ app/build/ui */
    private fun shot(name: String) {
        lateinit var bitmap: Bitmap
        activity.onActivity {
            val view = it.window.decorView
            bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bitmap))
        }
        val file = File("build/ui/$name.png").apply { parentFile!!.mkdirs() }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun tab(label: String) = compose.onNode(
        hasText(label).and(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)),
    )

    private fun swipePage(left: Boolean) {
        compose.onRoot().performTouchInput {
            val y = height * .8f
            val from = width * if (left) .85f else .15f
            swipe(Offset(from, y), Offset(width - from, y), 200)
        }
        compose.waitForIdle()
    }

    @Test
    fun swipingMovesBetweenEveryTab() {
        open(2)
        tab("รูป").assertIsSelected()
        shot("0-photos")
        listOf("กรอบ", "การทำงาน").forEachIndexed { i, label ->
            swipePage(left = true)
            tab(label).assertIsSelected()
            shot("${i + 1}-tab")
        }
        swipePage(left = false)
        tab("กรอบ").assertIsSelected()
        tab("รูป").performClick()
        compose.waitForIdle()
        tab("รูป").assertIsSelected()
        compose.onNodeWithText("กลับซ้าย-ขวา").assertIsDisplayed()
    }

    /** แถวรูปย่อที่ยาวต้องเลื่อนเอง ไม่พาไปแท็บอื่นแม้ปัดต่อเมื่อสุดแถว */
    @Test
    fun swipingLongThumbnailRowKeepsTab() {
        open(9)
        compose.onNodeWithText("รูปภาพ 9/15", substring = true).assertIsDisplayed()
        val y = compose.onNodeWithContentDescription("รูปที่ 1").fetchSemanticsNode().boundsInRoot.center.y
        repeat(5) {
            compose.onRoot().performTouchInput { swipe(Offset(width * .85f, y), Offset(width * .15f, y), 200) }
            compose.waitForIdle()
        }
        compose.onNodeWithContentDescription("เพิ่มรูป").assertIsDisplayed()
        tab("รูป").assertIsSelected()
    }

    /** แตะเพิ่มทีละหนึ่ง กดค้างให้วิ่ง และการปัดที่เริ่มบนปุ่มต้องเปลี่ยนแท็บโดยไม่แก้ค่า */
    @Test
    fun numberStepperTapsHoldsAndLetsSwipeThrough() {
        open(1)
        tab("กรอบ").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("เพิ่มมุมโค้ง").performClick()
        compose.onNodeWithContentDescription("มุมโค้ง 17 dp").assertIsDisplayed()
        compose.onNodeWithContentDescription("เพิ่มมุมโค้ง").performTouchInput { longClick(durationMillis = 5000) }
        compose.onNodeWithContentDescription("มุมโค้ง 48 dp").assertIsDisplayed()
        compose.onNodeWithContentDescription("ลดมุมโค้ง").performTouchInput {
            swipe(center, Offset(-width * 5f, centerY), 200)
        }
        compose.waitForIdle()
        tab("การทำงาน").assertIsSelected()
        tab("กรอบ").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("มุมโค้ง 48 dp").assertIsDisplayed()
    }

    /** แตะตัวเลขแล้วพิมพ์: มีผลทันที เกินช่วงใช้ค่าสูงสุด ว่างไว้ใช้ค่าเดิม */
    @Test
    fun numberCanBeTyped() {
        open(1)
        tab("กรอบ").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("มุมโค้ง 16 dp").performClick()
        val input = compose.onNodeWithContentDescription("พิมพ์มุมโค้ง")
        input.assertIsFocused()
        // เลข 16 ถูกเลือกไว้ พิมพ์แล้วจึงทับทั้งหมด
        input.performTextInput("30")
        input.assertTextEquals("30")
        shot("typing")
        compose.onNodeWithContentDescription("เพิ่มมุมโค้ง").performClick()
        input.assertTextEquals("31")
        input.performImeAction()
        compose.onNodeWithContentDescription("มุมโค้ง 31 dp").assertIsDisplayed()

        compose.onNodeWithContentDescription("มุมโค้ง 31 dp").performClick()
        input.performTextReplacement("99")
        input.performImeAction()
        compose.onNodeWithContentDescription("มุมโค้ง 48 dp").assertIsDisplayed()

        compose.onNodeWithContentDescription("มุมโค้ง 48 dp").performClick()
        input.performTextReplacement("")
        // แตะช่องอื่นถือว่าพิมพ์เสร็จ
        compose.onNodeWithContentDescription("ระยะขอบ 0 dp").performClick()
        compose.onNodeWithContentDescription("มุมโค้ง 48 dp").assertIsDisplayed()
        compose.onNodeWithContentDescription("พิมพ์ระยะขอบ").assertIsFocused()
    }

    /** เลือกสีตอนยังไม่มีเส้นขอบ เริ่มที่หนา 1 และไม่แก้ความหนาที่ตั้งไว้แล้ว */
    @Test
    fun pickingColorStartsThinBorder() {
        open(1)
        tab("กรอบ").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("#88C0D0").performClick()
        compose.onNodeWithContentDescription("เส้นขอบ 1 dp").assertIsDisplayed()
        compose.onNodeWithContentDescription("เพิ่มเส้นขอบ").performClick()
        compose.onNodeWithContentDescription("#E59AA8").performClick()
        compose.onNodeWithContentDescription("เส้นขอบ 2 dp").assertIsDisplayed()
    }

    /** หน้าหลักวางวิดเจ็ตสองคอลัมน์ */
    @Test
    fun mainScreenShowsWidgetsInTwoColumns() {
        open(2)
        activity.close()
        for (id in 2..5) {
            shadowOf(AppWidgetManager.getInstance(context)).addBoundWidget(
                id, AppWidgetProviderInfo().apply { provider = widgetComponent(context) },
            )
            WidgetStore(context).save(id, WidgetConfig(photos = List(id + 10) { Photo("p${id % 2}.png") }, aspect = Aspect.FIT))
        }
        shadowOf(AppWidgetManager.getInstance(context)).setRequestPinAppWidgetSupported(true)
        compose.mainClock.autoAdvance = false
        activity = ActivityScenario.launch(MainActivity::class.java)
        repeat(8) {
            compose.mainClock.advanceTimeBy(if (it == 0) 300 else 80)
            shot("fab-$it")
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        compose.waitUntil(5000) { compose.onAllNodesWithText("พอดีกรอบ").fetchSemanticsNodes().size == 4 }
        shot("main")
        fun bounds(count: Int) = compose.onNodeWithText("$count รูป").fetchSemanticsNode().boundsInRoot
        assertEquals(bounds(2).top, bounds(12).top)
        assertTrue(bounds(12).left > bounds(2).right)
        assertEquals(bounds(2).left, bounds(13).left)
        assertTrue(bounds(13).top > bounds(2).bottom)
        val add = compose.onNodeWithContentDescription("เพิ่มวิดเจ็ต").assertIsDisplayed().assertHasClickAction()
            .fetchSemanticsNode().boundsInRoot
        val screen = compose.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue(add.left > screen.width * .7f && add.top > screen.height * .8f)
        // หัวข้อกับปุ่มในกลุ่มเดียวกันต้องไม่ซ้อนกัน
        fun box(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot
        assertTrue(box("ธีม").bottom <= box("ตามระบบ").top)
        assertTrue(box("สำรองและกู้คืน").bottom <= box("กู้คืนข้อมูล").top)
    }

    /** แคปซูลกับการกลับภาพต้องเคลื่อนเป็นลำดับ ไม่กระโดด */
    @Test
    fun flipAndTabsAnimate() {
        open(2)
        tab("กรอบ").performClick()
        compose.onNodeWithContentDescription("เพิ่มเส้นขอบ").performClick()
        compose.onNodeWithContentDescription("รหัสสี").performTextReplacement("#3c7a5b")
        compose.onNodeWithText("Custom").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("เส้นขอบ 1 dp").assertIsDisplayed()
        compose.onNodeWithText("3C7A5B").assertIsDisplayed()
        shot("custom")
        tab("รูป").performClick()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("กลับซ้าย-ขวา").performClick()
        compose.mainClock.advanceTimeBy(96)
        shot("flip-mid")
        compose.mainClock.advanceTimeBy(1500)
        shot("flip-end")
        tab("กรอบ").performClick()
        compose.mainClock.advanceTimeBy(112)
        shot("tab-mid")
        compose.mainClock.advanceTimeBy(1500)
        tab("กรอบ").assertIsSelected()
        tab("รูป").assertIsNotSelected()
        val mid = File("build/ui/flip-mid.png").readBytes()
        assertTrue(!mid.contentEquals(File("build/ui/flip-end.png").readBytes()))
    }
}
