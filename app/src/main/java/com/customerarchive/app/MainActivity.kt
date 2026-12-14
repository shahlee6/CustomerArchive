package com.customerarchive.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Paint
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.FragmentActivity
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

// ==================== 数据模型 ====================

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

data class CustomerEvaluation(
    val id: Long = System.nanoTime(),
    var name: String = "",
    var level: Int = 5
)

data class CustomerEvent(
    val id: Long = System.nanoTime(),
    var time: Long = System.currentTimeMillis(),
    var title: String = "",
    var detail: String = ""
)

private data class TagEdit(val id: Long = System.nanoTime(), val label: String, val value: String)

// ==================== 数据库（版本 6，新增时间线表） ====================

class DbHelper(context: Context) : SQLiteOpenHelper(context.applicationContext, "customers.db", null, 6) {
    private val appContext: Context = context.applicationContext

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE customers (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, photo TEXT, tags TEXT, note TEXT)")
        createPhotoTable(db)
        createRelationTable(db)
        createMediaTable(db)
        createEvaluationTable(db)
        createEventTable(db)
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
    private fun createEventTable(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS customer_events (id INTEGER PRIMARY KEY AUTOINCREMENT, customer_id INTEGER NOT NULL, time INTEGER NOT NULL, title TEXT, detail TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createPhotoTable(db)
        if (oldVersion < 3) createRelationTable(db)
        if (oldVersion < 4) createMediaTable(db)
        if (oldVersion < 5) createEvaluationTable(db)
        if (oldVersion < 6) createEventTable(db)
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

    fun evaluations(customerId: Long): MutableList<CustomerEvaluation> {
        val result = mutableListOf<CustomerEvaluation>()
        readableDatabase.rawQuery("SELECT name, level FROM customer_evaluations WHERE customer_id=? ORDER BY id ASC", arrayOf(customerId.toString())).use { c ->
            while (c.moveToNext()) {
                result.add(CustomerEvaluation(name = c.getString(0) ?: "", level = c.getInt(1).coerceIn(1, 10)))
            }
        }
        return result
    }

    fun events(customerId: Long): MutableList<CustomerEvent> {
        val result = mutableListOf<CustomerEvent>()
        readableDatabase.rawQuery("SELECT time, title, detail FROM customer_events WHERE customer_id=? ORDER BY time ASC", arrayOf(customerId.toString())).use { c ->
            while (c.moveToNext()) {
                result.add(CustomerEvent(time = c.getLong(0), title = c.getString(1) ?: "", detail = c.getString(2) ?: ""))
            }
        }
        return result
    }

    private fun saveInternal(db: SQLiteDatabase, item: Customer): Long {
        val arr = JSONArray()
        item.tags.forEach { (label, value) -> arr.put(JSONObject().put("label", label).put("value", value)) }
        val values = ContentValues().apply {
            put("name", item.name)
            put("photo", item.photo)
            put("tags", arr.toString())
            put("note", item.note)
        }
        return if (item.id == 0L) db.insert("customers", null, values)
        else {
            db.update("customers", values, "id=?", arrayOf(item.id.toString()))
            item.id
        }
    }

    private fun savePhotosInternal(db: SQLiteDatabase, customerId: Long, photos: List<CustomerPhoto>) {
        db.delete("customer_photos", "customer_id=?", arrayOf(customerId.toString()))
        photos.forEach { photo ->
            val values = ContentValues().apply {
                put("customer_id", customerId)
                put("uri", photo.uri)
                put("caption", photo.caption)
            }
            db.insert("customer_photos", null, values)
        }
    }

    private fun saveRelationsInternal(db: SQLiteDatabase, customerId: Long, relations: List<CustomerRelation>) {
        db.delete("customer_relations", "customer_id=?", arrayOf(customerId.toString()))
        relations.forEach { rel ->
            val values = ContentValues().apply {
                put("customer_id", customerId)
                put("related_id", rel.relatedId)
                put("relation", rel.relation)
            }
            db.insert("customer_relations", null, values)
        }
    }

    private fun saveMediasInternal(db: SQLiteDatabase, customerId: Long, medias: List<CustomerMedia>) {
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
    }

    private fun saveEvaluationsInternal(db: SQLiteDatabase, customerId: Long, evals: List<CustomerEvaluation>) {
        db.delete("customer_evaluations", "customer_id=?", arrayOf(customerId.toString()))
        evals.forEach { eval ->
            val values = ContentValues().apply {
                put("customer_id", customerId)
                put("name", eval.name)
                put("level", eval.level.coerceIn(1, 10))
            }
            db.insert("customer_evaluations", null, values)
        }
    }

    private fun saveEventsInternal(db: SQLiteDatabase, customerId: Long, events: List<CustomerEvent>) {
        db.delete("customer_events", "customer_id=?", arrayOf(customerId.toString()))
        events.forEach { e ->
            val values = ContentValues().apply {
                put("customer_id", customerId)
                put("time", e.time)
                put("title", e.title)
                put("detail", e.detail)
            }
            db.insert("customer_events", null, values)
        }
    }

    fun save(item: Customer): Long = saveInternal(writableDatabase, item)

    fun savePhotos(customerId: Long, photos: List<CustomerPhoto>) {
        val db = writableDatabase
        db.beginTransaction()
        try { savePhotosInternal(db, customerId, photos); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }
    fun saveRelations(customerId: Long, relations: List<CustomerRelation>) {
        val db = writableDatabase
        db.beginTransaction()
        try { saveRelationsInternal(db, customerId, relations); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }
    fun saveMedias(customerId: Long, medias: List<CustomerMedia>) {
        val db = writableDatabase
        db.beginTransaction()
        try { saveMediasInternal(db, customerId, medias); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }
    fun saveEvaluations(customerId: Long, evals: List<CustomerEvaluation>) {
        val db = writableDatabase
        db.beginTransaction()
        try { saveEvaluationsInternal(db, customerId, evals); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }
    fun saveEvents(customerId: Long, events: List<CustomerEvent>) {
        val db = writableDatabase
        db.beginTransaction()
        try { saveEventsInternal(db, customerId, events); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }

    fun saveBundle(
        item: Customer,
        photos: List<CustomerPhoto>,
        relations: List<CustomerRelation>,
        medias: List<CustomerMedia>,
        evaluations: List<CustomerEvaluation>,
        events: List<CustomerEvent> = emptyList()
    ): Long {
        val db = writableDatabase
        db.beginTransaction()
        return try {
            val id = saveInternal(db, item)
            if (id > 0L) {
                savePhotosInternal(db, id, photos)
                saveRelationsInternal(db, id, relations)
                saveMediasInternal(db, id, medias)
                saveEvaluationsInternal(db, id, evaluations)
                saveEventsInternal(db, id, events)
                db.setTransactionSuccessful()
            }
            id
        } finally {
            db.endTransaction()
        }
    }

    fun delete(id: Long) {
        val uris = mutableListOf<String>()
        try {
            readableDatabase.rawQuery("SELECT photo FROM customers WHERE id=?", arrayOf(id.toString())).use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { if (it.isNotBlank()) uris.add(it) }
            }
        } catch (_: Exception) {}
        photos(id).forEach { if (it.uri.isNotBlank()) uris.add(it.uri) }
        medias(id).forEach { if (it.uri.isNotBlank()) uris.add(it.uri) }

        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("customer_photos", "customer_id=?", arrayOf(id.toString()))
            db.delete("customer_media", "customer_id=?", arrayOf(id.toString()))
            db.delete("customer_evaluations", "customer_id=?", arrayOf(id.toString()))
            db.delete("customer_events", "customer_id=?", arrayOf(id.toString()))
            db.delete("customer_relations", "customer_id=? OR related_id=?", arrayOf(id.toString(), id.toString()))
            db.delete("customers", "id=?", arrayOf(id.toString()))
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }

        releaseUris(uris)
    }

    private fun releaseUris(uris: List<String>) {
        uris.forEach { u ->
            try {
                appContext.contentResolver.releasePersistableUriPermission(Uri.parse(u), Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {}
        }
    }
}

// ==================== Screen 路由 ====================

private sealed class Screen {
    object List : Screen()
    data class Detail(val customerId: Long?, val editing: Boolean) : Screen()
    data class RelationGraph(val centerId: Long) : Screen()
}

// ==================== 主题 & 颜色 ====================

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
    primary = NeonRed, onPrimary = Color.White, secondary = NeonRedDark,
    background = DeepBlack, surface = CardBgDark, surfaceVariant = PhotoBgDark,
    onSurface = TextMain, onSurfaceVariant = TextMuted, outline = OutlineGrey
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

// ==================== 工具函数 ====================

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

private fun levelColor(level: Int): Color =
    lerp(Color(0xFF3A0606), NeonRed, (level / 10f).coerceIn(0f, 1f))

private fun formatDate(millis: Long): String {
    val cal = Calendar.getInstance().apply { timeInMillis = millis }
    return "${cal.get(Calendar.YEAR)}-${String.format("%02d", cal.get(Calendar.MONTH) + 1)}-${String.format("%02d", cal.get(Calendar.DAY_OF_MONTH))}"
}

private fun formatTime(ms: Int): String {
    val totalSec = ms / 1000
    val min = totalSec / 60
    val sec = totalSec % 60
    return "%d:%02d".format(min, sec)
}

private fun buildExportJson(db: DbHelper, customers: List<Customer>): String {
    val root = JSONObject()
    root.put("app", "customerarchive")
    root.put("version", 2)
    root.put("exportedAt", System.currentTimeMillis())
    val arr = JSONArray()
    customers.forEach { c ->
        val o = JSONObject()
        o.put("id", c.id); o.put("name", c.name); o.put("photo", c.photo)
        val tagsArr = JSONArray(); c.tags.forEach { (l, v) -> tagsArr.put(JSONObject().put("label", l).put("value", v)) }
        o.put("tags", tagsArr); o.put("note", c.note)
        val photosArr = JSONArray(); db.photos(c.id).forEach { p -> photosArr.put(JSONObject().put("uri", p.uri).put("caption", p.caption)) }
        o.put("photos", photosArr)
        val relArr = JSONArray(); db.relations(c.id).forEach { r -> relArr.put(JSONObject().put("relatedId", r.relatedId).put("relatedName", r.relatedName).put("relation", r.relation)) }
        o.put("relations", relArr)
        val mediaArr = JSONArray(); db.medias(c.id).forEach { m -> mediaArr.put(JSONObject().put("type", m.type).put("uri", m.uri).put("caption", m.caption)) }
        o.put("medias", mediaArr)
        val evalArr = JSONArray(); db.evaluations(c.id).forEach { e -> evalArr.put(JSONObject().put("name", e.name).put("level", e.level)) }
        o.put("evaluations", evalArr)
        val eventArr = JSONArray(); db.events(c.id).forEach { e -> eventArr.put(JSONObject().put("time", e.time).put("title", e.title).put("detail", e.detail)) }
        o.put("events", eventArr)
        arr.put(o)
    }
    root.put("customers", arr)
    return root.toString(2)
}

private suspend fun importFromJson(db: DbHelper, jsonStr: String): Int = withContext(Dispatchers.IO) {
    val root = JSONObject(jsonStr)
    val arr = root.optJSONArray("customers") ?: return@withContext 0
    val oldIdToNew = mutableMapOf<Long, Long>()
    val pending = mutableListOf<Pair<JSONObject, Long>>()

    for (i in 0 until arr.length()) {
        val o = arr.getJSONObject(i)
        val oldId = o.optLong("id", -1L)
        val tags = mutableListOf<Pair<String, String>>()
        o.optJSONArray("tags")?.let { tArr ->
            for (j in 0 until tArr.length()) {
                val t = tArr.getJSONObject(j)
                tags.add(t.optString("label") to t.optString("value"))
            }
        }
        val customer = Customer(
            id = 0,
            name = o.optString("name", "未命名"),
            photo = o.optString("photo", ""),
            tags = tags,
            note = o.optString("note", "")
        )
        val newId = db.save(customer)
        if (newId > 0L) {
            if (oldId > 0L) oldIdToNew[oldId] = newId
            pending.add(o to newId)
        }
    }

    for ((o, newId) in pending) {
        val photos = mutableListOf<CustomerPhoto>()
        o.optJSONArray("photos")?.let { a ->
            for (j in 0 until a.length()) { val p = a.getJSONObject(j); photos.add(CustomerPhoto(p.optString("uri"), p.optString("caption"))) }
        }
        db.savePhotos(newId, photos)

        val relations = mutableListOf<CustomerRelation>()
        o.optJSONArray("relations")?.let { a ->
            for (j in 0 until a.length()) {
                val r = a.getJSONObject(j)
                val oldRelId = r.optLong("relatedId", -1L)
                val newRelId = oldIdToNew[oldRelId] ?: -1L
                if (newRelId > 0L) relations.add(CustomerRelation(newRelId, r.optString("relatedName"), r.optString("relation")))
            }
        }
        db.saveRelations(newId, relations)

        val medias = mutableListOf<CustomerMedia>()
        o.optJSONArray("medias")?.let { a ->
            for (j in 0 until a.length()) { val m = a.getJSONObject(j); medias.add(CustomerMedia(m.optString("type", "video"), m.optString("uri"), m.optString("caption"))) }
        }
        db.saveMedias(newId, medias)

        val evals = mutableListOf<CustomerEvaluation>()
        o.optJSONArray("evaluations")?.let { a ->
            for (j in 0 until a.length()) { val e = a.getJSONObject(j); evals.add(CustomerEvaluation(name = e.optString("name"), level = e.optInt("level", 5).coerceIn(1, 10))) }
        }
        db.saveEvaluations(newId, evals)

        val events = mutableListOf<CustomerEvent>()
        o.optJSONArray("events")?.let { a ->
            for (j in 0 until a.length()) { val e = a.getJSONObject(j); events.add(CustomerEvent(time = e.optLong("time", System.currentTimeMillis()), title = e.optString("title"), detail = e.optString("detail"))) }
        }
        db.saveEvents(newId, events)
    }

    pending.size
}

// ==================== MainActivity ====================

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
        setContent { CustomerArchiveTheme { CustomerArchiveApp(db) } }
    }
}

fun showBiometricPrompt(activity: FragmentActivity, title: String, subtitle: String, onSuccess: () -> Unit) {
    val executor = ContextCompat.getMainExecutor(activity)
    val biometricPrompt = BiometricPrompt(activity, executor, object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
            super.onAuthenticationSucceeded(result); onSuccess()
        }
        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
            super.onAuthenticationError(errorCode, errString)
            when (errorCode) {
                BiometricPrompt.ERROR_USER_CANCELED,
                BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                BiometricPrompt.ERROR_CANCELED -> Unit
                BiometricPrompt.ERROR_LOCKOUT,
                BiometricPrompt.ERROR_LOCKOUT_PERMANENT ->
                    Toast.makeText(activity, "尝试次数过多，请稍后再试", Toast.LENGTH_SHORT).show()
                else -> Toast.makeText(activity, "验证失败：$errString", Toast.LENGTH_SHORT).show()
            }
        }
    })
    val promptInfo = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title).setSubtitle(subtitle).setNegativeButtonText("取消")
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK).build()
    biometricPrompt.authenticate(promptInfo)
}

