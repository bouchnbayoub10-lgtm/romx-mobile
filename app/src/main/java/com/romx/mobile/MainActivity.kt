package com.romx.mobile

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.URL
import java.util.Collections
import kotlin.math.cos
import kotlin.math.sin

data class RomxThemeSpec(val id: String, val label: String, val bg: Color, val surface: Color, val accent: Color)

val ROMX_THEMES = listOf(
    RomxThemeSpec("dark", "الداكن", Color(0xFF080B10), Color(0xFF111622), Color(0xFF06B6D4)),
    RomxThemeSpec("night", "الوضع الليلي", Color(0xFF000000), Color(0xFF080A10), Color(0xFF38BDF8)),
    RomxThemeSpec("sunset", "غروب الشمس", Color(0xFF1C0B07), Color(0xFF2B120B), Color(0xFFF97316)),
    RomxThemeSpec("stars", "النجوم", Color(0xFF040714), Color(0xFF0A1026), Color(0xFF818CF8)),
    RomxThemeSpec("moon", "القمر", Color(0xFF090D1A), Color(0xFF12192E), Color(0xFFCBD5E1)),
    RomxThemeSpec("roses", "الأزهار والورد", Color(0xFF190710), Color(0xFF280D1B), Color(0xFFFB7185)),
    RomxThemeSpec("spring", "الربيع", Color(0xFF06140E), Color(0xFF0D261B), Color(0xFF34D399)),
    RomxThemeSpec("winter", "الشتاء", Color(0xFF06111C), Color(0xFF0D2033), Color(0xFF67E8F9)),
    RomxThemeSpec("cyber", "نيون", Color(0xFF0D0517), Color(0xFF180A2B), Color(0xFFD946EF)),
    RomxThemeSpec("aurora", "الشفق", Color(0xFF041212), Color(0xFF092424), Color(0xFF2DD4BF))
)

