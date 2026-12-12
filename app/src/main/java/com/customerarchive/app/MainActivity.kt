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
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.json.JSONArray
import org.json.JSONObject

// 客户资料数据结构
data class Customer(
    val id: Long = 0,
    var name: String = "",
    var photo: String = "",
    var tags: MutableList<Pair<String, String>> = mutableListOf(),
    var note: String = ""
)

// SQLite 本地数据库：保留原有 customers.db 和字段，避免旧资料丢失
class DbHelper(context: Context) : SQLiteOpenHelper(context, "customers.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE customers (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, photo TEXT, tags TEXT, note TEXT)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // 当前版本不需要迁移；不要删除旧表。
    }

    fun all(): MutableList<Customer> {
        val result = mutableListOf<Customer>()
        readableDatabase.rawQuery("SELECT * FROM customers ORDER BY id DESC", null).use { cursor ->
            while (cursor.moveToNext()) {
                val tags = mutableListOf<Pair<String, String>>()
                try {
                    val array = JSONArray(cursor.getString(3) ?: "[]")
                    for (i in 0 until array.length()) {
                        val obj = array.getJSONObject(i)
                        tags.add(obj.optString("label") to obj.optString("value"))
                    }
                } catch (_: Exception) {
                    // 单条标签数据损坏时，不影响其他客户资料读取。
                }
                result.add(
                    Customer(
                        id = cursor.getLong(0),
                        name = cursor.getString(1) ?: "",
                        photo = cursor.getString(2) ?: "",
                        tags = tags,
                        note = cursor.getString(4) ?: ""
                    )
                )
            }
        }
        return result
    }

    fun save(customer: Customer): Long {
        val array = JSONArray()
        customer.tags.forEach { (label, value) ->
            array.put(JSONObject().put("label", label).put("value", value))
        }
        val values = ContentValues().apply {
            put("name", customer.name)
            put("photo", customer.photo)
            put("tags", array.toString())
            put("note", customer.note)
        }
        return if (customer.id == 0L) {
            writableDatabase.insert("customers", null, values)
        } else {
            writableDatabase.update("customers", values, "id=?", arrayOf(customer.id.toString()))
            customer.id
        }
    }

    fun delete(id: Long) {
        writableDatabase.delete("customers", "id=?", arrayOf(id.toString()))
    }
}

class MainActivity : ComponentActivity() {
    private lateinit var db: DbHelper
    private lateinit var root: LinearLayout
    private var selectedPhoto: String = ""
    private var editingId: Long = 0L
    private var nameEdit: EditText? = null
    private var currentDetailPhoto: ImageView? = null
    private val tagRows = mutableListOf<Pair<EditText, EditText>>()

    private val black = Color.BLACK
    private val line = 0xFF222222.toInt()
    private val white = Color.WHITE

