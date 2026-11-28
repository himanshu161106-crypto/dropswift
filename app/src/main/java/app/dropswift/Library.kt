package app.dropswift

import android.app.Activity
import android.app.Dialog
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.InputType
import android.text.TextUtils
import android.util.Size
import android.view.Gravity
import android.view.View
import android.webkit.MimeTypeMap
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.FileProvider
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Received files (by type), the private vault, making a video smaller, and finding duplicate photos.
 */
class Library(private val a: Activity, private val say: (String) -> Unit, private val log: (String) -> Unit) {

    class F(val uri: Uri, val name: String, val size: Long, val mime: String, val time: Long)

    private val ui = Handler(Looper.getMainLooper())
    private fun t(h: String, hi: String, en: String) = Lang.t(h, hi, en)
    private fun dp(v: Int) = Kit.dp(a, v)

    // ------------------------------------------------------------- received files

    private fun received(): List<F> {
        val out = ArrayList<F>()
        val base = MediaStore.Files.getContentUri("external")
        try {
            a.contentResolver.query(
                base,
                arrayOf(
                    MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME,
                    MediaStore.Files.FileColumns.SIZE, MediaStore.Files.FileColumns.MIME_TYPE,
                    MediaStore.Files.FileColumns.DATE_MODIFIED
                ),
                "${MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.Files.FileColumns.SIZE} > 0",
                arrayOf("Download/DropSwift%"),
                "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
            )?.use { c ->
                while (c.moveToNext() && out.size < 5000) {
                    val id = c.getLong(0)
                    out.add(F(ContentUris.withAppendedId(base, id), c.getString(1) ?: "file", c.getLong(2), c.getString(3) ?: mimeOf(c.getString(1) ?: ""), c.getLong(4)))
                }
            }
        } catch (e: Throwable) {
            log("library: ${e.message}")
        }
        return out
    }

    private fun mimeOf(name: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase(Locale.US)) ?: "application/octet-stream"

    private fun kind(f: F): Int = when {
        f.mime.startsWith("image/") -> 1
        f.mime.startsWith("video/") -> 2
        f.mime.startsWith("audio/") -> 3
        f.name.endsWith(".apk", true) -> 4
        else -> 5
    }

    fun showReceived() {
        val tabs = arrayOf(t("Sab", "सब", "All"), t("Photos", "फ़ोटो", "Photos"), t("Videos", "वीडियो", "Videos"), t("Music", "गाने", "Music"), t("Apps", "ऐप्स", "Apps"), t("Docs", "डॉक्स", "Docs"))
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(14), dp(8), dp(14), dp(24))
        val tabRow = LinearLayout(a)
        tabRow.orientation = LinearLayout.HORIZONTAL
        val hs = HorizontalScrollView(a)
        hs.isHorizontalScrollBarEnabled = false
        hs.addView(tabRow)
        box.addView(hs)
        val tools = LinearLayout(a)
        tools.orientation = LinearLayout.HORIZONTAL
        tools.setPadding(0, dp(10), 0, dp(4))
        box.addView(tools)
        val list = LinearLayout(a)
        list.orientation = LinearLayout.VERTICAL
        box.addView(list)
        val status = Kit.label(a, t("Dhoond raha hoon...", "ढूँढ रहा हूँ...", "Loading..."), 14f, Kit.GREY)
        status.setPadding(0, dp(16), 0, 0)
        list.addView(status)
        lateinit var page: Dialog
        var all: List<F> = emptyList()
        val tabViews = ArrayList<TextView>()

        fun toolBtn(label: String, act: () -> Unit) {
            val b = Kit.label(a, label, 13f, Kit.CYAN, true)
            b.background = Kit.round(a, Kit.CARD, 12, Kit.LINE)
            b.setPadding(dp(12), dp(8), dp(12), dp(8))
            b.setOnClickListener { act() }
            val lp = LinearLayout.LayoutParams(-2, -2)
            lp.rightMargin = dp(8)
            tools.addView(b, lp)
        }
        toolBtn("🔒 " + t("Vault", "वॉल्ट", "Vault")) { page.dismiss(); openVault() }
        toolBtn("🧹 " + t("Duplicate photo", "डुप्लिकेट फ़ोटो", "Duplicate photos")) { page.dismiss(); findDuplicates() }

