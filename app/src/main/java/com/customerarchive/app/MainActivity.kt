package com.customerarchive.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Paint
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import coil.compose.AsyncImage
import coil.request.ImageRequest
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

data class Customer(
    val id: Long = 0,
    var name: String = "",
    var photo: String = "",
    var tags: MutableList<Pair<String, String>> = mutableListOf(),
    var note: String = ""
)

data class CustomerPhoto(var uri: String, var caption: String = "")
data class CustomerRelation(val relatedId: Long, val relatedName: String, val relation: String)
data class CustomerMedia(val type: String, var uri: String, var caption: String = "")

// ✅ 新增：评估项目（等级 1~10）
data class CustomerEvaluation(
    val id: Long = System.nanoTime(),
    var name: String = "",
    var level: Int = 5
)

private data class TagEdit(val id: Long = System.nanoTime(), val label: String, val value: String)

class DbHelper(context: Context) : SQLiteOpenHelper(context, "customers.db", null, 5) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE customers (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, photo TEXT, tags TEXT, note TEXT)")
        createPhotoTable(db)
        createRelationTable(db)
        createMediaTable(db)
        createEvaluationTable(db)
    }

    private fun createPhotoTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS customer_photos (id INTEGER PRIMARY KEY AUTOINCREMENT, customer_id INTEGER NOT NULL, uri TEXT NOT NULL, caption TEXT)")
    }

    private fun createRelationTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS customer_relations (id INTEGER PRIMARY KEY AUTOINCREMENT, customer_id INTEGER NOT NULL, related_id INTEGER NOT NULL, relation TEXT NOT NULL)")
    }

    private fun createMediaTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS customer_media (id INTEGER PRIMARY KEY AUTOINCREMENT, customer_id INTEGER NOT NULL, type TEXT NOT NULL, uri TEXT NOT NULL, caption TEXT)")
    }

    private fun createEvaluationTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS customer_evaluations (id INTEGER PRIMARY KEY AUTOINCREMENT, customer_id INTEGER NOT NULL, name TEXT NOT NULL, level INTEGER NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createPhotoTable(db)
        if (oldVersion < 3) createRelationTable(db)
        if (oldVersion < 4) createMediaTable(db)
        if (oldVersion < 5) createEvaluationTable(db)
    }

    fun all(): MutableList<Customer> {
        val result = mutableListOf<Customer>()
        readableDatabase.rawQuery("SELECT * FROM customers ORDER BY id DESC", null).use { c ->
            while (c.moveToNext()) {
                val tags = mutableListOf<Pair<String, String>>()
                try {
                    val arr = JSONArray(c.getString(3) ?: "[]")
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        tags.add(o.optString("label") to o.optString("value"))
                    }
                } catch (_: Exception) {}
                result.add(Customer(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", tags, c.getString(4) ?: ""))
            }
        }
        return result
    }

    fun photos(customerId: Long): MutableList<CustomerPhoto> {
        val result = mutableListOf<CustomerPhoto>()
        readableDatabase.rawQuery("SELECT uri, caption FROM customer_photos WHERE customer_id=? ORDER BY id ASC", arrayOf(customerId.toString())).use { c ->
            while (c.moveToNext()) result.add(CustomerPhoto(c.getString(0) ?: "", c.getString(1) ?: ""))
        }
        return result
    }

    fun relations(customerId: Long): MutableList<CustomerRelation> {
        val result = mutableListOf<CustomerRelation>()
        val sql = "SELECT r.related_id, c.name, r.relation FROM customer_relations r JOIN customers c ON r.related_id = c.id WHERE r.customer_id = ?"
        readableDatabase.rawQuery(sql, arrayOf(customerId.toString())).use { c ->
            while (c.moveToNext()) result.add(CustomerRelation(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: ""))
        }
        return result
    }

    fun medias(customerId: Long): MutableList<CustomerMedia> {
        val result = mutableListOf<CustomerMedia>()
        readableDatabase.rawQuery("SELECT type, uri, caption FROM customer_media WHERE customer_id=? ORDER BY id ASC", arrayOf(customerId.toString())).use { c ->
            while (c.moveToNext()) result.add(CustomerMedia(c.getString(0) ?: "video", c.getString(1) ?: "", c.getString(2) ?: ""))
        }
        return result
    }

    // ✅ 新增：读取评估
    fun evaluations(customerId: Long): MutableList<CustomerEvaluation> {
        val result = mutableListOf<CustomerEvaluation>()
        readableDatabase.rawQuery("SELECT name, level FROM customer_evaluations WHERE customer_id=? ORDER BY id ASC", arrayOf(customerId.toString())).use { c ->
            while (c.moveToNext()) {
                result.add(CustomerEvaluation(name = c.getString(0) ?: "", level = c.getInt(1).coerceIn(1, 10)))
            }
        }
        return result
    }

    fun save(item: Customer): Long {
        val arr = JSONArray()
        item.tags.forEach { (label, value) -> arr.put(JSONObject().put("label", label).put("value", value)) }
        val values = ContentValues().apply {
            put("name", item.name)
            put("photo", item.photo)
            put("tags", arr.toString())
            put("note", item.note)
        }
        return if (item.id == 0L) writableDatabase.insert("customers", null, values)
        else {
            writableDatabase.update("customers", values, "id=?", arrayOf(item.id.toString()))
            item.id
        }
    }

    fun savePhotos(customerId: Long, photos: List<CustomerPhoto>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("customer_photos", "customer_id=?", arrayOf(customerId.toString()))
            photos.forEach { photo ->
                val values = ContentValues().apply {
                    put("customer_id", customerId)
                    put("uri", photo.uri)
                    put("caption", photo.caption)
                }
                db.insert("customer_photos", null, values)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun saveRelations(customerId: Long, relations: List<CustomerRelation>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("customer_relations", "customer_id=?", arrayOf(customerId.toString()))
            relations.forEach { rel ->
                val values = ContentValues().apply {
                    put("customer_id", customerId)
                    put("related_id", rel.relatedId)
                    put("relation", rel.relation)
                }
                db.insert("customer_relations", null, values)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun saveMedias(customerId: Long, medias: List<CustomerMedia>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("customer_media", "customer_id=?", arrayOf(customerId.toString()))
            medias.forEach { media ->
                val values = ContentValues().apply {
                    put("customer_id", customerId)
                    put("type", media.type)
                    put("uri", media.uri)
                    put("caption", media.caption)
                }
                db.insert("customer_media", null, values)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    // ✅ 新增：保存评估（整表覆盖）
    fun saveEvaluations(customerId: Long, evals: List<CustomerEvaluation>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("customer_evaluations", "customer_id=?", arrayOf(customerId.toString()))
            evals.forEach { eval ->
                val values = ContentValues().apply {
                    put("customer_id", customerId)
                    put("name", eval.name)
                    put("level", eval.level.coerceIn(1, 10))
                }
                db.insert("customer_evaluations", null, values)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun delete(id: Long) {
        writableDatabase.delete("customer_photos", "customer_id=?", arrayOf(id.toString()))
        writableDatabase.delete("customer_media", "customer_id=?", arrayOf(id.toString()))
        writableDatabase.delete("customer_evaluations", "customer_id=?", arrayOf(id.toString()))
        writableDatabase.delete("customer_relations", "customer_id=? OR related_id=?", arrayOf(id.toString(), id.toString()))
        writableDatabase.delete("customers", "id=?", arrayOf(id.toString()))
    }
}

private sealed class Screen {
    object List : Screen()
    data class Detail(val customerId: Long?, val editing: Boolean) : Screen()
}

// ✅ 赛博朋克红黑配色系统
private val DeepBlack = Color(0xFF050505)
private val SpaceGrey = Color(0xFF141414)
private val CardBgDark = Color(0xFF161616)
private val NeonRed = Color(0xFFFF1A1A)
private val NeonRedDark = Color(0xFF880000)
private val PhotoBgDark = Color(0xFF222222)
private val TextMain = Color(0xFFEAEAEA)
private val TextMuted = Color(0xFF888888)
private val OutlineGrey = Color(0xFF333333)

private val AppColors = darkColorScheme(
    primary = NeonRed,
    onPrimary = Color.White,
    secondary = NeonRedDark,
    background = DeepBlack,
    surface = CardBgDark,
    surfaceVariant = PhotoBgDark,
    onSurface = TextMain,
    onSurfaceVariant = TextMuted,
    outline = OutlineGrey
)

private val AppTypography = Typography(
    headlineMedium = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold, color = TextMain),
    titleLarge = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = TextMain),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = TextMain),
    bodyLarge = TextStyle(fontSize = 16.sp, color = TextMain),
    bodyMedium = TextStyle(fontSize = 14.sp, color = TextMuted)
)

private val AppShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp)
)

@Composable
private fun CustomerArchiveTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = AppColors, typography = AppTypography, shapes = AppShapes, content = content)
}

private fun calculateAge(birthDateStr: String): String? {
    if (birthDateStr.isBlank()) return null
    val nums = Regex("\\d+").findAll(birthDateStr).map { it.value }.toList()
    var year = 0; var month = 1; var day = 1
    try {
        when {
            nums.size == 1 && nums[0].length == 4 -> year = nums[0].toInt()
            nums.size == 1 && nums[0].length == 8 -> {
                year = nums[0].substring(0, 4).toInt(); month = nums[0].substring(4, 6).toInt(); day = nums[0].substring(6, 8).toInt()
            }
            nums.size >= 3 -> {
                year = nums[0].toInt(); month = nums[1].toInt(); day = nums[2].toInt()
            }
            else -> return null
        }
    } catch (_: Exception) { return null }
    if (year > 2100 || year < 1900 || month !in 1..12 || day !in 1..31) return null
    val today = Calendar.getInstance()
    if (year > today.get(Calendar.YEAR)) return null
    var age = today.get(Calendar.YEAR) - year
    if (today.get(Calendar.MONTH) + 1 < month || (today.get(Calendar.MONTH) + 1 == month && today.get(Calendar.DAY_OF_MONTH) < day)) age--
    return if (age >= 0) "$age 岁" else null
}

class MainActivity : FragmentActivity() {
    private lateinit var db: DbHelper

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        db = DbHelper(this)
        setContent {
            CustomerArchiveTheme {
                CustomerArchiveApp(db)
            }
        }
    }
}