// ==================== 应用根 ====================

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun CustomerArchiveApp(db: DbHelper) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val scope = rememberCoroutineScope()

    var customers by remember { mutableStateOf<List<Customer>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    val screenStack = remember { mutableStateListOf<Screen>(Screen.List) }
    val currentScreen = screenStack.lastOrNull() ?: Screen.List
    var pendingDelete by remember { mutableStateOf<Customer?>(null) }

    LaunchedEffect(Unit) {
        customers = withContext(Dispatchers.IO) { db.all() }
        loading = false
    }

    fun refresh(after: () -> Unit = {}) {
        scope.launch {
            val list = withContext(Dispatchers.IO) { db.all() }
            customers = list
            loading = false
            after()
        }
    }
    fun toast(message: String) { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }

    BackHandler(enabled = screenStack.size > 1) { screenStack.removeAt(screenStack.lastIndex) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val json = withContext(Dispatchers.IO) { buildExportJson(db, customers) }
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { os -> os.write(json.toByteArray(Charsets.UTF_8)) }
                }
                toast("已导出 ${customers.size} 条资料")
            } catch (e: Exception) { toast("导出失败：${e.message}") }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val json = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }
                if (json.isNullOrBlank()) { toast("文件为空"); return@launch }
                val count = withContext(Dispatchers.IO) { importFromJson(db, json) }
                refresh {}
                toast("已导入 $count 条资料")
            } catch (e: Exception) {
                toast("导入失败：${e.message}")
            }
        }
    }

    val requestAuthAndOpen = remember(activity) {
        { id: Long ->
            if (activity != null) {
                val canAuth = BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                if (canAuth == BiometricManager.BIOMETRIC_SUCCESS) {
                    showBiometricPrompt(activity, "访问受限", "请验证身份以查看该资料") {
                        screenStack.add(Screen.Detail(id, false))
                    }
                } else screenStack.add(Screen.Detail(id, false))
            } else screenStack.add(Screen.Detail(id, false))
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
                    pendingDelete = null
                    val doDelete: () -> Unit = {
                        scope.launch {
                            withContext(Dispatchers.IO) { db.delete(item.id) }
                            refresh { screenStack.clear(); screenStack.add(Screen.List) }
                            toast("已删除 ${item.name}")
                        }
                    }
                    if (activity != null && BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS) {
                        showBiometricPrompt(activity, "删除确认", "验证身份以删除该资料") { doDelete() }
                    } else doDelete()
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
                    } else fadeIn(tween(350)) togetherWith fadeOut(tween(350))
                },
                label = "screen"
            ) { current ->
                when (current) {
                    Screen.List -> {
                        val filtered = customers.filter { c ->
                            c.name.contains(query, true) ||
                            c.tags.any { (l, v) -> l.contains(query, true) || v.contains(query, true) } ||
                            c.note.contains(query, true)
                        }
                        CustomerListScreen(
                            sharedTransitionScope = this@SharedTransitionLayout,
                            animatedVisibilityScope = this@AnimatedContent,
                            customers = filtered, allCustomers = customers, loading = loading, query = query, onQueryChange = { query = it },
                            onAdd = { screenStack.add(Screen.Detail(null, true)) },
                            onOpen = { requestAuthAndOpen(it.id) },
                            onExport = { exportLauncher.launch("customers_backup.json") },
                            onImport = { importLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
                        )
                    }
                    is Screen.Detail -> {
                        val customer = current.customerId?.let { id -> customers.find { it.id == id } }
                        DetailScreen(
                            sharedTransitionScope = this@SharedTransitionLayout,
                            animatedVisibilityScope = this@AnimatedContent,
                            db = db, customer = customer, allCustomers = customers, editing = current.editing,
                            onBack = {
                                if (screenStack.size > 1) screenStack.removeAt(screenStack.lastIndex)
                                else { screenStack.clear(); screenStack.add(Screen.List) }
                            },
                            onEdit = { customer?.let { screenStack.add(Screen.Detail(it.id, true)) } },
                            onCancel = { if (screenStack.size > 1) screenStack.removeAt(screenStack.lastIndex) },
                            onSaved = { savedId ->
                                refresh {
                                    screenStack.clear()
                                    screenStack.add(Screen.List)
                                    screenStack.add(Screen.Detail(savedId, false))
                                }
                                toast("已保存")
                            },
                            onOpenRelation = { id -> requestAuthAndOpen(id) },
                            onOpenGraph = { id -> screenStack.add(Screen.RelationGraph(id)) },
                            onDeleteRequest = { pendingDelete = it }
                        )
                    }
                    is Screen.RelationGraph -> {
                        RelationGraphScreen(
                            centerId = current.centerId,
                            db = db,
                            onBack = { if (screenStack.size > 1) screenStack.removeAt(screenStack.lastIndex) },
                            onOpen = { id -> requestAuthAndOpen(id) }
                        )
                    }
                }
            }
        }
    }
}

