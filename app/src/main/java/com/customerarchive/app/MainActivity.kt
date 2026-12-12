package com.customerarchive.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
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
        } finally {
            db.endTransaction()
        }
    }

    fun delete(id: Long) {
        writableDatabase.delete("customer_photos", "customer_id=?", arrayOf(id.toString()))
        writableDatabase.delete("customers", "id=?", arrayOf(id.toString()))
    }
}

class MainActivity : ComponentActivity() {
    private lateinit var db: DbHelper
    private lateinit var root: LinearLayout
    private var selectedPhoto = ""
    private var editingId = 0L
    private val tagRows = mutableListOf<Pair<EditText, EditText>>()
    private val detailPhotos = mutableListOf<CustomerPhoto>()
    private val photoCaptionInputs = mutableListOf<Pair<Int, EditText>>()
    private var currentPhoto: ImageView? = null
    private var photoListContainer: LinearLayout? = null
    private var isDetailPage = false

    private val photoPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {}
            selectedPhoto = uri.toString()
            currentPhoto?.setImageURI(uri)
        }
    }

    private val multiplePhotoPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.forEach { uri ->
            try {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {}
            val value = uri.toString()
            if (detailPhotos.none { it.uri == value }) detailPhotos.add(CustomerPhoto(value, ""))
        }
        renderPhotoRows()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        db = DbHelper(this)

        // 使用 AndroidX 返回分发器接管系统返回键和系统边缘返回手势。
        // 详情页返回主列表；主列表才执行正常退出。
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (isDetailPage) {
                    showList(swipeBack = true)
                } else {
                    finish()
                }
            }
        })
        showList()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    // 降低惯性速度，让列表停止得更柔和，形成更明显的阻尼感。
    private inner class DampedScrollView(context: Context) : ScrollView(context) {
        override fun fling(velocityY: Int) {
            super.fling((velocityY * 0.62f).toInt())
        }
    }

    private fun showDetailPage(view: View, originView: View? = null) {
        // 在切换内容前记录被点击卡片的位置，供展开动画使用。
        val origin = IntArray(2)
        val originWidth = originView?.width ?: 0
        val originHeight = originView?.height ?: 0
        val hasOrigin = originView != null
        if (originView != null) originView.getLocationOnScreen(origin)

        setContentView(view)
        view.post {
            if (hasOrigin && view.width > 0 && view.height > 0) {
                val screen = IntArray(2)
                view.getLocationOnScreen(screen)
                val centerX = (origin[0] + (originWidth / 2) - screen[0]).coerceIn(0, view.width)
                val centerY = (origin[1] + (originHeight / 2) - screen[1]).coerceIn(0, view.height)
                val farX = maxOf(centerX, view.width - centerX).toFloat()
                val farY = maxOf(centerY, view.height - centerY).toFloat()
                val endRadius = kotlin.math.hypot(farX.toDouble(), farY.toDouble()).toFloat()
                view.alpha = 1f
                view.scaleX = 1f
                view.scaleY = 1f
                val reveal = android.view.ViewAnimationUtils.createCircularReveal(
                    view, centerX, centerY, dp(28).toFloat(), endRadius
                )
                reveal.duration = 420L
                reveal.interpolator = android.view.animation.DecelerateInterpolator(1.6f)
                reveal.start()
            } else {
                view.alpha = 0f
                view.translationY = dp(14).toFloat()
                view.scaleX = 0.985f
                view.scaleY = 0.985f
                view.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setDuration(300)
                    .setInterpolator(android.view.animation.DecelerateInterpolator(1.5f))
                    .start()
            }
        }
    }

    private fun base(): LinearLayout {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFFECE9E3.toInt())
            clipToPadding = false
            clipChildren = false
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(dp(18) + bars.left, dp(16) + bars.top, dp(18) + bars.right, dp(16) + bars.bottom)
            insets
        }
        return root
    }

    private fun text(s: String, size: Float, bold: Boolean = false): TextView = TextView(this).apply {
        text = s
        textSize = size
        setTextColor(Color.BLACK)
        if (bold) setTypeface(null, Typeface.BOLD)
        gravity = Gravity.CENTER
    }

    private fun rounded(view: View, radius: Int = 18, stroke: Int = 2) {
        view.background = GradientDrawable().apply {
            setColor(0xFFF8F6F1.toInt())
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(stroke.coerceAtLeast(1)), 0xFFD8D2C8.toInt())
        }
    }

    private fun addButton(label: String, onClick: () -> Unit): TextView = text(label, 17f).apply {
        val isPrimary = label == "保存" || label == "修改" || label.startsWith("＋ 添加")
        background = GradientDrawable().apply {
            setColor(if (isPrimary) 0xFF746B60.toInt() else Color.WHITE)
            cornerRadius = dp(16).toFloat()
            setStroke(dp(1), if (isPrimary) 0xFF746B60.toInt() else 0xFFD8D2C8.toInt())
        }
        setTextColor(if (isPrimary) Color.WHITE else 0xFF39352F.toInt())
        setPadding(dp(14), dp(9), dp(14), dp(9))
        elevation = dp(2).toFloat()
        isClickable = true
        isFocusable = true
        setOnClickListener {
            animate().scaleX(0.97f).scaleY(0.97f).setDuration(65).withEndAction {
                animate().scaleX(1f).scaleY(1f).setDuration(100).start()
                onClick()
            }.start()
        }
    }

    private fun showPage(view: View) {
        setContentView(view)
        view.alpha = 0f
        view.translationY = dp(10).toFloat()
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(210)
            .start()
    }

    private fun showList(query: String = "", swipeBack: Boolean = false) {
        isDetailPage = false
        base()

        // 搜索栏悬浮在列表上方；列表从搜索栏下方开始滚动。
        val content = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
        }
        val scroll = DampedScrollView(this).apply {
            clipToPadding = false
            clipChildren = false
            setPadding(0, dp(76), 0, dp(96))
            // Android 15 默认的边缘拉伸会在顶部/底部产生大块遮挡感，这里关闭过滚动效果。
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
        }
        val grid = GridLayout(this).apply {
            columnCount = 2
            useDefaultMargins = false
            clipChildren = false
            clipToPadding = false
            // 为卡片左右两侧预留空间，避免阴影被列表边界裁切。
            setPadding(dp(12), dp(12), dp(12), dp(18))
        }
        scroll.addView(grid)
        content.addView(scroll, FrameLayout.LayoutParams(-1, -1))

        val search = EditText(this).apply {
            hint = "搜索客户"
            textSize = 16f
            gravity = Gravity.CENTER_VERTICAL
            setSingleLine(true)
            setText(query)
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFFFFFEFB.toInt(), 0xFFF3F0E9.toInt())
            ).apply {
                cornerRadius = dp(22).toFloat()
                setStroke(dp(1), 0xFFD8D1C6.toInt())
            }
            setPadding(dp(18), dp(8), dp(18), dp(8))
            backgroundTintList = null
            stateListAnimator = null
            outlineProvider = ViewOutlineProvider.BACKGROUND
            elevation = dp(15).toFloat()
            translationZ = dp(6).toFloat()
        }
        content.addView(search, FrameLayout.LayoutParams(-1, dp(54), Gravity.TOP).apply {
            leftMargin = dp(6)
            rightMargin = dp(6)
            topMargin = dp(8)
        })

        fun renderCustomers(filter: String) {
            grid.removeAllViews()
            db.all().filter { it.name.contains(filter, true) }.forEach { item ->
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    background = GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        intArrayOf(0xFFFAF8F3.toInt(), 0xFFF0EDE6.toInt())
                    ).apply {
                        cornerRadius = dp(22).toFloat()
                        setStroke(dp(1), 0xFFD9D3C9.toInt())
                    }
                    stateListAnimator = null
                    outlineProvider = ViewOutlineProvider.BACKGROUND
                    elevation = dp(10).toFloat()
                    translationZ = dp(3).toFloat()
                    foreground = android.graphics.drawable.RippleDrawable(
                        android.content.res.ColorStateList.valueOf(0x228A8174),
                        null,
                        GradientDrawable().apply {
                            setColor(Color.WHITE)
                            cornerRadius = dp(22).toFloat()
                        }
                    )
                    isClickable = true
                    isFocusable = true
                    setOnClickListener {
                        val clickedCard = this
                        animate().scaleX(0.975f).scaleY(0.975f).setDuration(75).withEndAction {
                            showDetail(item, false, clickedCard)
                        }.start()
                    }
                    setOnLongClickListener {
                        android.app.AlertDialog.Builder(this@MainActivity)
                            .setTitle("删除客户")
                            .setMessage("确定删除“${item.name}”及其关联的图片资料吗？此操作无法撤销。")
                            .setNegativeButton("取消", null)
                            .setPositiveButton("删除") { _, _ ->
                                db.delete(item.id)
                                Toast.makeText(this@MainActivity, "已删除 ${item.name}", Toast.LENGTH_SHORT).show()
                                renderCustomers(search.text.toString())
                            }
                            .show()
                        true
                    }
                    setOnTouchListener { view, event ->
                        when (event.action) {
                            android.view.MotionEvent.ACTION_DOWN ->
                                view.animate().scaleX(0.985f).scaleY(0.985f).setDuration(80).start()
                            android.view.MotionEvent.ACTION_UP,
                            android.view.MotionEvent.ACTION_CANCEL ->
                                view.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
                        }
                        false
                    }
                }

                // 照片使用单层圆角边框，边缘清晰，不再出现双重描边或白色夹层。
                val photoFrame = FrameLayout(this).apply {
                    background = GradientDrawable().apply {
                        setColor(0xFFE8E3DA.toInt())
                        cornerRadius = dp(16).toFloat()
                        setStroke(dp(1), 0xFFD2CBC0.toInt())
                    }
                    setPadding(dp(3), dp(3), dp(3), dp(3))
                    clipToOutline = true
                }
                val photo = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(0xFFE8E4DC.toInt())
                    try {
                        if (item.photo.isNotBlank()) setImageURI(Uri.parse(item.photo))
                    } catch (_: Exception) {}
                    background = GradientDrawable().apply {
                        setColor(0xFFE8E4DC.toInt())
                        cornerRadius = dp(13).toFloat()
                    }
                    clipToOutline = true
                }
                photoFrame.addView(photo, FrameLayout.LayoutParams(-1, -1))
                card.addView(photoFrame, LinearLayout.LayoutParams(-1, dp(142)))
                card.addView(text(item.name, 20f).apply {
                    setPadding(dp(2), dp(7), dp(2), dp(2))
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(-1, dp(42)))

                val lp = GridLayout.LayoutParams().apply {
                    width = 0
                    height = dp(206)
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    setMargins(dp(9), dp(7), dp(9), dp(18))
                }
                grid.addView(card, lp)
            }
        }

        renderCustomers(query)

        val add = TextView(this).apply {
            text = "+"
            textSize = 39f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0xFF918779.toInt(), 0xFF6F665B.toInt())
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(1), 0xFFB0A698.toInt())
            }
            elevation = dp(7).toFloat()
            translationZ = dp(2).toFloat()
            stateListAnimator = null
            isClickable = true
            isFocusable = true
            foreground = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33FFFFFF),
                null,
                android.graphics.drawable.ShapeDrawable(android.graphics.drawable.shapes.OvalShape())
            )
            setOnClickListener {
                animate().scaleX(0.9f).scaleY(0.9f).setDuration(70).withEndAction {
                    animate().scaleX(1f).scaleY(1f).setDuration(110).start()
                    showDetail(null, true)
                }.start()
            }
        }
        content.addView(add, FrameLayout.LayoutParams(dp(62), dp(62), Gravity.END or Gravity.BOTTOM).apply {
            marginEnd = dp(8)
            bottomMargin = dp(14)
        })
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))

        // 仅更新网格内容，搜索框本身不重建，焦点和输入光标会保持稳定。
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                renderCustomers(s?.toString().orEmpty())
                scroll.scrollTo(0, 0)
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })
        if (swipeBack) {
            setContentView(root)
            root.alpha = 0.94f
            root.translationX = -dp(34).toFloat()
            root.animate()
                .alpha(1f)
                .translationX(0f)
                .setDuration(240)
                .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f))
                .start()
        } else {
            showPage(root)
        }
    }

    private fun showDetail(item: Customer?, editing: Boolean, originView: View? = null) {
        isDetailPage = true
        editingId = item?.id ?: 0L
        selectedPhoto = item?.photo ?: ""
        tagRows.clear()
        detailPhotos.clear()
        if (item != null && item.id != 0L) detailPhotos.addAll(db.photos(item.id))
        currentPhoto = null
        photoListContainer = null
        base()

        val scroll = object : ScrollView(this) {
            private var downX = 0f
            private var downY = 0f

            override fun dispatchTouchEvent(event: android.view.MotionEvent): Boolean {
                when (event.actionMasked) {
                    android.view.MotionEvent.ACTION_DOWN -> {
                        downX = event.x
                        downY = event.y
                    }
                    android.view.MotionEvent.ACTION_UP -> {
                        val dx = event.x - downX
                        val dy = event.y - downY
                        // 只在详情只读状态下响应从左边缘向右滑动，避免编辑时误丢未保存内容。
                        if (!editing && downX <= dp(48) && dx >= dp(88) && dx > kotlin.math.abs(dy) * 1.35f) {
                            showList(swipeBack = true)
                            return true
                        }
                    }
                }
                return super.dispatchTouchEvent(event)
            }
        }.apply {
            clipToPadding = false
            clipChildren = false
            // 关闭 Android 15 的顶部/底部拉伸回弹，避免边缘出现遮挡块。
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(14))
        }

        val photoFrame = FrameLayout(this).apply {
            rounded(this, 13, 2)
            setPadding(dp(3), dp(3), dp(3), dp(3))
            clipToOutline = true
        }
        val mainPhoto = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(0xFFE8E4DC.toInt())
            try { if (selectedPhoto.isNotBlank()) setImageURI(Uri.parse(selectedPhoto)) } catch (_: Exception) {}
            rounded(this, 10, 0)
            clipToOutline = true
            if (editing) setOnClickListener { photoPicker.launch(arrayOf("image/*")) }
        }
        currentPhoto = mainPhoto
        photoFrame.addView(mainPhoto, FrameLayout.LayoutParams(-1, -1))
        body.addView(photoFrame, LinearLayout.LayoutParams(dp(230), dp(230)).apply {
            gravity = Gravity.CENTER
            bottomMargin = dp(18)
        })

        if (editing) {
            val nameRow = labelledInput("姓名", item?.name ?: "")
            val nameEdit = nameRow.getChildAt(1) as EditText
            body.addView(nameRow, LinearLayout.LayoutParams(-1, dp(58)).apply { bottomMargin = dp(10) })

            body.addView(sectionTitle("资料标签"))
            val tagContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            body.addView(tagContainer)
            if (item?.tags?.isNotEmpty() == true) {
                item.tags.forEach { addTagRow(tagContainer, it.first, it.second, true) }
            } else {
                addTagRow(tagContainer, "资料1", "", true)
                addTagRow(tagContainer, "资料2", "", true)
                addTagRow(tagContainer, "资料3", "", true)
            }
            body.addView(addButton("＋ 添加更多资料") {
                addTagRow(tagContainer, "新资料", "", true)
            }.apply {
                textSize = 17f
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(-1, dp(44)).apply {
                topMargin = dp(4)
                bottomMargin = dp(8)
            })

            body.addView(sectionTitle("人物详情"))
            val noteInput = EditText(this).apply {
                hint = "填写人物详情"
                textSize = 18f
                gravity = Gravity.TOP or Gravity.START
                minLines = 5
                setSingleLine(false)
                isVerticalScrollBarEnabled = false
                setText(item?.note ?: "")
                rounded(this, 14, 1)
                setPadding(dp(14), dp(14), dp(14), dp(14))
                backgroundTintList = android.content.res.ColorStateList.valueOf(0xFFF3F0E9.toInt())
            }
            body.addView(noteInput, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

            body.addView(sectionTitle("图片资料"))
            photoListContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            body.addView(photoListContainer, LinearLayout.LayoutParams(-1, -2))
            renderPhotoRows()
            body.addView(addButton("＋ 添加图片（可多选）") {
                multiplePhotoPicker.launch(arrayOf("image/*"))
            }.apply {
                textSize = 17f
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(-1, dp(48)).apply {
                topMargin = dp(8)
                bottomMargin = dp(12)
            })

            scroll.addView(body)
            root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

            val footer = FrameLayout(this)
            footer.addView(addButton("取消") { showDetail(item, false) },
                FrameLayout.LayoutParams(dp(108), dp(52), Gravity.START or Gravity.CENTER_VERTICAL))
            footer.addView(addButton("保存") {
                val name = nameEdit.text.toString().trim()
                if (name.isBlank()) {
                    Toast.makeText(this@MainActivity, "请填写姓名", Toast.LENGTH_SHORT).show()
                    return@addButton
                }
                photoCaptionInputs.forEach { (index, input) ->
                    if (index in detailPhotos.indices) detailPhotos[index].caption = input.text.toString()
                }
                val newTags = tagRows.map {
                    it.first.text.toString().trim() to it.second.text.toString().trim()
                }.filter { it.first.isNotBlank() }
                val savedId = db.save(Customer(editingId, name, selectedPhoto, newTags.toMutableList(), noteInput.text.toString()))
                if (savedId > 0L) {
                    db.savePhotos(savedId, detailPhotos)
                    showList()
                } else {
                    Toast.makeText(this@MainActivity, "保存失败，请重试", Toast.LENGTH_SHORT).show()
                }
            }, FrameLayout.LayoutParams(dp(108), dp(52), Gravity.END or Gravity.CENTER_VERTICAL))
            root.addView(footer, LinearLayout.LayoutParams(-1, dp(60)))
        } else {
            body.addView(readOnlyField("姓名", item?.name ?: ""), LinearLayout.LayoutParams(-1, dp(58)).apply {
                bottomMargin = dp(10)
            })
            body.addView(sectionTitle("资料标签"))
            val tagContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            body.addView(tagContainer)
            val tags = item?.tags ?: mutableListOf()
            if (tags.isNotEmpty()) tags.forEach { addTagRow(tagContainer, it.first, it.second, false) }
            else {
                addTagRow(tagContainer, "资料1", "", false)
                addTagRow(tagContainer, "资料2", "", false)
                addTagRow(tagContainer, "资料3", "", false)
            }

            body.addView(sectionTitle("人物详情"))
            body.addView(TextView(this).apply {
                text = item?.note?.ifBlank { "暂无内容" } ?: "暂无内容"
                textSize = 18f
                setTextColor(Color.BLACK)
                gravity = Gravity.TOP or Gravity.START
                setPadding(dp(12), dp(12), dp(12), dp(12))
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })

            body.addView(sectionTitle("图片资料"))
            val photosView = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            body.addView(photosView, LinearLayout.LayoutParams(-1, -2))
            renderReadOnlyPhotos(photosView)

            scroll.addView(body)
            root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            val footer = FrameLayout(this)
            footer.addView(addButton("返回") { showList() },
                FrameLayout.LayoutParams(dp(108), dp(52), Gravity.START or Gravity.CENTER_VERTICAL))
            footer.addView(addButton("修改") { showDetail(item, true) },
                FrameLayout.LayoutParams(dp(108), dp(52), Gravity.END or Gravity.CENTER_VERTICAL))
            root.addView(footer, LinearLayout.LayoutParams(-1, dp(60)))
        }
        showDetailPage(root, if (!editing) originView else null)
    }

    private fun sectionTitle(title: String): TextView = text(title, 19f, true).apply {
        gravity = Gravity.START
        setPadding(dp(2), dp(8), 0, dp(8))
    }

    private fun renderPhotoRows() {
        val container = photoListContainer ?: return
        container.removeAllViews()
        photoCaptionInputs.clear()
        detailPhotos.forEachIndexed { index, photo ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), dp(8), dp(8), dp(8))
                rounded(this, 14, 1)
                elevation = dp(2).toFloat()
            }
            val image = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                adjustViewBounds = true
                setBackgroundColor(0xFFF3F0E9.toInt())
                try { setImageURI(Uri.parse(photo.uri)) } catch (_: Exception) {}
            }
            card.addView(image, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
            val caption = EditText(this).apply {
                setText(photo.caption)
                hint = "填写这张图片的说明"
                textSize = 16f
                minLines = 1
                maxLines = 4
                setSingleLine(false)
                gravity = Gravity.TOP or Gravity.START
                setPadding(dp(10), dp(8), dp(10), dp(8))
                rounded(this, 8, 1)
            }
            photoCaptionInputs.add(index to caption)
            card.addView(caption, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
            card.addView(addButton("删除这张图片") {
                if (index in detailPhotos.indices) {
                    detailPhotos.removeAt(index)
                    renderPhotoRows()
                }
            }.apply {
                textSize = 14f
                setPadding(dp(8), dp(5), dp(8), dp(5))
            }, LinearLayout.LayoutParams(-1, dp(38)))
            container.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
    }

    private fun renderReadOnlyPhotos(container: LinearLayout) {
        container.removeAllViews()
        if (detailPhotos.isEmpty()) {
            container.addView(TextView(this).apply {
                text = "暂无图片"
                textSize = 16f
                setTextColor(0xFF777777.toInt())
                setPadding(dp(4), dp(8), dp(4), dp(12))
            })
            return
        }
        detailPhotos.forEach { photo ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), dp(8), dp(8), dp(8))
                rounded(this, 14, 1)
                elevation = dp(2).toFloat()
            }
            val image = ImageView(this).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                adjustViewBounds = true
                setBackgroundColor(0xFFF3F0E9.toInt())
                try { setImageURI(Uri.parse(photo.uri)) } catch (_: Exception) {}
            }
            card.addView(image, LinearLayout.LayoutParams(-1, -2))
            if (photo.caption.isNotBlank()) {
                card.addView(TextView(this).apply {
                    text = photo.caption
                    textSize = 16f
                    setTextColor(Color.BLACK)
                    setPadding(dp(8), dp(10), dp(8), dp(8))
                }, LinearLayout.LayoutParams(-1, -2))
            }
            container.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        }
    }

    private fun readOnlyField(label: String, value: String): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(text(label, 18f), LinearLayout.LayoutParams(dp(88), dp(60)))
        row.addView(TextView(this).apply {
            text = value
            textSize = 18f
            setTextColor(Color.BLACK)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(10), 0)
        }, LinearLayout.LayoutParams(0, dp(60), 1f))
        return row
    }

    private fun labelledInput(label: String, value: String): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(text(label, 18f), LinearLayout.LayoutParams(dp(88), dp(60)))
        val edit = EditText(this).apply {
            setText(value)
            textSize = 18f
            setSingleLine(true)
            hint = "请输入"
            setPadding(dp(10), 0, dp(10), 0)
            rounded(this, 4, 2)
        }
        row.addView(edit, LinearLayout.LayoutParams(0, dp(60), 1f))
        return row
    }

    private fun addTagRow(parent: LinearLayout, label: String, value: String, editable: Boolean) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (editable) {
            val labelInput = EditText(this).apply {
                setText(label)
                textSize = 17f
                gravity = Gravity.CENTER
                setPadding(dp(3), 0, dp(3), 0)
                minHeight = 0
                includeFontPadding = false
                rounded(this, 3, 2)
            }
            val valueInput = EditText(this).apply {
                setText(value)
                textSize = 17f
                hint = "填写内容"
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), 0, dp(8), 0)
                minHeight = 0
                includeFontPadding = false
                rounded(this, 3, 2)
            }
            row.addView(labelInput, LinearLayout.LayoutParams(dp(88), dp(42)))
            row.addView(valueInput, LinearLayout.LayoutParams(0, dp(42), 1f))
            tagRows.add(labelInput to valueInput)
        } else {
            row.addView(TextView(this).apply {
                text = label
                textSize = 17f
                setTextColor(Color.BLACK)
                gravity = Gravity.CENTER
                includeFontPadding = false
            }, LinearLayout.LayoutParams(dp(88), dp(42)))
            row.addView(TextView(this).apply {
                text = value.ifBlank { "—" }
                textSize = 17f
                setTextColor(Color.BLACK)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), 0, dp(8), 0)
                includeFontPadding = false
            }, LinearLayout.LayoutParams(0, dp(42), 1f))
        }
        parent.addView(row, LinearLayout.LayoutParams(-1, dp(44)).apply {
            bottomMargin = dp(1)
        })
    }
}