fun showBiometricPrompt(activity: FragmentActivity, title: String, subtitle: String, onSuccess: () -> Unit) {
    val executor = ContextCompat.getMainExecutor(activity)
    val biometricPrompt = BiometricPrompt(activity, executor, object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
            super.onAuthenticationSucceeded(result)
            onSuccess()
        }
        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
            super.onAuthenticationError(errorCode, errString)
            Toast.makeText(activity, "验证取消或失败", Toast.LENGTH_SHORT).show()
        }
    })
    val promptInfo = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title).setSubtitle(subtitle).setNegativeButtonText("取消")
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK).build()
    biometricPrompt.authenticate(promptInfo)
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun CustomerArchiveApp(db: DbHelper) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    var customers by remember { mutableStateOf(db.all()) }
    var query by remember { mutableStateOf("") }
    val screenStack = remember { mutableStateListOf<Screen>(Screen.List) }
    val currentScreen = screenStack.lastOrNull() ?: Screen.List
    var pendingDelete by remember { mutableStateOf<Customer?>(null) }

    fun refresh() { customers = db.all() }
    fun toast(message: String) { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }

    BackHandler(enabled = screenStack.size > 1) { screenStack.removeAt(screenStack.lastIndex) }

    val requestAuthAndOpen = remember(activity) {
        { id: Long ->
            if (activity != null) {
                val canAuth = BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                if (canAuth == BiometricManager.BIOMETRIC_SUCCESS) {
                    showBiometricPrompt(activity, "访问受限", "请验证身份以查看该资料") {
                        screenStack.add(Screen.Detail(id, false))
                    }
                } else {
                    screenStack.add(Screen.Detail(id, false))
                }
            } else {
                screenStack.add(Screen.Detail(id, false))
            }
        }
    }

    pendingDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除资料", color = NeonRed) },
            text = { Text("确定删除“${item.name}”及其关联的所有资料吗？此操作无法撤销。", color = TextMain) },
            containerColor = CardBgDark,
            confirmButton = {
                TextButton(onClick = {
                    db.delete(item.id)
                    pendingDelete = null
                    refresh()
                    screenStack.clear()
                    screenStack.add(Screen.List)
                    toast("已删除 ${item.name}")
                }) { Text("删除", color = NeonRed) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消", color = TextMuted) } }
        )
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        SharedTransitionLayout {
            AnimatedContent(
                targetState = currentScreen,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    val targetDetail = targetState as? Screen.Detail
                    if (targetDetail != null && targetDetail.customerId == null) {
                        (fadeIn(tween(300)) + scaleIn(initialScale = 0.2f, animationSpec = tween(400, easing = FastOutSlowInEasing), transformOrigin = TransformOrigin(1f, 1f))) togetherWith fadeOut(tween(250))
                    } else {
                        fadeIn(tween(350)) togetherWith fadeOut(tween(350))
                    }
                },
                label = "screen"
            ) { current ->
                when (current) {
                    Screen.List -> {
                        val filtered = customers.filter { it.name.contains(query, true) }
                        CustomerListScreen(
                            sharedTransitionScope = this@SharedTransitionLayout,
                            animatedVisibilityScope = this@AnimatedContent,
                            customers = filtered, query = query, onQueryChange = { query = it },
                            onAdd = { screenStack.add(Screen.Detail(null, true)) },
                            onOpen = { requestAuthAndOpen(it.id) }
                        )
                    }
                    is Screen.Detail -> {
                        val customer = current.customerId?.let { id -> customers.find { it.id == id } }
                        DetailScreen(
                            sharedTransitionScope = this@SharedTransitionLayout,
                            animatedVisibilityScope = this@AnimatedContent,
                            db = db, customer = customer, allCustomers = customers, editing = current.editing,
                            onBack = {
                                if (screenStack.size > 1) screenStack.removeAt(screenStack.lastIndex) else { screenStack.clear(); screenStack.add(Screen.List) }
                            },
                            onEdit = { customer?.let { screenStack.add(Screen.Detail(it.id, true)) } },
                            onCancel = { if (screenStack.size > 1) screenStack.removeAt(screenStack.lastIndex) },
                            onSaved = { refresh(); screenStack.clear(); screenStack.add(Screen.List); toast("已保存") },
                            onOpenRelation = { id -> requestAuthAndOpen(id) },
                            onDeleteRequest = { pendingDelete = it }
                        )
                    }
                }
            }
        }
    }
}