// ==================== 星空背景 & 霓虹光晕 ====================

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

@Composable
fun Modifier.neonGlow(color: Color, radius: Float = 15f): Modifier {
    return this.drawBehind {
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = listOf(color.copy(alpha = 0.4f), Color.Transparent),
                center = center, radius = size.maxDimension
            ),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius)
        )
    }
}

// ==================== 列表页 ====================

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun CustomerListScreen(
    sharedTransitionScope: SharedTransitionScope,
    animatedVisibilityScope: AnimatedVisibilityScope,
    customers: List<Customer>, allCustomers: List<Customer>, loading: Boolean, query: String, onQueryChange: (String) -> Unit,
    onAdd: () -> Unit, onOpen: (Customer) -> Unit,
    onExport: () -> Unit, onImport: () -> Unit
) {
    var selectedFilter by remember { mutableStateOf("全部") }
    val visibleCustomers = remember(customers, selectedFilter) {
        when (selectedFilter) {
            "有标签" -> customers.filter { it.tags.isNotEmpty() }
            "无标签" -> customers.filter { it.tags.isEmpty() }
            else -> customers
        }
    }
    val tagCount = allCustomers.sumOf { it.tags.size }
    val today = remember {
        val c = Calendar.getInstance()
        (c.get(Calendar.MONTH) + 1).toString() + "月" + c.get(Calendar.DAY_OF_MONTH) + "日"
    }
    val pageBg = Color(0xFFF6F5F1)
    val ink = Color(0xFF252722)
    val muted = Color(0xFF85877F)
    val accent = Color(0xFF687A61)
    val line = Color(0xFFE6E5DE)
    val card = Color(0xFFFFFEFB)

    with(sharedTransitionScope) {
        Box(Modifier.fillMaxSize().background(pageBg)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("我的资料库", fontSize = 27.sp, fontWeight = FontWeight.Bold, color = ink, letterSpacing = (-0.6).sp)
                        Spacer(Modifier.height(4.dp))
                        Text(today + "  ·  用心整理每一份记录", fontSize = 12.sp, color = muted)
                    }
                    IconButton(onClick = onImport) { Icon(Icons.Default.Download, contentDescription = "导入", tint = ink) }
                    IconButton(onClick = onExport) { Icon(Icons.Default.Upload, contentDescription = "导出", tint = ink) }
                }
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp), color = card,
                    border = androidx.compose.foundation.BorderStroke(1.dp, line), shadowElevation = 1.dp) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp, horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        HomeStat("资料总数", allCustomers.size.toString(), accent, Modifier.weight(1f))
                        Box(Modifier.width(1.dp).height(38.dp).background(line))
                        HomeStat("标签数量", tagCount.toString(), ink, Modifier.weight(1f))
                        Box(Modifier.width(1.dp).height(38.dp).background(line))
                        HomeStat("当前结果", visibleCustomers.size.toString(), ink, Modifier.weight(1f))
                    }
                }
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = query, onValueChange = onQueryChange, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("搜索姓名、标签或备注", color = muted, fontSize = 14.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = accent) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = "清除搜索", tint = muted)
                    } },
                    singleLine = true, shape = RoundedCornerShape(17.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = accent, unfocusedBorderColor = line,
                        focusedTextColor = ink, unfocusedTextColor = ink, cursorColor = accent,
                        focusedContainerColor = card, unfocusedContainerColor = card
                    )
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf("全部", "有标签", "无标签").forEach { filter ->
                        FilterChip(
                            selected = selectedFilter == filter, onClick = { selectedFilter = filter },
                            label = { Text(filter, fontSize = 13.sp) }, shape = RoundedCornerShape(13.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = accent, selectedLabelColor = Color.White,
                                containerColor = card, labelColor = muted
                            )
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Text(visibleCustomers.size.toString() + " 条记录", fontSize = 12.sp, color = muted)
                }
                Spacer(Modifier.height(4.dp))
                when {
                    loading -> SkeletonGrid(Modifier.fillMaxWidth().weight(1f))
                    visibleCustomers.isEmpty() -> {
                        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Surface(shape = CircleShape, color = Color(0xFFEAEDE5), modifier = Modifier.size(76.dp)) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.FolderOpen, contentDescription = null, tint = accent, modifier = Modifier.size(34.dp))
                                    }
                                }
                                Spacer(Modifier.height(14.dp))
                                Text(if (query.isBlank() && selectedFilter == "全部") "还没有资料" else "没有找到匹配的资料", color = ink, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(5.dp))
                                Text(if (query.isBlank() && selectedFilter == "全部") "添加一份记录，开始整理你的资料库" else "试试调整搜索内容或筛选条件", color = muted, fontSize = 12.sp)
                            }
                        }
                    }
                    else -> {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(2), modifier = Modifier.fillMaxWidth().weight(1f),
                            contentPadding = PaddingValues(top = 10.dp, bottom = 112.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(visibleCustomers, key = { it.id }) { item ->
                                CustomerCard(sharedTransitionScope, animatedVisibilityScope, item, onOpen)
                            }
                        }
                    }
                }
            }
            Surface(
                modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(22.dp).size(62.dp)
                    .clickable { onAdd() },
                shape = CircleShape, color = accent, shadowElevation = 10.dp
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Add, contentDescription = "新增资料", tint = Color.White, modifier = Modifier.size(29.dp))
                }
            }
        }
    }
}

@Composable
private fun SkeletonGrid(modifier: Modifier = Modifier) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(top = 10.dp, bottom = 112.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        userScrollEnabled = false
    ) {
        items(6) {
            Box(
                Modifier.height(218.dp).background(Color(0xFFEAE9E2), RoundedCornerShape(20.dp))
                    .border(1.dp, Color(0xFFE1E0D8), RoundedCornerShape(20.dp))
            )
        }
    }
}

