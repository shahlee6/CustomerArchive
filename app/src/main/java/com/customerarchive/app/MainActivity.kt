package com.customerarchive.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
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
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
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

data class Customer(
    val id: Long = 0,
    var name: String = "",
    var photo: String = "",
    var tags: MutableList<Pair<String, String>> = mutableListOf(),
    var note: String = ""
)

data class CustomerPhoto(var uri: String, var caption: String = "")

data class CustomerRelation(
    val relatedId: Long,
    val relatedName: String,
    val relation: String
)

private data class TagEdit(
    val id: Long = System.nanoTime(),
    val label: String, 
    val value: String
)

class DbHelper(context: Context) : SQLiteOpenHelper(context, "customers.db", null, 3) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE customers (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, photo TEXT, tags TEXT, note TEXT)")
        createPhotoTable(db)
        createRelationTable(db)
    }

    private fun createPhotoTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS customer_photos (id INTEGER PRIMARY KEY AUTOINCREMENT, customer_id INTEGER NOT NULL, uri TEXT NOT NULL, caption TEXT)")
    }

    private fun createRelationTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS customer_relations (id INTEGER PRIMARY KEY AUTOINCREMENT, customer_id INTEGER NOT NULL, related_id INTEGER NOT NULL, relation TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createPhotoTable(db)
        if (oldVersion < 3) createRelationTable(db)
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
        readableDatabase.rawQuery(
            "SELECT uri, caption FROM customer_photos WHERE customer_id=? ORDER BY id ASC",
            arrayOf(customerId.toString())
        ).use { c ->
            while (c.moveToNext()) result.add(CustomerPhoto(c.getString(0) ?: "", c.getString(1) ?: ""))
        }
        return result
    }

    fun relations(customerId: Long): MutableList<CustomerRelation> {
        val result = mutableListOf<CustomerRelation>()
        val sql = """
            SELECT r.related_id, c.name, r.relation
            FROM customer_relations r
            JOIN customers c ON r.related_id = c.id
            WHERE r.customer_id = ?
        """.trimIndent()
        readableDatabase.rawQuery(sql, arrayOf(customerId.toString())).use { c ->
            while (c.moveToNext()) {
                result.add(CustomerRelation(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: ""))
            }
        }
        return result
    }

    fun save(item: Customer): Long {
        val arr = JSONArray()
        item.tags.forEach { (label, value) ->
            arr.put(JSONObject().put("label", label).put("value", value))
        }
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
        } finally {
            db.endTransaction()
        }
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
        } finally {
            db.endTransaction()
        }
    }

    fun delete(id: Long) {
        writableDatabase.delete("customer_photos", "customer_id=?", arrayOf(id.toString()))
        writableDatabase.delete("customer_relations", "customer_id=? OR related_id=?", arrayOf(id.toString(), id.toString()))
        writableDatabase.delete("customers", "id=?", arrayOf(id.toString()))
    }
}

private sealed class Screen {
    object List : Screen()
    data class Detail(val customerId: Long?, val editing: Boolean) : Screen()
}

private val WarmBg = Color(0xFFF3F0EA)
private val WarmBgTop = Color(0xFFF8F5EF)
private val CardBg = Color(0xFFFAF8F3)
private val PhotoBg = Color(0xFFE8E3DA)
private val Ink = Color(0xFF2E2A25)
private val Muted = Color(0xFF7C746A)
private val Outline = Color(0xFFD8D2C8)

private val AppColors = lightColorScheme(
    primary = Color(0xFF746B60),
    onPrimary = Color.White,
    secondary = Color(0xFF8A8174),
    background = WarmBg,
    surface = CardBg,
    surfaceVariant = PhotoBg,
    onSurface = Ink,
    onSurfaceVariant = Muted,
    outline = Outline
)

