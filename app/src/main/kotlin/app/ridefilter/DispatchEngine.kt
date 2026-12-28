package app.ridefilter

import java.time.LocalDate

enum class Status(val label: String) {
    AUTO("已自动退单"), FULL("额度已满仅提醒"), RISK("疑似扣费已停手"), PASS("未命中放行")
}
data class Ride(val time: Long, val plate: String, val model: String, val status: Status)
private data class Pending(val ride: Ride, val hit: String, val change: Boolean, var reason: Boolean = false)

internal val platePattern = Regex("""[京津沪渝冀豫云辽黑湘皖鲁新苏浙赣鄂桂甘晋蒙陕吉闽贵粤青藏川宁琼]\s*[A-Z][·•\s-]{0,3}[A-Z0-9]{5,6}(?![A-Z0-9])""")
private val history = Regex("行程结束|订单已取消|已完成|开发票|再来一单|匿名评价")
private val pickup = Regex("等待接驾|全力赶来|即将到达|司机已接单|距您|前往上车点")
private val free = Regex("""免费取消|无责取消|暂?不收取取消费|免收违约金|(?<![\d.])0元(?:取消费|违约金)""")
private val fee = Regex("取消费|违约金|需支付|有责取消|扣费|空驶费|爽约金")
private val changes = listOf("换一辆","更换车辆","免费换车")
private val confirms = listOf("确认取消","确定取消","继续取消","残忍取消","确认免费取消","确认换车","确定换车","确认更换车辆")
private val reasons = listOf("行程有变","不想等了","暂不需要用车","平台派单太远","选错了","其他")
private val progress = Regex("正在.*呼叫|重新呼叫中|正在.*匹配|换车成功|已为您换车|正在.*派单")
private val colorPrefix = Regex("^(?:[深浅]?)(?:白|黑|银|灰|蓝|红|绿|黄|棕|紫|金|橙)色")
private val modelPattern = Regex("""[\p{IsHan}]{2,10}[A-Z]+\d*[A-Z0-9]*|[\p{IsHan}]{2,8}\d+[A-Z]*|菲斯塔|比亚迪秦|AION[A-Z]+""")

class DispatchEngine {
    var words = emptySet<String>()
    var limit = 2
    var used = 0
    var day: LocalDate = LocalDate.now()
    var records = emptyList<Ride>()
    val processed = mutableMapOf<String, Long>()
    private var pending: Pending? = null
    fun interrupt() { pending = null }
    fun rollover(date: LocalDate) {
        if (date != day) {
            day = date
            used = 0
        }
    }

    private fun finish(p: Pending, status: Status): String? {
        interrupt()
        val ride = p.ride.copy(status = status)
        records = (listOf(ride) + records.filterNot {
            it.plate == ride.plate && ride.time - it.time in 0 until 600000
        }).take(15)
        if (status == Status.PASS) return null
        if (status == Status.AUTO) used++
        return "${status.label}：${p.hit} · 今日 $used/$limit"
    }

    fun scan(lines: List<String>, now: Long, date: LocalDate, click: (String) -> Boolean): String? {
        rollover(date)
        processed.entries.removeAll { now - it.value >= 600000 }
        val text = lines.joinToString("\n")
        if (history.containsMatchIn(text)) {
            interrupt()
            return null
        }
        val plates = platePattern.findAll(text.uppercase()).map { VehicleMatcher.normalize(it.value) }.distinct().toList()
        val risk = fee.containsMatchIn(text.filterNot(Char::isWhitespace).replace(free,""))
        var completedMsg: String? = null
        pending?.let { p ->
            val expired = now - p.ride.time !in 0 until 8000
            val plateChanged = plates.any { it != p.ride.plate }
            if (expired) {
                if (p.change) completedMsg = finish(p, if (risk) Status.RISK else Status.AUTO)
                else {
                    interrupt()
                    return null
                }
            } else if (risk) {
                return finish(p, Status.RISK)
            } else if (plateChanged) {
                if (p.change) completedMsg = finish(p, Status.AUTO)
                else interrupt()
            } else {
                if (used >= limit) return finish(p,Status.FULL)
                val confirm = confirms.firstOrNull { it in lines }
                val reason = reasons.firstOrNull { it in lines }
                if (!p.reason && reason != null && (confirm != null || "取消原因" in text || reason != "其他")) {
                    p.reason = click(reason)
                    if (!p.reason) interrupt()
                    return null
                }
                if (confirm != null) {
                    interrupt()
                    if (click(confirm)) return finish(p, Status.AUTO)
                } else if (p.change && progress.containsMatchIn(text)) {
                    return finish(p,Status.AUTO)
                }
                return null
            }
        }
        return evaluateDispatch(lines, text, plates, risk, now, click) ?: completedMsg
    }

    private fun evaluateDispatch(
        lines: List<String>,
        text: String,
        plates: List<String>,
        risk: Boolean,
        now: Long,
        click: (String) -> Boolean,
    ): String? {
        val plate = plates.singleOrNull() ?: return null
        if (plate in processed) return null
        val change = changes.firstOrNull { it in lines }
        val action = change ?: when {
            "取消订单" in lines -> "取消订单"
            "取消" in lines && pickup.containsMatchIn(text) -> "取消"
            else -> return null
        }
        val hit = VehicleMatcher.hit(lines,words)
        val candidates = lines.map { VehicleMatcher.normalize(platePattern.replace(it.uppercase(),"")) }
            .filterNot { pickup.containsMatchIn(it) || it.contains("取消") || it.contains("经济型") }
        val model = candidates.firstNotNullOfOrNull { modelPattern.find(it)?.value }
            ?.replaceFirst(colorPrefix, "")
            ?: hit?.takeUnless { it == plate }.orEmpty()
        val ride = Ride(now,plate,model,Status.PASS)
        val p = Pending(ride,hit.orEmpty(),change != null)
        if (hit == null) {
            if (records.firstOrNull()?.let { it.plate == plate && now - it.time < 600000 } == true) return null
            return finish(p,Status.PASS)
        }
        processed[plate] = now
        if (risk) return finish(p,Status.RISK)
        if (used >= limit) return finish(p,Status.FULL)
        if (click(action)) pending = p
        return null
    }
}