@Composable
private fun HomeStat(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 23.sp, fontWeight = FontWeight.Bold, color = valueColor)
        Spacer(Modifier.height(3.dp))
        Text(label, fontSize = 11.sp, color = Color(0xFF85877F))
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun CustomerCard(
    sharedTransitionScope: SharedTransitionScope, animatedVisibilityScope: AnimatedVisibilityScope,
    item: Customer, onOpen: (Customer) -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }
    val itemAlpha by animateFloatAsState(if (visible) 1f else 0f, tween(420, easing = FastOutSlowInEasing), label = "cardAlpha")
    val itemOffsetY by animateDpAsState(if (visible) 0.dp else 18.dp, tween(420, easing = FastOutSlowInEasing), label = "cardOffset")
    val card = Color(0xFFFFFEFB)
    val ink = Color(0xFF252722)
    val muted = Color(0xFF85877F)
    val accent = Color(0xFF687A61)
    val line = Color(0xFFE6E5DE)

    with(sharedTransitionScope) {
        Surface(
            modifier = Modifier.fillMaxWidth().height(218.dp)
                .graphicsLayer { alpha = itemAlpha; translationY = itemOffsetY.toPx() }
                .clickable { onOpen(item) },
            shape = RoundedCornerShape(20.dp), color = card,
            border = androidx.compose.foundation.BorderStroke(1.dp, line), shadowElevation = 1.dp
        ) {
            Column(Modifier.padding(8.dp)) {
                Box {
                    PhotoBox(
                        uri = item.photo,
                        modifier = Modifier.fillMaxWidth().height(142.dp)
                            .sharedElement(rememberSharedContentState(key = "photo_" + item.id), animatedVisibilityScope),
                        shape = RoundedCornerShape(14.dp)
                    )
                    if (item.tags.isNotEmpty()) {
                        Surface(Modifier.align(Alignment.TopStart).padding(7.dp), shape = RoundedCornerShape(8.dp), color = Color(0xEFFFFFFF)) {
                            Text(item.tags.size.toString() + " 个标签", color = accent, fontSize = 9.sp, fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp))
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            item.name.ifBlank { "未命名资料" }, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.sharedElement(rememberSharedContentState(key = "name_" + item.id), animatedVisibilityScope)
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            item.tags.firstOrNull()?.let { it.first + "：" + it.second } ?: "暂无标签",
                            fontSize = 10.sp, color = muted, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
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
        } else Icon(Icons.Default.Person, contentDescription = null, tint = OutlineGrey, modifier = Modifier.size(54.dp))
    }
}

// ==================== 详情 / 编辑 路由 ====================

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun DetailScreen(
    sharedTransitionScope: SharedTransitionScope, animatedVisibilityScope: AnimatedVisibilityScope,
    db: DbHelper, customer: Customer?, allCustomers: List<Customer>, editing: Boolean,
    onBack: () -> Unit, onEdit: () -> Unit, onCancel: () -> Unit, onSaved: (Long) -> Unit,
    onOpenRelation: (Long) -> Unit, onOpenGraph: (Long) -> Unit, onDeleteRequest: (Customer) -> Unit
) {
    if (editing) {
        EditCustomerScreen(sharedTransitionScope, animatedVisibilityScope, db, customer, allCustomers, onCancel, onSaved)
    } else {
        ReadOnlyDetailScreen(sharedTransitionScope, animatedVisibilityScope, db, customer, onBack, onEdit, onOpenRelation, onOpenGraph, onDeleteRequest)
    }
}

// ==================== 详情页 ====================

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ReadOnlyDetailScreen(
    sharedTransitionScope: SharedTransitionScope, animatedVisibilityScope: AnimatedVisibilityScope,
    db: DbHelper, customer: Customer?, onBack: () -> Unit, onEdit: () -> Unit,
    onOpenRelation: (Long) -> Unit, onOpenGraph: (Long) -> Unit, onDeleteRequest: (Customer) -> Unit
) {
    if (customer == null) return
    val context = LocalContext.current

    val photos by produceState(initialValue = emptyList<CustomerPhoto>(), customer.id) {
        value = withContext(Dispatchers.IO) { db.photos(customer.id) }
    }
    val relations by produceState(initialValue = emptyList<CustomerRelation>(), customer.id) {
        value = withContext(Dispatchers.IO) { db.relations(customer.id) }
    }
    val medias by produceState(initialValue = emptyList<CustomerMedia>(), customer.id) {
        value = withContext(Dispatchers.IO) { db.medias(customer.id) }
    }
    val evaluations by produceState(initialValue = emptyList<CustomerEvaluation>(), customer.id) {
        value = withContext(Dispatchers.IO) { db.evaluations(customer.id) }
    }
    val events by produceState(initialValue = emptyList<CustomerEvent>(), customer.id) {
        value = withContext(Dispatchers.IO) { db.events(customer.id) }
    }

    val density = LocalDensity.current
    val swipeThreshold = with(density) { 110.dp.toPx() }

    val birthDate = customer.tags.find { it.first.contains("出生") || it.first == "生日" }?.second.orEmpty()
    val ageText = calculateAge(birthDate)

    var viewerIndex by remember { mutableStateOf<Int?>(null) }
    viewerIndex?.let { idx ->
        PhotoViewerDialog(
            photos = photos.map { it.uri },
            initialIndex = idx,
            onDismiss = { viewerIndex = null }
        )
    }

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
                                .clickable { if (customer.photo.isNotBlank()) viewerIndex = -1 }
                                .sharedElement(rememberSharedContentState(key = "photo_${customer.id}"), animatedVisibilityScope),
                            shape = RoundedCornerShape(26.dp)
                        )
                        Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { onDeleteRequest(customer) }) {
                                Icon(Icons.Default.Delete, contentDescription = "删除", tint = NeonRed, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp)); Text("清除资料", color = NeonRed, fontSize = 14.sp)
                            }
                        }
                    }
                }

                item {
                    Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.fillMaxWidth()) {
                        Text(customer.name, style = MaterialTheme.typography.headlineMedium, color = TextMain,
                            modifier = Modifier.sharedElement(rememberSharedContentState(key = "name_${customer.id}"), animatedVisibilityScope))
                        if (ageText != null) {
                            Spacer(Modifier.width(8.dp))
                            Text(ageText, style = MaterialTheme.typography.bodyLarge, color = NeonRed, modifier = Modifier.padding(bottom = 4.dp))
                        }
                    }
                }

                item {
                    SectionCard("资料") {
                        if (customer.tags.isEmpty()) Text("暂无资料", color = TextMuted)
                        else customer.tags.forEach { (label, value) -> TagReadOnlyRow(label, value) }
                    }
                }

                item {
                    SectionCard("评估") {
                        if (evaluations.isEmpty()) Text("暂无评估", color = TextMuted)
                        else evaluations.forEach { eval ->
                            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(eval.name.ifBlank { "未命名" }, style = MaterialTheme.typography.bodyLarge, color = TextMain, modifier = Modifier.weight(1f))
                                    Text("${eval.level} / 10", color = levelColor(eval.level), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                }
                                Spacer(Modifier.height(6.dp))
                                LevelBar(eval.level)
                            }
                        }
                    }
                }

                item {
                    SectionCard("时间线") {
                        if (events.isEmpty()) Text("暂无事件", color = TextMuted)
                        else Column(Modifier.fillMaxWidth()) {
                            events.forEachIndexed { index, event ->
                                TimelineItem(event, isLast = index == events.lastIndex)
                            }
                        }
                    }
                }

                item {
                    SectionCard("关系") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("关系", style = MaterialTheme.typography.titleMedium, color = TextMain, modifier = Modifier.weight(1f))
                            TextButton(onClick = { onOpenGraph(customer.id) }) {
                                Icon(Icons.Default.Share, contentDescription = null, tint = NeonRed, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("查看图谱", color = NeonRed, fontSize = 13.sp)
                            }
                        }
                        Spacer(Modifier.height(4.dp))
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
                        Text(customer.note.ifBlank { "暂无内容" }, style = MaterialTheme.typography.bodyLarge, color = TextMain)
                    }
                }

                item {
                    SectionCard("图片") {
                        if (photos.isEmpty()) Text("暂无图片", color = TextMuted)
                        else photos.forEachIndexed { idx, photo ->
                            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                Box(Modifier.clickable { viewerIndex = idx }) {
                                    PhotoBox(photo.uri, Modifier.fillMaxWidth().heightIn(min = 140.dp, max = 360.dp), RoundedCornerShape(18.dp), ContentScale.Fit)
                                }
                                if (photo.caption.isNotBlank())
                                    Text(photo.caption, style = MaterialTheme.typography.bodyMedium, color = TextMain, modifier = Modifier.padding(top = 8.dp))
                            }
                        }
                    }
                }

                item {
                    SectionCard("音视频") {
                        if (medias.isEmpty()) Text("暂无音视频资料", color = TextMuted)
                        else medias.forEach { media ->
                            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                                val isAudio = media.type == "audio"
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        if (isAudio) Icons.Default.PlayArrow else Icons.Default.PlayCircle,
                                        contentDescription = null, tint = NeonRed
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        media.caption.ifBlank { if (isAudio) "音频文件" else "视频文件" },
                                        style = MaterialTheme.typography.bodyLarge, color = TextMain, fontWeight = FontWeight.Medium
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                if (isAudio) EmbeddedAudioPlayer(media.uri) else EmbeddedVideoPlayer(media.uri)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineItem(event: CustomerEvent, isLast: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(20.dp)) {
            Box(Modifier.size(12.dp).background(NeonRed, CircleShape))
            if (!isLast) Box(Modifier.width(2.dp).height(36.dp).background(OutlineGrey))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).padding(bottom = if (isLast) 0.dp else 8.dp)) {
            Text(formatDate(event.time), color = NeonRed, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
            Spacer(Modifier.height(4.dp))
            Text(event.title.ifBlank { "未命名事件" }, color = TextMain, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            if (event.detail.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(event.detail, color = TextMuted, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoViewerDialog(photos: List<String>, initialIndex: Int, onDismiss: () -> Unit) {
    if (photos.isEmpty()) { onDismiss(); return }
    val pageCount = photos.size
    val pagerState = rememberPagerState(initialPage = if (initialIndex < 0) 0 else initialIndex) { pageCount }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                ZoomableImage(photos[page])
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(16.dp)
            ) {
                Icon(Icons.Default.Close, contentDescription = "关闭", tint = Color.White)
            }
            if (pageCount > 1) {
                Text(
                    "${pagerState.currentPage + 1} / $pageCount",
                    color = Color.White, fontSize = 14.sp,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 60.dp)
                )
            }
        }
    }
}

@Composable
private fun ZoomableImage(uri: String) {
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val context = LocalContext.current
    AsyncImage(
        model = ImageRequest.Builder(context).data(Uri.parse(uri)).build(),
        contentDescription = null, contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 5f)
                    if (scale > 1f) offset += pan else offset = Offset.Zero
                }
            }
            .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y)
    )
}

