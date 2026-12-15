package com.blindassist.adapter.ai

import android.content.Context
import android.util.Log
import com.blindassist.contracts.GeoPoint
import com.blindassist.contracts.LocationFix
import com.blindassist.contracts.ManeuverType
import com.blindassist.contracts.NavigationConnectionState
import com.blindassist.contracts.NavigationPort
import com.blindassist.contracts.NavigationTelemetry
import com.blindassist.contracts.RouteInstruction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Properties
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Authenticated Scheme A Phone Companion Navigation Gateway implementing [NavigationPort].
 * - Hosts a pairing-token-protected mobile browser companion page (`assets/companion/index.html`) on LAN port 8765.
 * - Keeps optional AMap Web Service credentials strictly server-side (`files/secrets.properties`).
 * - Supports both WGS-84 coordinate origins (converted to GCJ-02 only for AMap) and text origin queries
 *   (so route planning works over plain LAN HTTP where mobile browsers restrict `navigator.geolocation`).
 * - Isolates per-client socket exceptions and synchronizes socket teardown on [release].
 */
class AmapCompanionNavigationGateway(
    context: Context,
    private val preferredPort: Int = 8765,
) : NavigationPort {

    companion object {
        private const val TAG = "BlindAssistNavGateway"
    }

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val socketLock = Any()

    /** Per-session 6-digit pairing token required on all mutating companion endpoints. */
    val pairingToken: String = (100_000 + SecureRandom().nextInt(900_000)).toString()

    @Volatile
    private var released = false
    private var serverSocket: ServerSocket? = null
    private var serverJob: Job? = null
    private var simRouteJob: Job? = null
    private var boundPort: Int = preferredPort

    private val serverAmapKey: String by lazy { loadOptionalAmapKey(appContext) }

    private val _telemetry = MutableStateFlow(NavigationTelemetry())
    override val telemetry: StateFlow<NavigationTelemetry> = _telemetry.asStateFlow()

    private val _instructions = MutableSharedFlow<RouteInstruction>(extraBufferCapacity = 16)
    override val instructions: Flow<RouteInstruction> = _instructions.asSharedFlow()

    private val _locationFix = MutableStateFlow<LocationFix?>(null)
    override val locationFix: StateFlow<LocationFix?> = _locationFix.asStateFlow()

    fun startServer() {
        synchronized(socketLock) {
            if (released || serverJob?.isActive == true) return
            serverJob = scope.launch {
                val socket = openAvailablePort() ?: return@launch
                val acceptLoopReady = synchronized(socketLock) {
                    if (released) {
                        runCatching { socket.close() }
                        false
                    } else {
                        serverSocket = socket
                        boundPort = socket.localPort
                        true
                    }
                }
                if (!acceptLoopReady) return@launch

                try {
                    val endpointUrl = buildPairedCompanionUrl()
                    _telemetry.value = _telemetry.value.copy(
                        state = if (_telemetry.value.state == NavigationConnectionState.DISCONNECTED) {
                            NavigationConnectionState.COMPANION_READY
                        } else {
                            _telemetry.value.state
                        },
                        companionUrl = endpointUrl,
                    )
                    Log.i(TAG, "AMap Companion LAN Gateway listening on port $boundPort (paired token active)")

                    while (isActive && !socket.isClosed) {
                        val client = runCatching { socket.accept() }.getOrNull() ?: break
                        launch {
                            runCatching { handleClient(client) }
                        }
                    }
                } finally {
                    runCatching { socket.close() }
                }
            }
        }
    }

    fun isRoutingActive(): Boolean {
        val st = _telemetry.value.state
        return simRouteJob?.isActive == true ||
            st == NavigationConnectionState.AMAP_ROUTING ||
            st == NavigationConnectionState.SIMULATED_ROUTING ||
            st == NavigationConnectionState.GPS_WEAK_PAUSED
    }

    fun toggleSimulatedWalkingRoute() {
        if (isRoutingActive()) {
            stopGuidance()
        } else {
            startSimulatedWalkingRoute()
        }
    }

    fun startSimulatedWalkingRoute(destinationName: String = "中关村地铁站A口") {
        simRouteJob?.cancel()
        val steps = listOf(
            SimStep("学院路辅路", ManeuverType.TURN_RIGHT, 34) { rem -> "${rem}米右转" },
            SimStep("中关村南大街", ManeuverType.CROSSWALK, 24) { rem -> "${rem}米斑马线" },
            SimStep("地铁无障碍通道", ManeuverType.STRAIGHT, 14) { rem -> "直行${rem}米" },
        )
        simRouteJob = scope.launch {
            val url = _telemetry.value.companionUrl ?: buildPairedCompanionUrl()
            for ((idx, step) in steps.withIndex()) {
                var rem = step.distanceM
                while (isActive && rem >= 0) {
                    val futureSum = steps.drop(idx + 1).sumOf { it.distanceM }
                    val isFinalArrival = idx == steps.lastIndex && rem <= 2
                    val curManeuver = if (isFinalArrival) ManeuverType.ARRIVED else step.maneuver
                    val curText = if (isFinalArrival) "已到达" else step.instructionFor(rem)

                    val nextTelemetry = NavigationTelemetry(
                        state = NavigationConnectionState.SIMULATED_ROUTING,
                        destinationName = destinationName,
                        roadName = step.road,
                        maneuver = curManeuver,
                        distanceToManeuverM = if (isFinalArrival) 0 else rem,
                        remainingTotalM = (if (isFinalArrival) 0 else rem) + futureSum,
                        gpsAccuracyM = 5.0f,
                        companionUrl = url,
                        instructionText = curText,
                    )
                    publishTelemetry(nextTelemetry)
                    if (isFinalArrival) return@launch
                    delay(1100L)
                    rem -= 6
                }
            }
        }
    }

    override suspend fun startGuidance(destination: GeoPoint) {
        startSimulatedWalkingRoute()
    }

    override fun startDestinationByName(destinationName: String) {
        val cleanDest = sanitizeLabel(destinationName, 40) ?: "中关村地铁站A口"
        startSimulatedWalkingRoute(cleanDest)
    }

    override fun stopGuidance() {
        simRouteJob?.cancel()
        simRouteJob = null
        val ready = synchronized(socketLock) { serverSocket != null && !released }
        _telemetry.value = NavigationTelemetry(
            state = if (ready) NavigationConnectionState.COMPANION_READY else NavigationConnectionState.DISCONNECTED,
            companionUrl = _telemetry.value.companionUrl,
        )
    }

    fun release() {
        val sockToClose: ServerSocket?
        synchronized(socketLock) {
            released = true
            sockToClose = serverSocket
            serverSocket = null
        }
        simRouteJob?.cancel()
        runCatching { sockToClose?.close() }
        serverJob?.cancel()
        scope.cancel()
    }

    private fun buildPairedCompanionUrl(): String =
        "http://${resolveLanIpv4()}:$boundPort/?token=$pairingToken"

    private data class SimStep(
        val road: String,
        val maneuver: ManeuverType,
        val distanceM: Int,
        val instructionFor: (Int) -> String,
    )

    private fun publishTelemetry(next: NavigationTelemetry) {
        _telemetry.value = next
        val text = next.instructionText
        if (!text.isNullOrBlank()) {
            _instructions.tryEmit(
                RouteInstruction(
                    id = "${next.roadName}_${next.maneuver.name}",
                    text = text,
                    distanceToManeuverM = next.distanceToManeuverM.toFloat(),
                    isReliable = next.state != NavigationConnectionState.GPS_WEAK_PAUSED,
                ),
            )
        }
    }

    private fun openAvailablePort(): ServerSocket? {
        for (port in listOf(preferredPort, preferredPort + 1, 0)) {
            val opened = runCatching { ServerSocket(port) }.getOrNull()
            if (opened != null) return opened
        }
        return null
    }

    private fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 4000
            val rawIn = client.getInputStream()
            val requestLine = readAsciiHeaderLine(rawIn) ?: return
            val parts = requestLine.split(" ")
            if (parts.size < 2) return
            val method = parts[0]
            val rawTarget = parts[1]
            val path = rawTarget.substringBefore("?")
            val queryToken = extractQueryParam(rawTarget.substringAfter("?", ""), "token")

            var contentLength = 0
            var headerToken = ""
            while (true) {
                val header = readAsciiHeaderLine(rawIn) ?: break
                if (header.isEmpty()) break
                if (header.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = header.substringAfter(":").trim().toIntOrNull() ?: 0
                } else if (header.startsWith("X-Companion-Token:", ignoreCase = true)) {
                    headerToken = header.substringAfter(":").trim()
                }
            }

            val body = if (contentLength in 1..65536) {
                val buf = ByteArray(contentLength)
                var readTotal = 0
                while (readTotal < contentLength) {
                    val n = rawIn.read(buf, readTotal, contentLength - readTotal)
                    if (n <= 0) break
                    readTotal += n
                }
                String(buf, 0, readTotal, Charsets.UTF_8)
            } else {
                ""
            }

            val suppliedToken = headerToken.ifEmpty { queryToken }
            val authorized = suppliedToken == pairingToken

            when {
                method == "GET" && (path == "/" || path == "/index.html") -> {
                    val html = appContext.assets.open("companion/index.html").bufferedReader().use { it.readText() }
                    writeHttpResponse(client, 200, "text/html; charset=utf-8", html)
                }
                method == "GET" && path == "/api/nav/config" -> {
                    if (!authorized) {
                        writeHttpResponse(client, 403, "application/json; charset=utf-8", """{"ok":false,"error":"配对令牌无效，请重新从头显打开伴侣链接"}""")
                        return
                    }
                    val json = JSONObject()
                        .put("ok", true)
                        .put("hasServerAmapKey", serverAmapKey.isNotBlank())
                        .toString()
                    writeHttpResponse(client, 200, "application/json; charset=utf-8", json)
                }
                method == "POST" && path == "/api/nav/push" -> {
                    if (!authorized) {
                        writeHttpResponse(client, 403, "application/json; charset=utf-8", """{"ok":false,"error":"配对令牌无效"}""")
                        return
                    }
                    handleCompanionPush(body)
                    writeHttpResponse(client, 200, "application/json; charset=utf-8", """{"ok":true}""")
                }
                method == "POST" && path == "/api/nav/plan" -> {
                    if (!authorized) {
                        writeHttpResponse(client, 403, "application/json; charset=utf-8", """{"ok":false,"error":"配对令牌无效"}""")
                        return
                    }
                    val planJson = handleRoutePlanRequest(body)
                    writeHttpResponse(client, 200, "application/json; charset=utf-8", planJson)
                }
                else -> {
                    writeHttpResponse(client, 404, "text/plain; charset=utf-8", "Not Found")
                }
            }
        }
    }

    private fun extractQueryParam(query: String, key: String): String {
        if (query.isEmpty()) return ""
        for (pair in query.split("&")) {
            val kv = pair.split("=", limit = 2)
            if (kv.size == 2 && kv[0] == key) {
                return runCatching { URLDecoder.decode(kv[1], "UTF-8") }.getOrDefault(kv[1])
            }
        }
        return ""
    }

    private fun readAsciiHeaderLine(rawIn: InputStream): String? {
        val out = ByteArrayOutputStream(128)
        var sawByte = false
        while (out.size() < 8192) {
            val b = rawIn.read()
            if (b < 0) return if (sawByte) out.toString("US-ASCII") else null
            sawByte = true
            if (b == '\n'.code) break
            if (b != '\r'.code) out.write(b)
        }
        return out.toString("US-ASCII")
    }

    private fun sanitizeLabel(raw: String, maxChars: Int): String? =
        raw.replace(Regex("[\\p{Cntrl}]"), " ")
            .trim()
            .takeIf { it.isNotEmpty() && it != "null" }
            ?.take(maxChars)

    private fun handleCompanionPush(jsonBody: String) {
        runCatching {
            simRouteJob?.cancel()
            val obj = JSONObject(jsonBody)
            val state = runCatching {
                NavigationConnectionState.valueOf(obj.optString("state", "COMPANION_READY"))
            }.getOrDefault(NavigationConnectionState.COMPANION_READY)
            val maneuver = runCatching {
                ManeuverType.valueOf(obj.optString("maneuver", "STRAIGHT"))
            }.getOrDefault(ManeuverType.STRAIGHT)

            val next = NavigationTelemetry(
                state = state,
                destinationName = sanitizeLabel(obj.optString("destinationName"), 40),
                roadName = sanitizeLabel(obj.optString("roadName"), 40),
                maneuver = maneuver,
                distanceToManeuverM = obj.optInt("distanceToManeuverM", 0).coerceIn(0, 50_000),
                remainingTotalM = obj.optInt("remainingTotalM", 0).coerceIn(0, 100_000),
                gpsAccuracyM = obj.optDouble("gpsAccuracyM", Double.NaN)
                    .takeIf { !it.isNaN() && it >= 0.0 }
                    ?.toFloat(),
                companionUrl = _telemetry.value.companionUrl,
                instructionText = sanitizeLabel(obj.optString("instructionText"), 80),
            )
            publishTelemetry(next)
        }
    }

    private fun handleRoutePlanRequest(jsonBody: String): String = runCatching {
        val req = JSONObject(jsonBody)
        val hasCoords = req.has("originWgsLat") && req.has("originWgsLon")
        val originWgsLat = req.optDouble("originWgsLat", Double.NaN)
        val originWgsLon = req.optDouble("originWgsLon", Double.NaN)
        val originQuery = sanitizeLabel(req.optString("originQuery"), 40) ?: "北京大学东门"
        val destQuery = sanitizeLabel(req.optString("destinationQuery"), 40) ?: "中关村地铁站A口"

        if (serverAmapKey.isNotBlank()) {
            val (gcjLat, gcjLon) = if (hasCoords && originWgsLat.isFinite() && originWgsLon.isFinite()) {
                wgs84ToGcj02(originWgsLat, originWgsLon)
            } else {
                geocodeAmapPoi(originQuery, serverAmapKey)
                    ?: return@runCatching JSONObject().put("ok", false).put("error", "高德起点检索无结果").toString()
            }
            planWithAmapWebApi(gcjLat, gcjLon, destQuery, serverAmapKey)
        } else {
            val (wgsLat, wgsLon) = if (hasCoords && originWgsLat.isFinite() && originWgsLon.isFinite()) {
                originWgsLat to originWgsLon
            } else {
                geocodeNominatim(originQuery)
                    ?: return@runCatching JSONObject().put("ok", false).put("error", "未配置高德Key且起点检索无结果，请点击模拟回放").toString()
            }
            planWithOsrmFallback(wgsLat, wgsLon, destQuery)
        }
    }.getOrElse { err ->
        JSONObject()
            .put("ok", false)
            .put("error", err.message ?: "路线规划失败")
            .toString()
    }

    private fun geocodeAmapPoi(query: String, amapKey: String): Pair<Double, Double>? {
        val encodedKw = URLEncoder.encode(query, "UTF-8")
        val poiUrl = "https://restapi.amap.com/v3/place/text?keywords=$encodedKw&offset=1&page=1&extensions=base&key=$amapKey"
        val pois = JSONObject(httpGet(poiUrl)).optJSONArray("pois") ?: return null
        if (pois.length() == 0) return null
        val locParts = pois.getJSONObject(0).getString("location").split(",")
        val lon = locParts.getOrNull(0)?.toDoubleOrNull() ?: return null
        val lat = locParts.getOrNull(1)?.toDoubleOrNull() ?: return null
        return lat to lon
    }

    private fun geocodeNominatim(query: String): Pair<Double, Double>? {
        val kw = URLEncoder.encode(query, "UTF-8")
        val nomJson = JSONArray(httpGet("https://nominatim.openstreetmap.org/search?q=$kw&format=json&limit=1"))
        if (nomJson.length() == 0) return null
        val obj = nomJson.getJSONObject(0)
        return obj.getString("lat").toDouble() to obj.getString("lon").toDouble()
    }

    private fun planWithAmapWebApi(
        originGcjLat: Double,
        originGcjLon: Double,
        query: String,
        amapKey: String,
    ): String {
        val (destLat, destLon) = geocodeAmapPoi(query, amapKey)
            ?: return JSONObject().put("ok", false).put("error", "高德 POI 未检索到目的地").toString()

        val walkUrl = "https://restapi.amap.com/v3/direction/walking?origin=$originGcjLon,$originGcjLat&destination=$destLon,$destLat&key=$amapKey"
        val walkJson = JSONObject(httpGet(walkUrl))
        val paths = walkJson.optJSONObject("route")?.optJSONArray("paths")
        if (paths == null || paths.length() == 0) {
            return JSONObject().put("ok", false).put("error", "高德步行路线为空").toString()
        }

        val amapSteps = paths.getJSONObject(0).getJSONArray("steps")
        val stepsOut = JSONArray()
        for (i in 0 until amapSteps.length()) {
            val s = amapSteps.getJSONObject(i)
            val instruction = s.optString("instruction", "直行")
            val road = optAmapString(s, "road").ifEmpty { "当前路段" }
            val action = optAmapString(s, "action")
            val dist = s.optString("distance", "20").toIntOrNull() ?: 20
            val poly = s.optString("polyline", "$destLon,$destLat").split(";").last()
            val endLonLat = poly.split(",")
            val endLon = endLonLat.getOrNull(0)?.toDoubleOrNull() ?: destLon
            val endLat = endLonLat.getOrNull(1)?.toDoubleOrNull() ?: destLat
            val maneuver = parseManeuverFromChinese("$action $instruction")

            stepsOut.put(
                JSONObject()
                    .put("road", road)
                    .put("instruction", instruction)
                    .put("distance", dist)
                    .put("maneuver", maneuver.name)
                    .put("actionLabel", maneuver.labelZh)
                    .put("endLat", endLat)
                    .put("endLon", endLon),
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("provider", NavigationConnectionState.AMAP_ROUTING.name)
            .put("coordSys", "GCJ02")
            .put("steps", stepsOut)
            .toString()
    }

    private fun planWithOsrmFallback(originWgsLat: Double, originWgsLon: Double, query: String): String {
        val (destLat, destLon) = geocodeNominatim(query)
            ?: return JSONObject().put("ok", false).put("error", "未配置高德Key且开源检索无结果，请点击模拟回放").toString()

        val footUrl = "https://routing.openstreetmap.de/routed-foot/route/v1/foot/$originWgsLon,$originWgsLat;$destLon,$destLat?steps=true&overview=false"
        val osrmBody = runCatching { httpGet(footUrl) }.getOrElse {
            httpGet("https://router.project-osrm.org/route/v1/foot/$originWgsLon,$originWgsLat;$destLon,$destLat?steps=true&overview=false")
        }
        val osrmJson = JSONObject(osrmBody)
        val legs = osrmJson.optJSONArray("routes")?.optJSONObject(0)?.optJSONArray("legs")
            ?: return JSONObject().put("ok", false).put("error", "开源步行规划不可用").toString()

        val rawSteps = legs.getJSONObject(0).getJSONArray("steps")
        val stepsOut = JSONArray()
        for (i in 0 until rawSteps.length()) {
            val s = rawSteps.getJSONObject(i)
            val nextStep = if (i + 1 < rawSteps.length()) rawSteps.getJSONObject(i + 1) else null
            val road = s.optString("name").ifEmpty { "步行道路" }
            val dist = s.optDouble("distance", 15.0).toInt()
            val mod = s.optJSONObject("maneuver")?.optString("modifier").orEmpty()
            val mType = when {
                mod.contains("left") -> ManeuverType.TURN_LEFT
                mod.contains("right") -> ManeuverType.TURN_RIGHT
                i == rawSteps.length() - 1 -> ManeuverType.ARRIVED
                else -> ManeuverType.STRAIGHT
            }
            // Use the next maneuver's location as this step's endpoint (or final destination on last step)
            val endLoc = nextStep?.optJSONObject("maneuver")?.optJSONArray("location")
            val endLon = endLoc?.optDouble(0) ?: destLon
            val endLat = endLoc?.optDouble(1) ?: destLat

            stepsOut.put(
                JSONObject()
                    .put("road", road)
                    .put("instruction", "${dist}米${mType.labelZh}")
                    .put("distance", dist)
                    .put("maneuver", mType.name)
                    .put("actionLabel", mType.labelZh)
                    .put("endLat", endLat)
                    .put("endLon", endLon),
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("provider", NavigationConnectionState.AMAP_ROUTING.name)
            .put("coordSys", "WGS84")
            .put("steps", stepsOut)
            .toString()
    }

    private fun optAmapString(obj: JSONObject, key: String): String {
        val raw = obj.opt(key)
        return if (raw is String && raw != "[]") raw else ""
    }

    private fun parseManeuverFromChinese(text: String): ManeuverType = when {
        text.contains("到达") -> ManeuverType.ARRIVED
        text.contains("人行横道") || text.contains("天桥") || text.contains("地下通道") -> ManeuverType.CROSSWALK
        text.contains("左前") -> ManeuverType.SLIGHT_LEFT
        text.contains("右前") -> ManeuverType.SLIGHT_RIGHT
        text.contains("左转") -> ManeuverType.TURN_LEFT
        text.contains("右转") -> ManeuverType.TURN_RIGHT
        text.contains("掉头") -> ManeuverType.U_TURN
        else -> ManeuverType.STRAIGHT
    }

    private fun wgs84ToGcj02(lat: Double, lon: Double): Pair<Double, Double> {
        if (lon !in 72.004..137.8347 || lat !in 0.8293..55.8271) return lat to lon
        val a = 6378245.0
        val ee = 0.00669342162296594323
        var dLat = transformLat(lon - 105.0, lat - 35.0)
        var dLon = transformLon(lon - 105.0, lat - 35.0)
        val radLat = lat / 180.0 * PI
        var magic = sin(radLat)
        magic = 1 - ee * magic * magic
        val sqrtMagic = sqrt(magic)
        dLat = (dLat * 180.0) / ((a * (1 - ee)) / (magic * sqrtMagic) * PI)
        dLon = (dLon * 180.0) / (a / sqrtMagic * cos(radLat) * PI)
        return (lat + dLat) to (lon + dLon)
    }

    private fun transformLat(x: Double, y: Double): Double {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
        ret += (160.0 * sin(y / 12.0 * PI) + 320 * sin(y * PI / 30.0)) * 2.0 / 3.0
        return ret
    }

    private fun transformLon(x: Double, y: Double): Double {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
        ret += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
        return ret
    }

    private fun httpGet(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 3500
            readTimeout = 4500
            setRequestProperty("User-Agent", "SpatialBlindAssist/1.0")
        }
        return try {
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun writeHttpResponse(socket: Socket, status: Int, contentType: String, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val statusText = when (status) {
            200 -> "OK"
            403 -> "Forbidden"
            else -> "Not Found"
        }
        val header = buildString {
            append("HTTP/1.1 $status $statusText\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${bytes.size}\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(Charsets.US_ASCII)
        val out = socket.getOutputStream()
        out.write(header)
        out.write(bytes)
        out.flush()
    }

    private fun resolveLanIpv4(): String = runCatching {
        val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching "127.0.0.1"
        for (nif in interfaces.toList()) {
            if (!nif.isUp || nif.isLoopback) continue
            for (addr in nif.inetAddresses.toList()) {
                if (addr is Inet4Address && !addr.isLoopbackAddress) {
                    return@runCatching addr.hostAddress ?: "127.0.0.1"
                }
            }
        }
        "127.0.0.1"
    }.getOrDefault("127.0.0.1")

    private fun loadOptionalAmapKey(context: Context): String {
        val props = Properties()
        val file = File(context.filesDir, "secrets.properties")
        if (file.isFile) {
            runCatching { file.inputStream().use(props::load) }
        }
        return (props.getProperty("BLIND_ASSIST_AMAP_WEB_KEY")
            ?: System.getProperty("BLIND_ASSIST_AMAP_WEB_KEY")
            ?: "").trim()
    }
}