data class ProjectUi(
    val id: String, val track: String, val name: String,
    val subtitle: String, val progress: Int, val mdCount: Int
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RomxMobileApp() }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RomxMobileApp() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    var showSplash by remember { mutableStateOf(true) }
    var activeTab by remember { mutableIntStateOf(0) } // 0=Home, 1=Projects, 2=Sync, 3=Settings
    var selectedTrack by remember { mutableStateOf("all") }
    var selectedProject by remember { mutableStateOf<ProjectUi?>(null) }

    var themeId by remember { mutableStateOf("dark") }
    var lang by remember { mutableStateOf("ar") }
    var animationsEnabled by remember { mutableStateOf(true) }
    var devTaps by remember { mutableIntStateOf(0) }
    var devUnlocked by remember { mutableStateOf(false) }

    var pcUrl by remember { mutableStateOf("http://192.168.1.5:8000") }
    var connState by remember { mutableIntStateOf(0) } // 0=Offline(Red), 1=Searching(Yellow), 2=Connected(Green)
    var devicesCount by remember { mutableIntStateOf(3) }
    var storageHuman by remember { mutableStateOf("0 B") }
    var projects by remember { mutableStateOf(listOf(
        ProjectUi("proj_oneui_41_m32", "rom", "One UI 4.1 Port", "Oppo A11k • Samsung M32", 83, 2)
    )) }
    var pcFiles by remember { mutableStateOf(listOf<Pair<String, String>>()) }

    var uploadPct by remember { mutableIntStateOf(-1) }
    var searchQuery by remember { mutableStateOf("") }

    val activeTheme = ROMX_THEMES.find { it.id == themeId } ?: ROMX_THEMES[0]
    val animBg by animateColorAsState(activeTheme.bg, tween(450), label = "bg")
    val animSurface by animateColorAsState(activeTheme.surface, tween(450), label = "surface")
    val animAccent by animateColorAsState(activeTheme.accent, tween(450), label = "accent")

    val colorScheme = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && themeId == "dark") {
        dynamicDarkColorScheme(ctx).copy(background = animBg, surface = animSurface, primary = animAccent)
    } else {
        darkColorScheme(background = animBg, surface = animSurface, primary = animAccent)
    }

    // Smart Android Back Button (never exits abruptly)
    BackHandler(enabled = selectedProject != null || activeTab != 0) {
        if (selectedProject != null) selectedProject = null
        else if (activeTab != 0) activeTab = 0
    }

    // Splash delay
    LaunchedEffect(Unit) {
        delay(1500)
        showSplash = false
    }

    suspend fun syncPcNow() = withContext(Dispatchers.IO) {
        try {
            val stStr = httpGet("$pcUrl/api/storage-analysis")
            val wsStr = httpGet("$pcUrl/api/workspace")
            val stJson = JSONObject(stStr)
            val wsJson = JSONObject(wsStr)
            val devs = wsJson.optJSONArray("devices")?.length() ?: 3
            val pArr = wsJson.optJSONArray("projects") ?: JSONArray()
            val loaded = mutableListOf<ProjectUi>()
            for (i in 0 until pArr.length()) {
                val p = pArr.getJSONObject(i)
                val cl = p.optJSONArray("checklist") ?: JSONArray()
                var done = 0
                for (j in 0 until cl.length()) if (cl.getJSONObject(j).optBoolean("done")) done++
                val pct = if (cl.length() > 0) (done * 100) / cl.length() else 0
                loaded.add(ProjectUi(
                    p.optString("id"), p.optString("track", "rom"),
                    p.optString("name"), p.optString("deviceSlug", ""),
                    pct, p.optJSONArray("mdFiles")?.length() ?: 0
                ))
            }
            val filesArr = stJson.optJSONArray("rom_files") ?: JSONArray()
            val fList = mutableListOf<Pair<String, String>>()
            for (i in 0 until filesArr.length()) {
                val f = filesArr.getJSONObject(i)
                fList.add(f.optString("name") to f.optString("size_human"))
            }
            withContext(Dispatchers.Main) {
                connState = 2
                devicesCount = devs
                storageHuman = stJson.optString("total_human", "0 B")
                if (loaded.isNotEmpty()) projects = loaded
                pcFiles = fList
            }
        } catch (_: Exception) {
            withContext(Dispatchers.Main) { connState = 0 }
        }
    }

    fun startAutoScan() {
        connState = 1
        scope.launch(Dispatchers.IO) {
            val prefix = getWifiSubnet()
            var foundUrl: String? = null
            coroutineScope {
                for (i in 1..254) {
                    launch {
                        if (foundUrl != null) return@launch
                        val cand = "http://$prefix.$i:8000"
                        try {
                            val c = URL("$cand/api/network-info").openConnection() as HttpURLConnection
                            c.connectTimeout = 400; c.readTimeout = 400
                            if (c.responseCode == 200) foundUrl = cand
                            c.disconnect()
                        } catch (_: Exception) {}
                    }
                }
            }
            if (foundUrl != null) {
                pcUrl = foundUrl!!
                syncPcNow()
            } else {
                withContext(Dispatchers.Main) { connState = 0 }
            }
        }
    }

    LaunchedEffect(Unit) { startAutoScan() }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null || selectedProject == null) return@rememberLauncherForActivityResult
        val pid = selectedProject!!.id
        scope.launch(Dispatchers.IO) {
            try {
                withContext(Dispatchers.Main) { uploadPct = 20 }
                val fname = queryFileName(ctx, uri)
                val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@launch
                withContext(Dispatchers.Main) { uploadPct = 65 }
                val endpoint = if (fname.endsWith(".pdf", true)) "pdfs/upload" else "releases/upload"
                val c = URL("$pcUrl/api/projects/$pid/$endpoint?filename=${Uri.encode(fname)}").openConnection() as HttpURLConnection
                c.requestMethod = "POST"; c.doOutput = true
                c.outputStream.use { it.write(bytes) }
                c.responseCode; c.disconnect()
                withContext(Dispatchers.Main) {
                    uploadPct = 100
                    Toast.makeText(ctx, "تم رفع $fname للكمبيوتر", Toast.LENGTH_SHORT).show()
                    delay(1200)
                    uploadPct = -1
                }
                syncPcNow()
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    uploadPct = -1
                    Toast.makeText(ctx, "تعذر الرفع: تأكد من الاتصال", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val dir = if (lang == "ar") LayoutDirection.Rtl else LayoutDirection.Ltr

    CompositionLocalProvider(LocalLayoutDirection provides dir) {
        MaterialTheme(colorScheme = colorScheme) {
            Box(Modifier.fillMaxSize().background(animBg)) {
                Scaffold(
                    containerColor = Color.Transparent,
                    topBar = {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = animSurface.copy(alpha = 0.92f)),
                            title = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("ROMX", fontWeight = FontWeight.Black, color = animAccent)
                                    Surface(color = animAccent.copy(alpha = 0.15f), shape = RoundedCornerShape(8.dp)) {
                                        Text("v1.0 Native", fontSize = 11.sp, color = animAccent, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                                    }
                                }
                            }
                        )
                    },
                    bottomBar = {
                        if (selectedProject == null) {
                            NavigationBar(containerColor = animSurface) {
                                val items = listOf(
                                    Triple(0, Icons.Default.Home, if (lang == "ar") "الرئيسية" else if (lang == "fr") "Accueil" else "Home"),
                                    Triple(1, Icons.Default.Folder, if (lang == "ar") "المشاريع" else if (lang == "fr") "Projets" else "Projects"),
                                    Triple(2, Icons.Default.Sync, if (lang == "ar") "المزامنة" else if (lang == "fr") "Synchro" else "Sync"),
                                    Triple(3, Icons.Default.Settings, if (lang == "ar") "الإعدادات" else if (lang == "fr") "Paramètres" else "Settings")
                                )
                                items.forEach { (idx, ico, lbl) ->
                                    NavigationBarItem(
                                        selected = activeTab == idx,
                                        onClick = { activeTab = idx },
                                        icon = { Icon(ico, contentDescription = lbl) },
                                        label = { Text(lbl, fontSize = 11.sp) }
                                    )
                                }
                            }
                        }
                    }
                ) { pad ->
                    Column(Modifier.padding(pad).fillMaxSize().padding(16.dp)) {
                        if (uploadPct >= 0) {
                            LinearProgressIndicator(
                                progress = { uploadPct / 100f },
                                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(99.dp)),
                                color = Color(0xFFA855F7) // Purple upload bar
                            )
                            Spacer(Modifier.height(10.dp))
                        }

                        if (selectedProject != null) {
                            val p = selectedProject!!
                            TextButton(onClick = { selectedProject = null }) { Text("← رجوع للمشاريع", color = animAccent) }
                            Card(colors = CardDefaults.cardColors(containerColor = animSurface), shape = RoundedCornerShape(20.dp)) {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(p.name, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Color.White)
                                        Text("${p.progress}%", fontWeight = FontWeight.Black, color = animAccent)
                                    }
                                    LinearProgressIndicator(progress = { p.progress / 100f }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(99.dp)), color = animAccent)
                                    Button(onClick = { filePicker.launch("*/*") }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF9333EA))) {
                                        Text("رفع ملف للكمبيوتر (APK / ZIP / PDF / MD)", color = Color.White)
                                    }
                                }
                            }
                        } else when (activeTab) {
                            0 -> {
                                OutlinedTextField(
                                    value = searchQuery, onValueChange = { searchQuery = it },
                                    placeholder = { Text("ابحث باسم الملف أو المشروع...") },
                                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), singleLine = true
                                )
                                Spacer(Modifier.height(12.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    items(listOf("الأجهزة" to "$devicesCount", "المشاريع" to "${projects.size}", "المساحة" to storageHuman)) { (k, v) ->
                                        Card(colors = CardDefaults.cardColors(containerColor = animSurface), shape = RoundedCornerShape(16.dp)) {
                                            Column(Modifier.padding(14.dp)) {
                                                Text(k, fontSize = 11.sp, color = Color.Gray)
                                                Text(v, fontSize = 20.sp, fontWeight = FontWeight.Black, color = animAccent)
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(14.dp))
                                Text("مسارات العمل", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color.White)
                                Spacer(Modifier.height(8.dp))
                                val tracks = listOf(
                                    Triple("rom", "Custom ROM والهواتف", Icons.Default.Smartphone),
                                    Triple("android", "تطبيقات أندرويد", Icons.Default.Android),
                                    Triple("windows", "تطبيقات ويندوز", Icons.Default.DesktopWindows),
                                    Triple("code", "البرمجة والويب", Icons.Default.Terminal)
                                )
                                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    items(tracks) { (id, title, ico) ->
                                        Card(
                                            colors = CardDefaults.cardColors(containerColor = animSurface),
                                            shape = RoundedCornerShape(18.dp),
                                            modifier = Modifier.fillMaxWidth().clickable { selectedTrack = id; activeTab = 1 }
                                        ) {
                                            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                                Icon(ico, contentDescription = null, tint = animAccent, modifier = Modifier.size(34.dp))
                                                Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color.White)
                                            }
                                        }
                                    }
                                }
                            }
                            1 -> {
                                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    items(projects.filter { selectedTrack == "all" || it.track == selectedTrack }) { p ->
                                        Card(
                                            colors = CardDefaults.cardColors(containerColor = animSurface),
                                            shape = RoundedCornerShape(18.dp),
                                            modifier = Modifier.fillMaxWidth().clickable { selectedProject = p }
                                        ) {
                                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                    Text(p.name, fontWeight = FontWeight.Bold, color = Color.White)
                                                    Text("${p.progress}%", color = animAccent, fontWeight = FontWeight.Bold)
                                                }
                                                LinearProgressIndicator(progress = { p.progress / 100f }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(99.dp)), color = animAccent)
                                            }
                                        }
                                    }
                                }
                            }
                            2 -> {
                                Button(onClick = { scope.launch { syncPcNow() } }, modifier = Modifier.fillMaxWidth()) { Text("قراءة ملفات الكمبيوتر الآن") }
                                Spacer(Modifier.height(10.dp))
                                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(pcFiles) { (name, sz) ->
                                        Card(colors = CardDefaults.cardColors(containerColor = animSurface), shape = RoundedCornerShape(14.dp)) {
                                            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text(name, color = Color.White, fontSize = 13.sp)
                                                Text(sz, color = animAccent, fontSize = 12.sp)
                                            }
                                        }
                                    }
                                }
                            }
                            3 -> {
                                LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    item { Text("اللغة", fontWeight = FontWeight.Bold, color = Color.White) }
                                    item {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            listOf("ar" to "العربية", "en" to "English", "fr" to "Français").forEach { (c, l) ->
                                                FilterChip(selected = lang == c, onClick = { lang = c }, label = { Text(l) })
                                            }
                                        }
                                    }
                                    item { Text("الثيمات (Material You + 10 ثيمات)", fontWeight = FontWeight.Bold, color = Color.White) }
                                    item {
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            items(ROMX_THEMES) { tm ->
                                                FilterChip(selected = themeId == tm.id, onClick = { themeId = tm.id }, label = { Text(tm.label) })
                                            }
                                        }
                                    }
                                    item {
                                        Card(
                                            colors = CardDefaults.cardColors(containerColor = animSurface),
                                            modifier = Modifier.fillMaxWidth().clickable {
                                                devTaps++
                                                if (devTaps >= 7) devUnlocked = true
                                            }
                                        ) {
                                            Column(Modifier.padding(14.dp)) {
                                                Text("ROMX Mobile Native v1.0 (Material You)", fontWeight = FontWeight.Bold, color = Color.White)
                                                Text(if (devUnlocked) "خيارات المطور: مفعّلة ($pcUrl)" else "خيارات المطور: مقفلة (اضغط 7 مرات)", fontSize = 12.sp, color = animAccent)
                                            }
                                        }
                                    }
                                    item {
                                        Button(onClick = {
                                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/bouchnbayoub10-lgtm/romx.studio1/releases")))
                                        }, modifier = Modifier.fillMaxWidth()) { Text("فحص وتنزيل التحديثات من GitHub") }
                                    }
                                }
                            }
                        }
                    }
                }

                // Floating Orbiting Wi-Fi Status FAB (Red=Offline, Yellow=Searching, Green=Connected)
                val inf = rememberInfiniteTransition(label = "orbit")
                val angle by inf.animateFloat(0f, (2 * Math.PI).toFloat(), infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "a")
                val fabColor = when (connState) {
                    2 -> Color(0xFF10B981)
                    1 -> Color(0xFFFBBF24)
                    else -> Color(0xFFE11D48)
                }
                FloatingActionButton(
                    onClick = { startAutoScan() },
                    containerColor = fabColor,
                    shape = CircleShape,
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 84.dp)
                        .graphicsLayer {
                            if (connState == 1 && animationsEnabled) {
                                translationX = cos(angle) * 14f
                                translationY = sin(angle) * 14f
                            }
                        }
                ) {
                    Icon(Icons.Default.Wifi, contentDescription = "Wi-Fi", tint = Color.White)
                }

                // Letter-by-Letter ROMX Animated Splash
                AnimatedVisibility(visible = showSplash, exit = fadeOut(tween(450))) {
                    Box(Modifier.fillMaxSize().background(Color(0xFF080B10)), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("R O M X", fontSize = 40.sp, fontWeight = FontWeight.Black, color = Color(0xFF22D3EE), letterSpacing = 6.sp)
                            Text("Material You Native", fontSize = 13.sp, color = Color.Gray)
                        }
                    }
                }
            }
        }
    }
}

private fun getWifiSubnet(): String {
    try {
        for (nif in Collections.list(NetworkInterface.getNetworkInterfaces())) {
            for (addr in Collections.list(nif.inetAddresses)) {
                if (!addr.isLoopbackAddress && addr is Inet4Address) {
                    val ip = addr.hostAddress ?: continue
                    if (ip.startsWith("192.168.")) return ip.substring(0, ip.lastIndexOf('.'))
                }
            }
        }
    } catch (_: Exception) {}
    return "192.168.1"
}

private fun httpGet(urlStr: String): String {
    val c = URL(urlStr).openConnection() as HttpURLConnection
    c.connectTimeout = 2500; c.readTimeout = 3000
    val sb = StringBuilder()
    BufferedReader(InputStreamReader(c.inputStream, "UTF-8")).use { br ->
        var line: String?
        while (br.readLine().also { line = it } != null) sb.append(line)
    }
    c.disconnect()
    return sb.toString()
}

private fun queryFileName(ctx: android.content.Context, uri: Uri): String {
    ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
        if (c.moveToFirst()) {
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) return c.getString(idx)
        }
    }
    return "upload_${System.currentTimeMillis()}.bin"
}
