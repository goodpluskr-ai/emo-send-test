package com.emobox.sendtest

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

/**
 * 카톡 위에 떠 있는 분홍 '이모' 버튼.
 * 버튼 → 그림 고르기 창 → 그림 누르기 = 복사 (창이 닫히고, 카톡 입력창을 길게 눌러 붙여넣기)
 * 그림 길게 누르기 = 즐겨찾기
 */
class BubbleService : Service() {

    companion object {
        const val STOP = "stop"
        var running = false
    }

    private lateinit var wm: WindowManager
    private var bubble: View? = null
    private var panel: View? = null
    private var picker: PickerView? = null
    private var closedAt = 0L
    private lateinit var bubbleLp: WindowManager.LayoutParams

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        startAsForeground()
        wm = getSystemService(WindowManager::class.java)
        try {
            addBubble()
        } catch (e: Exception) {
            EmoStore.prefs(this).edit().putString("last_error", "bubble: ${e.javaClass.simpleName}: ${e.message}").apply()
            Toast.makeText(this, "떠 있는 버튼을 띄우지 못했어요. 앱에서 다시 켜 주세요.", Toast.LENGTH_LONG).show()
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            EmoStore.prefs(this).edit().putBoolean("bubble_on", false).apply()
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        closePanel()
        bubble?.let { runCatching { wm.removeView(it) } }
        bubble = null
        super.onDestroy()
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("bubble", "떠 있는 이모 버튼", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 1, Intent(this, BubbleService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val n = Notification.Builder(this, "bubble")
            .setSmallIcon(android.R.drawable.ic_menu_gallery)
            .setContentTitle("나만의 이모 버튼 켜짐")
            .setContentText("이 알림을 누르면 버튼이 꺼져요")
            .setContentIntent(stop)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(7, n)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    @SuppressLint("ClickableViewAccessibility")
    private fun addBubble() {
        val size = dp(58)
        val p = EmoStore.prefs(this)
        val v = TextView(this).apply {
            text = "이모"
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FF5C7A"))
                setStroke(dp(3), Color.WHITE)
            }
            elevation = dp(6).toFloat()
        }
        bubbleLp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = p.getInt("bubble_x", resources.displayMetrics.widthPixels - size - dp(8))
            y = p.getInt("bubble_y", resources.displayMetrics.heightPixels / 2)
        }
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = bubbleLp.x; startY = bubbleLp.y; moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (abs(dx) > dp(8) || abs(dy) > dp(8)) moved = true
                    if (moved) {
                        bubbleLp.x = startX + dx.toInt()
                        bubbleLp.y = startY + dy.toInt()
                        wm.updateViewLayout(v, bubbleLp)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        p.edit().putInt("bubble_x", bubbleLp.x).putInt("bubble_y", bubbleLp.y).apply()
                    } else if (panel != null) {
                        closePanel()
                    } else if (SystemClock.uptimeMillis() - closedAt > 400) {
                        openPanel()
                    }
                }
            }
            true
        }
        wm.addView(v, bubbleLp)
        bubble = v
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun openPanel() {
        val dm = resources.displayMetrics
        val themed = ContextThemeWrapper(this, android.R.style.Theme_Material_Light_NoActionBar)
        val root = object : FrameLayout(themed) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.action == KeyEvent.ACTION_UP) closePanel()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }
        root.background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(22).toFloat()
            setStroke(dp(1), Color.parseColor("#DFE3F1"))
        }
        root.elevation = dp(12).toFloat()
        root.setPadding(dp(12), dp(12), dp(12), dp(8))

        val pv = PickerView(themed, true, object : PickerView.Listener {
            override fun onPick(item: Any) {
                closePanel()
                EmoStore.copy(this@BubbleService, item) { ok ->
                    Toast.makeText(
                        this@BubbleService,
                        if (ok) "복사했어요 👉 카톡 입력창을 길게 눌러 ‘붙여넣기’" else "복사하지 못했어요. 다른 그림을 골라 보세요.",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }

            override fun onLongPick(item: Any) {
                if (item is Emo) {
                    item.fav = !item.fav
                    EmoStore.persist(this@BubbleService)
                    picker?.reload()
                    Toast.makeText(this@BubbleService, if (item.fav) "★ 즐겨찾기에 넣었어요" else "즐겨찾기에서 뺐어요", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this@BubbleService, "사진은 앱에서 ‘내 분류에 저장’하면 즐겨찾기할 수 있어요", Toast.LENGTH_LONG).show()
                }
            }

            override fun onClose() = closePanel()

            override fun onNeedMediaPermission() {
                closePanel()
                startActivity(
                    Intent(this@BubbleService, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra("askMedia", true),
                )
            }
        })
        picker = pv
        root.addView(pv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        val lp = WindowManager.LayoutParams(
            dm.widthPixels - dp(16),
            (dm.heightPixels * 0.62f).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(32)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
        }
        root.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_OUTSIDE) closePanel()
            false
        }
        wm.addView(root, lp)
        panel = root
    }

    private fun closePanel() {
        panel?.let {
            runCatching { wm.removeView(it) }
            closedAt = SystemClock.uptimeMillis()
        }
        panel = null
        picker = null
    }
}
