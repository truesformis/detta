package com.detta.app.service

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import com.detta.app.DettaApp
import com.detta.app.MainActivity
import com.detta.app.R
import com.detta.app.data.Prefs
import com.detta.app.data.prefs
import com.detta.app.databinding.ViewBubbleBinding
import com.detta.app.ui.ThemeColors
import com.detta.app.util.CrashLog
import com.detta.app.util.dp
import com.detta.app.util.formatClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot

/**
 * Servizio in primo piano che disegna sopra le altre app il controllo vocale flottante:
 *  - BOLLA: cerchio antracite da 44 dp, trascinabile, tocco o pressione prolungata;
 *  - CAPSULA: lo stesso controllo si espande orizzontalmente durante registrazione e
 *    trascrizione (indicatore rosso, timer, onda, annulla, ferma) e mostra per ~1,4 s
 *    la conferma verde a trascrizione completata, poi torna bolla.
 * È l'equivalente Android dell'overlay + scorciatoia di Handy.
 */
class FloatingBubbleService : Service() {

    companion object {
        private const val NOTIFICATION_ID = 21
        private const val ACTION_STOP_BUBBLE = "com.detta.app.action.STOP_BUBBLE"
        private const val HOLD_THRESHOLD_MS = 350L
        private const val IDLE_FADE_DELAY_MS = 3500L
        private const val IDLE_FADE_DURATION_MS = 450L
        private const val IDLE_FADE_ALPHA = 0.45f
        private const val EXPAND_DURATION_MS = 190L
        private const val DONE_VISIBLE_MS = 1400L
        private const val IDLE_SETTLE_MS = 140L
        private const val BUBBLE_DP = 44
        private const val SHADOW_PAD_DP = 6
        private const val WINDOW_DP = BUBBLE_DP + SHADOW_PAD_DP * 2
        private const val EDGE_MARGIN_DP = 2

        @Volatile
        var isRunning = false
            private set

        /** true quando la bolla è visibile (solo per la diagnostica). */
        @Volatile
        var bubbleShown = false
            private set

        fun start(context: Context) {
            if (isRunning) return
            try {
                ContextCompat.startForegroundService(context, Intent(context, FloatingBubbleService::class.java))
            } catch (t: Throwable) {
                CrashLog.event("bolla", "servizio non avviato: ${t.javaClass.simpleName}")
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FloatingBubbleService::class.java))
        }
    }

    private lateinit var wm: WindowManager
    private lateinit var prefs: Prefs

    /** Contesto con il tema dell'app: le viste Material non possono usare il tema di sistema del Service. */
    private lateinit var uiContext: Context

    private var binding: ViewBubbleBinding? = null
    private var params: WindowManager.LayoutParams? = null
    private var bubbleVisible = false

    /** true per ~1,4 s dopo una trascrizione riuscita: mostra la capsula di conferma. */
    private var shownDone = false
    /** true quando il controllo è una capsula espansa. */
    private var expanded = false
    /** true durante l'animazione di espansione/contrazione: i tocchi nuovi vengono ignorati. */
    private var transitioning = false
    /** true se la capsula si espande verso sinistra (bolla nella metà destra dello schermo). */
    private var anchoredEnd = true
    /** Posizione della finestra della bolla (compressa) prima dell'espansione. */
    private var bubbleWindowX = 0
    private var bubbleWindowY = 0
    private var defaultPositioned = false
    private var lastResultTimestamp = 0L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private var timerJob: Job? = null
    private var widthAnimator: ValueAnimator? = null
    private var morphAnimator: ValueAnimator? = null
    private var alphaAnimator: ValueAnimator? = null
    private var fadeRunnable: Runnable? = null
    private var idleRunnable: Runnable? = null
    private var doneRunnable: Runnable? = null

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            "bubble_enabled", "bubble_only_field", "bubble_app_mode", "bubble_apps" -> {
                updateNotification()
                updateVisibility()
            }
            "theme_color", "bubble_color" -> applyBubbleColors()
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs.get(this)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        if (!startForegroundCompat()) {
            stopSelf()
            return
        }

        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        isRunning = true
        prefs.registerListener(prefsListener)
        lastResultTimestamp = DictationController.lastResult.value?.timestamp ?: 0L

        uiContext = ContextThemeWrapper(this, R.style.Theme_Detta)
        try {
            setupControl()
        } catch (t: Throwable) {
            // Senza viste la bolla non può funzionare: meglio fermare il servizio che chiudere l'app.
            CrashLog.recordHandled("bolla: creazione viste", t)
            stopSelf()
            return
        }

        // Ogni aggiornamento della bolla è protetto: un errore nella UI flottante non deve chiudere l'app.
        scope.launch {
            DictationController.state.collect {
                try {
                    onStateChanged()
                } catch (t: Throwable) {
                    CrashLog.recordHandled("bolla: stato", t)
                    CrashLog.event("bolla", "errore stato: ${t.javaClass.simpleName}: ${t.message}")
                }
            }
        }
        scope.launch {
            DictationController.lastResult.collect { result ->
                try {
                    onLastResult(result)
                } catch (t: Throwable) {
                    CrashLog.recordHandled("bolla: conferma", t)
                }
            }
        }
        scope.launch {
            DictationAccessibilityService.editableFocused.collect {
                try {
                    updateVisibility()
                } catch (t: Throwable) {
                    CrashLog.recordHandled("bolla: visibilità", t)
                    CrashLog.event("bolla", "errore visibilità: ${t.javaClass.simpleName}: ${t.message}")
                }
            }
        }
        scope.launch {
            DictationAccessibilityService.currentPackage.collect {
                try {
                    updateVisibility()
                } catch (t: Throwable) {
                    CrashLog.recordHandled("bolla: filtro app", t)
                }
            }
        }
        scope.launch {
            DictationController.levels.collect { levels ->
                try {
                    binding?.bubbleWaveform?.setLevels(levels)
                } catch (t: Throwable) {
                    CrashLog.recordHandled("bolla: onda", t)
                }
            }
        }
        onStateChanged()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Va richiamato a ogni startForegroundService(): se il servizio è già in
        // primo piano aggiorna la notifica, altrimenti lo promuove ora.
        startForegroundCompat()
        if (intent?.action == ACTION_STOP_BUBBLE) {
            prefs.bubbleEnabled = false
            updateNotification()
            updateVisibility()
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val b = binding ?: return
        val p = params ?: return
        if (expanded) {
            val targetX = if (anchoredEnd) bubbleWindowX + dp(WINDOW_DP) - p.width else bubbleWindowX
            p.x = clampWindowX(targetX, p.width)
            p.y = clampWindowY(bubbleWindowY)
        } else {
            p.x = clampWindowX(p.x)
            p.y = clampWindowY(p.y)
            bubbleWindowX = p.x
            bubbleWindowY = p.y
        }
        updateWindow(b.root, p)
    }

    override fun onDestroy() {
        isRunning = false
        bubbleShown = false
        handler.removeCallbacksAndMessages(null)
        scope.cancel()
        widthAnimator?.cancel()
        widthAnimator = null
        morphAnimator?.cancel()
        morphAnimator = null
        alphaAnimator?.cancel()
        alphaAnimator = null
        fadeRunnable = null
        idleRunnable = null
        doneRunnable = null
        if (::prefs.isInitialized) {
            try {
                prefs.unregisterListener(prefsListener)
            } catch (_: Throwable) {
            }
        }
        binding?.root?.let {
            try {
                wm.removeView(it)
            } catch (_: Throwable) {
            }
        }
        binding = null
        params = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ---------------------------------------------------------------- creazione

    private fun setupControl() {
        val b = ViewBubbleBinding.inflate(LayoutInflater.from(uiContext))
        val windowSize = dp(WINDOW_DP)
        val lp = WindowManager.LayoutParams(
            windowSize,
            windowSize,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = clampWindowX(if (prefs.bubbleX >= 0) prefs.bubbleX else maxWindowX())
            y = clampWindowY(if (prefs.bubbleY >= 0) prefs.bubbleY else defaultWindowY())
        }
        defaultPositioned = prefs.bubbleX >= 0 && prefs.bubbleY >= 0
        bubbleWindowX = lp.x
        bubbleWindowY = lp.y
        b.root.visibility = View.GONE

        b.bubbleCancel.setOnClickListener {
            if (prefs.hapticFeedback) b.bubbleCancel.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            try {
                DictationController.cancel()
            } catch (t: Throwable) {
                CrashLog.recordHandled("bolla: annulla", t)
            }
        }
        b.bubbleStop.setOnClickListener {
            try {
                DictationController.stopAndTranscribe()
            } catch (t: Throwable) {
                CrashLog.recordHandled("bolla: ferma", t)
            }
        }
        attachTouch(b)

        try {
            wm.addView(b.root, lp)
        } catch (t: Throwable) {
            CrashLog.recordHandled("bolla: aggiunta vista", t)
            stopSelf()
            return
        }
        binding = b
        params = lp
        applyBubbleColors()
    }

    /** Applica il colore del tema agli accenti della capsula (onda, avanzamento). */
    private fun applyBubbleColors() {
        if (!::prefs.isInitialized) return
        val palette = ThemeColors.byId(prefs.themeColor)
        binding?.let { b ->
            b.bubbleWaveform.setBarColor(palette.accent)
            b.bubbleProgress.indeterminateTintList = ColorStateList.valueOf(palette.accent)
        }
    }

    // ---------------------------------------------------------------- tocchi

    @SuppressLint("ClickableViewAccessibility")
    private fun attachTouch(b: ViewBubbleBinding) {
        val surface = b.controlSurface
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var tracking = false
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        var holdFired = false

        val holdRunnable = Runnable {
            if (!tracking || dragging || holdFired) return@Runnable
            if (DictationController.state.value is DictationState.Idle && !shownDone && !transitioning) {
                holdFired = true
                val started = DictationController.startRecording()
                CrashLog.event("bolla", "pressione prolungata: avvio=$started")
                if (!started) holdFired = false
            }
        }

        surface.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val active = DictationController.state.value !is DictationState.Idle
                    if (active || shownDone || transitioning) {
                        // Capsula espansa: i tocchi vanno ai suoi pulsanti, non al trascinamento.
                        return@setOnTouchListener false
                    }
                    val p = params ?: return@setOnTouchListener false
                    tracking = true
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = p.x
                    startY = p.y
                    dragging = false
                    holdFired = false
                    cancelIdleFade()
                    setControlAlpha(1f)
                    CrashLog.event("bolla", "giù: stato=${stateLabel()} modo=${prefs.activationMode}")
                    when (prefs.activationMode) {
                        "hold" -> {
                            holdFired = true
                            val started = DictationController.startRecording()
                            CrashLog.event("bolla", "tieni premuto: avvio=$started")
                            if (!started) holdFired = false
                        }
                        "auto" -> handler.postDelayed(holdRunnable, HOLD_THRESHOLD_MS)
                    }
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    if (!tracking) return@setOnTouchListener false
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!holdFired && (dragging || hypot(dx.toDouble(), dy.toDouble()) > slop)) {
                        if (!dragging) {
                            dragging = true
                            handler.removeCallbacks(holdRunnable)
                            CrashLog.event("bolla", "trascinamento")
                        }
                        val p = params ?: return@setOnTouchListener true
                        p.x = clampWindowX(startX + dx.toInt())
                        p.y = clampWindowY(startY + dy.toInt())
                        updateWindow(b.root, p)
                    }
                    true
                }

                MotionEvent.ACTION_UP -> {
                    if (!tracking) return@setOnTouchListener false
                    tracking = false
                    handler.removeCallbacks(holdRunnable)
                    val p = params
                    if (dragging) {
                        dragging = false
                        if (p != null) {
                            // Aggancia al bordo più vicino, dentro i margini sicuri.
                            val targetX = if (p.x + dp(WINDOW_DP) / 2 < screenWidth() / 2) minWindowX() else maxWindowX()
                            p.x = clampWindowX(targetX)
                            p.y = clampWindowY(p.y)
                            updateWindow(b.root, p)
                            bubbleWindowX = p.x
                            bubbleWindowY = p.y
                            prefs.bubbleX = p.x
                            prefs.bubbleY = p.y
                            if (prefs.hapticFeedback) {
                                surface.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            }
                        }
                    } else if (holdFired) {
                        holdFired = false
                        CrashLog.event("bolla", "su (pressione): stato=${stateLabel()}")
                        if (DictationController.state.value is DictationState.Recording) {
                            DictationController.stopAndTranscribe()
                        }
                    } else if (prefs.activationMode != "hold") {
                        CrashLog.event("bolla", "su (tocco): stato=${stateLabel()}")
                        if (DictationController.state.value is DictationState.Idle) {
                            val started = DictationController.startRecording()
                            CrashLog.event("bolla", "avvio=$started")
                        }
                    }
                    if (DictationController.state.value is DictationState.Idle && !shownDone && bubbleVisible) {
                        scheduleIdleFade()
                    }
                    true
                }

                MotionEvent.ACTION_CANCEL -> {
                    if (!tracking) return@setOnTouchListener false
                    tracking = false
                    handler.removeCallbacks(holdRunnable)
                    dragging = false
                    CrashLog.event("bolla", "annullato: stato=${stateLabel()} pressione=$holdFired")
                    if (holdFired) {
                        // Il tocco è stato annullato dal sistema (es. finestra nascosta): meglio fermare
                        // e trascrivere che lasciare il microfono aperto.
                        if (DictationController.state.value is DictationState.Recording) {
                            DictationController.stopAndTranscribe()
                        }
                    }
                    holdFired = false
                    if (DictationController.state.value is DictationState.Idle && !shownDone && bubbleVisible) {
                        scheduleIdleFade()
                    }
                    true
                }

                else -> return@setOnTouchListener false
            }
        }
    }

    // ---------------------------------------------------------------- stati

    private fun onStateChanged() {
        val st = DictationController.state.value
        CrashLog.event("stato", stateLabel())
        when (st) {
            DictationState.Idle -> {
                timerJob?.cancel()
                timerJob = null
                // Il risultato arriva subito dopo lo stato Idle: aspetta un attimo
                // prima di richiudere, così si può mostrare la conferma.
                scheduleIdleAfterStateChange()
            }

            is DictationState.Recording -> {
                cancelPendingIdle()
                cancelDone()
                shownDone = false
                cancelIdleFade()
                setControlAlpha(1f)
                renderRecording()
                expandToCurrentContent()
                startTimer(st.startedAtMs)
                updateVisibility()
            }

            is DictationState.Transcribing -> {
                cancelPendingIdle()
                cancelDone()
                shownDone = false
                timerJob?.cancel()
                timerJob = null
                cancelIdleFade()
                setControlAlpha(1f)
                renderTranscribing()
                expandToCurrentContent()
                updateVisibility()
            }
        }
    }

    private fun onLastResult(result: LastResult?) {
        if (result == null || result.timestamp <= lastResultTimestamp) return
        lastResultTimestamp = result.timestamp
        if (DictationController.state.value is DictationState.Idle) {
            showDone(result)
        }
    }

    private fun showDone(result: LastResult) {
        val b = binding ?: return
        cancelPendingIdle()
        cancelIdleFade()
        cancelDone()
        shownDone = true
        setControlAlpha(1f)
        val text = getString(
            if (result.result == InsertResult.INSERTED) R.string.floating_done_inserted else R.string.floating_done_copied,
        )
        renderDone(text)
        expandToCurrentContent()
        updateVisibility()
        val r = Runnable {
            doneRunnable = null
            if (shownDone) {
                shownDone = false
                collapseToIdle()
            }
        }
        doneRunnable = r
        handler.postDelayed(r, DONE_VISIBLE_MS)
        CrashLog.event("bolla", "conferma: ${result.result}")
    }

    private fun scheduleIdleAfterStateChange() {
        cancelPendingIdle()
        val r = Runnable {
            idleRunnable = null
            if (DictationController.state.value is DictationState.Idle && !shownDone) {
                collapseToIdle()
            }
        }
        idleRunnable = r
        handler.postDelayed(r, IDLE_SETTLE_MS)
    }

    private fun cancelPendingIdle() {
        idleRunnable?.let { handler.removeCallbacks(it) }
        idleRunnable = null
    }

    private fun cancelDone() {
        doneRunnable?.let { handler.removeCallbacks(it) }
        doneRunnable = null
    }

    private fun renderIdle() {
        val b = binding ?: return
        cancelMorph()
        val icon = b.bubbleIcon
        val ilp = icon.layoutParams as? FrameLayout.LayoutParams
        if (ilp != null && ilp.gravity != Gravity.CENTER) {
            ilp.gravity = Gravity.CENTER
            icon.layoutParams = ilp
        }
        icon.alpha = 1f
        icon.visibility = View.VISIBLE
        b.bubbleContent.alpha = 1f
        b.bubbleContent.visibility = View.GONE
        b.controlSurface.contentDescription = getString(R.string.floating_idle_desc)
    }

    private fun renderRecording() {
        val b = binding ?: return
        cancelMorph()
        b.bubbleIcon.visibility = View.GONE
        b.bubbleContent.visibility = View.VISIBLE
        setVisible(b.recDot, true)
        setVisible(b.bubbleTimer, true)
        setVisible(b.bubbleWaveform, true)
        setVisible(b.bubbleProgress, false)
        setVisible(b.doneIcon, false)
        setVisible(b.bubbleLabel, false)
        setVisible(b.bubbleCancel, true)
        setVisible(b.bubbleStop, true)
        b.controlSurface.contentDescription = getString(R.string.floating_recording_desc)
    }

    private fun renderTranscribing() {
        val b = binding ?: return
        cancelMorph()
        b.bubbleIcon.visibility = View.GONE
        b.bubbleContent.visibility = View.VISIBLE
        setVisible(b.recDot, false)
        setVisible(b.bubbleTimer, false)
        setVisible(b.bubbleWaveform, false)
        setVisible(b.bubbleProgress, true)
        setVisible(b.doneIcon, false)
        b.bubbleLabel.text = getString(R.string.floating_transcribing)
        setVisible(b.bubbleLabel, true)
        setVisible(b.bubbleCancel, true)
        setVisible(b.bubbleStop, false)
        b.controlSurface.contentDescription = getString(R.string.floating_transcribing_desc)
    }

    private fun renderDone(text: String) {
        val b = binding ?: return
        cancelMorph()
        b.bubbleIcon.visibility = View.GONE
        b.bubbleContent.visibility = View.VISIBLE
        setVisible(b.recDot, false)
        setVisible(b.bubbleTimer, false)
        setVisible(b.bubbleWaveform, false)
        setVisible(b.bubbleProgress, false)
        setVisible(b.doneIcon, true)
        b.bubbleLabel.text = text
        setVisible(b.bubbleLabel, true)
        setVisible(b.bubbleCancel, false)
        setVisible(b.bubbleStop, false)
        b.controlSurface.contentDescription = text
    }

    private fun setVisible(view: View, visible: Boolean) {
        view.visibility = if (visible) View.VISIBLE else View.GONE
    }

    private fun stateLabel(): String = when (DictationController.state.value) {
        DictationState.Idle -> "Idle"
        is DictationState.Recording -> "Recording"
        is DictationState.Transcribing -> "Transcribing"
    }

    private fun startTimer(startedAtMs: Long) {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (DictationController.state.value is DictationState.Recording) {
                val seconds = ((System.currentTimeMillis() - startedAtMs) / 1000L).coerceAtLeast(0)
                binding?.bubbleTimer?.text = formatClock(seconds)
                delay(150)
            }
        }
    }

    // ---------------------------------------------------------------- espansione

    /** Espande (o ridimensiona) la capsula sulla larghezza del contenuto corrente. */
    private fun expandToCurrentContent() {
        val b = binding ?: return
        val p = params ?: return
        val content = b.bubbleContent
        b.bubbleIcon.visibility = View.GONE
        content.visibility = View.VISIBLE
        val height = dp(BUBBLE_DP)
        content.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        val targetSurface = content.measuredWidth.coerceAtLeast(dp(BUBBLE_DP))
        val pad = dp(SHADOW_PAD_DP)
        val targetWindow = targetSurface + pad * 2
        val wasExpanded = expanded
        val fromSurface = if (wasExpanded) surfaceWidth(b) else dp(BUBBLE_DP)
        val currentWindow = if (wasExpanded) p.width else dp(WINDOW_DP)
        if (!wasExpanded) {
            bubbleWindowX = p.x
            bubbleWindowY = p.y
            anchoredEnd = bubbleWindowX + dp(WINDOW_DP) / 2 > screenWidth() / 2
        }
        val rightEdge = bubbleWindowX + dp(WINDOW_DP)
        val rawX = if (anchoredEnd) rightEdge - targetWindow else bubbleWindowX
        val targetX = clampWindowX(rawX, targetWindow)
        val targetY = clampWindowY(bubbleWindowY)

        val surface = b.controlSurface
        val slp = surface.layoutParams as FrameLayout.LayoutParams
        slp.gravity = Gravity.TOP or if (anchoredEnd) Gravity.END else Gravity.START
        slp.width = fromSurface
        slp.height = height
        surface.layoutParams = slp

        if (!wasExpanded) {
            // La bolla cresce in capsula: l'icona sfuma mentre entra il contenuto.
            val ilp = b.bubbleIcon.layoutParams as? FrameLayout.LayoutParams
            if (ilp != null && ilp.gravity != Gravity.CENTER) {
                ilp.gravity = Gravity.CENTER
                b.bubbleIcon.layoutParams = ilp
            }
            startMorph(expanding = true)
        } else {
            cancelMorph()
            b.bubbleIcon.visibility = View.GONE
            content.alpha = 1f
        }

        expanded = true
        // Se la capsula si allarga, la finestra prende subito la nuova larghezza (il
        // contenuto cresce dentro). Se si stringe, la finestra resta larga fino alla
        // fine dell'animazione per non tagliare la capsula.
        val applyNow = !wasExpanded || targetWindow > currentWindow
        if (applyNow) {
            p.x = targetX
            p.y = targetY
            p.width = targetWindow
            p.height = dp(WINDOW_DP)
            updateWindow(b.root, p)
        }
        transitioning = fromSurface != targetSurface
        animateSurfaceWidth(b, fromSurface, targetSurface) {
            if (!applyNow) {
                p.x = targetX
                p.y = targetY
                p.width = targetWindow
                p.height = dp(WINDOW_DP)
                updateWindow(b.root, p)
            }
            if (expanded) {
                cancelMorph()
                b.bubbleIcon.visibility = View.GONE
                content.visibility = View.VISIBLE
                content.alpha = 1f
            }
            transitioning = false
        }
    }

    /** Riporta il controllo alla bolla compressa e alla sua posizione. */
    private fun collapseToIdle() {
        val b = binding ?: return
        val p = params ?: return
        timerJob?.cancel()
        timerJob = null
        if (!expanded) {
            renderIdle()
            updateVisibility()
            if (bubbleVisible && !shownDone) scheduleIdleFade()
            return
        }
        transitioning = true
        cancelIdleFade()
        setControlAlpha(1f)
        // L'icona resta ferma sul lato della bolla: la capsula si accorcia fino a
        // lei mentre il contenuto sfuma, senza spostamenti bruschi.
        val ilp = b.bubbleIcon.layoutParams as? FrameLayout.LayoutParams
        if (ilp != null) {
            ilp.gravity = Gravity.CENTER_VERTICAL or if (anchoredEnd) Gravity.END else Gravity.START
            b.bubbleIcon.layoutParams = ilp
        }
        startMorph(expanding = false)
        val from = surfaceWidth(b)
        animateSurfaceWidth(b, from, dp(BUBBLE_DP)) {
            cancelMorph()
            p.width = dp(WINDOW_DP)
            p.height = dp(WINDOW_DP)
            p.x = clampWindowX(bubbleWindowX)
            p.y = clampWindowY(bubbleWindowY)
            bubbleWindowX = p.x
            bubbleWindowY = p.y
            val surface = b.controlSurface
            val slp = surface.layoutParams as FrameLayout.LayoutParams
            slp.width = dp(BUBBLE_DP)
            // Il gravità resta ancorato al lato della bolla: con la finestra tornata
            // stretta il risultato è identico a top|start, senza salti visivi.
            slp.gravity = Gravity.TOP or if (anchoredEnd) Gravity.END else Gravity.START
            surface.layoutParams = slp
            expanded = false
            transitioning = false
            renderIdle()
            updateWindow(b.root, p)
            updateVisibility()
            if (bubbleVisible && !shownDone) scheduleIdleFade()
        }
    }

    /** Dissolvenza tra icona della bolla e contenuto della capsula, con la stessa durata dell'animazione. */
    private fun startMorph(expanding: Boolean) {
        val b = binding ?: return
        morphAnimator?.cancel()
        morphAnimator = null
        val icon = b.bubbleIcon
        val content = b.bubbleContent
        content.visibility = View.VISIBLE
        icon.visibility = View.VISIBLE
        if (expanding) {
            content.alpha = 0f
            icon.alpha = 1f
        } else {
            content.alpha = 1f
            icon.alpha = 0f
        }
        val anim = ValueAnimator.ofFloat(0f, 1f)
        anim.duration = EXPAND_DURATION_MS
        anim.interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
        anim.addUpdateListener { va ->
            val t = va.animatedValue as Float
            val cur = binding ?: return@addUpdateListener
            if (expanding) {
                cur.bubbleIcon.alpha = (1f - t / 0.45f).coerceIn(0f, 1f)
                cur.bubbleContent.alpha = ((t - 0.30f) / 0.55f).coerceIn(0f, 1f)
            } else {
                cur.bubbleContent.alpha = (1f - t / 0.45f).coerceIn(0f, 1f)
                cur.bubbleIcon.alpha = ((t - 0.40f) / 0.50f).coerceIn(0f, 1f)
            }
        }
        anim.addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false

            override fun onAnimationCancel(animation: Animator) {
                cancelled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (morphAnimator === animation) morphAnimator = null
                if (cancelled) return
                val cur = binding ?: return
                if (expanding) {
                    cur.bubbleIcon.visibility = View.GONE
                    cur.bubbleIcon.alpha = 1f
                    cur.bubbleContent.alpha = 1f
                } else {
                    cur.bubbleContent.visibility = View.GONE
                    cur.bubbleContent.alpha = 1f
                    cur.bubbleIcon.alpha = 1f
                }
            }
        })
        morphAnimator = anim
        anim.start()
    }

    /** Ferma la dissolvenza in corso e riporta le due viste a piena opacità. */
    private fun cancelMorph() {
        morphAnimator?.cancel()
        morphAnimator = null
        binding?.let {
            it.bubbleIcon.alpha = 1f
            it.bubbleContent.alpha = 1f
        }
    }

    private fun surfaceWidth(b: ViewBubbleBinding): Int =
        (b.controlSurface.layoutParams as? FrameLayout.LayoutParams)?.width?.takeIf { it > 0 }
            ?: dp(BUBBLE_DP)

    private fun animateSurfaceWidth(b: ViewBubbleBinding, from: Int, to: Int, onEnd: () -> Unit) {
        widthAnimator?.cancel()
        widthAnimator = null
        val surface = b.controlSurface
        val startLp = surface.layoutParams as FrameLayout.LayoutParams
        startLp.width = from
        surface.layoutParams = startLp
        if (from == to) {
            onEnd()
            return
        }
        val anim = ValueAnimator.ofInt(from, to)
        anim.duration = EXPAND_DURATION_MS
        anim.interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
        anim.addUpdateListener { va ->
            val current = binding ?: return@addUpdateListener
            val lp = current.controlSurface.layoutParams as? FrameLayout.LayoutParams ?: return@addUpdateListener
            lp.width = va.animatedValue as Int
            current.controlSurface.layoutParams = lp
        }
        anim.addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false

            override fun onAnimationCancel(animation: Animator) {
                cancelled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (widthAnimator === anim) widthAnimator = null
                if (!cancelled) onEnd()
            }
        })
        widthAnimator = anim
        anim.start()
    }

    // ---------------------------------------------------------------- opacità

    private fun setControlAlpha(value: Float) {
        alphaAnimator?.cancel()
        alphaAnimator = null
        binding?.root?.alpha = value
    }

    private fun fadeControlAlpha(target: Float, duration: Long) {
        val root = binding?.root ?: return
        alphaAnimator?.cancel()
        val anim = ValueAnimator.ofFloat(root.alpha, target)
        anim.duration = duration
        anim.interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
        anim.addUpdateListener { va ->
            binding?.root?.alpha = va.animatedValue as Float
        }
        anim.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (alphaAnimator === animation) alphaAnimator = null
            }
        })
        alphaAnimator = anim
        anim.start()
    }

    /** Dopo 3,5 s senza interazione in attesa, la bolla si attenua al 45%. */
    private fun scheduleIdleFade() {
        cancelIdleFade()
        val r = Runnable {
            fadeRunnable = null
            val st = DictationController.state.value
            if (bubbleVisible && st is DictationState.Idle && !shownDone && !transitioning) {
                fadeControlAlpha(IDLE_FADE_ALPHA, IDLE_FADE_DURATION_MS)
            }
        }
        fadeRunnable = r
        handler.postDelayed(r, IDLE_FADE_DELAY_MS)
    }

    private fun cancelIdleFade() {
        fadeRunnable?.let { handler.removeCallbacks(it) }
        fadeRunnable = null
    }

    // ---------------------------------------------------------------- visibilità

    private fun updateVisibility() {
        val b = binding ?: return
        val st = DictationController.state.value
        // Con "Solo con campo di testo attivo" la bolla compare solo se il servizio di Accessibilità
        // è davvero collegato e c'è un campo di testo selezionato: mai "sempre visibile" per ripiego.
        // Durante registrazione e trascrizione il controllo resta sempre visibile (per poterlo fermare).
        val accConnected = DictationAccessibilityService.connected
        val focused = DictationAccessibilityService.editableFocused.value
        val focusOk = if (prefs.bubbleOnlyWithField) accConnected && focused else true
        val active = st !is DictationState.Idle
        // Filtro app: in un'app esclusa la bolla resta nascosta; se una dettatura è già
        // in corso (per esempio avviata dal riquadro rapido) il controllo resta visibile per poterla fermare.
        val pkg = DictationAccessibilityService.currentPackage.value
        val appAllowed = prefs.isBubbleAllowedIn(pkg)
        val show = if (active) true else prefs.bubbleEnabled && appAllowed && (focusOk || shownDone)
        if (show && !bubbleVisible) {
            ensureDefaultPosition()
        }
        if (show != bubbleVisible) {
            bubbleVisible = show
            bubbleShown = show
            b.root.visibility = if (show) View.VISIBLE else View.GONE
            if (show) {
                setControlAlpha(1f)
                if (active || shownDone) cancelIdleFade() else scheduleIdleFade()
            } else {
                cancelIdleFade()
                setControlAlpha(1f)
            }
            CrashLog.event(
                "bolla",
                "visibile=$show (stato=${stateLabel()}, campo=$focused, collegato=$accConnected, app=${pkg ?: "?"}, consentita=$appAllowed)",
            )
        }
    }

    // ---------------------------------------------------------------- posizione

    private data class SafeInsets(val left: Int, val top: Int, val right: Int, val bottom: Int)

    private fun safeInsets(): SafeInsets = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val insets = wm.currentWindowMetrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
            )
            SafeInsets(insets.left, insets.top, insets.right, insets.bottom)
        } else {
            SafeInsets(0, statusBarHeight(), 0, navigationBarHeight())
        }
    } catch (_: Throwable) {
        SafeInsets(0, statusBarHeight(), 0, 0)
    }

    private fun screenWidth(): Int = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            wm.currentWindowMetrics.bounds.width()
        } else {
            resources.displayMetrics.widthPixels
        }
    } catch (_: Throwable) {
        resources.displayMetrics.widthPixels
    }

    private fun screenHeight(): Int = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            wm.currentWindowMetrics.bounds.height()
        } else {
            resources.displayMetrics.heightPixels
        }
    } catch (_: Throwable) {
        resources.displayMetrics.heightPixels
    }

    private fun statusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else dp(28)
    }

    private fun navigationBarHeight(): Int {
        val id = resources.getIdentifier("navigation_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    private fun minWindowX(width: Int = dp(WINDOW_DP)): Int = safeInsets().left + dp(EDGE_MARGIN_DP)

    private fun maxWindowX(width: Int = dp(WINDOW_DP)): Int {
        val min = minWindowX(width)
        return (screenWidth() - safeInsets().right - dp(EDGE_MARGIN_DP) - width).coerceAtLeast(min)
    }

    private fun clampWindowX(x: Int, width: Int = dp(WINDOW_DP)): Int = x.coerceIn(minWindowX(width), maxWindowX(width))

    private fun minWindowY(): Int = safeInsets().top + dp(EDGE_MARGIN_DP)

    private fun maxWindowY(): Int {
        val min = minWindowY()
        return (screenHeight() - safeInsets().bottom - dp(EDGE_MARGIN_DP) - dp(WINDOW_DP)).coerceAtLeast(min)
    }

    private fun clampWindowY(y: Int): Int = y.coerceIn(minWindowY(), maxWindowY())

    /** Posizione verticale di partenza: sopra la tastiera in verticale, in alto in orizzontale. */
    private fun defaultWindowY(): Int {
        val i = safeInsets()
        val usable = (screenHeight() - i.top - i.bottom).coerceAtLeast(1)
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val fraction = if (landscape) 0.18f else 0.42f
        return clampWindowY(i.top + (usable * fraction).toInt())
    }

    /**
     * Sceglie una posizione iniziale solo se l'utente non ha mai spostato la bolla.
     * Usa i limiti reali del campo di testo attivo (forniti da Accessibilità) per non coprirlo.
     * Dopo la prima volta la posizione non cambia più da sola.
     */
    private fun ensureDefaultPosition() {
        val p = params ?: return
        val b = binding ?: return
        if (prefs.bubbleX >= 0 && prefs.bubbleY >= 0) {
            defaultPositioned = true
            return
        }
        if (defaultPositioned) return
        defaultPositioned = true
        val x = maxWindowX()
        var y = defaultWindowY()
        val field: Rect? = DictationAccessibilityService.editableBounds.value
        if (field != null && field.width() > 0 && field.height() > 0) {
            val pad = dp(SHADOW_PAD_DP)
            val size = dp(BUBBLE_DP)
            val gap = dp(12)
            val left = x + pad
            val top = y + pad
            val nearX = left < field.right + gap && left + size > field.left - gap
            val nearY = top < field.bottom + gap && top + size > field.top - gap
            if (nearX && nearY) {
                val above = field.top - gap - size - pad
                val below = field.bottom + gap - pad
                y = when {
                    above in minWindowY()..maxWindowY() -> above
                    below in minWindowY()..maxWindowY() -> below
                    else -> y
                }
            }
        }
        p.x = clampWindowX(x)
        p.y = clampWindowY(y)
        bubbleWindowX = p.x
        bubbleWindowY = p.y
        updateWindow(b.root, p)
    }

    private fun updateWindow(view: View, lp: WindowManager.LayoutParams) {
        try {
            wm.updateViewLayout(view, lp)
        } catch (_: Throwable) {
        }
    }

    // ---------------------------------------------------------------- sistema

    private fun startForegroundCompat(): Boolean {
        var notification: Notification? = null
        try {
            notification = buildNotification()
        } catch (t: Throwable) {
            CrashLog.recordHandled("FloatingBubbleService.notifica", t)
        }
        if (notification == null) {
            notification = try {
                Notification.Builder(this)
                    .setSmallIcon(R.drawable.ic_wave)
                    .setContentTitle("Detta")
                    .setContentText("Bolla di dettatura attiva")
                    .build()
            } catch (_: Throwable) {
                null
            }
        }
        // startForeground() va sempre chiamato dopo startForegroundService(),
        // anche se la notifica non fosse costruibile: altrimenti l'app crasha.
        return try {
            val n = notification ?: Notification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, n)
            }
            true
        } catch (t: Throwable) {
            CrashLog.recordHandled("FloatingBubbleService.startForeground", t)
            false
        }
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = Notification.Builder(this, DettaApp.CHANNEL_OVERLAY)
            .setSmallIcon(R.drawable.ic_wave)
            .setContentTitle("Detta")
            .setContentText(if (prefs.bubbleEnabled) "Bolla di dettatura attiva" else "Pronto a dettare")
            .setOngoing(true)
            .setContentIntent(open)
            .setCategory(Notification.CATEGORY_SERVICE)
        if (prefs.bubbleEnabled) {
            val stopBubble = PendingIntent.getService(
                this,
                2,
                Intent(this, FloatingBubbleService::class.java).setAction(ACTION_STOP_BUBBLE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, R.drawable.ic_close),
                    "Nascondi bolla",
                    stopBubble,
                ).build(),
            )
        }
        return builder.build()
    }

    private fun updateNotification() {
        try {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
        } catch (_: Throwable) {
        }
    }
}