// ✅ 动态星空背景特效
@Composable
fun StarfieldBackground(modifier: Modifier = Modifier) {
    val stars = remember { List(45) { Triple(Random.nextFloat(), Random.nextFloat(), Random.nextFloat()) } }
    val infiniteTransition = rememberInfiniteTransition(label = "starfield")
    val time by infiniteTransition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(8000, easing = LinearEasing)),
        label = "time"
    )

    Canvas(modifier = modifier) {
        stars.forEach { (x, y, speed) ->
            val currentY = (y + time * speed) % 1f
            val alpha = if (speed > 0.5f) 1f else 0.5f
            drawCircle(
                color = Color.White.copy(alpha = alpha),
                radius = if (speed > 0.7f) 2f else 1f,
                center = Offset(x * size.width, currentY * size.height)
            )
        }
    }
}

// ✅ 霓虹光晕修饰符
@Composable
fun Modifier.neonGlow(color: Color, radius: Float = 15f): Modifier {
    return this.drawBehind {
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = listOf(color.copy(alpha = 0.4f), Color.Transparent),
                center = center,
                radius = size.maxDimension
            ),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius)
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun CustomerListScreen(
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    customers: List<Customer>, query: String, onQueryChange: (String) -> Unit,
    onAdd: () -> Unit, onOpen: (Customer) -> Unit
) {
    with(sharedTransitionScope) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(DeepBlack, SpaceGrey)))
        ) {
            StarfieldBackground(modifier = Modifier.fillMaxSize())

            Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .background(NeonRed, CircleShape)
                            .neonGlow(NeonRed)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("资料夹", style = MaterialTheme.typography.headlineMedium, color = TextMain, fontWeight = FontWeight.Black)
                        Text(
                            "/// SYSTEM OFFLINE  ///",
                            fontSize = 10.sp, color = NeonRed, letterSpacing = 1.sp, fontFamily = FontFamily.Monospace
                        )
                    }
                }

                OutlinedTextField(
                    value = query, onValueChange = onQueryChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .border(
                            width = 1.dp,
                            brush = Brush.linearGradient(listOf(NeonRedDark, OutlineGrey)),
                            shape = RoundedCornerShape(20.dp)
                        ),
                    placeholder = { Text("搜索目标数据...", color = TextMuted, fontFamily = FontFamily.Monospace) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = NeonRed) },
                    singleLine = true,
                    shape = RoundedCornerShape(20.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Color.Transparent,
                        unfocusedBorderColor = Color.Transparent,
                        focusedTextColor = TextMain,
                        unfocusedTextColor = TextMain,
                        cursorColor = NeonRed,
                        focusedContainerColor = SpaceGrey,
                        unfocusedContainerColor = SpaceGrey
                    )
                )

                if (customers.isEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(64.dp), tint = OutlineGrey)
                            Spacer(Modifier.height(12.dp))
                            Text(if (query.isBlank()) "暂无数据，请添加新资料" else "未检索到匹配结果", color = TextMuted, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2), modifier = Modifier.fillMaxWidth().weight(1f),
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 110.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(customers, key = { it.id }) { item ->
                            CustomerCard(sharedTransitionScope, animatedVisibilityScope, item, onOpen)
                        }
                    }
                }
            }

            val infiniteTransition = rememberInfiniteTransition(label = "fab")
            val fabAlpha by infiniteTransition.animateFloat(
                initialValue = 0.3f, targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(1200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                label = "fabAlpha"
            )

            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(22.dp)
                    .size(68.dp)
                    .neonGlow(NeonRed.copy(alpha = fabAlpha), radius = 30f)
                    .clickable { onAdd() },
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier.size(60.dp),
                    shape = CircleShape,
                    color = NeonRed,
                    shadowElevation = 8.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Add, contentDescription = "新增", modifier = Modifier.size(32.dp), tint = Color.White)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun CustomerCard(
    sharedTransitionScope: SharedTransitionScope, animatedVisibilityScope: AnimatedVisibilityScope,
    item: Customer, onOpen: (Customer) -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        visible = true
    }
    val itemAlpha by animateFloatAsState(if (visible) 1f else 0f, tween(600, easing = FastOutSlowInEasing), label = "alpha")
    val itemOffsetY by animateDpAsState(if (visible) 0.dp else 40.dp, tween(600, easing = FastOutSlowInEasing), label = "offsetY")

    with(sharedTransitionScope) {
        Box(
            modifier = Modifier
                .height(216.dp)
                .graphicsLayer { alpha = itemAlpha; translationY = itemOffsetY.toPx() }
                .clickable { onOpen(item) }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(2.dp)
                    .border(1.dp, Brush.verticalGradient(listOf(NeonRed, Color.Transparent)), RoundedCornerShape(24.dp))
            )

            Surface(
                modifier = Modifier.fillMaxSize().padding(4.dp),
                shape = RoundedCornerShape(22.dp),
                color = CardBgDark,
                border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)
            ) {
                Column(Modifier.padding(8.dp)) {
                    Box {
                        PhotoBox(
                            uri = item.photo,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(142.dp)
                                .sharedElement(rememberSharedContentState(key = "photo_${item.id}"), animatedVisibilityScope),
                            shape = RoundedCornerShape(16.dp)
                        )
                        Text(
                            text = "ID:0x${Integer.toHexString(item.id.toInt())}",
                            fontSize = 8.sp,
                            fontFamily = FontFamily.Monospace,
                            color = TextMuted.copy(alpha = 0.5f),
                            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(4.dp)
                                .background(NeonRed, CircleShape)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = item.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextMain,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .sharedElement(rememberSharedContentState(key = "name_${item.id}"), animatedVisibilityScope)
                        )
                        Icon(
                            Icons.Default.Lock,
                            contentDescription = null,
                            tint = NeonRedDark,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoBox(uri: String, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(18.dp), contentScale: ContentScale = ContentScale.Crop) {
    val context = LocalContext.current
    Box(modifier = modifier.clip(shape).background(PhotoBgDark), contentAlignment = Alignment.Center) {
        if (uri.isNotBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context).data(Uri.parse(uri)).memoryCacheKey(uri).crossfade(true).build(),
                contentDescription = null, contentScale = contentScale, modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(Icons.Default.Person, contentDescription = null, tint = OutlineGrey, modifier = Modifier.size(54.dp))
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun DetailScreen(
    sharedTransitionScope: SharedTransitionScope, animatedVisibilityScope: AnimatedVisibilityScope,
    db: DbHelper, customer: Customer?, allCustomers: List<Customer>, editing: Boolean,
    onBack: () -> Unit, onEdit: () -> Unit, onCancel: () -> Unit, onSaved: () -> Unit, onOpenRelation: (Long) -> Unit,
    onDeleteRequest: (Customer) -> Unit
) {
    if (editing) {
        EditCustomerScreen(sharedTransitionScope, animatedVisibilityScope, db, customer, allCustomers, onCancel, onSaved)
    } else {
        ReadOnlyDetailScreen(sharedTransitionScope, animatedVisibilityScope, db, customer, onBack, onEdit, onOpenRelation, onDeleteRequest)
    }
}

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ReadOnlyDetailScreen(
    sharedTransitionScope: SharedTransitionScope, animatedVisibilityScope: AnimatedVisibilityScope,
    db: DbHelper, customer: Customer?, onBack: () -> Unit, onEdit: () -> Unit, onOpenRelation: (Long) -> Unit,
    onDeleteRequest: (Customer) -> Unit
) {
    if (customer == null) return
    val context = LocalContext.current

    val photos = remember(customer.id) { db.photos(customer.id) }
    val relations = remember(customer.id) { db.relations(customer.id) }
    val medias = remember(customer.id) { db.medias(customer.id) }
    // ✅ 读取评估
    val evaluations = remember(customer.id) { db.evaluations(customer.id) }

    val density = LocalDensity.current
    val swipeThreshold = with(density) { 110.dp.toPx() }

    val birthDate = customer.tags.find { it.first.contains("出生") || it.first == "生日" }?.second.orEmpty()
    val ageText = calculateAge(birthDate)

    with(sharedTransitionScope) {
        Scaffold(
            containerColor = SpaceGrey,
            modifier = Modifier.pointerInput(customer.id, swipeThreshold) {
                var total = 0f
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = { if (total > swipeThreshold) onBack(); total = 0f },
                    onDragCancel = { total = 0f },
                    onHorizontalDrag = { change, dragAmount -> if (dragAmount > 0) total += dragAmount; change.consume() }
                )
            },
            bottomBar = { DetailBottomBar(onBack = onBack, onEdit = onEdit) }
        ) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(DeepBlack, SpaceGrey))),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp + padding.calculateTopPadding(), bottom = 24.dp + padding.calculateBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    Column {
                        PhotoBox(
                            uri = customer.photo, modifier = Modifier.fillMaxWidth().height(240.dp)
                                .sharedElement(rememberSharedContentState(key = "photo_${customer.id}"), animatedVisibilityScope),
                            shape = RoundedCornerShape(26.dp)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            horizontalArrangement = Arrangement.End
                        ) {
                            TextButton(onClick = { onDeleteRequest(customer) }) {
                                Icon(Icons.Default.Delete, contentDescription = "删除", tint = NeonRed, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("清除资料", color = NeonRed, fontSize = 14.sp)
                            }
                        }
                    }
                }

                item {
                    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = customer.name, style = MaterialTheme.typography.headlineMedium, color = TextMain,
                            modifier = Modifier.sharedElement(rememberSharedContentState(key = "name_${customer.id}"), animatedVisibilityScope)
                        )
                        if (ageText != null) {
                            Spacer(Modifier.width(8.dp))
                            Text(text = ageText, style = MaterialTheme.typography.bodyLarge, color = NeonRed, modifier = Modifier.padding(bottom = 4.dp))
                        }
                    }
                }
                item {
                    SectionCard("资料") {
                        if (customer.tags.isEmpty()) Text("暂无资料", color = TextMuted)
                        else customer.tags.forEach { (label, value) -> TagReadOnlyRow(label, value) }
                    }
                }
                // ✅ 新增：评估卡片（位于"资料"卡片下方）
                item {
                    SectionCard("评估") {
                        if (evaluations.isEmpty()) Text("暂无评估", color = TextMuted)
                        else {
                            evaluations.forEach { eval ->
                                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = eval.name.ifBlank { "未命名" },
                                            style = MaterialTheme.typography.bodyLarge,
                                            color = TextMain,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = "${eval.level} / 10",
                                            color = NeonRed,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 14.sp
                                        )
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    LevelBar(eval.level)
                                }
                            }
                        }
                    }
                }
                item {
                    SectionCard("关系") {
                        if (relations.isEmpty()) Text("暂无关系", color = TextMuted)
                        else {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                relations.forEach { rel ->
                                    AssistChip(
                                        onClick = { onOpenRelation(rel.relatedId) },
                                        label = { Text("${rel.relatedName} · ${rel.relation}", color = TextMain) },
                                        colors = AssistChipDefaults.assistChipColors(containerColor = CardBgDark),
                                        border = AssistChipDefaults.assistChipBorder(enabled = true, borderColor = OutlineGrey)
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    SectionCard("事迹") {
                        Text(text = customer.note.ifBlank { "暂无内容" }, style = MaterialTheme.typography.bodyLarge, color = TextMain)
                    }
                }
                item {
                    SectionCard("图片") {
                        if (photos.isEmpty()) Text("暂无图片", color = TextMuted)
                        else {
                            photos.forEach { photo ->
                                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                    PhotoBox(photo.uri, Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 360.dp), RoundedCornerShape(18.dp), ContentScale.Fit)
                                    if (photo.caption.isNotBlank()) Text(photo.caption, style = MaterialTheme.typography.bodyMedium, color = TextMain, modifier = Modifier.padding(top = 8.dp))
                                }
                            }
                        }
                    }
                }
                item {
                    SectionCard("音视频") {
                        if (medias.isEmpty()) {
                            Text("暂无音视频资料", color = TextMuted)
                        } else {
                            medias.forEach { media ->
                                val isAudio = media.type == "audio"
                                Surface(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
                                        .clickable {
                                            try {
                                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                                    setDataAndType(Uri.parse(media.uri), "${media.type}/*")
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                context.startActivity(intent)
                                            } catch (e: Exception) {
                                                Toast.makeText(context, "没有可以播放该文件的程序", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                    shape = RoundedCornerShape(12.dp),
                                    color = SpaceGrey,
                                    border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)
                                ) {
                                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            if (isAudio) Icons.Default.PlayArrow else Icons.Default.PlayCircle,
                                            contentDescription = null, tint = NeonRed
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = if (media.caption.isNotBlank()) media.caption else if (isAudio) "音频文件" else "视频文件",
                                                style = MaterialTheme.typography.bodyLarge, color = TextMain
                                            )
                                            Text(
                                                text = if (isAudio) "点击播放" else "点击观看",
                                                style = MaterialTheme.typography.bodyMedium, color = TextMuted
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun EditCustomerScreen(
    sharedTransitionScope: SharedTransitionScope, animatedVisibilityScope: AnimatedVisibilityScope,
    db: DbHelper, customer: Customer?, allCustomers: List<Customer>, onCancel: () -> Unit, onSaved: () -> Unit
) {
    val context = LocalContext.current
    var name by remember(customer?.id) { mutableStateOf(customer?.name.orEmpty()) }
    var note by remember(customer?.id) { mutableStateOf(customer?.note.orEmpty()) }
    var mainPhoto by remember(customer?.id) { mutableStateOf(customer?.photo.orEmpty()) }

    val tags = remember(customer?.id) {
        mutableStateListOf<TagEdit>().apply {
            val existing = customer?.tags.orEmpty()
            if (existing.isNotEmpty()) existing.forEach { add(TagEdit(label = it.first, value = it.second)) }
            else { add(TagEdit(label = "性别", value = "")); add(TagEdit(label = "籍贯", value = "")); add(TagEdit(label = "出生日期", value = "")) }
        }
    }

    val photos = remember(customer?.id) {
        mutableStateListOf<CustomerPhoto>().apply { customer?.takeIf { it.id != 0L }?.let { addAll(db.photos(it.id)) } }
    }

    val relations = remember(customer?.id) {
        mutableStateListOf<CustomerRelation>().apply { customer?.takeIf { it.id != 0L }?.let { addAll(db.relations(it.id)) } }
    }

    val medias = remember(customer?.id) {
        mutableStateListOf<CustomerMedia>().apply { customer?.takeIf { it.id != 0L }?.let { addAll(db.medias(it.id)) } }
    }

    // ✅ 新增：评估项目状态
    val evaluations = remember(customer?.id) {
        mutableStateListOf<CustomerEvaluation>().apply {
            customer?.takeIf { it.id != 0L }?.let { addAll(db.evaluations(it.id)) }
        }
    }

    var showAddRelationDialog by remember { mutableStateOf(false) }

    if (showAddRelationDialog) {
        val availableCustomers = allCustomers.filter { it.id != customer?.id }
        var selectedCustomer by remember { mutableStateOf<Customer?>(null) }
        var relationLabel by remember { mutableStateOf("") }
        var expanded by remember { mutableStateOf(false) }

        AlertDialog(
            onDismissRequest = { showAddRelationDialog = false },
            containerColor = CardBgDark,
            title = { Text("添加关系", color = TextMain) },
            text = {
                Column {
                    if (availableCustomers.isEmpty()) Text("没有其他资料可供关联", color = TextMuted)
                    else {
                        Box {
                            OutlinedButton(
                                onClick = { expanded = true },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain)
                            ) {
                                Text(selectedCustomer?.name ?: "选择关联资料")
                            }
                            DropdownMenu(
                                expanded = expanded,
                                onDismissRequest = { expanded = false },
                                containerColor = CardBgDark
                            ) {
                                availableCustomers.forEach { c ->
                                    DropdownMenuItem(
                                        text = { Text(c.name, color = TextMain) },
                                        onClick = { selectedCustomer = c; expanded = false }
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = relationLabel, onValueChange = { relationLabel = it },
                            label = { Text("关系（如：朋友）") },
                            singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = TextMain,
                                unfocusedTextColor = TextMain,
                                focusedBorderColor = NeonRed,
                                unfocusedBorderColor = OutlineGrey
                            )
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val c = selectedCustomer
                        if (c != null && relationLabel.isNotBlank()) relations.add(CustomerRelation(c.id, c.name, relationLabel.trim()))
                        showAddRelationDialog = false
                    },
                    enabled = selectedCustomer != null && relationLabel.isNotBlank()
                ) { Text("添加", color = NeonRed) }
            },
            dismissButton = { TextButton(onClick = { showAddRelationDialog = false }) { Text("取消", color = TextMuted) } }
        )
    }

    fun persist(uri: Uri) {
        try { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
    }

    val mainPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { persist(it); mainPhoto = it.toString() }
    }

    val multiPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { uri ->
            persist(uri)
            val value = uri.toString()
            if (photos.none { it.uri == value }) photos.add(CustomerPhoto(value, ""))
        }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { uri ->
            persist(uri)
            val value = uri.toString()
            if (medias.none { it.uri == value }) medias.add(CustomerMedia("audio", value, ""))
        }
    }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { uri ->
            persist(uri)
            val value = uri.toString()
            if (medias.none { it.uri == value }) medias.add(CustomerMedia("video", value, ""))
        }
    }

    fun save() {
        val trimmedName = name.trim()
        if (trimmedName.isBlank()) { Toast.makeText(context, "请填写姓名", Toast.LENGTH_SHORT).show(); return }
        val newTags = tags.map { it.label.trim() to it.value.trim() }.filter { it.first.isNotBlank() }.toMutableList()
        val savedId = db.save(Customer(id = customer?.id ?: 0L, name = trimmedName, photo = mainPhoto, tags = newTags, note = note))
        if (savedId > 0L) {
            db.savePhotos(savedId, photos)
            db.saveRelations(savedId, relations)
            db.saveMedias(savedId, medias)
            // ✅ 新增：保存评估
            db.saveEvaluations(savedId, evaluations)
            onSaved()
        } else {
            Toast.makeText(context, "保存失败，请重试", Toast.LENGTH_SHORT).show()
        }
    }

    val inputColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = TextMain,
        unfocusedTextColor = TextMain,
        focusedBorderColor = NeonRed,
        unfocusedBorderColor = OutlineGrey,
        cursorColor = NeonRed,
        focusedLabelColor = NeonRed,
        unfocusedLabelColor = TextMuted,
        focusedContainerColor = SpaceGrey,
        unfocusedContainerColor = SpaceGrey
    )

    with(sharedTransitionScope) {
        Scaffold(
            containerColor = SpaceGrey,
            bottomBar = { EditBottomBar(onCancel = onCancel, onSave = { save() }) }
        ) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(DeepBlack, SpaceGrey))),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp + padding.calculateTopPadding(), bottom = 24.dp + padding.calculateBottomPadding()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        PhotoBox(
                            uri = mainPhoto, modifier = Modifier.fillMaxWidth().height(240.dp).clickable { mainPicker.launch(arrayOf("image/*")) }
                                .sharedElement(rememberSharedContentState(key = "photo_${customer?.id ?: 0L}"), animatedVisibilityScope),
                            shape = RoundedCornerShape(26.dp)
                        )
                        TextButton(onClick = { mainPicker.launch(arrayOf("image/*")) }) {
                            Text(if (mainPhoto.isBlank()) "选择主图" else "更换主图", color = NeonRed)
                        }
                    }
                }
                item {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it }, modifier = Modifier.fillMaxWidth(),
                        label = { Text("姓名") }, singleLine = true, shape = RoundedCornerShape(16.dp),
                        colors = inputColors
                    )
                }
                item { SectionTitle("资料") }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        tags.forEach { tag ->
                            key(tag.id) {
                                TagEditRow(
                                    tag = tag,
                                    tags = tags,
                                    onUpdate = { newLabel, newValue ->
                                        val i = tags.indexOfFirst { it.id == tag.id }
                                        if (i >= 0) tags[i] = tags[i].copy(label = newLabel, value = newValue)
                                    },
                                    onDelete = {
                                        val i = tags.indexOfFirst { it.id == tag.id }
                                        if (i >= 0) tags.removeAt(i)
                                    }
                                )
                            }
                        }
                    }
                }
                item {
                    OutlinedButton(
                        onClick = { tags.add(TagEdit(label = "新资料", value = "")) },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain, disabledContentColor = TextMuted),
                        border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)
                    ) { Text("＋ 添加更多资料") }
                }

                // ✅ 新增：评估编辑区（位于资料之后、关系之前）
                item { SectionTitle("评估") }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        evaluations.forEach { eval ->
                            key(eval.id) {
                                EvaluationEditRow(
                                    eval = eval,
                                    onChange = { newName, newLevel ->
                                        val i = evaluations.indexOfFirst { it.id == eval.id }
                                        if (i >= 0) evaluations[i] = evaluations[i].copy(name = newName, level = newLevel)
                                    },
                                    onDelete = {
                                        val i = evaluations.indexOfFirst { it.id == eval.id }
                                        if (i >= 0) evaluations.removeAt(i)
                                    }
                                )
                            }
                        }
                    }
                }
                item {
                    OutlinedButton(
                        onClick = { evaluations.add(CustomerEvaluation(name = "", level = 5)) },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain),
                        border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)
                    ) { Text("＋ 添加评估项目") }
                }

                item { SectionTitle("关系") }
                itemsIndexed(relations, key = { _, rel -> "${rel.relatedId}_${rel.relation}" }) { index, rel ->
                    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = CardBgDark, border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)) {
                        Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${rel.relatedName}  ·  ${rel.relation}", style = MaterialTheme.typography.bodyLarge, color = TextMain, modifier = Modifier.weight(1f))
                            IconButton(onClick = { relations.removeAt(index) }) { Icon(Icons.Default.Delete, contentDescription = "删除", tint = NeonRed) }
                        }
                    }
                }
                item {
                    OutlinedButton(
                        onClick = { showAddRelationDialog = true },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain),
                        border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)
                    ) { Text("＋ 添加关系") }
                }
                item { SectionTitle("事迹") }
                item {
                    OutlinedTextField(
                        value = note, onValueChange = { note = it },
                        modifier = Modifier.fillMaxWidth(), placeholder = { Text("填写资料详情", color = TextMuted) },
                        minLines = 5, shape = RoundedCornerShape(16.dp),
                        colors = inputColors
                    )
                }
                item { SectionTitle("图片") }
                itemsIndexed(photos, key = { _, photo -> photo.uri }) { index, photo ->
                    PhotoEditCard(photo, { photos[index] = photos[index].copy(caption = it) }, { photos.removeAt(index) })
                }
                item {
                    OutlinedButton(
                        onClick = { multiPicker.launch(arrayOf("image/*")) },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain),
                        border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)
                    ) { Text("＋ 添加图片（可多选）") }
                }
                item { SectionTitle("音视频") }
                itemsIndexed(medias, key = { _, media -> media.uri }) { index, media ->
                    MediaEditCard(media, { medias[index] = medias[index].copy(caption = it) }, { medias.removeAt(index) })
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { audioPicker.launch(arrayOf("audio/*")) },
                            modifier = Modifier.weight(1f).height(48.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain),
                            border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)
                        ) { Text("＋ 音频") }
                        OutlinedButton(
                            onClick = { videoPicker.launch(arrayOf("video/*")) },
                            modifier = Modifier.weight(1f).height(48.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain),
                            border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)
                        ) { Text("＋ 视频") }
                    }
                }
            }
        }
    }
}

