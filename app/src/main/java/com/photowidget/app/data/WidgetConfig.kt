package com.photowidget.app.data

import android.content.Context
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject

const val MAX_PHOTOS = 15

/** SHORTCUT = แตะรูปไหนก็ทำ [WidgetConfig.shortcut] */
enum class TapAction { NEXT, EDIT, SHORTCUT }

/** อัตราส่วนของรูป null = เต็มกรอบวิดเจ็ตตามขนาดจริง */
enum class Aspect(val ratio: Float?, val label: String) {
    FILL(null, "เต็มกรอบ"),
    SQUARE(1f, "1:1"),
    LANDSCAPE(3f / 2f, "3:2"),
    PORTRAIT(2f / 3f, "2:3"),

    /** ไม่ใช้ cornerDp: โค้งครึ่งหนึ่งของความกว้างเสมอ จึงกลมทุกขนาดวิดเจ็ต */
    CIRCLE(1f, "วงกลม"),

    /** แสดงรูปทั้งใบกลางกรอบ พร้อมพื้นหลังรูปเดียวกันที่ขยายเต็มและเบลอ */
    FIT(null, "พอดีกรอบ"),
}

/** shortcut ของวิดเจ็ต */
enum class ActionType(val label: String) { APP("เปิดแอป"), LINK("ลิงก์"), DIAL("โทร"), SMS("ข้อความ") }

/** [value] คือ package, ลิงก์ หรือเบอร์ ส่วน [label] คือชื่อที่ใช้แสดง */
data class Shortcut(val type: ActionType, val value: String = "", val label: String = "")

data class Photo(
    val file: String,
    val focusX: Float = 0.5f,
    val focusY: Float = 0.5f,
    val zoom: Float = 1f,
    /** กลับซ้าย-ขวา / บน-ล่าง ตอนวาด โดย focusX, focusY ยังเป็นพิกัดของรูปต้นฉบับ */
    val flipX: Boolean = false,
    val flipY: Boolean = false,
    /** พื้นหลังเมื่อรูปไม่เต็มกรอบ: true = เบลอ, false = ใส, null = ยังไม่ได้เลือก (ดู [usesBlur]) */
    val blurBackground: Boolean? = null,
) {
    /**
     * ถ้ายังไม่ได้เลือก: รูปโปร่งใส (ImageStore เก็บเป็น .png เฉพาะรูปที่โปร่งใสจริง) ที่ย่อลงใช้พื้นหลังใส
     * นอกนั้นเบลอ ส่วนโหมดพอดีกรอบเบลอเสมอเพื่อให้วิดเจ็ตเดิมไม่เปลี่ยนหน้าตา
     */
    fun usesBlur(fitWhole: Boolean): Boolean =
        blurBackground ?: (fitWhole || !file.endsWith(".png", ignoreCase = true))
}

data class WidgetConfig(
    val photos: List<Photo> = emptyList(),
    /** 0 = ไม่สลับเอง */
    val intervalSec: Int = 15,
    val cornerDp: Int = 16,
    val borderDp: Int = 0,
    val borderColor: Int = Color.WHITE,
    val paddingDp: Int = 0,
    val tapAction: TapAction = TapAction.NEXT,
    val aspect: Aspect = Aspect.FILL,
    val shuffle: Boolean = false,
    /** ใช้เมื่อ [tapAction] เป็น SHORTCUT */
    val shortcut: Shortcut? = null,
) {
    /** คัดลอกเฉพาะหน้าตาและเวลาสลับรูป ไม่แตะรูป, สุ่มลำดับ, โหมดการแตะ และ shortcut */
    fun copyStyleFrom(source: WidgetConfig): WidgetConfig = copy(
        aspect = source.aspect,
        cornerDp = source.cornerDp,
        borderDp = source.borderDp,
        borderColor = source.borderColor,
        paddingDp = source.paddingDp,
        intervalSec = source.intervalSec,
    )

    fun toJson(): String = JSONObject()
        .put("intervalSec", intervalSec)
        .put("cornerDp", cornerDp)
        .put("borderDp", borderDp)
        .put("borderColor", borderColor)
        .put("paddingDp", paddingDp)
        .put("tapAction", tapAction.name)
        .put("aspect", aspect.name)
        .put("shuffle", shuffle)
        .put("shortcut", shortcut?.let {
            JSONObject().put("type", it.type.name).put("value", it.value).put("label", it.label)
        })
        .put("photos", JSONArray(photos.map {
            JSONObject()
                .put("file", it.file)
                .put("focusX", it.focusX.toDouble())
                .put("focusY", it.focusY.toDouble())
                .put("zoom", it.zoom.toDouble())
                .put("flipX", it.flipX)
                .put("flipY", it.flipY)
                .put("blurBackground", it.blurBackground)
        }))
        .toString()

    companion object {
        fun fromJson(text: String): WidgetConfig {
            val json = JSONObject(text)
            val photos = json.getJSONArray("photos")
            // เวอร์ชันก่อนผูก shortcut ไว้กับรูป: ใช้ของรูปแรกที่มีกับทั้งวิดเจ็ต
            val legacy = if (json.has("shortcut")) null else
                List(photos.length()) { photos.getJSONObject(it).optJSONObject("action") }.firstOrNull { it != null }
            return WidgetConfig(
                photos = List(photos.length()) { i ->
                    val p = photos.getJSONObject(i)
                    Photo(
                        p.getString("file"),
                        p.getDouble("focusX").toFloat(),
                        p.getDouble("focusY").toFloat(),
                        p.getDouble("zoom").toFloat(),
                        p.optBoolean("flipX", false),
                        p.optBoolean("flipY", false),
                        if (p.has("blurBackground")) p.getBoolean("blurBackground") else null,
                    )
                },
                intervalSec = json.getInt("intervalSec"),
                cornerDp = json.getInt("cornerDp"),
                borderDp = json.getInt("borderDp"),
                borderColor = json.getInt("borderColor"),
                paddingDp = json.optInt("paddingDp", 0).coerceIn(0, 24),
                tapAction = if (legacy != null) TapAction.SHORTCUT else TapAction.valueOf(json.getString("tapAction")),
                // ค่าจากเวอร์ชันก่อนใช้ "fill" (false = ล็อกจัตุรัสสำหรับวิดเจ็ตที่ยังอยู่)
                aspect = Aspect.entries.firstOrNull { it.name == json.optString("aspect") }
                    ?: if (json.optBoolean("fill", true)) Aspect.FILL else Aspect.SQUARE,
                shuffle = json.optBoolean("shuffle", false),
                shortcut = (json.optJSONObject("shortcut") ?: legacy)?.let {
                    Shortcut(ActionType.valueOf(it.getString("type")), it.getString("value"), it.getString("label"))
                },
            )
        }
    }
}

class WidgetStore(context: Context) {
    private val prefs = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)

    fun load(id: Int): WidgetConfig =
        prefs.getString("$id", null)
            ?.let { runCatching { WidgetConfig.fromJson(it) }.getOrNull() }
            ?: WidgetConfig()

    fun save(id: Int, config: WidgetConfig) {
        prefs.edit().putString("$id", config.toJson()).apply()
    }

    fun delete(id: Int) {
        prefs.edit().remove("$id").apply()
    }

    fun referencedFiles(): Set<String> =
        prefs.all.keys.mapNotNull { it.toIntOrNull() }
            .flatMap { load(it).photos }
            .map { it.file }
            .toSet()
}