@Composable
private fun EmbeddedAudioPlayer(uri: String) {
    val context = LocalContext.current
    var isPlaying by remember { mutableStateOf(false) }
    var currentPos by remember { mutableStateOf(0) }
    var duration by remember { mutableStateOf(0) }
    var prepared by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val mediaPlayer = remember { MediaPlayer() }

    LaunchedEffect(uri) {
        try {
            mediaPlayer.reset()
            mediaPlayer.setDataSource(context, Uri.parse(uri))
            mediaPlayer.setOnPreparedListener {
                duration = it.duration
                prepared = true
            }
            mediaPlayer.setOnCompletionListener { isPlaying = false }
            mediaPlayer.prepareAsync()
        } catch (e: Exception) { errorMsg = e.message }
    }
    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            currentPos = try { mediaPlayer.currentPosition } catch (_: Exception) { 0 }
            delay(200)
        }
    }
    DisposableEffect(Unit) {
        onDispose { try { mediaPlayer.stop(); mediaPlayer.release() } catch (_: Exception) {} }
    }

    if (errorMsg != null) {
        Text("音频无法播放：$errorMsg", color = NeonRed, fontSize = 12.sp)
        return
    }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                if (!prepared) return@IconButton
                if (isPlaying) { mediaPlayer.pause(); isPlaying = false }
                else {
                    if (mediaPlayer.currentPosition >= duration) mediaPlayer.seekTo(0)
                    mediaPlayer.start(); isPlaying = true
                }
            }) {
                Icon(
                    if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = null, tint = NeonRed, modifier = Modifier.size(28.dp)
                )
            }
            Text("${formatTime(currentPos)} / ${formatTime(duration)}", color = TextMuted, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
        }
        Slider(
            value = if (duration > 0) currentPos.toFloat() / duration else 0f,
            onValueChange = { v -> if (prepared) { val pos = (v * duration).toInt(); mediaPlayer.seekTo(pos); currentPos = pos } },
            colors = SliderDefaults.colors(thumbColor = NeonRed, activeTrackColor = NeonRed, inactiveTrackColor = OutlineGrey)
        )
    }
}

@Composable
private fun EmbeddedVideoPlayer(uri: String) {
    val context = LocalContext.current
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    DisposableEffect(Unit) {
        onDispose { try { videoViewRef?.stopPlayback() } catch (_: Exception) {} }
    }
    AndroidView(
        factory = { ctx ->
            VideoView(ctx).apply {
                setVideoURI(Uri.parse(uri))
                val controller = MediaController(ctx)
                controller.setAnchorView(this)
                setMediaController(controller)
                videoViewRef = this
            }
        },
        modifier = Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(12.dp))
    )
}

// ==================== 编辑页 ====================

