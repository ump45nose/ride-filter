package app.ridefilter

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class DispatchTest {
    private val day = LocalDate.ofEpochDay(100)
    private val engine = DispatchEngine()
    private val clicks = mutableListOf<String>()
    private val order = listOf("京A·12345", "白色 北汽新能源 EU5", "取消订单")
    private fun scan(lines: List<String>, time: Long = 0, date: LocalDate = day, ok: Boolean = true) =
        engine.scan(lines, time, date) { clicks.add(it); ok }
    init { engine.words = setOf("EU5") }

    @Test fun notes() {
        val words = BlacklistParser.parse("""
            不选：
            1. 几何汽车（几何 A / G6 / E）— 备注
            2、哪吒汽车（哪吒 U / V / Aya）—— 备注
            - 比亚迪（秦 / e2）
            • 睿蓝 7·9 / 启辰 D60 EV、东风风神 E70
            广汽埃安 AION S / AION Y
            北汽 EU5 / 曹操 60 / 枫叶 60S / 菲斯塔 -- 备注
            E / A / U / V / 60 / 7
        """.trimIndent())
        assertEquals(setOf("几何","哪吒","比亚迪秦","比亚迪E2","睿蓝7","睿蓝9","启辰D60",
            "风神E70","埃安","AIONS","AIONY","EU5","曹操60","枫叶60S","菲斯塔"), words)
        assertNull(VehicleMatcher.hit(listOf("曹操-经济型"), words))
    }

    @Test fun normalized() {
        assertEquals("京A12345", VehicleMatcher.hit(listOf("京 a·12345"), setOf("京A12345")))
        assertEquals("EU5", VehicleMatcher.hit(listOf("北京 eu-5"), engine.words))
        assertEquals(setOf("比亚迪秦","启辰D60"), BlacklistParser.parse("比亚迪秦 DM-I / 启辰 D60 DMI"))
    }

    @Test fun history() {
        for (word in listOf("行程结束","订单已取消","已完成","开发票","再来一单","匿名评价"))
            scan(order + word)
        scan(order.dropLast(1) + "取消")
        scan(order.drop(1))
        assertTrue(clicks.isEmpty())
        assertTrue(engine.records.isEmpty())
    }

    @Test fun confirmAndCooldown() {
        scan(order)
        scan(listOf("行程有变","确认取消"))
        scan(listOf("行程有变","确认取消","暂不收取取消费"))
        scan(order,599999)
        assertEquals(listOf("取消订单","行程有变","确认取消"), clicks)
        assertEquals(1,engine.used)
        scan(order,600000,day.plusDays(1))
        assertEquals(0,engine.used)
        assertEquals(4,clicks.size)
    }

    @Test fun quota() {
        engine.limit = 0
        scan(order)
        assertTrue(clicks.isEmpty())
        assertEquals(Status.FULL,engine.records.single().status)
    }

    @Test fun feeStopsConfirmation() {
        scan(order)
        scan(listOf("免费取消","10元违约金","确认取消"))
        scan(listOf("确认取消"))
        assertEquals(listOf("取消订单"),clicks)
        assertEquals(Status.RISK,engine.records.single().status)
        assertEquals(0,engine.used)
    }

    @Test fun changeWithFee() {
        scan(order + "换一辆")
        scan(listOf("需支付","确定取消"))
        assertEquals(listOf("换一辆"),clicks)
        assertEquals(0,engine.used)
    }

    @Test fun directChange() {
        scan(order + "免费换车")
        scan(listOf("正在为您呼叫"))
        assertEquals(1,engine.used)
        assertEquals(listOf("免费换车"),clicks)
    }

    @Test fun expired() {
        scan(order)
        scan(listOf("确认取消"),8000)
        assertEquals(1,clicks.size)
        assertEquals(0,engine.used)
    }

    @Test fun failedClick() {
        scan(order,ok=false)
        scan(listOf("确定取消"))
        assertEquals(0,engine.used)
        assertEquals(1,clicks.size)
    }

    @Test fun passAndBlock() {
        engine.words = emptySet()
        scan(order)
        assertEquals(Status.PASS,engine.records.single().status)
        engine.words = setOf(engine.records.single().plate)
        scan(order)
        assertEquals(listOf("取消订单"),clicks)
    }

    @Test fun intactPlate() {
        assertEquals(setOf("沪AB12345"),BlacklistParser.parse("沪a·b12345"))
    }

    @Test fun freePhrases() {
        scan(order + "暂不收取取消费 不收取取消费 免收违约金 0元取消费 0元违约金")
        scan(listOf("确认免费取消","无责取消"))
        assertEquals(1,engine.used)
    }

    @Test fun feeAcrossNodes() {
        scan(order)
        scan(listOf("10","元违约金","确定取消"))
        assertEquals(Status.RISK,engine.records.single().status)
        assertEquals(1,clicks.size)
    }

    @Test fun feeAfterReason() {
        scan(order)
        scan(listOf("其他","确认取消"))
        scan(listOf("取消费","确认取消"))
        assertEquals(listOf("取消订单","其他"),clicks)
        assertEquals(Status.RISK,engine.records.single().status)
    }

    @Test fun changeConfirmed() {
        scan(order + "更换车辆")
        scan(listOf("确认换车"))
        assertEquals(listOf("更换车辆","确认换车"),clicks)
        assertEquals(1,engine.used)
    }

    @Test fun quotaAtConfirmation() {
        scan(order)
        engine.limit = 0
        scan(listOf("确认取消"))
        assertEquals(1,clicks.size)
        assertEquals(Status.FULL,engine.records.single().status)
    }

    @Test fun boundedHistory() {
        engine.words = emptySet()
        repeat(20) { scan(listOf("沪B${10000+it}","等待接驾","取消","蓝色枫叶60S"),it.toLong()) }
        assertEquals(15,engine.records.size)
        assertEquals("枫叶60S",engine.records.first().model)
    }

    @Test fun changeTimeoutRespectsDailyQuota() {
        engine.limit = 1
        scan(listOf("京A·12345", "北汽EU5", "换一辆"), 0)
        val msg = scan(listOf("沪B·67890", "北汽EU5", "换一辆"), 9000)
        assertEquals(listOf("换一辆"), clicks)
        assertEquals(1, engine.used)
        assertEquals(Status.FULL, engine.records.first().status)
        assertTrue(msg.orEmpty().contains(Status.FULL.label))
    }

    @Test fun spacedLowercasePlateDetectedEndToEnd() {
        scan(listOf("京 a · 12345", "北汽EU5", "取消订单"), 0)
        assertEquals(listOf("取消订单"), clicks)
    }
}
