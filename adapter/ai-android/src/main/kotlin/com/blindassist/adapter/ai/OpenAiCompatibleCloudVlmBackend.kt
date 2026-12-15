package com.blindassist.adapter.ai

import android.content.Context
import android.util.Log
import com.blindassist.contracts.InferenceRequest
import com.blindassist.contracts.PrivacyPolicy
import com.blindassist.contracts.RecognitionBackend
import com.blindassist.contracts.RecognitionResult
import com.blindassist.contracts.RecognitionTask
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Properties

data class CloudVlmConfig(
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = "gpt-4o-mini",
) {
    val isConfigured: Boolean
        get() = baseUrl.isNotBlank() && apiKey.isNotBlank() && !apiKey.startsWith("YOUR_")

    companion object {
        /**
         * Reads optional untracked local cloud credentials from app-private filesDir (`secrets.properties`)
         * or JVM system properties. Supports both `BLIND_ASSIST_VLM_*` (matching `secrets.properties.example`)
         * and shorthand `VLM_*` keys. Never embeds credentials in APK assets or Git-tracked files.
         */
        fun loadOptional(context: Context): CloudVlmConfig {
            val props = Properties()
            val localFile = File(context.filesDir, "secrets.properties")
            if (localFile.isFile) {
                runCatching { localFile.inputStream().use(props::load) }
            }
            val baseUrl = firstNonBlank(
                props.getProperty("BLIND_ASSIST_VLM_BASE_URL"),
                props.getProperty("VLM_BASE_URL"),
                System.getProperty("BLIND_ASSIST_VLM_BASE_URL"),
                System.getProperty("VLM_BASE_URL"),
            )
            val apiKey = firstNonBlank(
                props.getProperty("BLIND_ASSIST_VLM_API_KEY"),
                props.getProperty("VLM_API_KEY"),
                System.getProperty("BLIND_ASSIST_VLM_API_KEY"),
                System.getProperty("VLM_API_KEY"),
            )
            val model = firstNonBlank(
                props.getProperty("BLIND_ASSIST_VLM_MODEL"),
                props.getProperty("VLM_MODEL"),
                System.getProperty("BLIND_ASSIST_VLM_MODEL"),
                System.getProperty("VLM_MODEL"),
            ).ifEmpty { "gpt-4o-mini" }

            return CloudVlmConfig(
                baseUrl = baseUrl,
                apiKey = apiKey,
                model = model,
            )
        }

        private fun firstNonBlank(vararg values: String?): String =
            values.firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
    }
}

/**
 * OpenAI-compatible multimodal VLM backend (`HYBRID_CLOUD` mode).
 * Privacy & bandwidth rule: uploads ONLY the cropped pointing ROI (`request.croppedImage`), never the full camera frame.
 * When unconfigured or offline, returns `isError = true` so [com.blindassist.feature.recognition.DefaultRecognitionRouter]
 * seamlessly falls back to on-device ML Kit OCR / offline object recognition.
 */
class OpenAiCompatibleCloudVlmBackend(
    @Volatile var config: CloudVlmConfig = CloudVlmConfig(),
) : RecognitionBackend {

    companion object {
        private const val TAG = "BlindAssistCloudVlm"
    }

    override val backendId: String = "cloud-openai-vlm"
    override val supportedTasks: Set<RecognitionTask> =
        setOf(RecognitionTask.OBJECT_IDENTIFY, RecognitionTask.TEXT_OCR)
    override val requiredPrivacy: PrivacyPolicy = PrivacyPolicy.CLOUD_ALLOWED
    override val priority: Int = 100

    override suspend fun recognize(request: InferenceRequest): RecognitionResult {
        val activeConfig = config
        if (!activeConfig.isConfigured) {
            return RecognitionResult(
                requestId = request.requestId,
                stamp = request.stamp,
                task = request.task,
                summaryText = "云端识别未配置密钥，已回退本地引擎",
                confidence = 0f,
                backendId = backendId,
                isError = true,
            )
        }

        val cropped = request.croppedImage
            ?: return RecognitionResult(
                requestId = request.requestId,
                stamp = request.stamp,
                task = request.task,
                summaryText = "缺少局部裁剪画面",
                confidence = 0f,
                backendId = backendId,
                isError = true,
            )

        val callerJob = currentCoroutineContext().job
        return withContext(Dispatchers.IO) {
            var activeConn: HttpURLConnection? = null
            val cancelHandle = callerJob.invokeOnCompletion { cause ->
                if (cause is CancellationException) {
                    runCatching { activeConn?.disconnect() }
                }
            }
            try {
                val base64Png = ImageFrameBitmapConverter.toPngBase64(cropped)
                val prompt = when (request.task) {
                    RecognitionTask.TEXT_OCR ->
                        "你是视障辅助读屏助手。请直接准确提取图片中的全部可见文字，不要添加多余解释；若无清晰文字请回复“未识别到清晰文字”。"
                    else ->
                        "你是视障辅助识物助手。请用不超过18个汉字简明描述手指指向区域的主体物品名称与关键特征（如颜色或用途）。"
                }

                val payload = JSONObject().apply {
                    put("model", activeConfig.model)
                    put("max_tokens", 120)
                    put("temperature", 0.1)
                    put(
                        "messages",
                        JSONArray().put(
                            JSONObject().apply {
                                put("role", "user")
                                put(
                                    "content",
                                    JSONArray()
                                        .put(
                                            JSONObject().apply {
                                                put("type", "text")
                                                put("text", prompt)
                                            },
                                        )
                                        .put(
                                            JSONObject().apply {
                                                put("type", "image_url")
                                                put(
                                                    "image_url",
                                                    JSONObject().put("url", "data:image/png;base64,$base64Png"),
                                                )
                                            },
                                        ),
                                )
                            },
                        ),
                    )
                }

                val endpoint = "${activeConfig.baseUrl.trimEnd('/')}/chat/completions"
                val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 900
                    readTimeout = 1200
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Authorization", "Bearer ${activeConfig.apiKey}")
                }
                activeConn = conn

                try {
                    conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                    val code = conn.responseCode
                    if (code !in 200..299) {
                        throw IllegalStateException("HTTP $code")
                    }
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val json = JSONObject(body)
                    val content = json.getJSONArray("choices")
                        .getJSONObject(0)
                        .getJSONObject("message")
                        .getString("content")
                        .trim()
                    if (content.isEmpty()) {
                        throw IllegalStateException("Empty VLM response")
                    }
                    val prefix = if (request.task == RecognitionTask.TEXT_OCR) "云端读字：" else "云端识物："
                    RecognitionResult(
                        requestId = request.requestId,
                        stamp = request.stamp,
                        task = request.task,
                        summaryText = "$prefix$content",
                        confidence = 0.95f,
                        backendId = backendId,
                        isError = false,
                    )
                } finally {
                    conn.disconnect()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (err: Throwable) {
                if (!callerJob.isActive) throw CancellationException("Cloud VLM cancelled", err)
                Log.w(TAG, "Cloud VLM request failed, falling back to local backend: ${err.javaClass.simpleName}")
                RecognitionResult(
                    requestId = request.requestId,
                    stamp = request.stamp,
                    task = request.task,
                    summaryText = "云端请求不可用，已回退本地识别",
                    confidence = 0f,
                    backendId = backendId,
                    isError = true,
                )
            } finally {
                cancelHandle.dispose()
            }
        }
    }
}