private val AppTypography = Typography(
    headlineMedium = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp),
    bodyMedium = TextStyle(fontSize = 14.sp)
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
    var year = 0
    var month = 1
    var day = 1
    try {
        when {
            nums.size == 1 && nums[0].length == 4 -> year = nums[0].toInt()
            nums.size == 1 && nums[0].length == 8 -> {
                year = nums[0].substring(0, 4).toInt()
                month = nums[0].substring(4, 6).toInt()
                day = nums[0].substring(6, 8).toInt()
            }
            nums.size >= 3 -> {
                year = nums[0].toInt()
                month = nums[1].toInt()
                day = nums[2].toInt()
            }
            else -> return null
        }
    } catch (_: Exception) { return null }

    if (year > 2100 || year < 1900 || month !in 1..12 || day !in 1..31) return null
    val today = Calendar.getInstance()
    val currentYear = today.get(Calendar.YEAR)
    val currentMonth = today.get(Calendar.MONTH) + 1
    val currentDay = today.get(Calendar.DAY_OF_MONTH)

    if (year > currentYear) return null
    var age = currentYear - year
    if (currentMonth < month || (currentMonth == month && currentDay < day)) {
        age--
    }
    return if (age >= 0) "$age 岁" else null
}

// ✅ MainActivity 改为继承 FragmentActivity 以支持 BiometricPrompt
class MainActivity : FragmentActivity() {
    private lateinit var db: DbHelper

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        db = DbHelper(this)
        setContent {
            CustomerArchiveTheme {
                CustomerArchiveApp(db)
            }
        }
    }
}

// 封装指纹验证的工具函数
fun showBiometricPrompt(
    activity: FragmentActivity,
    title: String,
    subtitle: String,
    onSuccess: () -> Unit
) {
    val executor = ContextCompat.getMainExecutor(activity)
    val biometricPrompt = BiometricPrompt(activity, executor,
        object : BiometricPrompt.AuthenticationCallback() {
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
        .setTitle(title)
        .setSubtitle(subtitle)
        .setNegativeButtonText("取消")
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
        .build()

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

    BackHandler(enabled = screenStack.size > 1) {
        screenStack.removeAt(screenStack.lastIndex)
    }

    // ✅ 统一的验证跳转逻辑
    val requestAuthAndOpen = remember(activity) {
        { id: Long ->
            if (activity != null) {
                val canAuth = BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                if (canAuth == BiometricManager.BIOMETRIC_SUCCESS) {
                    showBiometricPrompt(
                        activity = activity,
                        title = "访问受限",
                        subtitle = "请验证身份以查看该客户档案"
                    ) {
                        screenStack.add(Screen.Detail(id, false))
                    }
                } else {
                    // 如果手机不支持指纹/面容或未录入，直接放行（防锁死）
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
            title = { Text("删除客户") },
            text = { Text("确定删除“${item.name}”及其关联的图片资料吗？此操作无法撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    db.delete(item.id)
                    pendingDelete = null
                    refresh()
                    toast("已删除 ${item.name}")
                }) { Text("删除") }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } }
        )
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        SharedTransitionLayout {
            AnimatedContent(
                targetState = currentScreen,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    val targetDetail = targetState as? Screen.Detail
                    if (targetDetail != null && targetDetail.customerId == null) {
                        (fadeIn(tween(300)) + scaleIn(
                            initialScale = 0.2f,
                            animationSpec = tween(400, easing = FastOutSlowInEasing),
                            transformOrigin = TransformOrigin(1f, 1f)
                        )) togetherWith fadeOut(tween(250))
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
                            customers = filtered,
                            query = query,
                            onQueryChange = { query = it },
                            onAdd = { screenStack.add(Screen.Detail(null, true)) },
                            onOpen = { requestAuthAndOpen(it.id) }, // ✅ 点击卡片验证
                            onLongDelete = { pendingDelete = it }
                        )
                    }

                    is Screen.Detail -> {
                        val customer = current.customerId?.let { id -> customers.find { it.id == id } }
                        DetailScreen(
                            sharedTransitionScope = this@SharedTransitionLayout,
                            animatedVisibilityScope = this@AnimatedContent,
                            db = db,
                            customer = customer,
                            allCustomers = customers,
                            editing = current.editing,
                            onBack = {
                                if (screenStack.size > 1) screenStack.removeAt(screenStack.lastIndex)
                                else { screenStack.clear(); screenStack.add(Screen.List) }
                            },
                            onEdit = { customer?.let { screenStack.add(Screen.Detail(it.id, true)) } },
                            onCancel = {
                                if (screenStack.size > 1) screenStack.removeAt(screenStack.lastIndex)
                            },
                            onSaved = {
                                refresh()
                                screenStack.clear()
                                screenStack.add(Screen.List)
                                toast("已保存")
                            },
                            onOpenRelation = { id -> requestAuthAndOpen(id) } // ✅ 点击亲属同样验证
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun CustomerListScreen(
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    customers: List<Customer>,
    query: String,
    onQueryChange: (String) -> Unit,
    onAdd: () -> Unit,
    onOpen: (Customer) -> Unit,
    onLongDelete: (Customer) -> Unit
) {
    with(sharedTransitionScope) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(WarmBgTop, WarmBg)))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
            ) {
                Text(
                    text = "客户档案",
                    style = MaterialTheme.typography.headlineMedium,
                    color = Ink,
                    modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 10.dp)
                )

                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    placeholder = { Text("搜索客户") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(20.dp)
                )

                if (customers.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(64.dp), tint = Color(0xFFB4AAA0))
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = if (query.isBlank()) "还没有客户，点右下角添加" else "没有匹配的客户",
                                color = Muted,
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 110.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(customers, key = { it.id }) { item ->
                            CustomerCard(
                                sharedTransitionScope = sharedTransitionScope,
                                animatedVisibilityScope = animatedVisibilityScope,
                                item = item,
                                onOpen = onOpen,
                                onLongDelete = onLongDelete
                            )
                        }
                    }
                }
            }

            FloatingActionButton(
                onClick = onAdd,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .navigationBarsPadding()
                    .padding(22.dp)
                    .size(64.dp),
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White,
                elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 8.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = "新增", modifier = Modifier.size(34.dp))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalSharedTransitionApi::class)
@Composable
private fun CustomerCard(
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    item: Customer,
    onOpen: (Customer) -> Unit,
    onLongDelete: (Customer) -> Unit
) {
    with(sharedTransitionScope) {
        Surface(
            modifier = Modifier
                .height(212.dp)
                .combinedClickable(
                    onClick = { onOpen(item) },
                    onLongClick = { onLongDelete(item) }
                ),
            shape = RoundedCornerShape(24.dp),
            color = CardBg,
            shadowElevation = 8.dp
        ) {
            Column(Modifier.padding(8.dp)) {
                PhotoBox(
                    uri = item.photo,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(142.dp)
                        .sharedElement(
                            state = rememberSharedContentState(key = "photo_${item.id}"),
                            animatedVisibilityScope = animatedVisibilityScope
                        ),
                    shape = RoundedCornerShape(18.dp)
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 6.dp)
                        .sharedElement(
                            state = rememberSharedContentState(key = "name_${item.id}"),
                            animatedVisibilityScope = animatedVisibilityScope
                        )
                )
            }
        }
    }
}