@OptIn(ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun EditCustomerScreen(
    sharedTransitionScope: SharedTransitionScope, animatedVisibilityScope: AnimatedVisibilityScope,
    db: DbHelper, customer: Customer?, allCustomers: List<Customer>, onCancel: () -> Unit, onSaved: (Long) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isNew = customer == null || customer.id == 0L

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

    val photos = remember(customer?.id) { mutableStateListOf<CustomerPhoto>() }
    val relations = remember(customer?.id) { mutableStateListOf<CustomerRelation>() }
    val medias = remember(customer?.id) { mutableStateListOf<CustomerMedia>() }
    val evaluations = remember(customer?.id) { mutableStateListOf<CustomerEvaluation>() }
    val events = remember(customer?.id) { mutableStateListOf<CustomerEvent>() }

    var dataLoaded by remember(customer?.id) { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    var baselineTags by remember(customer?.id) { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var baselineEvals by remember(customer?.id) { mutableStateOf<List<Pair<String, Int>>>(emptyList()) }
    var baselinePhotoUris by remember(customer?.id) { mutableStateOf<List<String>>(emptyList()) }
    var baselineRelationKeys by remember(customer?.id) { mutableStateOf<List<String>>(emptyList()) }
    var baselineMediaUris by remember(customer?.id) { mutableStateOf<List<String>>(emptyList()) }
    var baselineEventKeys by remember(customer?.id) { mutableStateOf<List<Pair<Long, String>>>(emptyList()) }

    LaunchedEffect(customer?.id) {
        if (isNew) {
            baselineTags = tags.map { it.label to it.value }
            baselineEvals = emptyList(); baselinePhotoUris = emptyList()
            baselineRelationKeys = emptyList(); baselineMediaUris = emptyList(); baselineEventKeys = emptyList()
            dataLoaded = true
            return@LaunchedEffect
        }
        val id = customer!!.id
        val loaded = withContext(Dispatchers.IO) {
            LoadedEditData(db.photos(id), db.relations(id), db.medias(id), db.evaluations(id), db.events(id))
        }
        photos.clear(); photos.addAll(loaded.photos)
        relations.clear(); relations.addAll(loaded.relations)
        medias.clear(); medias.addAll(loaded.medias)
        evaluations.clear(); evaluations.addAll(loaded.evals)
        events.clear(); events.addAll(loaded.events)

        baselineTags = tags.map { it.label to it.value }
        baselineEvals = evaluations.map { it.name to it.level }
        baselinePhotoUris = photos.map { it.uri }
        baselineRelationKeys = relations.map { "${it.relatedId}_${it.relation}" }
        baselineMediaUris = medias.map { it.uri }
        baselineEventKeys = events.map { it.time to it.title }
        dataLoaded = true
    }

    val isDirty = dataLoaded && (
        name != customer?.name.orEmpty() ||
        note != customer?.note.orEmpty() ||
        mainPhoto != customer?.photo.orEmpty() ||
        tags.map { it.label to it.value } != baselineTags ||
        evaluations.map { it.name to it.level } != baselineEvals ||
        photos.map { it.uri } != baselinePhotoUris ||
        relations.map { "${it.relatedId}_${it.relation}" } != baselineRelationKeys ||
        medias.map { it.uri } != baselineMediaUris ||
        events.map { it.time to it.title } != baselineEventKeys
    )

    var showDiscardDialog by remember { mutableStateOf(false) }
    BackHandler(enabled = true) { if (isDirty) showDiscardDialog = true else onCancel() }
    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            containerColor = CardBgDark,
            title = { Text("放弃修改？", color = NeonRed) },
            text = { Text("当前有未保存的修改，确定要放弃吗？", color = TextMain) },
            confirmButton = { TextButton(onClick = { showDiscardDialog = false; onCancel() }) { Text("放弃", color = NeonRed) } },
            dismissButton = { TextButton(onClick = { showDiscardDialog = false }) { Text("继续编辑", color = TextMuted) } }
        )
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
                            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain)) {
                                Text(selectedCustomer?.name ?: "选择关联资料")
                            }
                            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, containerColor = CardBgDark) {
                                availableCustomers.forEach { c ->
                                    DropdownMenuItem(text = { Text(c.name, color = TextMain) }, onClick = { selectedCustomer = c; expanded = false })
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = relationLabel, onValueChange = { relationLabel = it },
                            label = { Text("关系（如：朋友）") }, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextMain, unfocusedTextColor = TextMain, focusedBorderColor = NeonRed, unfocusedBorderColor = OutlineGrey)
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
        if (saving || !dataLoaded) return
        val trimmedName = name.trim()
        if (trimmedName.isBlank()) { Toast.makeText(context, "请填写姓名", Toast.LENGTH_SHORT).show(); return }
        saving = true
        val newTags = tags.map { it.label.trim() to it.value.trim() }.filter { it.first.isNotBlank() }.toMutableList()
        val customerToSave = Customer(id = customer?.id ?: 0L, name = trimmedName, photo = mainPhoto, tags = newTags, note = note)
        val photosSnapshot = photos.toList()
        val relationsSnapshot = relations.toList()
        val mediasSnapshot = medias.toList()
        val evalsSnapshot = evaluations.toList()
        val eventsSnapshot = events.toList()

        scope.launch {
            val savedId = withContext(Dispatchers.IO) {
                db.saveBundle(customerToSave, photosSnapshot, relationsSnapshot, mediasSnapshot, evalsSnapshot, eventsSnapshot)
            }
            saving = false
            if (savedId > 0L) onSaved(savedId)
            else Toast.makeText(context, "保存失败，请重试", Toast.LENGTH_SHORT).show()
        }
    }

    val inputColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = TextMain, unfocusedTextColor = TextMain,
        focusedBorderColor = NeonRed, unfocusedBorderColor = OutlineGrey,
        cursorColor = NeonRed, focusedLabelColor = NeonRed, unfocusedLabelColor = TextMuted,
        focusedContainerColor = SpaceGrey, unfocusedContainerColor = SpaceGrey
    )

    with(sharedTransitionScope) {
        Scaffold(
            containerColor = SpaceGrey,
            bottomBar = {
                EditBottomBar(
                    onCancel = { if (isDirty) showDiscardDialog = true else onCancel() },
                    onSave = { save() }, saving = saving, canSave = dataLoaded && !saving
                )
            }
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
                    OutlinedTextField(value = name, onValueChange = { name = it }, modifier = Modifier.fillMaxWidth(),
                        label = { Text("姓名") }, singleLine = true, shape = RoundedCornerShape(16.dp), colors = inputColors)
                }
                item { SectionTitle("资料") }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        tags.forEach { tag ->
                            key(tag.id) {
                                TagEditRow(
                                    tag = tag, tags = tags,
                                    onUpdate = { nl, nv ->
                                        val i = tags.indexOfFirst { it.id == tag.id }
                                        if (i >= 0) tags[i] = tags[i].copy(label = nl, value = nv)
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
                        modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain, disabledContentColor = TextMuted),
                        border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)
                    ) { Text("＋ 添加更多资料") }
                }

                item { SectionTitle("评估") }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        evaluations.forEach { eval ->
                            key(eval.id) {
                                EvaluationEditRow(
                                    eval = eval, evals = evaluations,
                                    onChange = { n, l ->
                                        val i = evaluations.indexOfFirst { it.id == eval.id }
                                        if (i >= 0) evaluations[i] = evaluations[i].copy(name = n, level = l)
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
                        modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain),
                        border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)
                    ) { Text("＋ 添加评估项目") }
                }

                item { SectionTitle("时间线") }
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        events.forEach { event ->
                            key(event.id) {
                                TimelineEditRow(
                                    event = event, events = events,
                                    onChange = { t, title, detail ->
                                        val i = events.indexOfFirst { it.id == event.id }
                                        if (i >= 0) events[i] = events[i].copy(time = t, title = title, detail = detail)
                                    },
                                    onDelete = {
                                        val i = events.indexOfFirst { it.id == event.id }
                                        if (i >= 0) events.removeAt(i)
                                    }
                                )
                            }
                        }
                    }
                }
                item {
                    OutlinedButton(
                        onClick = { events.add(CustomerEvent(time = System.currentTimeMillis(), title = "", detail = "")) },
                        modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain),
                        border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)
                    ) { Text("＋ 添加时间线事件") }
                }

                item { SectionTitle("关系") }
                itemsIndexed(relations, key = { _, rel -> "${rel.relatedId}_${rel.relation}" }) { index, rel ->
                    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = CardBgDark,
                        border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)) {
                        Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${rel.relatedName}  ·  ${rel.relation}", style = MaterialTheme.typography.bodyLarge, color = TextMain, modifier = Modifier.weight(1f))
                            IconButton(onClick = { relations.removeAt(index) }) { Icon(Icons.Default.Delete, contentDescription = "删除", tint = NeonRed) }
                        }
                    }
                }
                item {
                    OutlinedButton(
                        onClick = { showAddRelationDialog = true },
                        modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain),
                        border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)
                    ) { Text("＋ 添加关系") }
                }

                item { SectionTitle("事迹") }
                item {
                    OutlinedTextField(value = note, onValueChange = { note = it },
                        modifier = Modifier.fillMaxWidth(), placeholder = { Text("填写资料详情", color = TextMuted) },
                        minLines = 5, shape = RoundedCornerShape(16.dp), colors = inputColors)
                }

                item { SectionTitle("图片") }
                itemsIndexed(photos, key = { _, photo -> photo.uri }) { index, photo ->
                    PhotoEditCard(photo, { photos[index] = photos[index].copy(caption = it) }, { photos.removeAt(index) })
                }
                item {
                    OutlinedButton(
                        onClick = { multiPicker.launch(arrayOf("image/*")) },
                        modifier = Modifier.fillMaxWidth().height(48.dp), shape = RoundedCornerShape(16.dp),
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
                            modifier = Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain),
                            border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)
                        ) { Text("＋ 音频") }
                        OutlinedButton(
                            onClick = { videoPicker.launch(arrayOf("video/*")) },
                            modifier = Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain),
                            border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)
                        ) { Text("＋ 视频") }
                    }
                }
            }
        }
    }
}

private data class LoadedEditData(
    val photos: List<CustomerPhoto>,
    val relations: List<CustomerRelation>,
    val medias: List<CustomerMedia>,
    val evals: List<CustomerEvaluation>,
    val events: List<CustomerEvent>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimelineEditRow(
    event: CustomerEvent,
    events: SnapshotStateList<CustomerEvent>,
    onChange: (Long, String, String) -> Unit,
    onDelete: () -> Unit
) {
    var showDatePicker by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp), color = CardBgDark,
        border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { showDatePicker = true }) {
                    Icon(Icons.Default.DateRange, contentDescription = null, tint = NeonRed, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(formatDate(event.time), color = TextMain, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, contentDescription = "删除", tint = NeonRed) }
            }
            OutlinedTextField(
                value = event.title, onValueChange = { onChange(event.time, it, event.detail) },
                modifier = Modifier.fillMaxWidth(), label = { Text("事件标题") }, singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = NeonRed, unfocusedBorderColor = OutlineGrey,
                    focusedTextColor = TextMain, unfocusedTextColor = TextMain,
                    focusedContainerColor = SpaceGrey, unfocusedContainerColor = SpaceGrey, cursorColor = NeonRed
                )
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = event.detail, onValueChange = { onChange(event.time, event.title, it) },
                modifier = Modifier.fillMaxWidth(), label = { Text("详细描述") }, minLines = 2, maxLines = 5,
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = NeonRed, unfocusedBorderColor = OutlineGrey,
                    focusedTextColor = TextMain, unfocusedTextColor = TextMain,
                    focusedContainerColor = SpaceGrey, unfocusedContainerColor = SpaceGrey, cursorColor = NeonRed
                )
            )
        }
    }
    if (showDatePicker) {
        val state = rememberDatePickerState(initialSelectedDateMillis = event.time)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { onChange(it, event.title, event.detail) }
                    showDatePicker = false
                }) { Text("确定", color = NeonRed) }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("取消", color = TextMuted) } },
            colors = DatePickerDefaults.colors(containerColor = CardBgDark)
        ) {
            // ✅ 修正：subheadContentColor（不是 subheadlineContentColor）
            DatePicker(
                state = state,
                colors = DatePickerDefaults.colors(
                    containerColor = CardBgDark,
                    titleContentColor = TextMain,
                    headlineContentColor = TextMain,
                    weekdayContentColor = TextMuted,
                    subheadContentColor = TextMuted,
                    dayContentColor = TextMain,
                    selectedDayContainerColor = NeonRed,
                    selectedDayContentColor = Color.White,
                    todayContentColor = NeonRed,
                    todayDateBorderColor = NeonRed
                )
            )
        }
    }
}

