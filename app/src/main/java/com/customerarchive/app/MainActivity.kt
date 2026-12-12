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
import android.view.ViewGroup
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
        item.tags.forEach { (label, value) ->
            arr.put(JSONObject().put("label", label).put("value", value))
        }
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

    private val photoPicker = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) {}
            selectedPhoto = uri.toString()
            currentPhoto?.setImageURI(uri)
        }
    }
    private var currentPhoto: ImageView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = DbHelper(this)
        showList()
    }

    private fun base(): LinearLayout {
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(white)
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }
        return root
    }
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun text(s: String, size: Float, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = s; textSize = size; setTextColor(black)
            if (bold) setTypeface(null, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
    private fun rounded(view: View, radius: Int = 18, stroke: Int = 2) {
        val bg = android.graphics.drawable.GradientDrawable().apply {
            setColor(white); cornerRadius = dp(radius).toFloat()
            setStroke(dp(stroke), line)
        }
        view.background = bg
    }
    private fun addButton(label: String, onClick: () -> Unit): TextView =
        text(label, 27f).apply {
            rounded(this, 28, 2)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setOnClickListener { onClick() }
        }
    private fun showList(query: String = "") {
        base()
        val search = EditText(this).apply {
            hint = "搜索"; textSize = 21f; gravity = Gravity.CENTER
            setSingleLine(true); setText(query); rounded(this, 40, 2)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        root.addView(search, LinearLayout.LayoutParams(-1, dp(58)))
        val scroll = ScrollView(this)
        val grid = GridLayout(this).apply { columnCount = 2; useDefaultMargins = false }
        val items = db.all().filter { it.name.contains(query, true) }
        items.forEach { item ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(9), dp(9), dp(9), dp(9))
                rounded(this, 24, 2)
                setOnClickListener { showDetail(item) }
            }
            val photo = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(0xFFF5F5F5.toInt())
                try { if (item.photo.isNotBlank()) setImageURI(Uri.parse(item.photo)) } catch (_: Exception) {}
                if (drawable == null) setImageDrawable(null)
                rounded(this, 7, 2)
            }
            card.addView(photo, LinearLayout.LayoutParams(-1, dp(142)))
            card.addView(text(item.name, 20f).apply { setPadding(0, dp(7), 0, dp(2)) },
                LinearLayout.LayoutParams(-1, dp(42)))
            val lp = GridLayout.LayoutParams().apply {
                width = 0; height = dp(206); columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                setMargins(dp(3), dp(3), dp(9), dp(12))
            }
            grid.addView(card, lp)
        }
        scroll.addView(grid)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(addButton("＋", { showDetail(null) }).apply { gravity = Gravity.CENTER; textSize = 36f },
            LinearLayout.LayoutParams(-1, dp(58)))
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { showList(s?.toString() ?: "") }
            override fun afterTextChanged(s: Editable?) {}
        })
        setContentView(root)
    }

    private fun showDetail(item: Customer?) {
        editingId = item?.id ?: 0L
        selectedPhoto = item?.photo ?: ""
        tagRows.clear()
        base()
        val scroll = ScrollView(this)
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val photo = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(0xFFF5F5F5.toInt())
            try { if (selectedPhoto.isNotBlank()) setImageURI(Uri.parse(selectedPhoto)) } catch (_: Exception) {}
            rounded(this, 8, 2)
            setOnClickListener { photoPicker.launch(arrayOf("image/*")) }
        }
        currentPhoto = photo
        body.addView(photo, LinearLayout.LayoutParams(dp(230), dp(230)).apply { gravity = Gravity.CENTER; bottomMargin = dp(18) })
        body.addView(labelledInput("姓名", item?.name ?: ""))
        val tags = item?.tags ?: mutableListOf()
        tags.forEach { addTagRow(body, it.first, it.second) }
        if (tags.isEmpty()) {
            addTagRow(body, "标签1", "")
            addTagRow(body, "标签2", "")
            addTagRow(body, "标签3", "")
        }
        body.addView(addButton("＋ 添加自定义标签") { addTagRow(body, "新标签", "") }.apply {
            textSize = 18f; gravity = Gravity.CENTER; setPadding(dp(8), dp(8), dp(8), dp(8))
        }, LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(10) })
        body.addView(text("文字说明", 20f).apply { gravity = Gravity.LEFT; setPadding(dp(10), dp(18), 0, dp(6)) })
        val note = EditText(this).apply {
            hint = "填写客户备注…"; textSize = 18f; gravity = Gravity.TOP
            minLines = 5; setText(item?.note ?: ""); rounded(this, 12, 2)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        body.addView(note, LinearLayout.LayoutParams(-1, dp(180)))
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        actions.addView(addButton("返回") { showList() }, LinearLayout.LayoutParams(0, dp(54), 1f))
        actions.addView(addButton("保存") {
            val name = nameInput?.text?.toString()?.trim().orEmpty()
            if (name.isBlank()) { Toast.makeText(this@MainActivity, "请填写姓名", Toast.LENGTH_SHORT).show(); return@addButton }
            val newTags = tagRows.map { it.first.text.toString().trim() to it.second.text.toString().trim() }
                .filter { it.first.isNotBlank() }
            db.save(Customer(editingId, name, selectedPhoto, newTags.toMutableList(), note.text.toString()))
            showList()
        }, LinearLayout.LayoutParams(0, dp(54), 1f))
        if (item != null) actions.addView(addButton("删除") {
            android.app.AlertDialog.Builder(this).setMessage("确定删除这位客户吗？")
                .setNegativeButton("取消", null).setPositiveButton("删除") { _, _ -> db.delete(item.id); showList() }.show()
        }, LinearLayout.LayoutParams(0, dp(54), 1f))
        root.addView(actions, LinearLayout.LayoutParams(-1, dp(58)))
        setContentView(root)
    }

    private var nameInput: EditText? = null
    private fun labelledInput(label: String, value: String): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(text(label, 18f), LinearLayout.LayoutParams(dp(88), dp(60)))
        val edit = EditText(this).apply {
            setText(value); textSize = 18f; setSingleLine(true); hint = "请输入"
            setPadding(dp(10), 0, dp(10), 0); rounded(this, 4, 2)
        }
        nameInput = edit
        row.addView(edit, LinearLayout.LayoutParams(0, dp(60), 1f))
        return row
    }
    private fun addTagRow(parent: LinearLayout, label: String, value: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(5), 0, dp(5))
        }
        val l = EditText(this).apply {
            setText(label); textSize = 17f; gravity = Gravity.CENTER
            setPadding(dp(3), 0, dp(3), 0); rounded(this, 3, 2)
        }
        val v = EditText(this).apply {
            setText(value); textSize = 17f; hint = "填写内容"
            setPadding(dp(8), 0, dp(8), 0); rounded(this, 3, 2)
        }
        row.addView(l, LinearLayout.LayoutParams(dp(105), dp(58)))
        row.addView(v, LinearLayout.LayoutParams(0, dp(58), 1f))
        parent.addView(row, LinearLayout.LayoutParams(-1, dp(68)))
        tagRows.add(l to v)
    }
}
