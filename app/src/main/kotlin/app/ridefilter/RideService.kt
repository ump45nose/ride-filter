package app.ridefilter

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.compose.runtime.mutableStateOf
import java.time.LocalDate

private const val MAP = "com.autonavi.minimap"
private fun AccessibilityNodeInfo.bounds() = Rect().also { getBoundsInScreen(it) }
private fun AccessibilityNodeInfo.shown() = packageName?.toString() == MAP && isVisibleToUser &&
    bounds().let { it.width() > 0 && it.height() > 0 }

fun visibleLabels(node: AccessibilityNodeInfo): List<String> {
    if (!node.shown()) return emptyList()
    return listOfNotNull(
        node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() },
        node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() },
    ).distinct()
}

fun visibleLabel(node: AccessibilityNodeInfo): String? = visibleLabels(node).firstOrNull()

internal fun visibleNodes(root: AccessibilityNodeInfo): Map<String,AccessibilityNodeInfo> {
    val labels = linkedMapOf<String,AccessibilityNodeInfo>()
    fun visit(node: AccessibilityNodeInfo) {
        visibleLabels(node).forEach { labels.putIfAbsent(it,node) }
        for (i in 0 until node.childCount) node.getChild(i)?.let(::visit)
    }
    visit(root)
    return labels
}

internal fun buttonTarget(node: AccessibilityNodeInfo, width: Int): AccessibilityNodeInfo? {
    if (node.isClickable) return node
    var current = node
    repeat(4) {
        current = current.parent ?: return null
        val box = current.bounds()
        if (current.shown() && current.isClickable && box.width() <= width * .96 && box.height() <= 420)
            return current
    }
    return null
}

class RideService : AccessibilityService() {
    companion object { val active = mutableStateOf<RideService?>(null) }
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private val store by lazy { RideStore.get(this) }
    private var banner: LinearLayout? = null

    override fun onServiceConnected() { active.value = this }
    override fun onInterrupt() { store.engine.interrupt() }
    override fun onUnbind(intent: android.content.Intent?): Boolean {
        onInterrupt()
        dismiss()
        if (active.value === this) active.value = null
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.packageName?.toString() != MAP) return
        val root = rootInActiveWindow
        if (root?.packageName?.toString() != MAP) return onInterrupt()
        val labels = visibleNodes(root)
        val engine = store.engine
        val previous = engine.records
        val count = engine.processed.size
        val day = engine.day
        val message = engine.scan(labels.keys.toList(),System.currentTimeMillis(),LocalDate.now()) {
            val target = labels.getValue(it)
            rootInActiveWindow?.windowId == root.windowId && target.refresh() &&
                it in visibleLabels(target) && tap(target)
        }
        if (previous !== engine.records || count != engine.processed.size || day != engine.day) store.save()
        message?.let(::notifyRide)
    }

    private fun tap(node: AccessibilityNodeInfo): Boolean {
        val rect = node.bounds()
        val width = windows.currentWindowMetrics.bounds.width()
        val target = buttonTarget(node,width)
        if (target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) return true
        val path = Path().apply { moveTo(rect.exactCenterX(),rect.exactCenterY()) }
        val stroke = GestureDescription.StrokeDescription(path,0,60)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(),null,null)
    }

    private fun dismiss() {
        banner?.let { windows.removeView(it) }
        banner = null
    }

    fun notifyRide(message: String) {
        getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createOneShot(230,-1))
        dismiss()
        val unit = (16 * resources.displayMetrics.density).toInt()
        val strip = LinearLayout(this).apply {
            setBackgroundColor(0xff141413.toInt())
            gravity = Gravity.CENTER_VERTICAL
            setPadding(unit,0,0,0)
            addView(TextView(context).apply {
                text = message
                setTextColor(0xfffaf9f5.toInt())
                fontFeatureSettings = "tnum"
                setPadding(0,unit,0,unit)
            },LinearLayout.LayoutParams(0,-2,1f))
            addView(TextView(context).apply {
                text = "×"
                textSize = 23f
                gravity = Gravity.CENTER
                contentDescription = "关闭提醒"
                setTextColor(0xfffaf9f5.toInt())
                setOnClickListener { dismiss() }
            },unit*3,unit*3)
        }
        val params = WindowManager.LayoutParams(-1,-2,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT).apply { gravity = Gravity.TOP }
        windows.addView(strip,params)
        banner = strip
        strip.postDelayed({ if (banner === strip) dismiss() },4000)
    }
}