// ==================== 关系图谱页 ====================

private data class GraphData(
    val center: Customer,
    val direct: List<CustomerRelation>,
    val second: List<CustomerRelation>,
    val centerName: String
)

@Composable
private fun RelationGraphScreen(
    centerId: Long,
    db: DbHelper,
    onBack: () -> Unit,
    onOpen: (Long) -> Unit
) {
    val graph by produceState<GraphData?>(null, centerId) {
        value = withContext(Dispatchers.IO) {
            val center = db.all().find { it.id == centerId } ?: return@withContext null
            val direct = db.relations(centerId)
            val directIds = direct.map { it.relatedId }.toSet()
            val secondAll = direct.flatMap { db.relations(it.relatedId) }
            val second = secondAll.filter { it.relatedId != centerId && it.relatedId !in directIds }.distinctBy { it.relatedId }
            GraphData(center, direct, second, center.name)
        }
    }

    Scaffold(
        containerColor = DeepBlack,
        topBar = {
            Row(
                modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "返回", tint = NeonRed) }
                Spacer(Modifier.width(4.dp))
                Column(Modifier.weight(1f)) {
                    Text("关系图谱", color = TextMain, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("以「${graph?.centerName ?: "…"}」为中心", color = NeonRed, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(DeepBlack, SpaceGrey)))) {
            StarfieldBackground(Modifier.fillMaxSize())
            val data = graph
            if (data == null) {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = NeonRed)
                }
            } else if (data.direct.isEmpty() && data.second.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Share, contentDescription = null, tint = OutlineGrey, modifier = Modifier.size(56.dp))
                        Spacer(Modifier.height(12.dp))
                        Text("尚未建立任何关系", color = TextMuted)
                    }
                }
            } else {
                GraphCanvas(data, Modifier.fillMaxSize().padding(padding), onOpen)
            }
        }
    }
}

@Composable
private fun GraphCanvas(data: GraphData, modifier: Modifier, onOpen: (Long) -> Unit) {
    BoxWithConstraints(modifier) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val cx = w / 2f
        val cy = h / 2f
        val r1 = min(w, h) * 0.24f
        val r2 = min(w, h) * 0.44f
        val centerPos = Offset(cx, cy)

        val directPositions = data.direct.mapIndexed { i, rel ->
            val angle = 2 * PI * i / data.direct.size.coerceAtLeast(1) - PI / 2
            Offset(cx + r1 * cos(angle).toFloat(), cy + r1 * sin(angle).toFloat()) to rel
        }
        val secondPositions = data.second.mapIndexed { i, rel ->
            val angle = 2 * PI * i / data.second.size.coerceAtLeast(1) - PI / 2 + (PI / data.direct.size.coerceAtLeast(1))
            Offset(cx + r2 * cos(angle).toFloat(), cy + r2 * sin(angle).toFloat()) to rel
        }

        Canvas(Modifier.fillMaxSize()) {
            val nodeRadius = 20.dp.toPx()
            val centerRadius = 28.dp.toPx()

            directPositions.forEach { (pos, _) ->
                drawLine(NeonRed.copy(alpha = 0.6f), centerPos, pos, strokeWidth = 2.dp.toPx())
            }
            secondPositions.forEach { (pos, _) ->
                val nearest = directPositions.minByOrNull { (p, _) -> (p - pos).getDistance() }
                if (nearest != null) {
                    drawLine(NeonRedDark.copy(alpha = 0.4f), nearest.first, pos, strokeWidth = 1.5.dp.toPx())
                }
            }

            drawCircle(color = NeonRed, radius = centerRadius, center = centerPos)
            drawContext.canvas.nativeCanvas.drawText(
                data.center.name.firstOrNull()?.toString() ?: "?",
                centerPos.x, centerPos.y + 6.dp.toPx(),
                Paint().apply { color = Color.White.toArgb(); textSize = 18.sp.toPx(); textAlign = Paint.Align.CENTER; isAntiAlias = true; isFakeBoldText = true }
            )
            drawContext.canvas.nativeCanvas.drawText(
                data.center.name, centerPos.x, centerPos.y + centerRadius + 14.dp.toPx(),
                Paint().apply { color = TextMain.toArgb(); textSize = 11.sp.toPx(); textAlign = Paint.Align.CENTER; isAntiAlias = true }
            )

            directPositions.forEach { (pos, rel) ->
                drawCircle(color = NeonRedDark, radius = nodeRadius, center = pos)
                drawContext.canvas.nativeCanvas.drawText(
                    rel.relatedName.firstOrNull()?.toString() ?: "?",
                    pos.x, pos.y + 5.dp.toPx(),
                    Paint().apply { color = Color.White.toArgb(); textSize = 14.sp.toPx(); textAlign = Paint.Align.CENTER; isAntiAlias = true; isFakeBoldText = true }
                )
                drawContext.canvas.nativeCanvas.drawText(
                    rel.relatedName, pos.x, pos.y + nodeRadius + 12.dp.toPx(),
                    Paint().apply { color = TextMain.toArgb(); textSize = 10.sp.toPx(); textAlign = Paint.Align.CENTER; isAntiAlias = true }
                )
                drawContext.canvas.nativeCanvas.drawText(
                    rel.relation, pos.x, pos.y + nodeRadius + 24.dp.toPx(),
                    Paint().apply { color = NeonRed.toArgb(); textSize = 9.sp.toPx(); textAlign = Paint.Align.CENTER; isAntiAlias = true }
                )
            }

            secondPositions.forEach { (pos, rel) ->
                drawCircle(color = OutlineGrey, radius = nodeRadius * 0.85f, center = pos)
                drawContext.canvas.nativeCanvas.drawText(
                    rel.relatedName.firstOrNull()?.toString() ?: "?",
                    pos.x, pos.y + 4.dp.toPx(),
                    Paint().apply { color = Color.White.toArgb(); textSize = 12.sp.toPx(); textAlign = Paint.Align.CENTER; isAntiAlias = true; isFakeBoldText = true }
                )
                drawContext.canvas.nativeCanvas.drawText(
                    rel.relatedName, pos.x, pos.y + nodeRadius * 0.85f + 10.dp.toPx(),
                    Paint().apply { color = TextMuted.toArgb(); textSize = 9.sp.toPx(); textAlign = Paint.Align.CENTER; isAntiAlias = true }
                )
            }
        }

        Box(
            Modifier.fillMaxSize().pointerInput(directPositions, secondPositions) {
                detectTapGestures { offset ->
                    val hitR = 28.dp.toPx()
                    directPositions.firstOrNull { (pos, _) -> (pos - offset).getDistance() < hitR }?.let {
                        onOpen(it.second.relatedId); return@detectTapGestures
                    }
                    secondPositions.firstOrNull { (pos, _) -> (pos - offset).getDistance() < hitR }?.let {
                        onOpen(it.second.relatedId); return@detectTapGestures
                    }
                }
            }
        )
    }
}

// ==================== 通用组件 ====================

