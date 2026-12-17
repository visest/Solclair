package com.blindassist.orchestrator

import com.blindassist.contracts.*
import com.blindassist.geometry.ImageSpace
import com.blindassist.geometry.RegisteredGround
import com.blindassist.geometry.Salient2DSceneAnalyzer
import com.blindassist.geometry.SpatialMath
import com.blindassist.geometry.VisualFrameProcessor
import kotlin.time.TimeSource
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

/**
 * Serial semantic state machine owned by the orchestrator's frame collector.
 * Expensive work runs on imageDispatcher. Only the owner of an intent can publish its result.
 */
internal class ActivePerception(
    private val state: MutableStateFlow<AssistUiState>,
    private val router: RecognitionRouter,
    private val feedback: FeedbackArbiter,
    private val privacy: PrivacyPolicy,
    private val imageDispatcher: CoroutineDispatcher,
    locator: TextLocatorPort?,
) {
    private val reader = locator?.takeUnless { privacy == PrivacyPolicy.LOCAL_SECURE_ONLY }
        ?.let { LocalReader(it, imageDispatcher) }
    private val samples = MutableStateFlow<SceneSample?>(null)
    private var pressed: SceneSample? = null
    // Index extension can end a few samples before the SDK reports a pinch.
    private var recentAim: SceneSample? = null
    private var adjacentExposure: SceneSample? = null
    private var listening = false
    private var lastPress: kotlin.time.TimeMark? = null
    private var lastObservedAt = TimeSource.Monotonic.markNow()
    private var search: VoiceCommandIntent.SearchSemanticTarget? = null
    private var searchExpiry: Job? = null
    private var reading: ReadingAnchor? = null
    private var lastShown: TextLineObservation? = null
    private var lastMatchNs = 0L
    private var lastScan: TextScan? = null
    private var lastScanNs: Long? = null
    private var scanJob: Job? = null
    private var recognition: Job? = null
    private data class PendingQuestion(
        val question: SceneQuestion,
        val started: Stamp,
        val pose: Pose,
        val lockedPoint: Long?,
        val needsPoint: Boolean,
        val needsImage: Boolean,
    )
    private var pending: PendingQuestion? = null
    private var pendingExpiry: Job? = null
    private var voiceId = 900_000L
    private var owner: Long? = null
    private var voiceOwned = false
    private var explicitAction = false
    private var readingTask = false
    private var consumedPoint: Long? = null
    private var consumedOcr = false
    private var heldTrigger = false
    private var blocked = false
    private var steadySinceNs = 0L
    private var resumeAfterNs = 0L
    private var cueUntilNs = 0L
    private val canShow get() = state.value.let {
        it.enhancementConfig.enabled && it.enhancementConfig.enableMagnifierViewport &&
            (it.userTier == AssistUserTier.LOW_VISION || it.userTier == AssistUserTier.SEVERE_DARK)
    }

    private fun releaseRequest() {
        pending = null
        pendingExpiry?.cancel()
        pendingExpiry = null
        recognition?.cancel()
        recognition = null
        readingTask = false
        owner?.let(feedback::cancelRequest)
        owner = null
        voiceOwned = false
        explicitAction = false
        reading = null
        state.update { it.copy(readingWindow = null, activeCue = null, lastRecognition = null, isInspecting = false) }
    }

    private fun endSearch() {
        searchExpiry?.cancel()
        searchExpiry = null
        if (search != null) state.update { it.copy(targetSearchCategory = null) }
        search = null
    }

    private fun clearScan() {
        scanJob?.cancel()
        scanJob = null
        lastScan = null
        lastScanNs = null
    }

    fun reset() {
        releaseRequest()
        endSearch()
        clearScan()
        samples.value = null
        recentAim = null
        endSpeech()
        lastPress = null
        consumedPoint = null
        consumedOcr = false
        heldTrigger = false
        lastShown = null
        lastMatchNs = 0L
        blocked = false
        resumeAfterNs = 0L
        steadySinceNs = 0L
    }

    fun clearReading() {
        clearScan()
        lastShown = null
        if (reading != null || readingTask) releaseRequest()
    }

    fun stopInspection() {
        endSearch()
        clearScan()
        releaseRequest()
        samples.value?.let {
            consumedPoint = it.point?.requestId
            consumedOcr = true
            resumeAfterNs = it.stamp.timeNs + 3_000_000_000L
        }
    }

    /** Duplicates can arrive through physical keys, SDK button callbacks and polled frames. */
    fun beginSpeech(fromPinch: Boolean = false): Boolean {
        if (blocked) return false
        if (lastPress?.elapsedNow()?.inWholeMilliseconds?.let { it < 480L } == true) return false
        val latest = samples.value?.takeIf { lastObservedAt.elapsedNow().inWholeMilliseconds <= 550 }
        pressed = if (fromPinch && latest != null && latest.point == null) recentAim ?: latest else latest
        adjacentExposure = null
        listening = true
        if (pressed?.point?.isLocked == true) consumedPoint = pressed?.point?.requestId
        releaseRequest()
        scanJob?.cancel()
        scanJob = null
        return true
    }

    /** A cancelled gesture or a permission prompt must not debounce the next actual request. */
    fun confirmSpeechStart() {
        lastPress = TimeSource.Monotonic.markNow()
    }

    /** Keep a miss as a miss, even when the live ray later hits another object. */
    fun pressedRange(): RangefinderReading? = pressed?.frame?.takeIf { it.registration != null }
        ?.let { RegisteredGround.range(it, true, null, null) }

    fun endSpeech() {
        pressed = null
        adjacentExposure = null
        listening = false
    }

    private fun say(text: String, id: Long? = null, result: RecognitionResult? = null) {
        val s = samples.value ?: return
        if (blocked) return
        val now = s.stamp.copy(timeNs = s.stamp.timeNs + lastObservedAt.elapsedNow().inWholeNanoseconds)
        if (!state.value.voiceMuted && state.value.acousticProfile != AcousticProfile.HAPTIC_ONLY) {
            feedback.submitVoice(FeedbackEvent.VoiceAnnouncement(
                "inspect_${now.timeNs}", FeedbackPriority.HIGH, now, text, requestId = id,
                cooldownKey = id?.let { "inspect_${it}_${result?.task}" },
            ))
        }
        cueUntilNs = now.timeNs + 2_800_000_000L
        state.update {
            // An explicit reply may finish after a turn. Speak the original target
            // but never attach its text to whatever the wearer is now facing.
            val offscreen = canShow && result?.task == RecognitionTask.TEXT_OCR && !result.isError &&
                it.readingWindow == null
            it.copy(lastRecognition = result.takeUnless { offscreen }, lastAnnouncement = text,
                activeCue = text.takeUnless { offscreen }, isInspecting = false)
        }
    }

    fun startSearch(scope: CoroutineScope, intent: VoiceCommandIntent.SearchSemanticTarget) {
        stopInspection()
        val category = intent.category ?: return
        if (blocked) return
        search = intent
        state.update { it.copy(targetSearchCategory = category) }
        if (samples.value?.let(::tryMatch) == true) return
        say("正在找${intent.side.label}${category.labelZh}")
        searchExpiry = scope.launch {
            delay(8_000L)
            if (search == intent) {
                endSearch()
                say("暂时没找到")
            }
        }
    }

    private fun tryMatch(sample: SceneSample): Boolean {
        val request = search ?: return false
        val reply = sample.find(request.category ?: return false, request.side) ?: return false
        endSearch()
        say(reply)
        return true
    }

    fun inspect(scope: CoroutineScope, q: SceneQuestion) {
        endSearch()
        releaseRequest()
        if (blocked) return
        val snapshot = pressed ?: samples.value?.takeIf { lastObservedAt.elapsedNow().inWholeMilliseconds <= 550 }
        if (snapshot == null || snapshot.stamp.worldEpoch != samples.value?.stamp?.worldEpoch) {
            say("暂时没有画面")
            return
        }
        val needsPoint = snapshot.point?.isLocked != true &&
            (q.requiresPoint || snapshot.point != null && q.side == SceneSide.ANY)
        val needsImage = snapshot.frame.registration != null && snapshot.image == null &&
            (q.readsText || q.kind == SceneQuestion.Kind.SIGNAL)
        if (needsPoint || needsImage) {
            // Speech and the end of a pointing dwell can occur in either order.
            // Never silently answer a deictic request with a centered crop.
            val start = samples.value ?: return
            val request = PendingQuestion(q, start.stamp, snapshot.frame.headPose,
                snapshot.point?.takeIf { it.isLocked }?.requestId, needsPoint, needsImage)
            pending = request
            scanJob?.cancel()
            state.update { it.copy(isInspecting = true) }
            pendingExpiry = scope.launch {
                delay(2_200L)
                if (pending === request) finishPending(request)
            }
            matchPending(scope, start)
            return
        }
        resolveQuestion(scope, snapshot, q, adjacentExposure)
    }

    private fun finishPending(request: PendingQuestion) {
        pending = null
        pendingExpiry?.cancel()
        pendingExpiry = null
        say(when {
            request.needsPoint -> "没定位到指向"
            request.question.readsText -> "读字画面不可用"
            else -> "画面不可用"
        })
    }

    private fun matchPending(scope: CoroutineScope, next: SceneSample): Boolean {
        val request = pending ?: return false
        if (next.stamp.worldEpoch != request.started.worldEpoch ||
            next.stamp.timeNs - request.started.timeNs !in 0L..2_200_000_000L ||
            request.lockedPoint != null && request.lockedPoint != next.point?.requestId ||
            !request.needsPoint && !ImageSpace.near(request.pose, next.frame.headPose)
        ) {
            finishPending(request)
            return true
        }
        if (request.needsPoint && next.point?.isLocked != true || request.needsImage && next.image == null) return true
        pending = null
        pendingExpiry?.cancel()
        pendingExpiry = null
        resolveQuestion(scope, next, request.question, null)
        return true
    }

    private fun resolveQuestion(
        scope: CoroutineScope, snapshot: SceneSample, q: SceneQuestion, adjacent: SceneSample?,
    ) {
        consumedPoint = samples.value?.point?.requestId
        consumedOcr = true
        val target = snapshot.focus(q, ++voiceId)
        if (target == null) {
            say("没看清")
            return
        }
        launch(scope, snapshot, target, q, adjacent)
    }

    fun onSigns(signs: List<Salient2DDetection>): Boolean {
        val sample = samples.value ?: return false
        val next = sample.copy(signs = signs)
        samples.value = next
        return !blocked && !listening && tryMatch(next)
    }

    fun update(scope: CoroutineScope, next: SceneSample) {
        val frame = next.frame
        if (frame.health == TrackingHealth.LOST) {
            reset()
            return
        }
        val prev = samples.value
        val now = frame.stamp.timeNs
        lastObservedAt = TimeSource.Monotonic.markNow()
        samples.value = next
        val critical = next.hazards.any { it.risk == RiskLevel.CRITICAL } ||
            next.steps.any { it.isImmediateStep() }
        if (critical && !blocked) {
            stopInspection()
            endSpeech()
        }
        blocked = critical
        recentAim = when {
            critical || frame.assistantHands == null -> null
            next.point?.source == PointingSource.BARE_HAND -> next
            next.point != null || (next.image == null && frame.registration?.cameraAwaitingPose != true) -> null
            else -> recentAim?.takeIf {
                now - it.stamp.timeNs in 0L..280_000_000L &&
                    it.stamp.worldEpoch == frame.stamp.worldEpoch &&
                    ImageSpace.near(it.frame.headPose, frame.headPose)
            }
        }
        if (critical) return
        if (now >= cueUntilNs && state.value.activeCue != null) {
            state.update { it.copy(activeCue = null, lastRecognition = if (reading == null) null else it.lastRecognition) }
        }
        if (listening) {
            val start = pressed
            if (start == null || (now - start.stamp.timeNs in 0L..800_000_000L &&
                    ImageSpace.near(start.frame.headPose, frame.headPose) &&
                    (start.point?.isLocked != true && next.point?.isLocked == true ||
                        start.image == null && next.image != null && start.point?.isLocked != true))
            ) {
                pressed = next
                adjacentExposure = null
            } else if (adjacentExposure == null && next.confirmsExposureOf(start)) {
                // Keep just the next independent exposure, even if recognition returns seconds later.
                adjacentExposure = next
            }
        }

        val moving = state.value.vorMotionSuppressed ||
            prev != null && !ImageSpace.near(prev.frame.headPose, frame.headPose, .06f, .9995f)
        if (moving || next.image == null || prev == null) {
            steadySinceNs = now
            clearScan()
            reading = null
            lastShown = null
            if (next.image == null && frame.registration?.cameraAwaitingPose != true &&
                (prev?.image != null || prev?.frame?.registration?.cameraAwaitingPose == true)
            ) {
                // A loss of readback (including a permission change) invalidates retained pixels.
                pressed = null
                adjacentExposure = null
                if (readingTask || owner != null || pending != null) releaseRequest()
            } else if (moving && readingTask && !explicitAction) {
                releaseRequest()
                consumedPoint = null
            }
        }
        val placed = reading?.takeIf { canShow && !moving }?.place(next)
        if (placed == null) reading = null
        val window = placed.takeUnless { reading?.hidden == true }
        if (window != state.value.readingWindow) state.update {
            // Never move a disappeared sign's digits into the head-locked status cue.
            val expiredText = window == null && it.lastRecognition?.task == RecognitionTask.TEXT_OCR
            it.copy(
                readingWindow = window,
                activeCue = if (expiredText) null else it.activeCue,
                lastRecognition = if (expiredText || window == null && it.activeCue == null) null else it.lastRecognition,
            )
        }

        val point = next.point
        val trigger = frame.primaryTriggerActive || frame.secondaryTriggerActive || frame.pinchActive
        val deliberate = trigger && !heldTrigger
        heldTrigger = trigger
        if (!listening && matchPending(scope, next)) return
        if (owner != null && !explicitAction && point?.requestId != owner) {
            // A short explicit pinch is complete when released. A passive hover remains cancellable.
            if (recognition?.isActive == true) releaseRequest()
            else if (state.value.activeCue != null) state.update { it.copy(activeCue = null, lastRecognition = null) }
        }
        if (point != null && point.isLocked && !listening) {
            val changed = point.requestId != consumedPoint
            val wantsOcr = point.requestTextOcr && !consumedOcr
            if (deliberate || changed || wantsOcr) {
                val passiveAfterRelease = explicitAction && frame.registration != null && !trigger &&
                    point.source != PointingSource.TOUCH_RAY
                if ((voiceOwned || passiveAfterRelease) && !deliberate &&
                    (recognition?.isActive == true || now < cueUntilNs)
                ) {
                    consumedPoint = point.requestId
                    consumedOcr = point.requestTextOcr
                } else if (deliberate || !moving) {
                    consumedPoint = point.requestId
                    consumedOcr = point.requestTextOcr
                    endSearch()
                    launch(scope, next, point, null)
                }
            }
        }
        if (!listening && search != null && tryMatch(next)) return
        if (!listening && reader != null && canShow && !moving && next.image != null &&
            (point == null || reading?.directed == true) && search == null && recognition?.isActive != true &&
            now >= resumeAfterNs && now - steadySinceNs >= 350_000_000L
        ) watch(scope, next, reader)
    }

    private fun watch(scope: CoroutineScope, sample: SceneSample, local: LocalReader) {
        val image = sample.image ?: return
        val now = image.stamp.timeNs
        if (scanJob?.isActive == true || lastScanNs?.let { now - it < 620_000_000L } == true) return
        val bound = reading?.takeIf { it.directed }
        lastScanNs = now
        scanJob = scope.launch {
            val scan = local.scan(sample)
            val current = samples.value ?: return@launch
            if (!isActive || !canShow || (current.point != null && bound == null) ||
                current.stamp.timeNs - now !in 0..1_300_000_000L ||
                !ImageSpace.near(sample.frame.headPose, current.frame.headPose)
            ) return@launch
            if (bound != null) {
                if (reading !== bound) return@launch
                val previous = lastScan
                lastScan = scan
                verifyDirected(local, sample, bound, scan, previous)
                return@launch
            }
            val line = scan?.let { local.ambient(it, lastScan, sample) }
            lastScan = scan
            if (line == null) {
                if (now - lastMatchNs > 1_500_000_000L) lastShown = null
                if (reading?.owner == null && !voiceOwned) {
                    reading = null
                    state.update { it.copy(readingWindow = null) }
                }
                return@launch
            }
            lastMatchNs = now
            val same = lastShown?.sameAs(line) == true
            if (same && reading == null) return@launch
            val window = local.enlarge(sample, line, true) ?: return@launch
            val until = if (same) {
                val active = reading ?: return@launch
                if (active.directed) active.untilNs else now + 4_500_000_000L
            } else {
                now + 4_500_000_000L
            }
            lastShown = line
            show(ReadingAnchor(window, sample, null, until, line, directed = false))
        }
    }

    /** Check the same projected line, including after a grip has been released. A changed
     * number must earn two readings again, without replaying speech or extending the timer. */
    private suspend fun verifyDirected(
        local: LocalReader, sample: SceneSample, bound: ReadingAnchor,
        scan: TextScan?, previous: TextScan?,
    ) {
        val roi = bound.expectedRoi(sample)
        val line = if (roi == null) null else scan?.lines?.singleOrNull { candidate ->
            bound.line.copy(text = candidate.text, roi = roi).sameAs(candidate)
        }
        val unchanged = line != null && bound.line.text == line.text && !bound.hidden
        if (!unchanged && !bound.hidden) {
            bound.hide()
            owner?.let(feedback::cancelRequest)
            state.update { it.copy(readingWindow = null, activeCue = null, lastRecognition = null) }
            lastShown = null
        }
        if (line == null || previous?.confirms(line, sample) != true) return
        if (unchanged && bound.window.transcript != null) return
        val view = local.enlarge(sample, line, true) ?: return
        if (bound !== reading) return
        lastShown = line
        lastMatchNs = sample.stamp.timeNs
        show(ReadingAnchor(view, sample, bound.owner, bound.untilNs, line))
    }

    private fun show(anchor: ReadingAnchor) {
        val current = samples.value ?: return
        if (blocked || !canShow || state.value.vorMotionSuppressed) return
        val view = anchor.place(current) ?: return
        reading = anchor
        state.update { it.copy(readingWindow = view) }
    }

    private fun launch(
        scope: CoroutineScope,
        sample: SceneSample,
        focus: PointingTarget,
        query: SceneQuestion?,
        adjacent: SceneSample? = null,
    ) {
        releaseRequest()
        scanJob?.cancel()
        owner = focus.requestId
        voiceOwned = query != null
        val handsFree = query == null && !sample.frame.primaryTriggerActive &&
            !sample.frame.secondaryTriggerActive && !sample.frame.pinchActive && focus.source != PointingSource.TOUCH_RAY
        explicitAction = !handsFree
        val autoRead = handsFree && reader != null && state.value.userTier != AssistUserTier.SIGHTED &&
            !state.value.vorMotionSuppressed
        readingTask = focus.requestTextOcr || autoRead
        state.update { it.copy(isInspecting = true) }
        recognition = scope.launch {
            val reply = try {
                withTimeoutOrNull(4_500L) { resolve(sample, focus, query, autoRead, handsFree, adjacent) }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                null
            } ?: failure(focus, "没看清")
            if (!isActive || blocked || owner != reply.requestId || reply.stamp.worldEpoch != samples.value?.stamp?.worldEpoch) return@launch
            val x = focus.imagePoint?.u
            val bearing = when {
                reply.isError || reply.backendId == "scene" -> ""
                query != null && query.side != SceneSide.ANY -> query.side.label + "，"
                x != null && (x < .4f || x > .6f) -> SceneSide.at(x).label + "，"
                else -> ""
            }
            val spoken = if (handsFree && reply.task == RecognitionTask.TEXT_OCR &&
                (reply.summaryText.length > 16 || reply.summaryText.count { it.isDigit() } > 6)
            ) {
                if (state.value.readingWindow != null) "有文字，已放大" else "有文字，可说读一下"
            } else bearing + reply.summaryText
            say(spoken, focus.requestId, reply)
        }
    }

    private fun failure(focus: PointingTarget, message: String) = RecognitionResult(
        focus.requestId, focus.stamp,
        if (focus.requestTextOcr) RecognitionTask.TEXT_OCR else RecognitionTask.OBJECT_IDENTIFY,
        message, 0f, "scene", isError = true,
    )

    private suspend fun resolve(
        sample: SceneSample,
        focus: PointingTarget,
        query: SceneQuestion?,
        autoRead: Boolean,
        handsFree: Boolean,
        adjacent: SceneSample?,
    ): RecognitionResult {
        fun answer(text: String?) = if (text == null) failure(focus, "没看清") else RecognitionResult(
            focus.requestId, focus.stamp, RecognitionTask.OBJECT_IDENTIFY, text, focus.confidence, "scene",
        )
        if (query?.kind == SceneQuestion.Kind.DISTANCE) {
            val hit = focus.worldHitPoint ?: return failure(focus, "没有测距回波")
            val dist = SpatialMath.distance(hit, sample.frame.headPose.position)
            return answer(formatTerseDistanceZh(dist))
        }
        if (query?.kind == SceneQuestion.Kind.SIGNAL) {
            val image = sample.image ?: return failure(focus, "画面不可用")
            val signs = withContext(imageDispatcher) { Salient2DSceneAnalyzer.detectAll(image) }
            return answer(sample.copy(signs = signs).signal(query, focus))
        }
        val image = sample.image?.takeIf { focus.hasImageProjection }
        if (reader != null && (focus.requestTextOcr || autoRead)) {
            if (image == null && focus.requestTextOcr) {
                return failure(focus, if (sample.image == null) "读字画面不可用" else "无法定位文字")
            }
            if (image != null) {
                val read = readLine(reader, sample, focus, query, adjacent, handsFree)
                if (read != null) return read
                if (focus.requestTextOcr) return failure(focus, "没看清文字")
            }
        }
        val task = if (focus.requestTextOcr) RecognitionTask.TEXT_OCR else RecognitionTask.OBJECT_IDENTIFY
        val request = InferenceRequest(
            requestId = focus.requestId, stamp = focus.stamp, task = task,
            frameRef = sample.frame.imageRef?.takeIf { focus.hasImageProjection },
            roi = focus.roi.takeIf { focus.hasImageProjection },
            targetIdHint = focus.targetId, targetLabelHint = focus.targetLabelHint,
            deadlineMs = 4_000L,
            privacy = when {
                privacy == PrivacyPolicy.LOCAL_SECURE_ONLY -> PrivacyPolicy.LOCAL_SECURE_ONLY
                !handsFree && state.value.recognitionMode == RecognitionMode.HYBRID_CLOUD -> PrivacyPolicy.CLOUD_ALLOWED
                else -> PrivacyPolicy.LOCAL_READBACK_ONLY
            },
            croppedImage = image?.let { withContext(imageDispatcher) { VisualFrameProcessor.cropRoi(it, focus.roi) } },
        )
        val result = router.infer(request)
        if (result.requestId != focus.requestId || result.stamp != focus.stamp) return failure(focus, "没看清")
        return if (result.summaryText == "前方物体" || result.summaryText.isBlank()) failure(focus, "没看清") else result
    }

    private fun SceneSample.confirmsExposureOf(sample: SceneSample): Boolean {
        val t0 = sample.image?.stamp ?: return false
        val t1 = image?.stamp ?: return false
        return t1.worldEpoch == t0.worldEpoch && t1.timeNs - t0.timeNs in 1L..1_650_000_000L &&
            ImageSpace.near(frame.headPose, sample.frame.headPose)
    }

    private suspend fun nextImage(sample: SceneSample): SceneSample? = withTimeoutOrNull(850L) {
        samples.first { it?.confirmsExposureOf(sample) == true }
    }

    private suspend fun readLine(
        local: LocalReader, sample: SceneSample, target: PointingTarget, q: SceneQuestion?,
        adjacent: SceneSample?, handsFree: Boolean,
    ): RecognitionResult? {
        // Use the whole image first to avoid cutting off minus signs or the first digit.
        val cached = lastScan?.takeIf { it.stamp == sample.image?.stamp }
        var region = Roi.FULL
        var scan = cached ?: local.scan(sample) ?: return null
        var line = local.select(scan.lines, target, q)
        if (line == null && target.imagePoint != null && !scan.lines.any { ImageSpace.contains(target.roi, ImageSpace.center(it.roi)) }) {
            region = ImageSpace.padded(target.roi, .06f, .04f)
            scan = local.scan(sample, region) ?: return null
            line = local.select(scan.lines, target, q)
        }
        val chosen = line ?: return null
        val hasDigits = chosen.text.any(Char::isDigit)
        val ownerId = if (handsFree) target.requestId else null
        var confirmed = lastScan?.confirms(chosen, sample) == true
        if (!confirmed && hasDigits) {
            val pixels = local.enlarge(sample, chosen, false) ?: return null
            show(ReadingAnchor(pixels, sample, ownerId, sample.stamp.timeNs + 3_500_000_000L, chosen))
            val next = adjacent ?: nextImage(sample)
            confirmed = next != null && local.scan(next, region)?.confirms(chosen, sample) == true
        }
        val view = local.enlarge(sample, chosen, confirmed || !hasDigits) ?: return null
        val now = samples.value?.stamp?.timeNs ?: return null
        lastShown = chosen
        lastMatchNs = now
        lastScanNs = maxOf(lastScanNs ?: 0L, sample.image?.stamp?.timeNs ?: 0L)
        show(ReadingAnchor(view, sample, ownerId, now + 4_500_000_000L, chosen))
        if (hasDigits && !confirmed) return failure(target, "数字没看清")
        return RecognitionResult(
            target.requestId, target.stamp, RecognitionTask.TEXT_OCR, chosen.text,
            chosen.confidence ?: if (confirmed) .9f else .7f, "local-lines",
        )
    }
}
