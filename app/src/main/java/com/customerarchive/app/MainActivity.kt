package com.customerarchive.app

import android.graphics.drawable.GradientDrawable
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.ComponentActivity
import android.os.Bundle
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.*
import android.text.Editable
import android.text.TextWatcher
import org.json.JSONArray
import org.json.JSONObject

data class Customer(
    val id: Long = 0,
    var name: String = "",
    var photo: String = "",
    var tags: MutableList<Pair<String, String>> = mutableListOf(),
    var note: String = ""
)

class DbHelper(context: Context) : SQLiteOpenHelper(context, "customers.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE customers (id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, photo TEXT, tags TEXT, note TEXT)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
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
    fun save(item: Customer): Long {
        val arr = JSONArray()
        item.tags.forEach { (label, value) -> arr.put(JSONObject().put("label", label).put("value", value)) }
        val values = ContentValues().apply {
            put("name", item.name); put("photo", item.photo); put("tags", arr.toString()); put("note", item.note)
        }
        return if (item.id == 0L) writableDatabase.insert("customers", null, values)
        else { writableDatabase.update("customers", values, "id=?", arrayOf(item.id.toString())); item.id }
    }
    fun delete(id: Long) { writableDatabase.delete("customers", "id=?", arrayOf(id.toString())) }
}

class MainActivity : ComponentActivity() {
    private lateinit var db: DbHelper
    private lateinit var root: LinearLayout
    private var selectedPhoto = ""
    private var editingId = 0L
    private val tagRows = mutableListOf<Pair<EditText, EditText>>()
    private val black = Color.BLACK
    private val line = 0xFF222222.toInt()
    private val white = Color.WHITE
    private var currentPhoto: ImageView? = null

    private val photoPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            selectedPhoto = uri.toString()
            currentPhoto?.setImageURI(uri)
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