        fun show(tab: Int) {
            for ((i, v) in tabViews.withIndex()) {
                val on = i == tab
                v.setTextColor(if (on) Kit.INK else Color.parseColor("#C8D7E9"))
                v.background = Kit.round(a, if (on) Kit.MINT else Kit.CARD, 18)
            }
            list.removeAllViews()
            val shown = if (tab == 0) all else all.filter { kind(it) == tab }
            if (shown.isEmpty()) {
                val e = Kit.label(a, t("Yahan abhi kuch nahi.", "यहाँ अभी कुछ नहीं।", "Nothing here yet."), 14f, Kit.GREY)
                e.setPadding(0, dp(16), 0, 0)
                list.addView(e)
                return
            }
            for (f in shown.take(400)) list.addView(fileRow(f) { page.dismiss() })
        }
        for ((i, name) in tabs.withIndex()) {
            val tv = Kit.label(a, name, 14f, Color.WHITE)
            tv.setPadding(dp(14), dp(8), dp(14), dp(8))
            tv.setOnClickListener { show(i) }
            val lp = LinearLayout.LayoutParams(-2, -2)
            lp.rightMargin = dp(8)
            tabRow.addView(tv, lp)
            tabViews.add(tv)
        }
        page = Kit.page(a, t("Aayi hui files", "आई हुई फ़ाइलें", "Received files"), box)
        thread(name = "ds-library") {
            val got = received()
            ui.post {
                all = got
                show(0)
            }
        }
    }

    private fun fileRow(f: F, closePage: () -> Unit): View {
        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.background = Kit.round(a, Kit.CARD, 14)
        row.setPadding(dp(10), dp(10), dp(12), dp(10))
        val thumb = ImageView(a)
        thumb.scaleType = ImageView.ScaleType.CENTER_CROP
        thumb.background = Kit.round(a, Kit.LINE, 10)
        row.addView(thumb, LinearLayout.LayoutParams(dp(48), dp(48)))
        val k = kind(f)
        if (k == 1 || k == 2) {
            thread {
                val bmp = try {
                    a.contentResolver.loadThumbnail(f.uri, Size(144, 144), null)
                } catch (_: Throwable) {
                    null
                }
                if (bmp != null) ui.post { thumb.setImageBitmap(bmp) }
            }
        } else {
            thumb.setImageResource(if (k == 3) R.drawable.ic_bolt else if (k == 4) R.drawable.ic_phone else R.drawable.ic_folder)
            thumb.setColorFilter(Kit.GREY)
            thumb.setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val texts = LinearLayout(a)
        texts.orientation = LinearLayout.VERTICAL
        texts.setPadding(dp(12), 0, 0, 0)
        val n = Kit.label(a, f.name, 14.5f, Color.WHITE)
        n.maxLines = 1
        n.ellipsize = TextUtils.TruncateAt.MIDDLE
        texts.addView(n)
        texts.addView(Kit.label(a, size(f.size), 12f, Kit.GREY))
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        row.setOnClickListener { open(f.uri, f.mime) }
        row.setOnLongClickListener {
            actions(f, closePage)
            true
        }
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.bottomMargin = dp(6)
        row.layoutParams = lp
        return row
    }

    private fun actions(f: F, closePage: () -> Unit) {
        val opts = ArrayList<Kit.Opt>()
        opts.add(Kit.Opt(R.drawable.ic_send, t("Kholo", "खोलो", "Open"), null) { open(f.uri, f.mime) })
        opts.add(Kit.Opt(R.drawable.ic_send, t("Share", "शेयर", "Share"), null, Kit.CYAN) { share(f.uri, f.mime) })
        if (kind(f) == 2) {
            opts.add(Kit.Opt(R.drawable.ic_compress, t("Video chhota karo (720p)", "वीडियो छोटा करो (720p)", "Make video smaller (720p)"), t("Nayi copy banegi, asli waisi hi rahegi", "नई कॉपी बनेगी, असली वैसी ही रहेगी", "Makes a new copy, the original stays"), Kit.AMBER) {
                closePage()
                compress(f)
            })
        }
        opts.add(Kit.Opt(R.drawable.ic_key, t("Vault mein chhupao", "वॉल्ट में छुपाओ", "Hide in vault"), t("PIN se band, gallery mein nahi dikhegi", "PIN से बंद, गैलरी में नहीं दिखेगी", "Locked with a PIN, hidden from the gallery"), Color.parseColor("#A78BFA")) {
            closePage()
            withPin { moveToVault(f) }
        })
        opts.add(Kit.Opt(R.drawable.ic_delete, t("Delete karo", "डिलीट करो", "Delete"), null, Kit.RED) {
            Kit.ask(a, t("Delete karun?", "डिलीट करूँ?", "Delete?"), f.name, t("Haan, delete", "हाँ, डिलीट", "Yes, delete"), {
                try {
                    a.contentResolver.delete(f.uri, null, null)
                    closePage()
                    say(t("Delete kar di.", "डिलीट कर दी।", "Deleted."))
                } catch (e: Throwable) {
                    say(t("Delete nahi hui (${e.message}).", "डिलीट नहीं हुई (${e.message})।", "Couldn't delete (${e.message})."))
                }
            }, t("Nahi", "नहीं", "No"), null, danger = true)
        })
        Kit.sheet(a, f.name, size(f.size), opts)
    }

    fun open(uri: Uri, mime: String) {
        try {
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            a.startActivity(i)
        } catch (_: Throwable) {
            say(Lang.tr("is file ko kholne wala koi app phone mein nahi hai."))
        }
    }

    private fun share(uri: Uri, mime: String) {
        try {
            val i = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            a.startActivity(Intent.createChooser(i, "Share"))
        } catch (_: Throwable) {
        }
    }

    // ------------------------------------------------------------- vault

    private val prefs get() = a.getSharedPreferences("vault", Context.MODE_PRIVATE)
    private val vaultDir get() = File(a.filesDir, "vault").also { it.mkdirs() }
    private var unlockedUntil = 0L

    private fun hash(pin: String) = MessageDigest.getInstance("SHA-256").digest(("DropSwiftVault:" + pin).toByteArray()).joinToString("") { "%02x".format(it) }

    /** Asks for the PIN (or sets one the first time), then runs [then]. Stays open 5 minutes. */
    private fun withPin(then: () -> Unit) {
        if (System.currentTimeMillis() < unlockedUntil) {
            then()
            return
        }
        val saved = prefs.getString("pin", null)
        val input = EditText(a)
        input.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        input.setTextColor(Color.WHITE)
        input.textSize = 22f
        input.gravity = Gravity.CENTER
        input.hint = "• • • •"
        input.setHintTextColor(Kit.DIM)
        input.background = Kit.round(a, Kit.CARD, 14, Kit.LINE)
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        Kit.header(
            a, box,
            if (saved == null) t("Vault ka naya PIN banao", "वॉल्ट का नया PIN बनाओ", "Create a vault PIN") else t("Vault PIN daalo", "वॉल्ट PIN डालो", "Enter vault PIN"),
            if (saved == null) t("Kam se kam 4 ank. Yeh PIN bhool gaye toh vault ki files nahi khulengi.", "कम से कम 4 अंक। यह PIN भूल गए तो वॉल्ट की फ़ाइलें नहीं खुलेंगी।", "At least 4 digits. If you forget it, vault files can't be opened.") else null
        )
        box.addView(input, LinearLayout.LayoutParams(-1, dp(56)))
        val ok = Kit.button(a, t("Kholo", "खोलो", "Open"), Kit.MINT, Kit.INK)
        val lp = LinearLayout.LayoutParams(-1, dp(52))
        lp.topMargin = dp(12)
        box.addView(ok, lp)
        val d = Kit.bottom(a, box)
        ok.setOnClickListener {
            val pin = input.text.toString()
            if (pin.length < 4) {
                input.error = t("4 ank", "4 अंक", "4 digits")
                return@setOnClickListener
            }
            if (saved == null) {
                prefs.edit().putString("pin", hash(pin)).apply()
            } else if (hash(pin) != saved) {
                input.setText("")
                input.error = t("Galat PIN", "गलत PIN", "Wrong PIN")
                return@setOnClickListener
            }
            unlockedUntil = System.currentTimeMillis() + 5 * 60_000
            d.dismiss()
            then()
        }
        d.show()
    }

    private fun moveToVault(f: F) {
        say(t("Vault mein daal raha hoon...", "वॉल्ट में डाल रहा हूँ...", "Moving to vault..."))
        thread(name = "ds-vault") {
            try {
                var dest = File(vaultDir, f.name)
                var n = 1
                while (dest.exists()) dest = File(vaultDir, "${n++}_${f.name}")
                a.contentResolver.openInputStream(f.uri)!!.use { i -> dest.outputStream().use { o -> i.copyTo(o, 1 shl 20) } }
                if (dest.length() != f.size) throw java.io.IOException("copy incomplete")
                a.contentResolver.delete(f.uri, null, null)
                ui.post { say(t("${f.name} vault mein band hai. Gallery mein nahi dikhegi.", "${f.name} वॉल्ट में बंद है। गैलरी में नहीं दिखेगी।", "${f.name} is locked in the vault and hidden from the gallery.")) }
            } catch (e: Throwable) {
                ui.post { say(t("Vault mein nahi gayi (${e.message}).", "वॉल्ट में नहीं गई (${e.message})।", "Couldn't move to vault (${e.message}).")) }
            }
        }
    }

    fun openVault() = withPin { showVault() }

    private fun showVault() {
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(14), dp(10), dp(14), dp(24))
        val files = vaultDir.listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()
        lateinit var page: Dialog
        if (files.isEmpty()) {
            val e = Kit.label(a, t("Vault khaali hai. 'Aayi hui files' mein kisi file ko der tak dabao → 'Vault mein chhupao'.", "वॉल्ट खाली है। 'आई हुई फ़ाइलें' में किसी फ़ाइल को देर तक दबाओ → 'वॉल्ट में छुपाओ'।", "The vault is empty. In Received files, long-press a file → 'Hide in vault'."), 14f, Kit.GREY)
            box.addView(e)
        }
        for (file in files) {
            val uri = FileProvider.getUriForFile(a, a.packageName + ".files", file)
            val f = F(uri, file.name, file.length(), mimeOf(file.name), file.lastModified())
            val row = Kit.optRow(a, Kit.Opt(R.drawable.ic_key, file.name, size(file.length()), Color.parseColor("#A78BFA")) {}) { open(uri, f.mime) }
            row.setOnLongClickListener {
                Kit.sheet(
                    a, file.name, null,
                    listOf(
                        Kit.Opt(R.drawable.ic_folder, t("Vault se bahar nikalo", "वॉल्ट से बाहर निकालो", "Move out of vault"), "Download/DropSwift") {
                            page.dismiss()
                            thread {
                                try {
                                    val out = Storage.create(a, file.name)
                                    a.contentResolver.openOutputStream(out)!!.use { o -> file.inputStream().use { it.copyTo(o, 1 shl 20) } }
                                    Storage.finish(a, out)
                                    file.delete()
                                    ui.post { say(t("Bahar nikal di: Download/DropSwift", "बाहर निकाल दी: Download/DropSwift", "Moved out to Download/DropSwift")) }
                                } catch (e: Throwable) {
                                    ui.post { say("Error: ${e.message}") }
                                }
                            }
                        },
                        Kit.Opt(R.drawable.ic_delete, t("Hamesha ke liye delete", "हमेशा के लिए डिलीट", "Delete forever"), null, Kit.RED) {
                            Kit.ask(a, t("Hamesha ke liye delete?", "हमेशा के लिए डिलीट?", "Delete forever?"), file.name, t("Haan", "हाँ", "Yes"), {
                                file.delete()
                                page.dismiss()
                                showVault()
                            }, t("Nahi", "नहीं", "No"), null, danger = true)
                        }
                    )
                )
                true
            }
            val lp = LinearLayout.LayoutParams(-1, -2)
            lp.bottomMargin = dp(8)
            box.addView(row, lp)
        }
        page = Kit.page(a, "🔒 " + t("Vault", "वॉल्ट", "Vault"), box)
    }

    // ------------------------------------------------------------- video compression

    @androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
    private fun compress(f: F) {
        val out = File(a.cacheDir, "small_" + System.currentTimeMillis() + ".mp4")
        say(t("Video chhota kar raha hoon (720p)... App khula rakho.", "वीडियो छोटा कर रहा हूँ (720p)... ऐप खुला रखो।", "Making the video smaller (720p)... Keep the app open."))
        try {
            val tr = androidx.media3.transformer.Transformer.Builder(a)
                .setVideoMimeType(androidx.media3.common.MimeTypes.VIDEO_H264)
                .addListener(object : androidx.media3.transformer.Transformer.Listener {
                    override fun onCompleted(composition: androidx.media3.transformer.Composition, exportResult: androidx.media3.transformer.ExportResult) {
                        thread {
                            try {
                                val base = f.name.substringBeforeLast('.')
                                val dest = Storage.create(a, "${base}_720p.mp4")
                                a.contentResolver.openOutputStream(dest)!!.use { o -> out.inputStream().use { it.copyTo(o, 1 shl 20) } }
                                Storage.finish(a, dest)
                                val newSize = out.length()
                                out.delete()
                                ui.post {
                                    say(t("Ho gaya! ${size(f.size)} → ${size(newSize)}. Nayi video: ${base}_720p.mp4", "हो गया! ${size(f.size)} → ${size(newSize)}। नई वीडियो: ${base}_720p.mp4", "Done! ${size(f.size)} → ${size(newSize)}. New video: ${base}_720p.mp4"))
                                }
                            } catch (e: Throwable) {
                                ui.post { say("Error: ${e.message}") }
                            }
                        }
                    }

                    override fun onError(
                        composition: androidx.media3.transformer.Composition, exportResult: androidx.media3.transformer.ExportResult,
                        exportException: androidx.media3.transformer.ExportException
                    ) {
                        out.delete()
                        log("compress failed: ${exportException.message}")
                        say(t("Video chhoti nahi ho payi (${exportException.errorCodeName}).", "वीडियो छोटी नहीं हो पाई (${exportException.errorCodeName})।", "Couldn't shrink the video (${exportException.errorCodeName})."))
                    }
                })
                .build()
            val item = androidx.media3.transformer.EditedMediaItem.Builder(androidx.media3.common.MediaItem.fromUri(f.uri))
                .setEffects(androidx.media3.transformer.Effects(emptyList(), listOf(androidx.media3.effect.Presentation.createForHeight(720))))
                .build()
            tr.start(item, out.absolutePath)
        } catch (e: Throwable) {
            say(t("Video chhoti nahi ho payi (${e.message}).", "वीडियो छोटी नहीं हो पाई (${e.message})।", "Couldn't shrink the video (${e.message})."))
        }
    }

    // ------------------------------------------------------------- duplicate photos

    var pendingDelete: List<Uri> = emptyList()

    fun findDuplicates() {
        if (Build.VERSION.SDK_INT < 30) {
            say(t("Duplicate hatana Android 11 ya naye phone pe hi chalta hai.", "डुप्लिकेट हटाना Android 11 या नए फ़ोन पर ही चलता है।", "Duplicate removal needs Android 11 or newer."))
            return
        }
        say(t("Ek jaisi photos dhoond raha hoon...", "एक जैसी फ़ोटो ढूँढ रहा हूँ...", "Looking for identical photos..."))
        thread(name = "ds-dupes") {
            val bySize = HashMap<Long, MutableList<F>>()
            try {
                val base = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                a.contentResolver.query(
                    base, arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.SIZE, MediaStore.Images.Media.DATE_MODIFIED),
                    "${MediaStore.Images.Media.SIZE} > 0", null, "${MediaStore.Images.Media.DATE_MODIFIED} ASC"
                )?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val f = F(ContentUris.withAppendedId(base, id), c.getString(1) ?: "photo", c.getLong(2), "image/*", c.getLong(3))
                        bySize.getOrPut(f.size) { ArrayList() }.add(f)
                    }
                }
            } catch (e: Throwable) {
                ui.post { say(t("Photos padhne ki ijazat chahiye. Send → Photos tab kholke Allow karo.", "फ़ोटो पढ़ने की इजाज़त चाहिए। Send → फ़ोटो टैब खोलकर Allow करो।", "Photo permission needed. Open Send → Photos and Allow.")) }
                return@thread
            }
            // Same size first, then the same SHA-256: only truly identical copies count.
            val extra = ArrayList<F>()
            var groups = 0
            for (same in bySize.values) {
                if (same.size < 2) continue
                val byHash = HashMap<String, MutableList<F>>()
                for (f in same) {
                    val h = try {
                        val md = MessageDigest.getInstance("SHA-256")
                        a.contentResolver.openInputStream(f.uri)!!.use { i ->
                            val buf = ByteArray(1 shl 16)
                            while (true) {
                                val n = i.read(buf)
                                if (n < 0) break
                                md.update(buf, 0, n)
                            }
                        }
                        md.digest().joinToString("") { "%02x".format(it) }
                    } catch (_: Throwable) {
                        continue
                    }
                    byHash.getOrPut(h) { ArrayList() }.add(f)
                }
                for (copies in byHash.values) {
                    if (copies.size < 2) continue
                    groups++
                    extra.addAll(copies.drop(1)) // keep the oldest one
                }
            }
            ui.post {
                if (extra.isEmpty()) {
                    say(t("Koi duplicate photo nahi mili. 👍", "कोई डुप्लिकेट फ़ोटो नहीं मिली। 👍", "No duplicate photos found. 👍"))
                    return@post
                }
                val total = extra.sumOf { it.size }
                Kit.ask(
                    a, t("${extra.size} duplicate photo mili", "${extra.size} डुप्लिकेट फ़ोटो मिलीं", "Found ${extra.size} duplicate photos"),
                    t("$groups photo ki ek jaisi copies (SHA-256 se pakka). Har photo ki sabse purani copy rahegi, baaki hatengi. ${size(total)} jagah khaali hogi. Phone ek baar poochhega.",
                        "$groups फ़ोटो की एक जैसी कॉपी (SHA-256 से पक्का)। हर फ़ोटो की सबसे पुरानी कॉपी रहेगी, बाकी हटेंगी। ${size(total)} जगह खाली होगी। फ़ोन एक बार पूछेगा।",
                        "Exact copies of $groups photos (confirmed by SHA-256). The oldest copy of each stays, the rest go. Frees ${size(total)}. The phone will ask once."),
                    t("Hatao", "हटाओ", "Remove them"), {
                        try {
                            val req = MediaStore.createDeleteRequest(a.contentResolver, extra.map { it.uri })
                            pendingDelete = extra.map { it.uri }
                            a.startIntentSenderForResult(req.intentSender, REQ_DELETE, null, 0, 0, 0)
                        } catch (e: Throwable) {
                            say("Error: ${e.message}")
                        }
                    },
                    t("Rehne do", "रहने दो", "Leave them"), null, danger = true
                )
            }
        }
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
        const val REQ_DELETE = 31
    }
}
