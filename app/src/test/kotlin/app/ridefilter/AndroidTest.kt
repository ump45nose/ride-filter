package app.ridefilter

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class AndroidTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test fun offline() {
        val info = context.packageManager.getPackageInfo(context.packageName,PackageManager.GET_PERMISSIONS)
        assertFalse("android.permission.INTERNET" in info.requestedPermissions.orEmpty())
        assertTrue("android.permission.VIBRATE" in info.requestedPermissions.orEmpty())
    }

    @Test fun ajx() {
        val node = AccessibilityNodeInfo().apply {
            packageName = "com.autonavi.minimap"
            isVisibleToUser = true
            contentDescription = "取消订单"
            setBoundsInScreen(Rect(0,0,100,40))
        }
        assertEquals("取消订单",visibleLabel(node))
        node.text = "换一辆"
        assertEquals("换一辆",visibleLabel(node))
        node.isVisibleToUser = false
        assertNull(visibleLabel(node))
        node.isVisibleToUser = true
        for (rect in listOf(Rect(0,0,0,2),Rect(0,0,2,0))) {
            node.setBoundsInScreen(rect)
            assertNull(visibleLabel(node))
        }
        node.setBoundsInScreen(Rect(0,0,100,40))
        for (pkg in listOf("app.ridefilter","com.android.systemui")) {
            node.packageName = pkg
            assertNull(visibleLabel(node))
        }
    }

    @Test fun persisted() {
        val store = RideStore(context)
        store.engine.apply {
            limit = 4
            used = 1
            words = setOf("EU5")
            records = listOf(Ride(123L,"沪B67890","EU5",Status.AUTO))
            processed["沪B67890"] = 123L
        }
        store.save()
        val copy = RideStore(context).engine
        assertEquals(store.engine.records,copy.records)
        assertEquals(store.engine.processed,copy.processed)
        assertEquals(store.engine.words,copy.words)
        assertEquals(4,copy.limit)
        assertEquals(1,copy.used)
    }

    @Test fun ajxTreeWithCachedHistoryAndButtonContainer() {
        fun node(label: String, width: Int = 180, height: Int = 60) = AccessibilityNodeInfo().apply {
            packageName = "com.autonavi.minimap"
            isVisibleToUser = true
            contentDescription = label
            setBoundsInScreen(Rect(0,0,width,height))
        }
        val root = node("",1080,2000).apply { isClickable = true }
        val button = node("",400,100).apply { isClickable = true }
        val label = node("取消订单")
        shadowOf(button).addChild(label)
        listOf(node("行程结束",0), node("开发票").apply { isVisibleToUser = false },
            node("沪B67890"),node("北汽EU5"),button).forEach { shadowOf(root).addChild(it) }
        val tree = visibleNodes(root)
        assertEquals(setOf("沪B67890","北汽EU5","取消订单"),tree.keys)
        val engine = DispatchEngine().apply { words = setOf("EU5") }
        var clicked = false
        engine.scan(tree.keys.toList(),0,LocalDate.now()) {
            val target = buttonTarget(tree.getValue(it),1080)
            assertEquals(400,Rect().also { box -> target!!.getBoundsInScreen(box) }.width())
            clicked = true
            true
        }
        assertTrue(clicked)
        val bare = node("换一辆")
        shadowOf(root).addChild(bare)
        assertNull(buttonTarget(bare,1080))
    }

    @Test fun confirmNodeWithFeeInContentDescriptionStopsCancel() {
        val root = AccessibilityNodeInfo().apply {
            packageName = "com.autonavi.minimap"
            isVisibleToUser = true
            setBoundsInScreen(Rect(0, 0, 1080, 2000))
        }
        val confirmWithFeeDesc = AccessibilityNodeInfo().apply {
            packageName = "com.autonavi.minimap"
            isVisibleToUser = true
            isClickable = true
            text = "确认取消"
            contentDescription = "需支付5元取消费"
            setBoundsInScreen(Rect(0, 1200, 500, 1320))
        }
        shadowOf(root).addChild(confirmWithFeeDesc)
        val tree = visibleNodes(root)
        assertEquals(setOf("确认取消", "需支付5元取消费"), tree.keys)
        val clicks = mutableListOf<String>()
        val engine = DispatchEngine().apply { words = setOf("EU5") }
        engine.scan(listOf("京A·12345", "北汽EU5", "取消订单"), 0, LocalDate.ofEpochDay(100)) {
            clicks.add(it); true
        }
        val msg = engine.scan(tree.keys.toList(), 1000, LocalDate.ofEpochDay(100)) {
            clicks.add(it); true
        }
        assertEquals(listOf("取消订单"), clicks)
        assertEquals(0, engine.used)
        assertEquals(Status.RISK, engine.records.single().status)
        assertTrue(msg.orEmpty().contains(Status.RISK.label))
    }

    @Test fun launcherIcon() {
        val iconId = context.applicationInfo.icon
        assertNotEquals(0, iconId)
        assertNotNull(context.getDrawable(iconId))
        assertNotNull(context.getDrawable(R.mipmap.ic_launcher_round))
        assertNotNull(context.getDrawable(R.drawable.ic_launcher_background))
        assertNotNull(context.getDrawable(R.drawable.ic_launcher_foreground))
        assertNotNull(context.getDrawable(R.drawable.ic_launcher_monochrome))
    }
}