@Composable
private fun EvaluationEditRow(
    eval: CustomerEvaluation,
    evals: SnapshotStateList<CustomerEvaluation>,
    onChange: (String, Int) -> Unit,
    onDelete: () -> Unit
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragOffset by remember { mutableStateOf(0f) }
    var rowHeightPx by remember { mutableStateOf(0f) }
    val density = LocalDensity.current
    val spacingPx = with(density) { 8.dp.toPx() }

    Surface(
        modifier = Modifier.fillMaxWidth()
            .onSizeChanged { rowHeightPx = it.height.toFloat() }
            .zIndex(if (isDragging) 1f else 0f)
            .graphicsLayer { translationY = dragOffset; if (isDragging) { shadowElevation = 8.dp.toPx(); alpha = 0.9f } },
        shape = RoundedCornerShape(14.dp), color = CardBgDark,
        border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.size(40.dp).pointerInput(eval.id) {
                        detectVerticalDragGestures(
                            onDragStart = { isDragging = true; dragOffset = 0f },
                            onDragEnd = { isDragging = false; dragOffset = 0f },
                            onDragCancel = { isDragging = false; dragOffset = 0f }
                        ) { change, dragAmount ->
                            change.consume(); dragOffset += dragAmount
                            val currentIndex = evals.indexOfFirst { it.id == eval.id }
                            if (currentIndex < 0) return@detectVerticalDragGestures
                            val step = if (rowHeightPx > 0f) rowHeightPx + spacingPx else 90.dp.toPx()
                            val threshold = step / 2f
                            when {
                                dragOffset > threshold && currentIndex < evals.lastIndex -> {
                                    val moved = evals.removeAt(currentIndex); evals.add(currentIndex + 1, moved); dragOffset -= step
                                }
                                dragOffset < -threshold && currentIndex > 0 -> {
                                    val moved = evals.removeAt(currentIndex); evals.add(currentIndex - 1, moved); dragOffset += step
                                }
                            }
                        }
                    },
                    contentAlignment = Alignment.Center
                ) { Icon(Icons.Default.Menu, contentDescription = "拖动排序", tint = TextMuted) }

                OutlinedTextField(
                    value = eval.name, onValueChange = { onChange(it, eval.level) },
                    modifier = Modifier.weight(1f), label = { Text("评估项目", style = TextStyle(fontSize = 12.sp)) },
                    singleLine = true, shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = NeonRed, unfocusedBorderColor = OutlineGrey,
                        focusedTextColor = TextMain, unfocusedTextColor = TextMain,
                        focusedContainerColor = SpaceGrey, unfocusedContainerColor = SpaceGrey, cursorColor = NeonRed
                    )
                )
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, contentDescription = "删除", tint = NeonRed) }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("等级", style = TextStyle(fontSize = 12.sp), color = TextMuted, modifier = Modifier.width(34.dp))
                LevelSelector(level = eval.level, modifier = Modifier.weight(1f)) { onChange(eval.name, it) }
                Spacer(Modifier.width(10.dp))
                Text("${eval.level}", color = levelColor(eval.level), fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.width(24.dp))
            }
        }
    }
}

@Composable
private fun LevelBar(level: Int, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        (1..10).forEach { i ->
            Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(if (i <= level) levelColor(i) else OutlineGrey))
        }
    }
}

@Composable
private fun LevelSelector(level: Int, modifier: Modifier = Modifier, onLevelChange: (Int) -> Unit) {
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        (1..10).forEach { i ->
            Box(Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(4.dp)).background(if (i <= level) levelColor(i) else OutlineGrey).clickable { onLevelChange(i) })
        }
    }
}

@Composable
private fun MediaEditCard(media: CustomerMedia, onChange: (String) -> Unit, onDelete: () -> Unit) {
    val isAudio = media.type == "audio"
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = CardBgDark,
        border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (isAudio) Icons.Default.PlayArrow else Icons.Default.PlayCircle, contentDescription = null, tint = NeonRed)
                Spacer(Modifier.width(8.dp))
                Text(if (isAudio) "音频文件" else "视频文件", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = TextMain, modifier = Modifier.weight(1f))
                IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, contentDescription = "删除", tint = NeonRed) }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = media.caption, onValueChange = onChange, modifier = Modifier.fillMaxWidth(),
                label = { Text("添加注释说明") }, minLines = 1, maxLines = 4, shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextMain, unfocusedTextColor = TextMain, focusedBorderColor = NeonRed, unfocusedBorderColor = OutlineGrey, cursorColor = NeonRed)
            )
        }
    }
}

@Composable
private fun TagEditRow(
    tag: TagEdit, tags: SnapshotStateList<TagEdit>,
    onUpdate: (String, String) -> Unit, onDelete: () -> Unit
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragOffset by remember { mutableStateOf(0f) }
    var rowHeightPx by remember { mutableStateOf(0f) }
    val density = LocalDensity.current
    val spacingPx = with(density) { 8.dp.toPx() }

    Row(
        modifier = Modifier.fillMaxWidth()
            .onSizeChanged { rowHeightPx = it.height.toFloat() }
            .zIndex(if (isDragging) 1f else 0f)
            .graphicsLayer { translationY = dragOffset; if (isDragging) { shadowElevation = 8.dp.toPx(); alpha = 0.9f } }
            .background(CardBgDark, RoundedCornerShape(12.dp)).padding(4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier.size(40.dp).pointerInput(tag.id) {
                detectVerticalDragGestures(
                    onDragStart = { isDragging = true; dragOffset = 0f },
                    onDragEnd = { isDragging = false; dragOffset = 0f },
                    onDragCancel = { isDragging = false; dragOffset = 0f }
                ) { change, dragAmount ->
                    change.consume(); dragOffset += dragAmount
                    val currentIndex = tags.indexOfFirst { it.id == tag.id }
                    if (currentIndex < 0) return@detectVerticalDragGestures
                    val step = if (rowHeightPx > 0f) rowHeightPx + spacingPx else 70.dp.toPx()
                    val threshold = step / 2f
                    when {
                        dragOffset > threshold && currentIndex < tags.lastIndex -> {
                            val moved = tags.removeAt(currentIndex); tags.add(currentIndex + 1, moved); dragOffset -= step
                        }
                        dragOffset < -threshold && currentIndex > 0 -> {
                            val moved = tags.removeAt(currentIndex); tags.add(currentIndex - 1, moved); dragOffset += step
                        }
                    }
                }
            },
            contentAlignment = Alignment.Center
        ) { Icon(Icons.Default.Menu, contentDescription = "拖动排序", tint = TextMuted) }

        OutlinedTextField(value = tag.label, onValueChange = { onUpdate(it, tag.value) }, modifier = Modifier.width(90.dp),
            label = { Text("标签", style = TextStyle(fontSize = 12.sp)) }, singleLine = true, shape = RoundedCornerShape(10.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonRed, unfocusedBorderColor = OutlineGrey, focusedTextColor = TextMain, unfocusedTextColor = TextMain, focusedContainerColor = SpaceGrey, unfocusedContainerColor = SpaceGrey))
        OutlinedTextField(value = tag.value, onValueChange = { onUpdate(tag.label, it) }, modifier = Modifier.weight(1f),
            label = { Text("内容", style = TextStyle(fontSize = 12.sp)) }, singleLine = true, shape = RoundedCornerShape(10.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = NeonRed, unfocusedBorderColor = OutlineGrey, focusedTextColor = TextMain, unfocusedTextColor = TextMain, focusedContainerColor = SpaceGrey, unfocusedContainerColor = SpaceGrey))
        IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, contentDescription = "删除", tint = NeonRed) }
    }
}

@Composable
private fun PhotoEditCard(photo: CustomerPhoto, onChange: (String) -> Unit, onDelete: () -> Unit) {
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = CardBgDark,
        border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)) {
        Column(Modifier.padding(10.dp)) {
            PhotoBox(photo.uri, Modifier.fillMaxWidth().height(220.dp), RoundedCornerShape(16.dp), ContentScale.Fit)
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(value = photo.caption, onValueChange = onChange, modifier = Modifier.fillMaxWidth(),
                label = { Text("图片注释") }, minLines = 1, maxLines = 4, shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedTextColor = TextMain, unfocusedTextColor = TextMain, focusedBorderColor = NeonRed, unfocusedBorderColor = OutlineGrey, cursorColor = NeonRed))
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
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = CardBgDark,
        border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey), shadowElevation = 4.dp) {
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
        Row(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain),
                border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)) { Text("返回") }
            Button(onClick = onEdit, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = NeonRed, contentColor = Color.White)) { Text("修改") }
        }
    }
}

@Composable
private fun EditBottomBar(onCancel: () -> Unit, onSave: () -> Unit, saving: Boolean, canSave: Boolean) {
    Surface(color = CardBgDark, shadowElevation = 12.dp) {
        Row(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(16.dp),
                enabled = !saving, colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain, disabledContentColor = TextMuted),
                border = androidx.compose.foundation.BorderStroke(1.dp, OutlineGrey)) { Text("取消") }
            Button(onClick = onSave, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(16.dp),
                enabled = canSave, colors = ButtonDefaults.buttonColors(containerColor = NeonRed, contentColor = Color.White, disabledContainerColor = NeonRedDark, disabledContentColor = TextMuted)) {
                if (saving) CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                else Text("保存")
            }
        }
    }
}
