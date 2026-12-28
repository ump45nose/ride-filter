package app.ridefilter

import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

private val Background = Color(0xFFFAF9F5)
private val Foreground = Color(0xFF141413)
private val Muted = Color(0xFF66655F)
private val Border = Color(0xFFE8E6DC)
private val Success = Color(0xFF5F7346)
private val Warning = Color(0xFF8F621A)
private val Destructive = Color(0xFFB8363B)
private val paper = lightColorScheme(
    primary = Color(0xFFB5532F), onPrimary = Color.White,
    background = Background, onBackground = Foreground,
    surface = Color.White, onSurface = Foreground, onSurfaceVariant = Muted,
    surfaceVariant = Color(0xFFF0EEE6), surfaceContainerHigh = Color.White,
    outline = Border, outlineVariant = Border, error = Destructive
)
private val numbers = TextStyle(fontFeatureSettings = "tnum")
private val clock = DateTimeFormatter.ofPattern("MM/dd HH:mm")

class MainActivity : ComponentActivity() {
    private val store by lazy { RideStore.get(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(colorScheme = paper) {
                Surface(color = Background) { Home(store) }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        store.engine.rollover(LocalDate.now())
        store.save()
    }
}

@Composable
private fun Symbol(text: String, label: String, enabled: Boolean = true, action: () -> Unit) {
    IconButton(action, Modifier.semantics { contentDescription = label }, enabled = enabled) {
        Text(text, fontSize = 23.sp)
    }
}

@Composable
private fun Line(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween, content = content)
}

@Composable
private fun Heading(title: String, action: String, onClick: () -> Unit) {
    HorizontalDivider(Modifier.padding(top = 16.dp, bottom = 8.dp))
    Line {
        Text(title, fontFamily = FontFamily.Serif, fontSize = 21.sp)
        TextButton(onClick) { Text(action, color = Foreground) }
    }
}

@Composable
private fun Home(store: RideStore) {
    val context = LocalContext.current
    val service by RideService.active
    val engine = store.engine
    val revision = store.revision.intValue
    val words = remember(revision) { engine.words.sorted() }
    val records = remember(revision) { engine.records }
    val used = engine.used
    val limit = engine.limit
    var single by rememberSaveable { mutableStateOf("") }
    var importing by rememberSaveable { mutableStateOf(false) }
    var rehearsal by rememberSaveable { mutableStateOf(false) }
    val parsed = remember(single) { BlacklistParser.parse(single) }
    val settings = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
    LaunchedEffect(store) {
        while (true) {
            val zone = ZoneId.systemDefault()
            val midnight = LocalDate.now().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            delay((midnight - System.currentTimeMillis()).coerceAtLeast(1000))
            engine.rollover(LocalDate.now())
            store.save()
        }
    }
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding().imePadding(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp)) {
        item {
            Line {
                Text("打车过滤", fontSize = 25.sp, fontFamily = FontFamily.Serif)
                if (service == null) Button(settings) { Text("开启无障碍") }
                else TextButton(settings) {
                    Box(Modifier.size(8.dp).background(Success,CircleShape))
                    Spacer(Modifier.width(7.dp))
                    Text("守护中", color = Success)
                }
            }
            Spacer(Modifier.height(24.dp))
            Text("今日已退 / 上限", color = Muted, fontSize = 13.sp)
            Line {
                Row(Modifier.weight(1f),verticalAlignment = Alignment.CenterVertically) {
                    Text("$used",style = numbers,fontSize = 66.sp,fontFamily = FontFamily.Serif)
                    Text(" / $limit",style = numbers,fontSize = 32.sp,color = Muted,fontFamily = FontFamily.Serif)
                }
                Symbol("−","降低上限",limit > 0) { engine.limit--; store.save() }
                Symbol("＋","提高上限",limit < 5) { engine.limit++; store.save() }
                Symbol("↶","重置今日次数",used > 0) { engine.used = 0; store.save() }
            }
            Heading("黑名单","粘贴导入") { importing = true }
            Line {
                OutlinedTextField(single,{ single = it },Modifier.weight(1f),singleLine = true,
                    placeholder = { Text("车型或车牌") }, textStyle = numbers,
                    isError = single.isNotBlank() && parsed.isEmpty())
                Symbol("＋","加入黑名单",parsed.any { it !in words }) {
                    engine.words += parsed
                    single = ""
                    store.save()
                }
            }
            if (single.isNotBlank() && parsed.isEmpty())
                Text("单字母或纯数字不可用",color = Destructive,fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
        }
        items(words, key = { it }) { word ->
            Line {
                Text(word,Modifier.weight(1f),style = numbers)
                Symbol("×","删除 $word") { engine.words -= word; store.save() }
            }
        }
        item {
            Heading("最近识别","演练") { rehearsal = true }
            if (records.isEmpty()) Text("暂无记录",color = Muted,fontSize = 14.sp)
        }
        items(records) { ride ->
            val key = ride.model.ifBlank { ride.plate }
            val color = when (ride.status) {
                Status.RISK -> Destructive
                Status.FULL -> Warning
                Status.AUTO -> Success
                Status.PASS -> Muted
            }
            Line {
                Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                    Text(listOf(ride.plate,ride.model).filter(String::isNotBlank).joinToString(" · "),style = numbers)
                    val time = clock.format(Instant.ofEpochMilli(ride.time).atZone(ZoneId.systemDefault()))
                    Text("$time   ${ride.status.label}",style = numbers,color = color,fontSize = 13.sp)
                }
                if (ride.status == Status.PASS) {
                    val blocked = VehicleMatcher.hit(listOf(key,ride.plate),engine.words) != null
                    TextButton(enabled = !blocked,onClick = {
                        engine.words += BlacklistParser.parse(key)
                        store.save()
                    }) { Text(if (blocked) "已拉黑" else "拉黑") }
                }
            }
            HorizontalDivider()
        }
    }
    if (importing) ImportDialog({ importing = false }) {
        engine.words += it
        store.save()
        importing = false
    }
    if (rehearsal) {
        fun demo(risk: Boolean) {
            rehearsal = false
            val sample = DispatchEngine().apply { this.words = setOf("EU5") }
            val today = LocalDate.now()
            sample.scan(listOf("京A12345","北汽EU5","取消订单"),0,today) { true }
            val result = sample.scan(listOf(if (risk) "需支付取消费" else "免费取消","确认取消"),1,today) { true }
            val message = "演练 · $result"
            service?.notifyRide(message) ?: Toast.makeText(context,"$message · 无障碍未开启",Toast.LENGTH_LONG).show()
        }
        AlertDialog(onDismissRequest = { rehearsal = false },title = { Text("演练") },
            text = {
                Column {
                    TextButton({ demo(false) }) { Text("命中黑名单免费退单") }
                    TextButton({ demo(true) }) { Text("疑似扣费硬刹车",color = Destructive) }
                }
            }, confirmButton = { TextButton({ rehearsal = false }) { Text("关闭") } })
    }
}

@Composable
private fun ImportDialog(close: () -> Unit, save: (Set<String>) -> Unit) {
    val context = LocalContext.current
    var notes by rememberSaveable { mutableStateOf("") }
    val preview = remember(notes) { BlacklistParser.parse(notes) }
    AlertDialog(onDismissRequest = close,title = {
        Line {
            Text("粘贴导入")
            TextButton({
                val clip = context.getSystemService(ClipboardManager::class.java)
                    ?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                if (!clip.isNullOrBlank()) notes = clip
            }) { Text("填入剪贴板") }
        }
    },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(notes,{ notes = it },Modifier.fillMaxWidth(),minLines = 4,maxLines = 7,
                    placeholder = { Text("多行笔记") })
                Spacer(Modifier.height(16.dp))
                Text(if (notes.isNotBlank() && preview.isEmpty()) "未识别到有效关键词"
                    else preview.joinToString("  ·  "),style = numbers,color = Muted)
            }
        }, confirmButton = { Button({ save(preview) },enabled = preview.isNotEmpty()) { Text("保存") } },
        dismissButton = { TextButton(close) { Text("取消") } })
}