    // 仅详情页会调用照片选择器；选中后立即预览，保存时写入数据库。
    private val photoPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
                // 某些文件提供器不支持持久授权，但仍尝试显示当前图片。
            }
            selectedPhoto = uri.toString()
            currentDetailPhoto?.setImageURI(uri)
        }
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
        showList()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun base(): LinearLayout {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(white)
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(
                dp(18) + bars.left,
                dp(16) + bars.top,
                dp(18) + bars.right,
                dp(16) + bars.bottom
            )
            insets
        }
        return root
    }

    private fun text(value: String, size: Float, bold: Boolean = false): TextView {
        return TextView(this).apply {
            text = value
            textSize = size
            setTextColor(black)
            if (bold) setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
    }

    private fun outlineDrawable(radiusDp: Int, strokeDp: Int = 2): GradientDrawable {
        return GradientDrawable().apply {
            setColor(white)
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(strokeDp), line)
        }
    }

    private fun rounded(view: View, radius: Int = 18, stroke: Int = 2) {
        view.background = outlineDrawable(radius, stroke)
    }

    private fun addButton(label: String, onClick: () -> Unit): TextView {
        return text(label, 20f).apply {
            rounded(this, 16, 2)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener { onClick() }
        }
    }

    // 主页：点整张客户卡片或照片都进入详情页，不打开相册。
    private fun showList(query: String = "") {
        base()

        val search = EditText(this).apply {
            hint = "搜索客户"
            textSize = 20f
            gravity = Gravity.CENTER
            setSingleLine(true)
            setText(query)
            rounded(this, 40, 2)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        root.addView(search, LinearLayout.LayoutParams(-1, dp(58)))

        val scroll = ScrollView(this)
        val grid = GridLayout(this).apply {
            columnCount = 2
            useDefaultMargins = false
        }

        val customers = db.all().filter { it.name.contains(query, ignoreCase = true) }
        customers.forEach { customer ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(9), dp(9), dp(9), dp(9))
                rounded(this, 24, 2)
                setOnClickListener { showDetail(customer) }
            }

            val photoFrame = FrameLayout(this).apply {
                background = outlineDrawable(13, 2)
                setPadding(dp(3), dp(3), dp(3), dp(3))
                clipToOutline = true
                isClickable = true
                setOnClickListener { showDetail(customer) }
            }
            val photo = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(0xFFF5F5F5.toInt())
                if (customer.photo.isNotBlank()) {
                    try {
                        setImageURI(Uri.parse(customer.photo))
                    } catch (_: Exception) {
                        setImageDrawable(null)
                    }
                }
                background = GradientDrawable().apply {
                    setColor(0xFFF5F5F5.toInt())
                    cornerRadius = dp(10).toFloat()
                }
                clipToOutline = true
                // 明确绑定主页照片点击：进入客户详情，不弹出相册。
                setOnClickListener { showDetail(customer) }
            }
            photoFrame.addView(photo, FrameLayout.LayoutParams(-1, -1))
            card.addView(photoFrame, LinearLayout.LayoutParams(-1, dp(142)))

            card.addView(
                text(customer.name, 20f),
                LinearLayout.LayoutParams(-1, dp(42))
            )

            val gridParams = GridLayout.LayoutParams().apply {
                width = 0
                height = dp(206)
                columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(3), dp(3), dp(9), dp(12))
            }
            grid.addView(card, gridParams)
        }

        scroll.addView(grid)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // 右下角圆形添加按钮，不占据整条底栏。
        val footer = FrameLayout(this)
        val add = TextView(this).apply {
            text = "+"
            textSize = 42f
            gravity = Gravity.CENTER
            setTextColor(black)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(white)
                setStroke(dp(2), line)
            }
            setOnClickListener { showDetail(null) }
        }
        footer.addView(
            add,
            FrameLayout.LayoutParams(dp(66), dp(66), Gravity.END or Gravity.CENTER_VERTICAL)
        )
        root.addView(footer, LinearLayout.LayoutParams(-1, dp(76)))

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val newQuery = s?.toString() ?: ""
                if (newQuery != query) showList(newQuery)
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        setContentView(root)
    }

    // 详情页：点照片才打开相册；选中后即时预览，保存时更新客户记录。
    private fun showDetail(customer: Customer?) {
        editingId = customer?.id ?: 0L
        selectedPhoto = customer?.photo ?: ""
        tagRows.clear()
        nameEdit = null
        currentDetailPhoto = null

        base()
        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val photoFrame = FrameLayout(this).apply {
            background = outlineDrawable(17, 2)
            setPadding(dp(3), dp(3), dp(3), dp(3))
            clipToOutline = true
        }
        val photo = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(0xFFF5F5F5.toInt())
            if (selectedPhoto.isNotBlank()) {
                try {
                    setImageURI(Uri.parse(selectedPhoto))
                } catch (_: Exception) {
                    setImageDrawable(null)
                }
            }
            background = GradientDrawable().apply {
                setColor(0xFFF5F5F5.toInt())
                cornerRadius = dp(14).toFloat()
            }
            clipToOutline = true
            // 只有详情页照片打开系统相册。
            setOnClickListener { photoPicker.launch(arrayOf("image/*")) }
        }
        currentDetailPhoto = photo
        photoFrame.addView(photo, FrameLayout.LayoutParams(-1, -1))
        body.addView(
            photoFrame,
            LinearLayout.LayoutParams(dp(230), dp(230)).apply {
                gravity = Gravity.CENTER
                bottomMargin = dp(18)
            }
        )

        // 姓名输入框：与自定义资料栏采用同样的方框边框样式。
        val nameRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        nameRow.addView(text("姓名", 18f), LinearLayout.LayoutParams(dp(88), dp(58)))
        val nameField = EditText(this).apply {
            setText(customer?.name ?: "")
            textSize = 18f
            setSingleLine(true)
            hint = "请输入姓名"
            setPadding(dp(10), 0, dp(10), 0)
            rounded(this, 3, 2)
        }
        nameEdit = nameField
        nameRow.addView(nameField, LinearLayout.LayoutParams(0, dp(58), 1f))
        body.addView(
            nameRow,
            LinearLayout.LayoutParams(-1, dp(68)).apply {
                bottomMargin = dp(4)
            }
        )

        val existingTags = customer?.tags ?: mutableListOf()
        if (existingTags.isEmpty()) {
            addTagRow(body, "资料1", "")
            addTagRow(body, "资料2", "")
            addTagRow(body, "资料3", "")
        } else {
            existingTags.forEach { (label, value) -> addTagRow(body, label, value) }
        }

        body.addView(
            addButton("＋ 添加自定义标签") { addTagRow(body, "新标签", "") }.apply {
                textSize = 18f
                setPadding(dp(8), dp(8), dp(8), dp(8))
            },
            LinearLayout.LayoutParams(-1, dp(54)).apply {
                topMargin = dp(10)
            }
        )

        body.addView(
            text("人物详情", 20f).apply {
                gravity = Gravity.LEFT
                setPadding(dp(10), dp(18), 0, dp(6))
            }
        )
        val note = EditText(this).apply {
            hint = "填写人物详情"
            textSize = 18f
            gravity = Gravity.TOP
            minLines = 5
            setText(customer?.note ?: "")
            rounded(this, 12, 2)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        body.addView(note, LinearLayout.LayoutParams(-1, dp(180)))

        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        actions.addView(
            addButton("返回") { showList() },
            LinearLayout.LayoutParams(0, dp(54), 1f)
        )
        actions.addView(
            addButton("保存") {
                val name = nameEdit?.text?.toString()?.trim().orEmpty()
                if (name.isBlank()) {
                    Toast.makeText(this@MainActivity, "请填写姓名", Toast.LENGTH_SHORT).show()
                    return@addButton
                }
                val newTags = tagRows.map {
                    it.first.text.toString().trim() to it.second.text.toString().trim()
                }.filter { it.first.isNotBlank() }

                db.save(
                    Customer(
                        id = editingId,
                        name = name,
                        photo = selectedPhoto,
                        tags = newTags.toMutableList(),
                        note = note.text.toString()
                    )
                )
                showList()
            },
            LinearLayout.LayoutParams(0, dp(54), 1f)
        )

        if (customer != null) {
            actions.addView(
                addButton("删除") {
                    android.app.AlertDialog.Builder(this)
                        .setMessage("确定删除这位客户吗？")
                        .setNegativeButton("取消", null)
                        .setPositiveButton("删除") { _, _ ->
                            db.delete(customer.id)
                            showList()
                        }
                        .show()
                },
                LinearLayout.LayoutParams(0, dp(54), 1f)
            )
        }
        root.addView(actions, LinearLayout.LayoutParams(-1, dp(58)))
        setContentView(root)
    }

    private fun addTagRow(parent: LinearLayout, label: String, value: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(5), 0, dp(5))
        }
        val labelEdit = EditText(this).apply {
            setText(label)
            textSize = 17f
            gravity = Gravity.CENTER
            setSingleLine(true)
            setPadding(dp(3), 0, dp(3), 0)
            rounded(this, 3, 2)
        }
        val valueEdit = EditText(this).apply {
            setText(value)
            textSize = 17f
            hint = "填写内容"
            setPadding(dp(8), 0, dp(8), 0)
            rounded(this, 3, 2)
        }
        row.addView(labelEdit, LinearLayout.LayoutParams(dp(105), dp(58)))
        row.addView(valueEdit, LinearLayout.LayoutParams(0, dp(58), 1f))
        parent.addView(row, LinearLayout.LayoutParams(-1, dp(68)))
        tagRows.add(labelEdit to valueEdit)
    }
}
