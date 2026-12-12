package com.customerarchive.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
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
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import org.json.JSONArray
import org.json.JSONObject

data class Customer(
    val id: Long = 0,
    var name: String = "",
    var photo: String = "",
    var tags: MutableList<Pair<String, String>> = mutableListOf(),
    var note: String = ""
)

data class CustomerPhoto(var uri: String, var caption: String = "")

private data class TagEdit(val label: String, val value: String)

class DbHelper(context: Context) : SQLiteOpenHelper(context, "customers.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE customers (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, photo TEXT, tags TEXT, note TEXT)")
        createPhotoTable(db)
    }

    private fun createPhotoTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS customer_photos (id INTEGER PRIMARY KEY AUTOINCREMENT, customer_id INTEGER NOT NULL, uri TEXT NOT NULL, caption TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createPhotoTable(db)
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

    fun delete(id: Long) {
        writableDatabase.delete("customer_photos", "customer_id=?", arrayOf(id.toString()))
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

class MainActivity : ComponentActivity() {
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

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun CustomerArchiveApp(db: DbHelper) {
    val context = LocalContext.current
    var customers by remember { mutableStateOf(db.all()) }
    var query by remember { mutableStateOf("") }
    var screen by remember { mutableStateOf<Screen>(Screen.List) }
    var pendingDelete by remember { mutableStateOf<Customer?>(null) }

    fun refresh() { customers = db.all() }
    fun toast(message: String) { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }

    BackHandler(enabled = screen != Screen.List) {
        screen = Screen.List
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
        // 开启共享元素过渡
        SharedTransitionLayout {
            AnimatedContent(
                targetState = screen,
                modifier = Modifier.fillMaxSize(),
                // 页面切换改为纯淡入淡出，位置和缩放交由 SharedElement 处理
                transitionSpec = {
                    fadeIn(tween(350)) togetherWith fadeOut(tween(350))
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
                            onAdd = { screen = Screen.Detail(null, true) },
                            onOpen = { screen = Screen.Detail(it.id, false) },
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
                            editing = current.editing,
                            onBack = { screen = Screen.List },
                            onEdit = { customer?.let { screen = Screen.Detail(it.id, true) } },
                            onCancel = {
                                if (customer != null) screen = Screen.Detail(customer.id, false)
                                else screen = Screen.List
                            },
                            onSaved = {
                                refresh()
                                screen = Screen.List
                                toast("已保存")
                            }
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
                        // 共享图片元素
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
                        // 共享文字元素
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
                    .memoryCacheKey(uri) // 防止变形过程中图片闪烁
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
    editing: Boolean,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onCancel: () -> Unit,
    onSaved: () -> Unit
) {
    if (editing) {
        EditCustomerScreen(
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope,
            db = db,
            customer = customer,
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
            onEdit = onEdit
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun ReadOnlyDetailScreen(
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    db: DbHelper,
    customer: Customer?,
    onBack: () -> Unit,
    onEdit: () -> Unit
) {
    if (customer == null) return

    val photos = remember(customer.id) { db.photos(customer.id) }
    val density = LocalDensity.current
    val swipeThreshold = with(density) { 110.dp.toPx() }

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
                            // 接收共享图片
                            .sharedElement(
                                state = rememberSharedContentState(key = "photo_${customer.id}"),
                                animatedVisibilityScope = animatedVisibilityScope
                            ),
                        shape = RoundedCornerShape(26.dp)
                    )
                }

                item {
                    Text(
                        text = customer.name,
                        style = MaterialTheme.typography.headlineMedium,
                        color = Ink,
                        modifier = Modifier
                            // 接收共享文字
                            .sharedElement(
                                state = rememberSharedContentState(key = "name_${customer.id}"),
                                animatedVisibilityScope = animatedVisibilityScope
                            )
                    )
                }

                item {
                    val tags = if (customer.tags.isEmpty()) listOf("资料1" to "", "资料2" to "", "资料3" to "") else customer.tags
                    SectionCard("资料标签") {
                        tags.forEach { (label, value) -> TagReadOnlyRow(label, value) }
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
            if (existing.isNotEmpty()) existing.forEach { add(TagEdit(it.first, it.second)) }
            else { add(TagEdit("资料1", "")); add(TagEdit("资料2", "")); add(TagEdit("资料3", "")) }
        }
    }

    val photos = remember(customer?.id) {
        mutableStateListOf<CustomerPhoto>().apply {
            customer?.takeIf { it.id != 0L }?.let { addAll(db.photos(it.id)) }
        }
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
                                // 与详情页共享照片元素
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

                item { SectionTitle("资料标签") }

                itemsIndexed(tags) { index, tag ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = tag.label,
                            onValueChange = { tags[index] = tag.copy(label = it) },
                            modifier = Modifier.width(104.dp),
                            label = { Text("标签") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp)
                        )
                        OutlinedTextField(
                            value = tag.value,
                            onValueChange = { tags[index] = tag.copy(value = it) },
                            modifier = Modifier.weight(1f),
                            label = { Text("内容") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp)
                        )
                    }
                }

                item {
                    OutlinedButton(
                        onClick = { tags.add(TagEdit("新资料", "")) },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) { Text("＋ 添加更多资料") }
                }

                item { SectionTitle("人物详情") }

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

                item { SectionTitle("图片资料") }

                itemsIndexed(photos) { index, photo ->
                    PhotoEditCard(
                        photo = photo,
                        onChange = { photos[index] = photo.copy(caption = it) },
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