// ✅ 新增：评估编辑行
@Composable
private fun EvaluationEditRow(
    eval: CustomerEvaluation,
    onChange: (String, Int) -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = CardBgDark,
        border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = eval.name,
                    onValueChange = { onChange(it, eval.level) },
                    modifier = Modifier.weight(1f),
                    label = { Text("评估项目", style = TextStyle(fontSize = 12.sp)) },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeonRed, unfocusedBorderColor = OutlineGrey,
                        focusedTextColor = TextMain, unfocusedTextColor = TextMain,
                        focusedContainerColor = SpaceGrey, unfocusedContainerColor = SpaceGrey,
                        cursorColor = NeonRed
                    )
                )
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "删除", tint = NeonRed)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("等级", style = TextStyle(fontSize = 12.sp), color = TextMuted, modifier = Modifier.width(34.dp))
                LevelSelector(
                    level = eval.level,
                    modifier = Modifier.weight(1f)
                ) { onChange(eval.name, it) }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "${eval.level}",
                    color = NeonRed,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    modifier = Modifier.width(24.dp)
                )
            }
        }
    }
}

// ✅ 新增：只读等级条（1~10 级）
@Composable
private fun LevelBar(level: Int, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        (1..10).forEach { i ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (i <= level) NeonRed else OutlineGrey)
            )
        }
    }
}

