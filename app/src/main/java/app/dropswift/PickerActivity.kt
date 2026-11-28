package app.dropswift

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.TextUtils
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

/**
 * DropSwift's own picker: Photos, Videos, Music, Apps and Files in tabs, tick to select, then Bhejo.
 * Returns EXTRA_URIS, EXTRA_NAMES and EXTRA_SIZES.
 */
class PickerActivity : Activity() {

    class Entry(val key: String, val uri: Uri, val name: String, val size: Long, val icon: Drawable? = null, val isVideo: Boolean = false)

    private val ui = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(4)
    private val thumbs = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private val tabNames = arrayOf(Lang.t("Photos", "फ़ोटो", "Photos"), Lang.t("Videos", "वीडियो", "Videos"), Lang.t("Music", "गाने", "Music"), Lang.t("Apps", "ऐप्स", "Apps"), Lang.t("Files", "फ़ाइलें", "Files"))
    private var tab = 0
    private val lists = arrayOfNulls<List<Entry>>(5)
    private val selected = LinkedHashMap<String, Entry>()

    private lateinit var grid: GridView
    private lateinit var emptyView: TextView
    private lateinit var countView: TextView
    private lateinit var sendBtn: Button
    private val tabViews = ArrayList<TextView>()
    private var cell = 0

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, r: Int): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = dp(r).toFloat()
        return g
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(Color.parseColor("#0B0F19"))

        val title = TextView(this)
        title.text = if (intent.getBooleanExtra(EXTRA_ADDING, false)) Lang.t("Aur kya jodna hai?", "और क्या जोड़ना है?", "Add what else?") else Lang.t("Kya bhejna hai?", "क्या भेजना है?", "What to send?")
        title.textSize = 20f
        title.typeface = Typeface.DEFAULT_BOLD
        title.setTextColor(Color.WHITE)
        title.setPadding(dp(18), dp(22), dp(18), dp(10))
        root.addView(title)

        val tabsScroll = HorizontalScrollView(this)
        tabsScroll.isHorizontalScrollBarEnabled = false
        val tabsRow = LinearLayout(this)
        tabsRow.orientation = LinearLayout.HORIZONTAL
        tabsRow.setPadding(dp(12), 0, dp(12), dp(8))
        for ((i, name) in tabNames.withIndex()) {
            val t = TextView(this)
            t.text = name
            t.textSize = 15f
            t.setPadding(dp(16), dp(9), dp(16), dp(9))
            t.setOnClickListener { showTab(i) }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.rightMargin = dp(8)
            tabsRow.addView(t, lp)
            tabViews.add(t)
        }
        tabsScroll.addView(tabsRow)
        root.addView(tabsScroll)

        val body = FrameLayout(this)
        grid = GridView(this)
        grid.verticalSpacing = dp(3)
        grid.horizontalSpacing = dp(3)
        grid.setPadding(dp(6), 0, dp(6), 0)
        grid.clipToPadding = false
        grid.setOnItemClickListener { _, _, position, _ -> toggle(position) }
        body.addView(grid, FrameLayout.LayoutParams(-1, -1))
        emptyView = TextView(this)
        emptyView.setTextColor(Color.parseColor("#9AA9BD"))
        emptyView.textSize = 15f
        emptyView.gravity = Gravity.CENTER
        emptyView.setPadding(dp(24), 0, dp(24), 0)
        body.addView(emptyView, FrameLayout.LayoutParams(-1, -1))
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))

        val bottom = LinearLayout(this)
        bottom.orientation = LinearLayout.HORIZONTAL
        bottom.gravity = Gravity.CENTER_VERTICAL
        bottom.setBackgroundColor(Color.parseColor("#0E1424"))
        bottom.setPadding(dp(14), dp(10), dp(14), dp(10))
        val other = TextView(this)
        other.text = Lang.t("Aur jagah se", "और जगह से", "Other places")
        other.setTextColor(Color.parseColor("#06B6D4"))
        other.textSize = 14f
        other.setPadding(0, dp(8), dp(12), dp(8))
        other.setOnClickListener {
            setResult(RESULT_SYSTEM_PICKER)
            finish()
        }
        bottom.addView(other)
        countView = TextView(this)
        countView.setTextColor(Color.parseColor("#C8D7E9"))
        countView.textSize = 14f
        bottom.addView(countView, LinearLayout.LayoutParams(0, -2, 1f))
        sendBtn = Button(this)
        sendBtn.isAllCaps = false
        sendBtn.textSize = 16f
        sendBtn.typeface = Typeface.DEFAULT_BOLD
        sendBtn.setTextColor(Color.parseColor("#04130C"))
        sendBtn.background = rounded(Color.parseColor("#00E68A"), 14)
        sendBtn.text = Lang.t("Bhejo", "भेजो", "Send")
        sendBtn.setPadding(dp(22), 0, dp(22), 0)
        sendBtn.setOnClickListener { finishWithSelection() }
        bottom.addView(sendBtn, LinearLayout.LayoutParams(-2, dp(48)))
        root.addView(bottom)

        setContentView(root)
        cell = (resources.displayMetrics.widthPixels - dp(12) - dp(6)) / 3
        refreshCount()
        showTab(0)
    }

    override fun onDestroy() {
        pool.shutdownNow()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ tabs

    private fun needPermission(t: Int): String? {
        if (Build.VERSION.SDK_INT >= 33) {
            return when (t) {
                0 -> Manifest.permission.READ_MEDIA_IMAGES
                1 -> Manifest.permission.READ_MEDIA_VIDEO
                2 -> Manifest.permission.READ_MEDIA_AUDIO
                else -> null
            }
        }
        return if (t == 3) null else Manifest.permission.READ_EXTERNAL_STORAGE
    }

    private fun showTab(t: Int) {
        tab = t
        for ((i, v) in tabViews.withIndex()) {
            val on = i == t
            v.setTextColor(if (on) Color.parseColor("#04130C") else Color.parseColor("#C8D7E9"))
            v.background = rounded(if (on) Color.parseColor("#00E68A") else Color.parseColor("#151C2E"), 18)
        }
        val perm = needPermission(t)
        if (perm != null && checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
            grid.adapter = null
            emptyView.text = Lang.t("Files dikhane ke liye ijazat chahiye. Allow dabao.", "फ़ाइलें दिखाने के लिए इजाज़त चाहिए। Allow दबाओ।", "Permission needed to show files. Tap Allow.")
            emptyView.visibility = View.VISIBLE
            requestPermissions(arrayOf(perm), REQ_MEDIA)
            return
        }
        val list = lists[t]
        if (list != null) {
            bind(list)
            return
        }
        grid.adapter = null
        emptyView.text = Lang.t("Dhoond raha hoon...", "ढूँढ रहा हूँ...", "Looking...")
        emptyView.visibility = View.VISIBLE
        pool.execute {
            val loaded = try {
                load(t)
            } catch (_: Throwable) {
                emptyList()
            }
            ui.post {
                lists[t] = loaded
                if (tab == t) bind(loaded)
            }
        }
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        if (code != REQ_MEDIA) return
        if (results.isNotEmpty() && results[0] == PackageManager.PERMISSION_GRANTED) {
            showTab(tab)
        } else {
            emptyView.text = Lang.t("Ijazat nahi mili. Neeche 'Aur jagah se' dabake phone ki list se chun sakte ho.", "इजाज़त नहीं मिली। नीचे 'और जगह से' दबाकर फ़ोन की लिस्ट से चुन सकते हो।", "No permission. Tap 'Other places' below to use the phone's picker.")
        }
    }

    private fun bind(list: List<Entry>) {
        val gridMode = tab == 0 || tab == 1 || tab == 3
        grid.numColumns = if (gridMode) 3 else 1
        grid.adapter = Adapter(list, gridMode)
        if (list.isEmpty()) {
            emptyView.text = when (tab) {
                4 -> Lang.t("Yahan koi document nahi mila. 'Aur jagah se' dabake chuno.", "यहाँ कोई डॉक्यूमेंट नहीं मिला। 'और जगह से' दबाकर चुनो।", "No documents here. Tap 'Other places' to pick.")
                else -> Lang.t("Kuch nahi mila.", "कुछ नहीं मिला।", "Nothing found.")
            }
            emptyView.visibility = View.VISIBLE
        } else {
            emptyView.visibility = View.GONE
        }
    }

    // ------------------------------------------------------------------ loading

    private fun load(t: Int): List<Entry> = when (t) {
        0 -> media(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "img", false)
        1 -> media(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "vid", true)
        2 -> media(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "aud", false)
        3 -> apps()
        else -> documents()
    }

    private fun media(base: Uri, tag: String, video: Boolean): List<Entry> {
        val out = ArrayList<Entry>()
        contentResolver.query(
            base,
            arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE),
            "${MediaStore.MediaColumns.SIZE} > 0", null,
            "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
        )?.use { c ->
            while (c.moveToNext() && out.size < 5000) {
                val id = c.getLong(0)
                out.add(Entry("$tag:$id", ContentUris.withAppendedId(base, id), c.getString(1) ?: "file", c.getLong(2), null, video))
            }
        }
        return out
    }

    private fun documents(): List<Entry> {
        val out = ArrayList<Entry>()
        val base = MediaStore.Files.getContentUri("external")
        contentResolver.query(
            base,
            arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME, MediaStore.Files.FileColumns.SIZE),
            "${MediaStore.Files.FileColumns.MEDIA_TYPE}=${MediaStore.Files.FileColumns.MEDIA_TYPE_NONE} AND ${MediaStore.Files.FileColumns.SIZE} > 0",
            null,
            "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
        )?.use { c ->
            while (c.moveToNext() && out.size < 3000) {
                val id = c.getLong(0)
                val name = c.getString(1) ?: continue
                if (name.startsWith(".")) continue
                out.add(Entry("doc:$id", ContentUris.withAppendedId(base, id), name, c.getLong(2)))
            }
        }
        return out
    }

    /** Installed apps you can open; sent as their .apk. Apps split into several files are left out (they would not install). */
    private fun apps(): List<Entry> {
        val pm = packageManager
        val out = ArrayList<Entry>()
        val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val seen = HashSet<String>()
        for (ri in pm.queryIntentActivities(launch, 0)) {
            val ai = ri.activityInfo?.applicationInfo ?: continue
            if (!seen.add(ai.packageName) || ai.packageName == packageName) continue
            val system = ai.flags and ApplicationInfo.FLAG_SYSTEM != 0 && ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP == 0
            if (system) continue
            if (!ai.splitSourceDirs.isNullOrEmpty()) continue
            val f = File(ai.sourceDir ?: continue)
            if (!f.canRead()) continue
            val label = try {
                ai.loadLabel(pm).toString()
            } catch (_: Throwable) {
                ai.packageName
            }
            val icon = try {
                ai.loadIcon(pm)
            } catch (_: Throwable) {
                null
            }
            val clean = label.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { ai.packageName }
            out.add(Entry("app:${ai.packageName}", Uri.fromFile(f), "$clean.apk", f.length(), icon))
        }
        out.sortBy { it.name.lowercase(Locale.US) }
        return out
    }

    // ------------------------------------------------------------------ selection

    private fun toggle(position: Int) {
        val list = (grid.adapter as? Adapter)?.list ?: return
        val e = list.getOrNull(position) ?: return
        if (selected.remove(e.key) == null) selected[e.key] = e
        (grid.adapter as Adapter).notifyDataSetChanged()
        refreshCount()
    }

    private fun refreshCount() {
        val n = selected.size
        countView.text = if (n == 0) "  " + Lang.t("Kuch chuno", "कुछ चुनो", "Pick something") else "  $n " + Lang.t("chuni", "चुनी", "picked") + " · ${size(selected.values.sumOf { it.size })}"
        sendBtn.isEnabled = n > 0
        sendBtn.alpha = if (n > 0) 1f else 0.4f
    }

    private fun finishWithSelection() {
        if (selected.isEmpty()) return
        val list = selected.values.toList()
        val data = Intent()
        data.putParcelableArrayListExtra(EXTRA_URIS, ArrayList(list.map { it.uri }))
        data.putStringArrayListExtra(EXTRA_NAMES, ArrayList(list.map { it.name }))
        data.putExtra(EXTRA_SIZES, list.map { it.size }.toLongArray())
        setResult(RESULT_OK, data)
        finish()
    }

    // ------------------------------------------------------------------ cells

    private inner class Adapter(val list: List<Entry>, val gridMode: Boolean) : BaseAdapter() {
        override fun getCount() = list.size
        override fun getItem(position: Int) = list[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val e = list[position]
            val on = selected.containsKey(e.key)
            return if (gridMode) gridCell(e, on, convertView) else rowCell(e, on, convertView)
        }
    }

    private class GridHolder(val frame: FrameLayout, val image: ImageView, val label: TextView, val tick: TextView)

    private fun gridCell(e: Entry, on: Boolean, old: View?): View {
        val h = old?.tag as? GridHolder ?: run {
            val frame = FrameLayout(this)
            frame.layoutParams = android.widget.AbsListView.LayoutParams(-1, cell)
            val image = ImageView(this)
            image.scaleType = ImageView.ScaleType.CENTER_CROP
            image.setBackgroundColor(Color.parseColor("#151C2E"))
            frame.addView(image, FrameLayout.LayoutParams(-1, -1))
            val label = TextView(this)
            label.setTextColor(Color.WHITE)
            label.textSize = 11f
            label.setShadowLayer(4f, 0f, 0f, Color.BLACK)
            label.setPadding(dp(6), dp(2), dp(6), dp(4))
            label.maxLines = 2
            label.ellipsize = TextUtils.TruncateAt.END
            frame.addView(label, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
            val tick = TextView(this)
            tick.textSize = 14f
            tick.gravity = Gravity.CENTER
            tick.setTextColor(Color.parseColor("#04130C"))
            val tp = FrameLayout.LayoutParams(dp(26), dp(26), Gravity.TOP or Gravity.END)
            tp.setMargins(dp(6), dp(6), dp(6), dp(6))
            frame.addView(tick, tp)
            val holder = GridHolder(frame, image, label, tick)
            frame.tag = holder
            holder
        }
        h.frame.foreground = if (on) rounded(Color.parseColor("#3300E68A"), 0) else null
        h.tick.text = if (on) "✓" else ""
        h.tick.background = if (on) ovalOf(Color.parseColor("#00E68A")) else ovalStroke()
        h.label.text = when {
            tab == 3 -> e.name.removeSuffix(".apk") + "\n" + size(e.size)
            e.isVideo -> size(e.size)
            else -> ""
        }
        if (e.icon != null) {
            h.image.scaleType = ImageView.ScaleType.FIT_CENTER
            h.image.setPadding(dp(22), dp(14), dp(22), dp(30))
            h.image.setImageDrawable(e.icon)
        } else {
            h.image.scaleType = ImageView.ScaleType.CENTER_CROP
            h.image.setPadding(0, 0, 0, 0)
            loadThumb(h.image, e)
        }
        return h.frame
    }

    private fun ovalOf(color: Int): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(color)
        return g
    }

    private fun ovalStroke(): GradientDrawable {
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(Color.parseColor("#55000000"))
        g.setStroke(dp(2), Color.WHITE)
        return g
    }

    private fun loadThumb(view: ImageView, e: Entry) {
        view.tag = e.key
        val cached = thumbs.get(e.key)
        if (cached != null) {
            view.setImageBitmap(cached)
            return
        }
        view.setImageDrawable(null)
        pool.execute {
            val bmp = try {
                contentResolver.loadThumbnail(e.uri, Size(256, 256), null)
            } catch (_: Throwable) {
                null
            }
            if (bmp != null) {
                thumbs.put(e.key, bmp)
                ui.post { if (view.tag == e.key) view.setImageBitmap(bmp) }
            }
        }
    }

    private class RowHolder(val row: LinearLayout, val name: TextView, val sub: TextView, val tick: TextView)

    private fun rowCell(e: Entry, on: Boolean, old: View?): View {
        val h = old?.tag as? RowHolder ?: run {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(14), dp(12), dp(14), dp(12))
            val texts = LinearLayout(this)
            texts.orientation = LinearLayout.VERTICAL
            val name = TextView(this)
            name.setTextColor(Color.WHITE)
            name.textSize = 15f
            name.maxLines = 1
            name.ellipsize = TextUtils.TruncateAt.MIDDLE
            texts.addView(name)
            val sub = TextView(this)
            sub.setTextColor(Color.parseColor("#9AA9BD"))
            sub.textSize = 12f
            texts.addView(sub)
            row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            val tick = TextView(this)
            tick.textSize = 14f
            tick.gravity = Gravity.CENTER
            tick.setTextColor(Color.parseColor("#04130C"))
            row.addView(tick, LinearLayout.LayoutParams(dp(26), dp(26)))
            val holder = RowHolder(row, name, sub, tick)
            row.tag = holder
            holder
        }
        h.row.background = rounded(if (on) Color.parseColor("#0F2A22") else Color.parseColor("#151C2E"), 12)
        h.name.text = e.name
        h.sub.text = size(e.size)
        h.tick.text = if (on) "✓" else ""
        h.tick.background = if (on) ovalOf(Color.parseColor("#00E68A")) else ovalStroke()
        return h.row
    }

    private fun size(b: Long): String {
        if (b < 1024) return "$b B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var v = b / 1024.0
        var i = 0
        while (v >= 1024 && i < units.size - 1) {
            v /= 1024
            i++
        }
        return String.format(Locale.US, "%.1f %s", v, units[i])
    }

    companion object {
        const val EXTRA_URIS = "uris"
        const val EXTRA_NAMES = "names"
        const val EXTRA_SIZES = "sizes"
        const val EXTRA_ADDING = "adding"
        /** The person wants the phone's own picker instead (folders, cloud files...). */
        const val RESULT_SYSTEM_PICKER = 2
        private const val REQ_MEDIA = 21
    }
}