@Composable
private fun PhotoBox(
    uri: String,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(18.dp),
    contentScale: ContentScale = ContentScale.Crop
) {
    val context = LocalContext.current
    Box(
        modifier = modifier
            .clip(shape)
            .background(PhotoBg),
        contentAlignment = Alignment.Center
    ) {
        if (uri.isNotBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(Uri.parse(uri))
                    .memoryCacheKey(uri)
                    .crossfade(true)
                    .build(),
                contentDescription = null,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(Icons.Default.Person, contentDescription = null, tint = Color(0xFFB0A69B), modifier = Modifier.size(54.dp))
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun DetailScreen(
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    db: DbHelper,
    customer: Customer?,
    allCustomers: List<Customer>,
    editing: Boolean,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onCancel: () -> Unit,
    onSaved: () -> Unit,
    onOpenRelation: (Long) -> Unit
) {
    if (editing) {
        EditCustomerScreen(
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope,
            db = db,
            customer = customer,
            allCustomers = allCustomers,
            onCancel = onCancel,
            onSaved = onSaved
        )
    } else {
        ReadOnlyDetailScreen(
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope,
            db = db,
            customer = customer,
            onBack = onBack,
            onEdit = onEdit,
            onOpenRelation = onOpenRelation
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ReadOnlyDetailScreen(
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    db: DbHelper,
    customer: Customer?,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onOpenRelation: (Long) -> Unit
) {
    if (customer == null) return

    val photos = remember(customer.id) { db.photos(customer.id) }
    val relations = remember(customer.id) { db.relations(customer.id) }
    val density = LocalDensity.current
    val swipeThreshold = with(density) { 110.dp.toPx() }

    val birthDate = customer.tags.find { 
        it.first.contains("出生") || it.first == "生日" 
    }?.second.orEmpty()
    val ageText = calculateAge(birthDate)

    with(sharedTransitionScope) {
        Scaffold(
            containerColor = WarmBg,
            modifier = Modifier.pointerInput(customer.id, swipeThreshold) {
                var total = 0f
                detectHorizontalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = {
                        if (total > swipeThreshold) onBack()
                        total = 0f
                    },
                    onDragCancel = { total = 0f },
                    onHorizontalDrag = { change, dragAmount ->
                        if (dragAmount > 0) total += dragAmount
                        change.consume()
                    }
                )
            },
            bottomBar = { DetailBottomBar(onBack = onBack, onEdit = onEdit) }
        ) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 16.dp + padding.calculateTopPadding(),
                    bottom = 24.dp + padding.calculateBottomPadding()
                ),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                item {
                    PhotoBox(
                        uri = customer.photo,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp)
                            .sharedElement(
                                state = rememberSharedContentState(key = "photo_${customer.id}"),
                                animatedVisibilityScope = animatedVisibilityScope
                            ),
                        shape = RoundedCornerShape(26.dp)
                    )
                }

                item {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = customer.name,
                            style = MaterialTheme.typography.headlineMedium,
                            color = Ink,
                            modifier = Modifier.sharedElement(
                                state = rememberSharedContentState(key = "name_${customer.id}"),
                                animatedVisibilityScope = animatedVisibilityScope
                            )
                        )
                        if (ageText != null) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = ageText,
                                style = MaterialTheme.typography.bodyLarge,
                                color = Muted,
                                modifier = Modifier.padding(bottom = 4.dp)
                            )
                        }
                    }
                }

                item {
                    val tags = customer.tags
                    SectionCard("资料标签") {
                        if (tags.isEmpty()) {
                            Text("暂无资料标签", color = Muted)
                        } else {
                            tags.forEach { (label, value) -> TagReadOnlyRow(label, value) }
                        }
                    }
                }

                item {
                    SectionCard("亲属关系") {
                        if (relations.isEmpty()) {
                            Text("暂无亲属关系", color = Muted)
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                relations.forEach { rel ->
                                    AssistChip(
                                        onClick = { onOpenRelation(rel.relatedId) },
                                        label = { Text("${rel.relatedName} · ${rel.relation}") }
                                    )
                                }
                            }
                        }
                    }
                }

                item {
                    SectionCard("人物详情") {
                        Text(text = customer.note.ifBlank { "暂无内容" }, style = MaterialTheme.typography.bodyLarge, color = Ink)
                    }
                }

                item {
                    SectionCard("图片资料") {
                        if (photos.isEmpty()) {
                            Text("暂无图片", color = Muted)
                        } else {
                            photos.forEach { photo ->
                                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                    PhotoBox(
                                        uri = photo.uri,
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 360.dp),
                                        shape = RoundedCornerShape(18.dp),
                                        contentScale = ContentScale.Fit
                                    )
                                    if (photo.caption.isNotBlank()) {
                                        Text(
                                            text = photo.caption,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Ink,
                                            modifier = Modifier.padding(top = 8.dp)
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

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun EditCustomerScreen(
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    db: DbHelper,
    customer: Customer?,
    allCustomers: List<Customer>,
    onCancel: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current

    var name by remember(customer?.id) { mutableStateOf(customer?.name.orEmpty()) }
    var note by remember(customer?.id) { mutableStateOf(customer?.note.orEmpty()) }
    var mainPhoto by remember(customer?.id) { mutableStateOf(customer?.photo.orEmpty()) }

    val tags = remember(customer?.id) {
        mutableStateListOf<TagEdit>().apply {
            val existing = customer?.tags.orEmpty()
            if (existing.isNotEmpty()) {
                existing.forEach { add(TagEdit(label = it.first, value = it.second)) }
            } else {
                add(TagEdit(label = "性别", value = ""))
                add(TagEdit(label = "籍贯", value = ""))
                add(TagEdit(label = "出生日期", value = ""))
            }
        }
    }

    val photos = remember(customer?.id) {
        mutableStateListOf<CustomerPhoto>().apply {
            customer?.takeIf { it.id != 0L }?.let { addAll(db.photos(it.id)) }
        }
    }

    val relations = remember(customer?.id) {
        mutableStateListOf<CustomerRelation>().apply {
            customer?.takeIf { it.id != 0L }?.let { addAll(db.relations(it.id)) }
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
            title = { Text("添加亲属关系") },
            text = {
                Column {
                    if (availableCustomers.isEmpty()) {
                        Text("没有其他客户可供关联", color = Muted)
                    } else {
                        Box {
                            OutlinedButton(
                                onClick = { expanded = true },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(selectedCustomer?.name ?: "选择关联客户")
                            }
                            DropdownMenu(
                                expanded = expanded,
                                onDismissRequest = { expanded = false }
                            ) {
                                availableCustomers.forEach { c ->
                                    DropdownMenuItem(
                                        text = { Text(c.name) },
                                        onClick = {
                                            selectedCustomer = c
                                            expanded = false
                                        }
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = relationLabel,
                            onValueChange = { relationLabel = it },
                            label = { Text("关系（如：朋友、父子）") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val c = selectedCustomer
                        if (c != null && relationLabel.isNotBlank()) {
                            relations.add(CustomerRelation(c.id, c.name, relationLabel.trim()))
                        }
                        showAddRelationDialog = false
                    },
                    enabled = selectedCustomer != null && relationLabel.isNotBlank()
                ) { Text("添加") }
            },
            dismissButton = {
                TextButton(onClick = { showAddRelationDialog = false }) { Text("取消") }
            }
        )
    }

    fun persist(uri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {}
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

    fun save() {
        val trimmedName = name.trim()
        if (trimmedName.isBlank()) {
            Toast.makeText(context, "请填写姓名", Toast.LENGTH_SHORT).show()
            return
        }
        val newTags = tags.map { it.label.trim() to it.value.trim() }.filter { it.first.isNotBlank() }.toMutableList()

        val savedId = db.save(Customer(id = customer?.id ?: 0L, name = trimmedName, photo = mainPhoto, tags = newTags, note = note))
        if (savedId > 0L) {
            db.savePhotos(savedId, photos)
            db.saveRelations(savedId, relations)
            onSaved()
        } else {
            Toast.makeText(context, "保存失败，请重试", Toast.LENGTH_SHORT).show()
        }
    }

    with(sharedTransitionScope) {
        Scaffold(
            containerColor = WarmBg,
            bottomBar = { EditBottomBar(onCancel = onCancel, onSave = { save() }) }
        ) { padding ->
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = 16.dp + padding.calculateTopPadding(),
                    bottom = 24.dp + padding.calculateBottomPadding()
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        PhotoBox(
                            uri = mainPhoto,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(240.dp)
                                .clickable { mainPicker.launch(arrayOf("image/*")) }
                                .sharedElement(
                                    state = rememberSharedContentState(key = "photo_${customer?.id ?: 0L}"),
                                    animatedVisibilityScope = animatedVisibilityScope
                                ),
                            shape = RoundedCornerShape(26.dp)
                        )
                        TextButton(onClick = { mainPicker.launch(arrayOf("image/*")) }) {
                            Text(if (mainPhoto.isBlank()) "选择主图" else "更换主图")
                        }
                    }
                }

                item {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("姓名") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp)
                    )
                }

                item {
                    SectionTitle("资料标签")
                }

                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        tags.forEachIndexed { index, tag ->
                            key(tag.id) {
                                TagEditRow(
                                    tag = tag,
                                    index = index,
                                    tags = tags,
                                    onUpdate = { newLabel, newValue ->
                                        tags[index] = tags[index].copy(label = newLabel, value = newValue)
                                    },
                                    onDelete = {
                                        tags.removeAt(index)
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
                        shape = RoundedCornerShape(16.dp)
                    ) { Text("＋ 添加更多资料") }
                }

                item {
                    SectionTitle("亲属关系")
                }

                itemsIndexed(relations, key = { _, rel -> "${rel.relatedId}_${rel.relation}" }) { index, rel ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = CardBg,
                        shadowElevation = 1.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${rel.relatedName}  ·  ${rel.relation}",
                                style = MaterialTheme.typography.bodyLarge,
                                color = Ink,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { relations.removeAt(index) }) {
                                Icon(Icons.Default.Delete, contentDescription = "删除", tint = Muted)
                            }
                        }
                    }
                }

                item {
                    OutlinedButton(
                        onClick = { showAddRelationDialog = true },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) { Text("＋ 添加亲属关系") }
                }

                item {
                    SectionTitle("人物详情")
                }

                item {
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("填写人物详情") },
                        minLines = 5,
                        shape = RoundedCornerShape(16.dp)
                    )
                }

                item {
                    SectionTitle("图片资料")
                }

                itemsIndexed(photos, key = { _, photo -> photo.uri }) { index, photo ->
                    PhotoEditCard(
                        photo = photo,
                        onChange = { photos[index] = photos[index].copy(caption = it) },
                        onDelete = { photos.removeAt(index) }
                    )
                }

                item {
                    OutlinedButton(
                        onClick = { multiPicker.launch(arrayOf("image/*")) },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) { Text("＋ 添加图片（可多选）") }
                }
            }
        }
    }
}

@Composable
private fun TagEditRow(
    tag: TagEdit,
    index: Int,
    tags: SnapshotStateList<TagEdit>,
    onUpdate: (String, String) -> Unit,
    onDelete: () -> Unit
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragOffset by remember { mutableStateOf(0f) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (isDragging) 1f else 0f)
            .graphicsLayer {
                translationY = dragOffset
                if (isDragging) {
                    shadowElevation = 8.dp.toPx()
                    alpha = 0.9f
                }
            }
            .background(CardBg, RoundedCornerShape(12.dp))
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .pointerInput(tags) {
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
                    ) { _, dragAmount ->
                        dragOffset += dragAmount
                        val threshold = 50.dp.toPx()
                        if (dragOffset > threshold && index < tags.size - 1) {
                            val temp = tags[index]
                            tags[index] = tags[index + 1]
                            tags[index + 1] = temp
                            dragOffset -= threshold
                        } else if (dragOffset < -threshold && index > 0) {
                            val temp = tags[index]
                            tags[index] = tags[index - 1]
                            tags[index - 1] = temp
                            dragOffset += threshold
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.Menu, contentDescription = "拖动排序", tint = Muted)
        }

        OutlinedTextField(
            value = tag.label,
            onValueChange = { onUpdate(it, tag.value) },
            modifier = Modifier.width(90.dp),
            label = { Text("标签", style = TextStyle(fontSize = 12.sp)) },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Outline, unfocusedBorderColor = Outline)
        )
        OutlinedTextField(
            value = tag.value,
            onValueChange = { onUpdate(tag.label, it) },
            modifier = Modifier.weight(1f),
            label = { Text("内容", style = TextStyle(fontSize = 12.sp)) },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = Outline, unfocusedBorderColor = Outline)
        )
        
        IconButton(onClick = onDelete) {
            Icon(Icons.Default.Delete, contentDescription = "删除", tint = Color(0xFFCC7C7C))
        }
    }
}