// ✅ 新增：可点击等级选择器（1~10 级）
@Composable
private fun LevelSelector(level: Int, modifier: Modifier = Modifier, onLevelChange: (Int) -> Unit) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        (1..10).forEach { i ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(24.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (i <= level) NeonRed else OutlineGrey)
                    .clickable { onLevelChange(i) }
            )
        }
    }
}

@Composable
private fun MediaEditCard(
    media: CustomerMedia,
    onChange: (String) -> Unit,
    onDelete: () -> Unit
) {
    val isAudio = media.type == "audio"
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = CardBgDark,
        border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (isAudio) Icons.Default.PlayArrow else Icons.Default.PlayCircle,
                    contentDescription = null, tint = NeonRed
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isAudio) "音频文件" else "视频文件",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = TextMain,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "删除", tint = NeonRed)
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = media.caption,
                onValueChange = onChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("添加注释说明") },
                minLines = 1,
                maxLines = 4,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextMain,
                    unfocusedTextColor = TextMain,
                    focusedBorderColor = NeonRed,
                    unfocusedBorderColor = OutlineGrey,
                    cursorColor = NeonRed
                )
            )
        }
    }
}

@Composable
private fun TagEditRow(
    tag: TagEdit,
    tags: SnapshotStateList<TagEdit>,
    onUpdate: (String, String) -> Unit,
    onDelete: () -> Unit
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragOffset by remember { mutableStateOf(0f) }
    var rowHeightPx by remember { mutableStateOf(0f) }

    val density = LocalDensity.current
    // 与 Column 的 verticalArrangement = Arrangement.spacedBy(8.dp) 保持一致
    val spacingPx = with(density) { 8.dp.toPx() }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .onSizeChanged { rowHeightPx = it.height.toFloat() }
            .zIndex(if (isDragging) 1f else 0f)
            .graphicsLayer {
                translationY = dragOffset
                if (isDragging) {
                    shadowElevation = 8.dp.toPx()
                    alpha = 0.9f
                }
            }
            .background(CardBgDark, RoundedCornerShape(12.dp))
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .pointerInput(tag.id) { // 只依赖 id，不随列表顺序重启手势
                    detectVerticalDragGestures(
                        onDragStart = {
                            isDragging = true
                            dragOffset = 0f
                        },
                        onDragEnd = {
                            isDragging = false
                            dragOffset = 0f
                        },
                        onDragCancel = {
                            isDragging = false
                            dragOffset = 0f
                        }
                    ) { change, dragAmount ->
                        change.consume() // 防止 LazyColumn 同时滚动
                        dragOffset += dragAmount

                        // ✅ 关键：实时按 id 查最新位置，不用闭包里捕获的旧 index
                        val currentIndex = tags.indexOfFirst { it.id == tag.id }
                        if (currentIndex < 0) return@detectVerticalDragGestures

                        val step = if (rowHeightPx > 0f) rowHeightPx + spacingPx else 70.dp.toPx()
                        val threshold = step / 2f

                        when {
                            dragOffset > threshold && currentIndex < tags.lastIndex -> {
                                val moved = tags.removeAt(currentIndex)
                                tags.add(currentIndex + 1, moved)
                                dragOffset -= step
                            }
                            dragOffset < -threshold && currentIndex > 0 -> {
                                val moved = tags.removeAt(currentIndex)
                                tags.add(currentIndex - 1, moved)
                                dragOffset += step
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Menu, contentDescription = "拖动排序", tint = TextMuted)
        }

        OutlinedTextField(
            value = tag.label,
            onValueChange = { onUpdate(it, tag.value) },
            modifier = Modifier.width(90.dp),
            label = { Text("标签", style = TextStyle(fontSize = 12.sp)) },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = NeonRed, unfocusedBorderColor = OutlineGrey,
                focusedTextColor = TextMain, unfocusedTextColor = TextMain,
                focusedContainerColor = SpaceGrey, unfocusedContainerColor = SpaceGrey
            )
        )
        OutlinedTextField(
            value = tag.value,
            onValueChange = { onUpdate(tag.label, it) },
            modifier = Modifier.weight(1f),
            label = { Text("内容", style = TextStyle(fontSize = 12.sp)) },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = NeonRed, unfocusedBorderColor = OutlineGrey,
                focusedTextColor = TextMain, unfocusedTextColor = TextMain,
                focusedContainerColor = SpaceGrey, unfocusedContainerColor = SpaceGrey
            )
        )
        IconButton(onClick = onDelete) {
            Icon(Icons.Default.Delete, contentDescription = "删除", tint = NeonRed)
        }
    }
}

