package com.blindassist.adapter.ai

import android.graphics.Bitmap
import android.util.Log
import com.blindassist.contracts.CapturedImageFrame
import com.blindassist.contracts.InferenceRequest
import com.blindassist.contracts.PrivacyPolicy
import com.blindassist.contracts.RecognitionBackend
import com.blindassist.contracts.RecognitionResult
import com.blindassist.contracts.RecognitionTask
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabel
import com.google.mlkit.vision.label.ImageLabeler
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * Bundled 100% offline 2D neural object & scene recognition backend powered by Google ML Kit
 * (`com.google.mlkit:image-labeling`, bundled MobileNet TFLite weights — requires zero GMS or network).
 *
 * Priority `57`: runs immediately after [com.blindassist.feature.recognition.Visual2DSignRecognitionBackend] (`58`)
 * and before [OfflineSceneObjectBackend] (`52`) spatial-mesh fallback.
 */
class MlKitOffline2DObjectBackend(
    confidenceThreshold: Float = 0.44f,
) : RecognitionBackend {

    companion object {
        private const val TAG = "BlindAssist2DObject"

        private val ABSTRACT_META_LABELS = setOf(
            "pattern", "rectangle", "square", "circle", "triangle", "line", "font",
            "parallel", "symmetry", "design", "art", "illustration", "graphics",
            "clip art", "logo", "symbol", "brand", "number", "screenshot", "diagram",
            "space", "tint", "shade", "magenta", "cyan", "electric blue",
        )

        private val LABEL_ZH_MAP: Map<String, String> = mapOf(
            "chair" to "座椅",
            "armchair" to "扶手椅",
            "office chair" to "办公椅",
            "stool" to "凳子",
            "bench" to "长椅",
            "couch" to "沙发",
            "sofa" to "沙发",
            "sofa bed" to "沙发",
            "loveseat" to "双人沙发",
            "furniture" to "家具",
            "table" to "桌子",
            "desk" to "书桌",
            "coffee table" to "茶几",
            "dining table" to "餐桌",
            "countertop" to "台面",
            "cabinetry" to "柜体",
            "cabinet" to "储物柜",
            "shelf" to "置物架",
            "shelving" to "置物架",
            "bookcase" to "书架",
            "drawer" to "抽屉柜",
            "bed" to "床铺",
            "door" to "门扇",
            "gate" to "出入口门",
            "window" to "窗户",
            "curtain" to "窗帘",
            "blind" to "百叶窗",
            "stairs" to "楼梯台阶",
            "staircase" to "楼梯",
            "handrail" to "扶手栏杆",
            "baluster" to "护栏",
            "floor" to "地面",
            "flooring" to "地板",
            "hardwood" to "木地板",
            "wood" to "木质家具",
            "tile" to "地砖",
            "carpet" to "地毯",
            "wall" to "墙面",
            "ceiling" to "天花板",
            "room" to "室内空间",
            "living room" to "客厅区域",
            "bedroom" to "卧室区域",
            "kitchen" to "厨房区域",
            "hall" to "走廊大厅",
            "corridor" to "走廊通道",
            "houseplant" to "盆栽绿植",
            "flowerpot" to "花盆绿植",
            "plant" to "植物",
            "tree" to "树木",
            "flower" to "花卉",
            "lamp" to "灯具",
            "light fixture" to "照明灯具",
            "lighting" to "照明光源",
            "chandelier" to "吊灯",
            "television" to "电视屏幕",
            "monitor" to "显示器",
            "computer monitor" to "电脑显示器",
            "computer" to "电脑设备",
            "laptop" to "笔记本电脑",
            "display device" to "显示屏幕",
            "mobile phone" to "手机",
            "bottle" to "瓶子",
            "water bottle" to "水瓶",
            "cup" to "杯子",
            "mug" to "马克杯",
            "coffee cup" to "咖啡杯",
            "glass" to "玻璃杯",
            "tableware" to "餐具器皿",
            "bowl" to "碗具",
            "plate" to "餐盘",
            "book" to "书籍",
            "box" to "盒体包装",
            "bag" to "手提包",
            "backpack" to "背包",
            "luggage" to "行李箱",
            "pillow" to "靠垫枕头",
            "cushion" to "靠垫",
            "car" to "汽车",
            "vehicle" to "车辆",
            "bus" to "公交车",
            "truck" to "货车",
            "bicycle" to "自行车",
            "wheel" to "车轮",
            "motorcycle" to "摩托车",
            "person" to "行人",
            "pedestrian" to "行人",
            "road" to "道路",
            "asphalt" to "沥青路面",
            "sidewalk" to "人行道",
            "crosswalk" to "人行横道",
            "zebra crossing" to "斑马线",
            "traffic light" to "交通信号灯",
            "traffic sign" to "交通标志",
            "signage" to "标识牌",
            "sign" to "指示牌",
            "street light" to "路灯杆",
            "building" to "建筑物",
        )

        fun translateLabelZh(englishLabel: String): String? {
            val norm = englishLabel.trim().lowercase()
            if (norm.isEmpty() || norm in ABSTRACT_META_LABELS) return null
            LABEL_ZH_MAP[norm]?.let { return it }
            for ((enKey, zhVal) in LABEL_ZH_MAP) {
                if (norm.contains(enKey)) return zhVal
            }
            return null
        }
    }

    override val backendId: String = "mlkit-2d-object-offline"
    override val supportedTasks: Set<RecognitionTask> =
        setOf(RecognitionTask.OBJECT_IDENTIFY, RecognitionTask.OBSTACLE_DETECT)
    override val requiredPrivacy: PrivacyPolicy = PrivacyPolicy.LOCAL_READBACK_ONLY
    override val priority: Int = 57

    private val labeler: ImageLabeler by lazy {
        val opts = ImageLabelerOptions.Builder()
            .setConfidenceThreshold(confidenceThreshold.coerceIn(0.25f, 0.90f))
            .build()
        ImageLabeling.getClient(opts)
    }

    override suspend fun recognize(request: InferenceRequest): RecognitionResult {
        val cropped = request.croppedImage
            ?: return RecognitionResult(
                requestId = request.requestId,
                stamp = request.stamp,
                task = request.task,
                summaryText = "未获取到画面区域",
                confidence = 0f,
                backendId = backendId,
                isError = true,
            )

        return try {
            val ranked = classify2DFrame(cropped)
            if (ranked.isEmpty()) {
                Log.i(TAG, "[2DObject fallback] req=${request.requestId} no concrete 2D object above threshold")
                RecognitionResult(
                    requestId = request.requestId,
                    stamp = request.stamp,
                    task = request.task,
                    summaryText = "未检出明确 2D 实体类别",
                    confidence = 0f,
                    backendId = backendId,
                    isError = true,
                )
            } else {
                val topConf = ranked.first().second
                val topZh = ranked.take(2).joinToString(" / ") { (zh, conf) ->
                    "$zh(${(conf * 100f).roundToInt()}%)"
                }
                val hint = request.targetLabelHint?.takeIf { it.isNotBlank() }
                val summary = if (hint != null && ranked.none { hint.contains(it.first) || it.first.contains(hint) }) {
                    "识别物体：$hint · 2D特征：$topZh"
                } else {
                    "识别物体：$topZh"
                }
                Log.i(TAG, "[2DObject ok] req=${request.requestId} -> $topZh")
                RecognitionResult(
                    requestId = request.requestId,
                    stamp = request.stamp,
                    task = request.task,
                    summaryText = summary,
                    confidence = topConf,
                    backendId = backendId,
                    isError = false,
                )
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Log.w(TAG, "Offline ML Kit 2D object labeling error: ${t.javaClass.simpleName}")
            RecognitionResult(
                requestId = request.requestId,
                stamp = request.stamp,
                task = request.task,
                summaryText = "2D 物体识别异常",
                confidence = 0f,
                backendId = backendId,
                isError = true,
            )
        }
    }

    /**
     * Runs bundled MobileNet 2D classification on [frame] and returns deduplicated `(chineseCategory, confidence)` pairs.
     */
    suspend fun classify2DFrame(frame: CapturedImageFrame): List<Pair<String, Float>> {
        val ownedBitmap = ImageFrameBitmapConverter.toBitmap(frame)
        val rawLabels = runMlKitLabeler(ownedBitmap)
        val seenZh = LinkedHashMap<String, Float>()
        for (item in rawLabels.sortedByDescending { it.confidence }) {
            val zh = translateLabelZh(item.text) ?: continue
            val existing = seenZh[zh]
            if (existing == null || item.confidence > existing) {
                seenZh[zh] = item.confidence
            }
        }
        return seenZh.entries.map { it.key to it.value }
    }

    fun close() {
        runCatching { labeler.close() }
    }

    private suspend fun runMlKitLabeler(ownedBitmap: Bitmap): List<ImageLabel> =
        suspendCancellableCoroutine { continuation ->
            val inputImage = try {
                InputImage.fromBitmap(ownedBitmap, 0)
            } catch (_: Throwable) {
                ownedBitmap.recycle()
                if (continuation.isActive) continuation.resume(emptyList())
                return@suspendCancellableCoroutine
            }

            labeler.process(inputImage)
                .addOnSuccessListener { labels ->
                    if (continuation.isActive) {
                        continuation.resume(labels ?: emptyList())
                    }
                }
                .addOnFailureListener { err ->
                    Log.w(TAG, "ML Kit ImageLabeler failed: ${err.javaClass.simpleName}")
                    if (continuation.isActive) {
                        continuation.resume(emptyList())
                    }
                }
                .addOnCompleteListener {
                    runCatching { ownedBitmap.recycle() }
                }
        }
}
