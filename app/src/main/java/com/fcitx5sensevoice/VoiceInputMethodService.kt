package com.fcitx5sensevoice

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.content.Intent
import android.content.res.ColorStateList
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.LinearInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ImageButton
import androidx.core.content.ContextCompat
import android.widget.TextView
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class VoiceInputMethodService : InputMethodService() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val asrOwner = Any()
    private val asrExecutor = ProcessAsr.executor
    private lateinit var statusView: TextView
    private lateinit var voiceWaveView: VoiceWaveView
    private lateinit var microphoneButton: ImageButton
    private lateinit var deleteButton: ImageButton
    private lateinit var hintView: TextView
    private lateinit var loadingSkeleton: View
    private lateinit var loadingSheen: View
    private var sheenAnimator: ObjectAnimator? = null
    private var recordingStartedAtMs = 0L
    private var capturedSamples = 0
    private var recordingSessionActive = false
    private var recordingTarget: RecognitionTarget? = null
    private var recordingCancelled = false
    private var holdToTalk = false
    private var autoStartPending = false
    private var preview = ""
    private val recordingTimeout = Runnable { recorder.stop() }
    private var asrInitializing = false
    private var asrReady = false
    private var asrInitError: String? = null
    private var loadedAsrSettings: StreamingAsrSettings? = null
    @Volatile private var loadedModelGeneration = -1L
    private var loadedUiLanguage: UiLanguage? = null
    private var loadedNightMode = -1
    @Volatile private var asrInitializationGeneration = 0L
    private var inputSession = 0L
    @Volatile private var recordingGeneration = 0L
    private var inputViewActive = false
    private var voiceState = VoiceState.IDLE
    private var microphonePressed = false
    private var longPressTriggered = false
    private var deletePressed = false
    private var deleteRepeating = false

    private val longPressRunnable = Runnable {
        if (microphonePressed && recorder.state in setOf(AudioRecorderState.IDLE, AudioRecorderState.ERROR)) {
            if (beginRecording(hold = true)) {
                longPressTriggered = true
                Log.i(TAG, "MIC_GESTURE mode=hold action=start")
                microphoneButton.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
        }
    }

    private val deleteRepeatRunnable = object : Runnable {
        override fun run() {
            if (!deletePressed) return
            if (!deleteRepeating) {
                deleteRepeating = true
                deleteButton.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                Log.d(TAG, "DELETE_KEY mode=repeat action=start")
            }
            deletePreviousCharacter()
            mainHandler.postDelayed(this, DELETE_REPEAT_INTERVAL_MS)
        }
    }

    @Volatile
    private var destroyed = false

    @Volatile
    private var asrEngine: AsrEngine? = null

    private val recorder by lazy {
        PcmAudioRecorder(
            onStateChanged = { state -> postToMain { onRecorderStateChanged(state) } },
            onError = { error -> postToMain { showRecorderError(error) } },
        )
    }

    // The service's own resources are frozen at creation, so a language or theme change in Settings
    // never reaches them. Derive the UI context from the current preferences on every call.
    private fun uiContext(): Context = wrapUiTheme(ContextCompat.getContextForLanguage(applicationContext))

    override fun onCreate() {
        super.onCreate()
        window?.window?.configureDisplayCutout()
        Log.i(TAG, "IME_CREATED")
        ProcessAsr.configure(AppSettings(this).loadModelResidency())
        initializeAsr()
    }

    override fun onCreateInputView(): View = inflateInputView()

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        inputSession++
        if (inputViewActive) invalidateCapture()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        refreshInputViewIfUiChanged()
        if (!inputViewActive) autoStartPending = true
        inputViewActive = true
        ProcessAsr.activate(asrOwner)
        reloadAsrIfSettingsChanged()
        if (!recordingSessionActive && recordingTarget == null) renderIdleState()
        maybeAutoStart()
    }

    private fun maybeAutoStart() {
        if (!inputViewActive || !autoStartPending) return
        if (!hasMicrophonePermission() || !isVoiceAllowed(currentInputEditorInfo)) {
            autoStartPending = false
            return
        }
        if (asrReady && !recordingSessionActive && currentInputConnection != null) {
            autoStartPending = false
            beginRecording()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshInputViewIfUiChanged()
    }

    // Rebuilding the panel would drop an in-progress recording, so defer language/night-mode switches until idle.
    private fun refreshInputViewIfUiChanged() {
        val uiLanguage = currentUiLanguage(this)
        val nightMode = uiContext().resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        if (loadedUiLanguage == uiLanguage && loadedNightMode == nightMode) return
        if (recorder.state != AudioRecorderState.IDLE || recordingSessionActive) return
        loadedUiLanguage = uiLanguage
        loadedNightMode = nightMode
        if (::statusView.isInitialized) setInputView(inflateInputView())
    }

    private fun inflateInputView(): View =
        LayoutInflater.from(uiContext()).inflate(R.layout.input_view, null).also { view ->
            view.applyImePanelInsets()
            statusView = view.findViewById(R.id.status)
            hintView = view.findViewById(R.id.status_hint)
            loadingSkeleton = view.findViewById(R.id.loading_skeleton)
            loadingSheen = view.findViewById(R.id.loading_sheen)
            voiceWaveView = view.findViewById(R.id.voice_wave)
            view.findViewById<ImageButton>(R.id.back).setOnClickListener {
                returnToPreviousInputMethod()
            }
            deleteButton = view.findViewById<ImageButton>(R.id.delete).apply {
                setOnClickListener {
                    deletePreviousCharacter()
                    Log.d(TAG, "DELETE_KEY mode=tap")
                }
                setOnTouchListener(::onDeleteTouch)
            }
            microphoneButton = view.findViewById<ImageButton>(R.id.microphone).apply {
                setOnClickListener { toggleRecording() }
                setOnTouchListener(::onMicrophoneTouch)
            }
            view.findViewById<ImageButton>(R.id.enter).setOnClickListener { sendEnterOrEditorAction() }
            renderIdleState()
        }

    override fun onFinishInputView(finishingInput: Boolean) {
        inputViewActive = false
        inputSession++
        invalidateCapture()
        stopDeleteRepeat()
        stopSheen()
        ProcessAsr.idle(asrOwner)
        super.onFinishInputView(finishingInput)
    }

    override fun onFinishInput() {
        inputViewActive = false
        inputSession++
        invalidateCapture()
        ProcessAsr.idle(asrOwner)
        super.onFinishInput()
    }

    private fun invalidateCapture() {
        autoStartPending = false
        recordingCancelled = false
        mainHandler.removeCallbacks(recordingTimeout)
        mainHandler.removeCallbacks(longPressRunnable)
        if (recordingTarget != null) {
            recordingTarget = null
            recordingGeneration++
            resetAsr()
        }
        preview = ""
        if (::hintView.isInitialized) hintView.text = ""
        recorder.stop()
    }

    override fun onDestroy() {
        destroyed = true
        recorder.release()
        asrEngine = null
        ProcessAsr.detach(asrOwner)
        mainHandler.removeCallbacksAndMessages(null)
        Log.i(TAG, "IME_DESTROYED")
        super.onDestroy()
    }

    private fun toggleRecording() {
        when (recorder.state) {
            AudioRecorderState.STARTING,
            AudioRecorderState.RECORDING,
                -> recorder.stop()

            AudioRecorderState.IDLE,
            AudioRecorderState.ERROR,
                -> beginRecording()

            AudioRecorderState.STOPPING -> Unit
        }
    }

    private fun beginRecording(hold: Boolean = false): Boolean {
        if (!inputViewActive || !isVoiceAllowed(currentInputEditorInfo) || currentInputConnection == null) return false
        if (recordingSessionActive || recordingTarget != null) return false
        if (!hasMicrophonePermission()) {
            openPermissionActivity()
            return false
        }
        if (!asrReady || asrModelIsStale()) {
            if (!hold) autoStartPending = true
            if (!asrInitializing) initializeAsr()
            return false
        }
        if (recorder.state !in setOf(AudioRecorderState.IDLE, AudioRecorderState.ERROR)) return false
        startRecording(hold)
        return true
    }

    private fun onMicrophoneTouch(view: View, event: MotionEvent): Boolean {
        if (!view.isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                microphonePressed = true
                longPressTriggered = false
                if (recorder.state in setOf(AudioRecorderState.IDLE, AudioRecorderState.ERROR)) {
                    mainHandler.postDelayed(longPressRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                microphonePressed = false
                mainHandler.removeCallbacks(longPressRunnable)
                if (longPressTriggered) {
                    if (recorder.state in setOf(AudioRecorderState.STARTING, AudioRecorderState.RECORDING)) {
                        Log.i(TAG, "MIC_GESTURE mode=hold action=stop")
                        recorder.stop()
                    }
                } else {
                    Log.i(TAG, "MIC_GESTURE mode=toggle action=click")
                    view.performClick()
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                microphonePressed = false
                mainHandler.removeCallbacks(longPressRunnable)
                if (longPressTriggered) cancelRecording()
                return true
            }
        }
        return false
    }

    private fun onDeleteTouch(view: View, event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                deletePressed = true
                deleteRepeating = false
                view.isPressed = true
                mainHandler.postDelayed(deleteRepeatRunnable, ViewConfiguration.getLongPressTimeout().toLong())
                return true
            }

            MotionEvent.ACTION_UP -> {
                val wasRepeating = deleteRepeating
                stopDeleteRepeat()
                view.isPressed = false
                if (!wasRepeating) view.performClick()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                stopDeleteRepeat()
                view.isPressed = false
                return true
            }
        }
        return false
    }

    private fun stopDeleteRepeat() {
        val wasRepeating = deleteRepeating
        deletePressed = false
        deleteRepeating = false
        mainHandler.removeCallbacks(deleteRepeatRunnable)
        if (wasRepeating) Log.d(TAG, "DELETE_KEY mode=repeat action=stop")
    }

    private fun deletePreviousCharacter() {
        abortBeforeEditing()
        sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
    }

    private fun abortBeforeEditing() {
        if (recordingTarget != null || autoStartPending) {
            invalidateCapture()
            renderIdleState()
        }
    }

    // Runs the field's own action (Send, Go, Search, Done) when it has one; otherwise inserts a new line.
    private fun sendEnterOrEditorAction() {
        abortBeforeEditing()
        val options = currentInputEditorInfo?.imeOptions ?: 0
        val action = options and EditorInfo.IME_MASK_ACTION
        val actionAvailable = action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED
        if (actionAvailable && options and EditorInfo.IME_FLAG_NO_ENTER_ACTION == 0) {
            currentInputConnection?.performEditorAction(action)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }

    private fun returnToPreviousInputMethod(manual: Boolean = true) {
        if (manual) {
            invalidateCapture()
            renderIdleState()
        }
        val previous = runCatching { switchToPreviousInputMethod() }.getOrDefault(false)
        if (!previous && manual) {
            getSystemService(InputMethodManager::class.java).showInputMethodPicker()
        }
        Log.i(TAG, "IME_SWITCH_BACK previous=$previous pickerFallback=${!previous && manual}")
    }

    private fun startRecording(hold: Boolean) {
        val engine = asrEngine ?: return
        val target = RecognitionTarget(inputSession, ++recordingGeneration)
        recordingTarget = target
        val pendingChunks = AtomicInteger()
        val queueOverflowed = AtomicBoolean(false)
        var endpointReached = false // ASR worker only
        executeAsr { engine.reset() }
        capturedSamples = 0
        preview = ""
        holdToTalk = hold
        recordingSessionActive = true
        recordingCancelled = false
        recordingStartedAtMs = SystemClock.elapsedRealtime()
        mainHandler.postDelayed(recordingTimeout, MAX_RECORDING_MS)
        Log.i(TAG, "RECORD_START sampleRate=$ASR_SAMPLE_RATE channel=mono encoding=pcm16")
        recorder.start { samples ->
            if (target.recording != recordingGeneration || destroyed || queueOverflowed.get()) return@start
            capturedSamples += samples.size
            if (pendingChunks.incrementAndGet() > MAX_PENDING_CHUNKS) {
                // Fail the utterance instead of dropping speech or growing the queue indefinitely.
                queueOverflowed.set(true)
                pendingChunks.decrementAndGet()
                onAsrFailure(IllegalStateException("Audio processing fell behind"), target.recording)
                return@start
            }
            executeAsr {
                try {
                    if (target.recording != recordingGeneration || endpointReached) return@executeAsr
                    val update = engine.acceptAudio(samples)
                    endpointReached = update.endpoint && !hold
                    if (update.preview != null || endpointReached) postToMain {
                        if (!target.isCurrent(inputViewActive, inputSession, recordingGeneration)) return@postToMain
                        update.preview?.let {
                            if (preview.isEmpty() && it.isNotEmpty()) {
                                Log.i(TAG, "ASR_FIRST_PARTIAL elapsedMs=${SystemClock.elapsedRealtime() - recordingStartedAtMs}")
                            }
                            preview = it
                            if (voiceState == VoiceState.RECORDING) showListeningPreview()
                        }
                        if (update.endpoint && !holdToTalk) recorder.stop()
                    }
                } catch (error: Exception) {
                    onAsrFailure(error, target.recording)
                } finally {
                    pendingChunks.decrementAndGet()
                }
            }
            val audioLevels = pcmAudioLevels(samples)
            postToMain {
                if (target.isCurrent(inputViewActive, inputSession, recordingGeneration) &&
                    voiceState == VoiceState.RECORDING && viewsInitialized()
                ) voiceWaveView.setAudioLevels(audioLevels)
            }
        }
    }

    private fun showListeningPreview() {
        val listeningHint = if (holdToTalk) R.string.status_listening_hint else R.string.status_streaming_hint
        hintView.text = if (preview.isEmpty()) text(listeningHint) else preview.previewTail()
    }

    private fun onRecorderStateChanged(state: AudioRecorderState) {
        if (!::statusView.isInitialized) return
        when (state) {
            AudioRecorderState.IDLE -> {
                if (!recordingSessionActive) return
                recordingSessionActive = false
                mainHandler.removeCallbacks(recordingTimeout)
                val elapsedMs = SystemClock.elapsedRealtime() - recordingStartedAtMs
                Log.i(TAG, "RECORD_STOP durationMs=$elapsedMs samples=$capturedSamples")
                val target = recordingTarget
                when {
                    target != null -> finishRecognition(target)
                    recordingCancelled -> {
                        recordingCancelled = false
                        renderCancelledState()
                    }
                    voiceState != VoiceState.ERROR -> renderIdleState()
                }
                maybeAutoStart()
            }

            AudioRecorderState.STARTING -> {
                voiceState = VoiceState.STARTING
                showStatus(text(R.string.status_starting))
                setMicrophoneAppearance(recording = true, enabled = true)
            }

            AudioRecorderState.RECORDING -> {
                voiceState = VoiceState.RECORDING
                showStatus(text(R.string.status_listening))
                showListeningPreview()
                setMicrophoneAppearance(recording = true, enabled = true)
            }

            AudioRecorderState.STOPPING -> {
                voiceState = VoiceState.STOPPING
                showStatus(text(R.string.status_stopping))
                setMicrophoneAppearance(recording = true, enabled = false)
            }

            AudioRecorderState.ERROR -> Unit
        }
    }

    private fun renderIdleState() {
        if (!viewsInitialized()) return
        voiceState = VoiceState.IDLE
        when {
            inputViewActive && !isVoiceAllowed(currentInputEditorInfo) -> {
                showStatus(text(R.string.status_editor_not_supported))
                setMicrophoneAppearance(recording = false, enabled = false)
            }

            asrInitializing -> {
                showStatus(
                    text(R.string.status_model_initializing),
                    text(R.string.status_model_initializing_hint),
                    busy = true,
                )
                setMicrophoneAppearance(recording = false, enabled = false)
            }

            asrInitError != null -> {
                voiceState = VoiceState.ERROR
                showStatus(
                    text(R.string.status_asr_init_failed),
                    text(R.string.status_asr_init_failed_hint),
                )
                setMicrophoneAppearance(recording = false, enabled = true)
            }

            !hasMicrophonePermission() -> {
                showStatus(text(R.string.status_permission_required), text(R.string.status_permission_required_hint))
                setMicrophoneAppearance(recording = false, enabled = true)
            }

            else -> {
                showStatus(text(R.string.status_ready), text(R.string.status_ready_hint))
                setMicrophoneAppearance(recording = false, enabled = true)
            }
        }
    }

    private fun showRecorderError(error: Throwable) {
        val hadTarget = recordingTarget != null
        recordingSessionActive = false
        invalidateCapture()
        Log.e(TAG, "RECORD_FAILED", error)
        if (!inputViewActive || !hadTarget) {
            if (voiceState != VoiceState.ERROR) renderIdleState()
            return
        }
        if (::statusView.isInitialized) {
            voiceState = VoiceState.ERROR
            showStatus(
                text(R.string.status_recording_failed),
                text(R.string.status_recording_failed_hint, error.message ?: error.javaClass.simpleName),
            )
            setMicrophoneAppearance(recording = false, enabled = true)
        }
    }

    private fun cancelRecording() {
        if (!voiceState.canCancelRecording) return
        invalidateCapture()
        recordingCancelled = true
        Log.i(TAG, "RECORD_CANCEL")
    }

    private fun renderCancelledState() {
        if (!viewsInitialized()) return
        voiceState = VoiceState.IDLE
        showStatus(text(R.string.status_cancelled))
        setMicrophoneAppearance(recording = false, enabled = true)
    }

    private fun reloadAsrIfSettingsChanged() {
        val store = AppSettings(this)
        ProcessAsr.configure(store.loadModelResidency())
        val settings = store.loadStreamingAsr()
        if (settings != loadedAsrSettings || asrModelIsStale()) initializeAsr(settings)
    }

    // A timed residency can release the model while the panel is closed, so the handle this service
    // holds is only valid for the generation it was acquired in.
    private fun asrModelIsStale(): Boolean =
        asrReady && ProcessAsr.modelGeneration != loadedModelGeneration

    private fun initializeAsr(settings: StreamingAsrSettings = AppSettings(this).loadStreamingAsr()) {
        val generation = ++asrInitializationGeneration
        loadedAsrSettings = settings
        asrInitializing = true
        asrReady = false
        asrInitError = null
        if (::statusView.isInitialized) renderIdleState()
        asrExecutor.execute {
            try {
                if (destroyed || generation != asrInitializationGeneration) return@execute
                asrEngine = null
                val startedAt = SystemClock.elapsedRealtime()
                val acquisition = ProcessAsr.acquire(asrOwner, settings) {
                    AsrEngines.create(applicationContext, settings)
                }
                if (destroyed || generation != asrInitializationGeneration) return@execute
                asrEngine = acquisition.engine
                loadedModelGeneration = ProcessAsr.modelGeneration
                Log.i(TAG, "MODEL_READY reused=${acquisition.reused} elapsedMs=${SystemClock.elapsedRealtime() - startedAt}")
                postToMain {
                    if (generation != asrInitializationGeneration) return@postToMain
                    asrInitializing = false
                    asrReady = true
                    renderIdleState()
                    maybeAutoStart()
                }
            } catch (error: Throwable) {
                Log.e(TAG, "MODEL_INIT_FAILED", error)
                postToMain {
                    if (generation != asrInitializationGeneration) return@postToMain
                    asrInitializing = false
                    asrReady = false
                    asrInitError = error.message ?: error.javaClass.simpleName
                    renderIdleState()
                }
            }
        }
    }

    private fun finishRecognition(target: RecognitionTarget) {
        if (!target.isCurrent(inputViewActive, inputSession, recordingGeneration)) return
        val engine = asrEngine ?: return onAsrFailure(IllegalStateException("Engine not ready"), target.recording)
        voiceState = VoiceState.PROCESSING
        showStatus(text(R.string.status_processing), preview.previewTail(), busy = preview.isEmpty())
        setMicrophoneAppearance(recording = false, enabled = false)
        executeAsr {
            if (target.recording != recordingGeneration) return@executeAsr
            try {
                val result = engine.finish()
                postToMain { deliverFinal(target, result) }
            } catch (error: Exception) {
                onAsrFailure(error, target.recording)
            }
        }
    }

    private fun deliverFinal(target: RecognitionTarget, result: String) {
        if (!target.isCurrent(inputViewActive, inputSession, recordingGeneration)) return
        // Consume the transaction before invoking editor IPC: no retry or duplicate final insertion.
        recordingTarget = null
        recordingGeneration++
        preview = ""
        voiceState = VoiceState.RESULT
        setMicrophoneAppearance(recording = false, enabled = true)
        if (result.isBlank()) {
            showStatus(text(R.string.status_empty_result), text(R.string.status_empty_result_hint))
            return
        }
        val committed = isVoiceAllowed(currentInputEditorInfo) && runCatching {
            currentInputConnection?.commitText(result, 1) == true
        }.getOrDefault(false)
        if (!committed) {
            Log.w(TAG, "COMMIT_FAILED reason=editor_unavailable_or_rejected textLength=${result.length}")
            showStatus(text(R.string.status_result_not_committed), text(R.string.status_result_not_committed_hint))
            return
        }
        Log.i(TAG, "COMMIT_SUCCESS textLength=${result.length}")
        showStatus(text(R.string.status_committed), text(R.string.status_committed_hint))
        returnToPreviousInputMethod(manual = false)
    }

    private fun onAsrFailure(error: Throwable, generation: Long) {
        postToMain {
            if (generation != recordingGeneration) return@postToMain
            Log.e(TAG, "ASR_FAILED", error)
            invalidateCapture()
            voiceState = VoiceState.ERROR
            showStatus(
                text(R.string.status_asr_failed),
                text(R.string.status_asr_failed_hint, error.message ?: error.javaClass.simpleName),
            )
            setMicrophoneAppearance(recording = false, enabled = true)
        }
    }

    private fun resetAsr() {
        val engine = asrEngine ?: return
        executeAsr { engine.reset() }
    }

    private fun executeAsr(action: () -> Unit) {
        if (destroyed) return
        asrExecutor.execute {
            if (!destroyed && ProcessAsr.isOwnedBy(asrOwner) && ProcessAsr.modelGeneration == loadedModelGeneration) {
                action()
            }
        }
    }

    private fun postToMain(action: () -> Unit) {
        if (!destroyed) mainHandler.post { if (!destroyed) action() }
    }

    private fun viewsInitialized(): Boolean =
        ::statusView.isInitialized && ::voiceWaveView.isInitialized && ::microphoneButton.isInitialized

    private fun text(id: Int, vararg args: Any): String = uiContext().getString(id, *args)

    // Title is the state, hint is the next action. Busy states show a gray sheen in the detail slot instead.
    // Both views stay laid out (INVISIBLE, not GONE) so the panel height never changes.
    private fun showStatus(title: String, hint: String? = null, busy: Boolean = false) {
        if (!viewsInitialized()) return
        statusView.text = title
        hintView.text = hint.orEmpty()
        hintView.visibility = if (busy) View.INVISIBLE else View.VISIBLE
        loadingSkeleton.visibility = if (busy) View.VISIBLE else View.GONE
        if (busy) loadingSkeleton.post { if (loadingSkeleton.visibility == View.VISIBLE) startSheen() } else stopSheen()
    }

    private fun startSheen() {
        val travel = loadingSkeleton.width.toFloat()
        if (travel == 0f || sheenAnimator?.isRunning == true) return
        sheenAnimator = ObjectAnimator.ofFloat(loadingSheen, View.TRANSLATION_X, -loadingSheen.width.toFloat(), travel).apply {
            duration = SHEEN_DURATION_MS
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            start()
        }
    }

    private fun stopSheen() {
        sheenAnimator?.cancel()
        sheenAnimator = null
        if (::loadingSheen.isInitialized) loadingSheen.translationX = 0f
    }

    private fun setMicrophoneAppearance(recording: Boolean, enabled: Boolean) {
        if (!::microphoneButton.isInitialized || !::voiceWaveView.isInitialized) return
        microphoneButton.isEnabled = enabled
        microphoneButton.setBackgroundResource(
            when {
                recording -> R.drawable.microphone_background_recording
                !enabled -> R.drawable.microphone_background_disabled
                else -> R.drawable.microphone_background_idle
            },
        )
        microphoneButton.setImageResource(if (recording) R.drawable.ic_stop else R.drawable.ic_microphone)
        microphoneButton.imageTintList = ColorStateList.valueOf(
            getColor(
                if (!enabled && !recording) {
                    R.color.voice_mic_disabled_content
                } else {
                    R.color.voice_on_accent
                },
            ),
        )
        voiceWaveView.setWaveColor(
            getColor(
                when {
                    recording -> R.color.voice_wave_recording
                    !enabled -> R.color.voice_wave_disabled
                    else -> R.color.voice_wave_idle
                },
            ),
        )
        voiceWaveView.setRecording(voiceState == VoiceState.RECORDING)
        microphoneButton.contentDescription = uiContext().getString(
            when {
                !enabled -> R.string.microphone_busy
                recording -> R.string.stop_recording
                else -> R.string.start_recording
            },
        )
    }

    private fun hasMicrophonePermission(): Boolean =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun openPermissionActivity() {
        startActivity(Intent(this, SettingsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(SettingsActivity.EXTRA_REQUEST_MICROPHONE_PERMISSION, true)
        })
    }

    private companion object {
        const val TAG = "FCITX5-SENSEVOICE"
        const val MAX_PENDING_CHUNKS = 12
        const val MAX_RECORDING_MS = 30_000L
        const val DELETE_REPEAT_INTERVAL_MS = 100L
        const val SHEEN_DURATION_MS = 1400L
    }
}

internal fun isVoiceAllowed(info: EditorInfo?): Boolean =
    info != null && isVoiceAllowedForInputType(info.inputType)

internal fun isVoiceAllowedForInputType(inputType: Int): Boolean {
    val variation = inputType and InputType.TYPE_MASK_VARIATION
    return when (inputType and InputType.TYPE_MASK_CLASS) {
        InputType.TYPE_CLASS_TEXT -> variation !in setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
        )
        InputType.TYPE_CLASS_NUMBER -> variation != InputType.TYPE_NUMBER_VARIATION_PASSWORD
        else -> true
    }
}