@Composable
private fun PhotoEditCard(
    photo: CustomerPhoto,
    onChange: (String) -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = CardBg,
        shadowElevation = 2.dp
    ) {
        Column(Modifier.padding(10.dp)) {
            PhotoBox(
                uri = photo.uri,
                modifier = Modifier.fillMaxWidth().height(220.dp),
                shape = RoundedCornerShape(16.dp),
                contentScale = ContentScale.Fit
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = photo.caption,
                onValueChange = onChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("图片说明") },
                minLines = 1,
                maxLines = 4,
                shape = RoundedCornerShape(14.dp)
            )
            TextButton(onClick = onDelete, modifier = Modifier.align(Alignment.End)) {
                Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("删除这张图片")
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = Ink,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
    )
}

@Composable
private fun SectionCard(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = CardBg,
        shadowElevation = 2.dp
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Ink)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun TagReadOnlyRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = Ink,
            modifier = Modifier.width(86.dp)
        )
        Text(
            text = value.ifBlank { "—" },
            style = MaterialTheme.typography.bodyLarge,
            color = if (value.isBlank()) Muted else Ink
        )
    }
}

@Composable
private fun DetailBottomBar(onBack: () -> Unit, onEdit: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 12.dp) {
        Row(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(16.dp)) { Text("返回") }
            Button(onClick = onEdit, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(16.dp)) { Text("修改") }
        }
    }
}

@Composable
private fun EditBottomBar(onCancel: () -> Unit, onSave: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 12.dp) {
        Row(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(16.dp)) { Text("取消") }
            Button(onClick = onSave, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(16.dp)) { Text("保存") }
        }
    }
}
