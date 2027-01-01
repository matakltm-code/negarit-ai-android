package com.example.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/**
 * Play-policy compliant microphone ForegroundService with explicit user kill-switch notification.
 * Started only upon explicit user action (when RECORD_AUDIO is granted) and stopped immediately via ACTION_STOP.
 */
class NegaritVoiceService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopServiceInternal()
            return START_NOT_STICKY
        }

        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            stopServiceInternal()
            return START_NOT_STICKY
        }

        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            _isRunning.value = true
        } catch (_: SecurityException) {
            stopServiceInternal()
        } catch (_: IllegalStateException) {
            // Covers Android 12+ ForegroundServiceStartNotAllowedException
            stopServiceInternal()
        } catch (_: Exception) {
            // Covers InvalidForegroundServiceTypeException and OEM notification rejections
            stopServiceInternal()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        _isRunning.value = false
        super.onDestroy()
    }

    private fun stopServiceInternal() {
        _isRunning.value = false
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        runCatching { stopSelf() }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.service_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.service_channel_desc)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, NegaritVoiceService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_negarit)
            .setContentTitle(getString(R.string.service_notification_title))
            .setContentText(getString(R.string.service_notification_text))
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .addAction(0, getString(R.string.service_action_stop), stopIntent)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "negarit_voice_channel"
        const val NOTIFICATION_ID = 4102
        const val ACTION_STOP = "com.example.service.ACTION_STOP_VOICE"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context): Boolean {
            val hasMic = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasMic) return false
            val intent = Intent(context, NegaritVoiceService::class.java)
            return runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
                true
            }.getOrDefault(false)
        }

        fun stop(context: Context) {
            _isRunning.value = false
            val intent = Intent(context, NegaritVoiceService::class.java)
            runCatching { context.stopService(intent) }
        }
    }
}

/**
 * System-wide floating bubble overlay service using `WindowManager` (`TYPE_APPLICATION_OVERLAY`)
 * with edge-snapping, bottom drag-to-dismiss kill zone, and single-tap trigger to open Voice Hub.
 * Strictly guarded by `Settings.canDrawOverlays(context)`.
 */
class NegaritOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var bubbleView: View? = null
    private var dismissZoneView: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || !canDrawOverlays(this)) {
            removeViews()
            _isRunning.value = false
            stopSelf()
            return START_NOT_STICKY
        }

        if (bubbleView == null) {
            attachBubble()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        removeViews()
        _isRunning.value = false
        super.onDestroy()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachBubble() {
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        windowManager = wm
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val sizePx = dp(56)
        val marginPx = dp(16)
        val screenWidth = resources.displayMetrics.widthPixels
        val screenHeight = resources.displayMetrics.heightPixels

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (screenWidth - sizePx - marginPx).coerceAtLeast(marginPx)
            y = (screenHeight / 2).coerceAtLeast(dp(80))
        }
        bubbleParams = params

        val bubbleBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#0F2A26"))
            setStroke(dp(2), Color.parseColor("#44E5B5"))
        }
        val bubble = TextView(this).apply {
            text = "ነ"
            contentDescription = "Negarit floating voice bubble"
            setTextColor(Color.parseColor("#44E5B5"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            gravity = Gravity.CENTER
            background = bubbleBg
            elevation = dp(8).toFloat()
        }

        val dismissSizePx = dp(64)
        val dismissParams = WindowManager.LayoutParams(
            dismissSizePx,
            dismissSizePx,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(48)
        }
        val dismissBg = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#8C1D18"))
            setStroke(dp(2), Color.parseColor("#FFB4AB"))
        }
        val dismissZone = TextView(this).apply {
            text = "×"
            contentDescription = "Drag here to dismiss Negarit bubble"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            gravity = Gravity.CENTER
            background = dismissBg
            visibility = View.GONE
        }

        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        val touchSlop = dp(10)

        bubble.setOnTouchListener { _, event ->
            val currentParams = bubbleParams ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = currentParams.x
                    startY = currentParams.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        moved = true
                        dismissZone.visibility = View.VISIBLE
                    }
                    if (moved) {
                        val metrics = resources.displayMetrics
                        currentParams.x = (startX + dx).coerceIn(marginPx, (metrics.widthPixels - sizePx - marginPx).coerceAtLeast(marginPx))
                        currentParams.y = (startY + dy).coerceIn(dp(36), (metrics.heightPixels - sizePx - dp(24)).coerceAtLeast(dp(36)))
                        runCatching { wm.updateViewLayout(bubble, currentParams) }
                        val inDismissZone = event.rawY >= metrics.heightPixels - dp(150) &&
                            abs(event.rawX - metrics.widthPixels / 2f) <= dp(90)
                        dismissZone.scaleX = if (inDismissZone) 1.2f else 1.0f
                        dismissZone.scaleY = if (inDismissZone) 1.2f else 1.0f
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dismissZone.visibility = View.GONE
                    dismissZone.scaleX = 1.0f
                    dismissZone.scaleY = 1.0f
                    val metrics = resources.displayMetrics
                    val droppedOnDismiss = moved &&
                        event.rawY >= metrics.heightPixels - dp(150) &&
                        abs(event.rawX - metrics.widthPixels / 2f) <= dp(90)
                    if (droppedOnDismiss) {
                        removeViews()
                        _isRunning.value = false
                        stopSelf()
                    } else if (!moved) {
                        val openIntent = Intent(this@NegaritOverlayService, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            putExtra(EXTRA_START_VOICE_CAPTURE, true)
                        }
                        runCatching { startActivity(openIntent) }
                    } else {
                        val snapRight = (currentParams.x + sizePx / 2) >= metrics.widthPixels / 2
                        currentParams.x = if (snapRight) {
                            (metrics.widthPixels - sizePx - marginPx).coerceAtLeast(marginPx)
                        } else {
                            marginPx
                        }
                        runCatching { wm.updateViewLayout(bubble, currentParams) }
                    }
                    true
                }
                else -> false
            }
        }

        val added = runCatching {
            wm.addView(dismissZone, dismissParams)
            wm.addView(bubble, params)
            true
        }.getOrDefault(false)

        if (added) {
            dismissZoneView = dismissZone
            bubbleView = bubble
            _isRunning.value = true
        } else {
            removeViews()
            _isRunning.value = false
            stopSelf()
        }
    }

    private fun removeViews() {
        val wm = windowManager
        bubbleView?.let { view ->
            runCatching { wm?.removeView(view) }
        }
        dismissZoneView?.let { view ->
            runCatching { wm?.removeView(view) }
        }
        bubbleView = null
        dismissZoneView = null
        bubbleParams = null
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    companion object {
        const val ACTION_STOP = "com.example.service.ACTION_STOP_OVERLAY"
        const val EXTRA_START_VOICE_CAPTURE = "com.example.extra.START_VOICE_CAPTURE"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun canDrawOverlays(context: Context): Boolean {
            return runCatching {
                Settings.canDrawOverlays(context)
            }.getOrDefault(false)
        }

        fun start(context: Context): Boolean {
            if (!canDrawOverlays(context)) return false
            val intent = Intent(context, NegaritOverlayService::class.java)
            return runCatching {
                context.startService(intent)
                true
            }.getOrDefault(false)
        }

        fun stop(context: Context) {
            _isRunning.value = false
            val intent = Intent(context, NegaritOverlayService::class.java)
            runCatching { context.stopService(intent) }
        }
    }
}