    private fun base(): LinearLayout {
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(white) }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(dp(18) + bars.left, dp(16) + bars.top, dp(18) + bars.right, dp(16) + bars.bottom)
            insets
        }
        return root
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun text(s: String, size: Float, bold: Boolean = false): TextView = TextView(this).apply {
        text = s; textSize = size; setTextColor(black); if (bold) setTypeface(null, Typeface.BOLD); gravity = Gravity.CENTER
    }
    private fun rounded(view: View, radius: Int = 18, stroke: Int = 2) {
        view.background = GradientDrawable().apply {
            setColor(white); cornerRadius = dp(radius).toFloat(); setStroke(dp(stroke), line)
        }
    }
    private fun addButton(label: String, onClick: () -> Unit): TextView = text(label, 22f).apply {
        rounded(this, 28, 2); setPadding(dp(12), dp(8), dp(12), dp(8)); setOnClickListener { onClick() }
    }

    private fun showList(query: String = "") {
        base()
        val search = EditText(this).apply {
            hint = "搜索"; textSize = 21f; gravity = Gravity.CENTER; setSingleLine(true)
            setText(query); rounded(this, 40, 2); setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        root.addView(search, LinearLayout.LayoutParams(-1, dp(58)))
        val scroll = ScrollView(this)
        val grid = GridLayout(this).apply { columnCount = 2; useDefaultMargins = false }
        val items = db.all().filter { it.name.contains(query, true) }
        items.forEach { item ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(9), dp(9), dp(9), dp(9))
                rounded(this, 24, 2); setOnClickListener { showDetail(item, false) }
            }
            val photoFrame = FrameLayout(this).apply { rounded(this, 17, 2); setPadding(dp(3), dp(3), dp(3), dp(3)); clipToOutline = true }
            val photo = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0xFFF5F5F5.toInt())
                try { if (item.photo.isNotBlank()) setImageURI(Uri.parse(item.photo)) } catch (_: Exception) {}
                rounded(this, 10, 0); clipToOutline = true
            }
            photoFrame.addView(photo, FrameLayout.LayoutParams(-1, -1))
            card.addView(photoFrame, LinearLayout.LayoutParams(-1, dp(142)))
            card.addView(text(item.name, 20f).apply { setPadding(0, dp(7), 0, dp(2)) }, LinearLayout.LayoutParams(-1, dp(42)))
            val lp = GridLayout.LayoutParams().apply {
                width = 0; height = dp(206); columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(3), dp(3), dp(9), dp(12))
            }
            grid.addView(card, lp)
        }
        scroll.addView(grid)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val footer = FrameLayout(this)
        val add = TextView(this).apply {
            text = "+"; textSize = 42f; gravity = Gravity.CENTER; setTextColor(black)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(white); setStroke(dp(2), line) }
            setOnClickListener { showDetail(null, false) }
        }
        footer.addView(add, FrameLayout.LayoutParams(dp(66), dp(66), Gravity.END or Gravity.CENTER_VERTICAL))
        root.addView(footer, LinearLayout.LayoutParams(-1, dp(76)))
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { showList(s?.toString() ?: "") }
            override fun afterTextChanged(s: Editable?) {}
        })
        setContentView(root)
    }

    private fun showDetail(item: Customer?, editing: Boolean) {
        editingId = item?.id ?: 0L
        selectedPhoto = item?.photo ?: ""
        tagRows.clear()
        currentPhoto = null
        base()
        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val photoFrame = FrameLayout(this).apply {
            rounded(this, 13, 2); setPadding(dp(3), dp(3), dp(3), dp(3)); clipToOutline = true
        }
        val photo = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; setBackgroundColor(0xFFF5F5F5.toInt())
            try { if (selectedPhoto.isNotBlank()) setImageURI(Uri.parse(selectedPhoto)) } catch (_: Exception) {}
            rounded(this, 10, 0); clipToOutline = true
            if (editing) setOnClickListener { photoPicker.launch(arrayOf("image/*")) }
        }
        currentPhoto = photo
        photoFrame.addView(photo, FrameLayout.LayoutParams(-1, -1))
        body.addView(photoFrame, LinearLayout.LayoutParams(dp(230), dp(230)).apply { gravity = Gravity.CENTER; bottomMargin = dp(18) })

        if (editing) {
            val nameInput = labelledInput("姓名", item?.name ?: "")
            val nameEdit = nameInput.getChildAt(1) as EditText
            body.addView(nameInput, LinearLayout.LayoutParams(-1, dp(58)).apply { bottomMargin = dp(12) })
            val tags = item?.tags ?: mutableListOf()
            if (tags.isNotEmpty()) tags.forEach { addTagRow(body, it.first, it.second, true) }
            else {
                addTagRow(body, "资料1", "", true)
                addTagRow(body, "资料2", "", true)
                addTagRow(body, "资料3", "", true)
            }
            body.addView(addButton("添加更多资料") { addTagRow(body, "新资料", "", true) }.apply {
                textSize = 18f; gravity = Gravity.CENTER; setPadding(dp(8), dp(8), dp(8), dp(8))
            }, LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(10) })
            body.addView(text("人物详情", 20f).apply { gravity = Gravity.LEFT; setPadding(dp(10), dp(18), 0, dp(6)) })
            val note = EditText(this).apply {
                hint = "填写人物详情"; textSize = 18f; gravity = Gravity.TOP; minLines = 5
                setText(item?.note ?: ""); rounded(this, 12, 2); setPadding(dp(12), dp(12), dp(12), dp(12))
            }
            body.addView(note, LinearLayout.LayoutParams(-1, dp(180)))
            scroll.addView(body)
            root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

            val footer = FrameLayout(this)
            val cancel = addButton("取消") { showDetail(item, false) }
            footer.addView(cancel, FrameLayout.LayoutParams(dp(112), dp(54), Gravity.START or Gravity.CENTER_VERTICAL))
            val save = addButton("保存") {
                val name = nameEdit.text.toString().trim()
                if (name.isBlank()) { Toast.makeText(this@MainActivity, "请填写姓名", Toast.LENGTH_SHORT).show(); return@addButton }
                val newTags = tagRows.map { it.first.text.toString().trim() to it.second.text.toString().trim() }
                    .filter { it.first.isNotBlank() }
                db.save(Customer(editingId, name, selectedPhoto, newTags.toMutableList(), note.text.toString()))
                showList()
            }
            footer.addView(save, FrameLayout.LayoutParams(dp(112), dp(54), Gravity.END or Gravity.CENTER_VERTICAL))
            root.addView(footer, LinearLayout.LayoutParams(-1, dp(62)))
        } else {
            body.addView(readOnlyField("姓名", item?.name ?: ""), LinearLayout.LayoutParams(-1, dp(58)).apply { bottomMargin = dp(12) })
            val tags = item?.tags ?: mutableListOf()
            if (tags.isNotEmpty()) tags.forEach { addTagRow(body, it.first, it.second, false) }
            else {
                addTagRow(body, "资料1", "", false)
                addTagRow(body, "资料2", "", false)
                addTagRow(body, "资料3", "", false)
            }
            body.addView(text("人物详情", 20f).apply { gravity = Gravity.LEFT; setPadding(dp(10), dp(18), 0, dp(6)) })
            val noteView = TextView(this).apply {
                text = item?.note?.ifBlank { "暂无内容" } ?: "暂无内容"; textSize = 18f; setTextColor(black)
                gravity = Gravity.TOP or Gravity.START; setPadding(dp(12), dp(12), dp(12), dp(12))
            }
            body.addView(noteView, LinearLayout.LayoutParams(-1, dp(150)))
            scroll.addView(body)
            root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

            val footer = FrameLayout(this)
            val back = addButton("返回") { showList() }
            footer.addView(back, FrameLayout.LayoutParams(dp(112), dp(54), Gravity.START or Gravity.CENTER_VERTICAL))
            val modify = addButton("修改") { showDetail(item, true) }
            footer.addView(modify, FrameLayout.LayoutParams(dp(112), dp(54), Gravity.END or Gravity.CENTER_VERTICAL))
            root.addView(footer, LinearLayout.LayoutParams(-1, dp(62)))
        }
        setContentView(root)
    }

    private fun readOnlyField(label: String, value: String): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(text(label, 18f), LinearLayout.LayoutParams(dp(88), dp(60)))
        row.addView(TextView(this).apply {
            text = value; textSize = 18f; setTextColor(black); gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, dp(10), 0)
        }, LinearLayout.LayoutParams(0, dp(60), 1f))
        return row
    }

    private fun labelledInput(label: String, value: String): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(text(label, 18f), LinearLayout.LayoutParams(dp(88), dp(60)))
        val edit = EditText(this).apply {
            setText(value); textSize = 18f; setSingleLine(true); hint = "请输入"
            setPadding(dp(10), 0, dp(10), 0); rounded(this, 4, 2)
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
        val l = EditText(this).apply {
            setText(label)
            textSize = 17f
            gravity = Gravity.CENTER
            setPadding(dp(3), 0, dp(3), 0)
            minHeight = 0
            includeFontPadding = false
            rounded(this, 3, 2)
        }

        val v = EditText(this).apply {
            setText(value)
            textSize = 17f
            hint = "填写内容"
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(8), 0)
            minHeight = 0
            includeFontPadding = false
            rounded(this, 3, 2)
        }

        row.addView(l, LinearLayout.LayoutParams(dp(105), dp(48)))
        row.addView(v, LinearLayout.LayoutParams(0, dp(48), 1f))
        tagRows.add(l to v)

    } else {
        row.addView(TextView(this).apply {
            text = label
            textSize = 17f
            setTextColor(black)
            gravity = Gravity.CENTER
            includeFontPadding = false
        }, LinearLayout.LayoutParams(dp(105), dp(48)))

        row.addView(TextView(this).apply {
            text = value.ifBlank { "—" }
            textSize = 17f
            setTextColor(black)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(8), 0)
            includeFontPadding = false
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
    }

    parent.addView(
        row,
        LinearLayout.LayoutParams(-1, dp(54)).apply {
            bottomMargin = dp(4)
        }
    )
}
}