@Composable
private fun PhotoEditCard(photo: CustomerPhoto, onChange: (String) -> Unit, onDelete: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = CardBgDark,
        border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)
    ) {
        Column(Modifier.padding(10.dp)) {
            PhotoBox(photo.uri, Modifier.fillMaxWidth().height(220.dp), RoundedCornerShape(16.dp), ContentScale.Fit)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = photo.caption, onValueChange = onChange, modifier = Modifier.fillMaxWidth(),
                label = { Text("图片注释") }, minLines = 1, maxLines = 4, shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextMain,
                    unfocusedTextColor = TextMain,
                    focusedBorderColor = NeonRed,
                    unfocusedBorderColor = OutlineGrey,
                    cursorColor = NeonRed
                )
            )
            TextButton(onClick = onDelete, modifier = Modifier.align(Alignment.End)) {
                Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp), tint = NeonRed)
                Spacer(Modifier.width(4.dp)); Text("删除这张图片", color = NeonRed)
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, color = NeonRed, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = CardBgDark,
        border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey),
        shadowElevation = 4.dp
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = TextMain)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun TagReadOnlyRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = TextMuted, modifier = Modifier.width(86.dp))
        Text(value.ifBlank { "—" }, style = MaterialTheme.typography.bodyLarge, color = if (value.isBlank()) TextMuted else TextMain)
    }
}

@Composable
private fun DetailBottomBar(onBack: () -> Unit, onEdit: () -> Unit) {
    Surface(color = CardBgDark, shadowElevation = 12.dp) {
        Row(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onBack,
                modifier = Modifier.weight(1f).height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain),
                border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)
            ) { Text("返回") }
            Button(
                onClick = onEdit,
                modifier = Modifier.weight(1f).height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NeonRed, contentColor = Color.White)
            ) { Text("修改") }
        }
    }
}

@Composable
private fun EditBottomBar(onCancel: () -> Unit, onSave: () -> Unit) {
    Surface(color = CardBgDark, shadowElevation = 12.dp) {
        Row(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.weight(1f).height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain),
                border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)
            ) { Text("取消") }
            Button(
                onClick = onSave,
                modifier = Modifier.weight(1f).height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NeonRed, contentColor = Color.White)
            ) { Text("保存") }
        }
    }
}
