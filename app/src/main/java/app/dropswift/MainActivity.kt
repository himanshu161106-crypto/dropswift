package app.dropswift

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import java.security.MessageDigest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pManager
import android.os.Build
import android.os.BatteryManager
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import com.google.zxing.BarcodeFormat
import com.google.zxing.integration.android.IntentIntegrator
import com.journeyapps.barcodescanner.BarcodeEncoder
import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.PrintWriter
import java.io.StringWriter
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : Activity() {

    private val ui = Handler(Looper.getMainLooper())

    private lateinit var statusView: TextView   // Swifty's speech bubble
    private lateinit var botView: ImageView
    private lateinit var tipView: TextView
    private lateinit var detailView: TextView
    private lateinit var speedView: TextView
    private lateinit var linkView: TextView
    private lateinit var logView: TextView
    private lateinit var logToggle: TextView
    private lateinit var receivedBox: LinearLayout
    private lateinit var askInput: EditText
    private lateinit var searchBox: LinearLayout
    private lateinit var btnSendSelected: Button
    private lateinit var qrView: ImageView
    private lateinit var altView: TextView
    private lateinit var bar: RingView
    private lateinit var homeBox: LinearLayout
    private lateinit var recentBox: LinearLayout
    private lateinit var successBox: LinearLayout
    private lateinit var successTitle: TextView
    private lateinit var fileCard: LinearLayout
    private lateinit var fileName: TextView
    private lateinit var fileBar: ProgressBar
    private lateinit var filePct: TextView
    private lateinit var etaView: TextView
    private lateinit var btnSend: Button
    private lateinit var btnReceive: Button
    private lateinit var btnCancel: Button
    private val logLines = ArrayList<String>()

    private var p2p: WifiP2pManager? = null
    private var channel: WifiP2pManager.Channel? = null

    private var afterPermission: (() -> Unit)? = null
    private var pickedUris: List<Uri> = emptyList()
    private val selected = LinkedHashMap<Uri, String>()
    private var shareCode: String? = null

    @Volatile private var generation = 0
    @Volatile private var active = false
    @Volatile private var transferring = false
    private val openThings = ArrayList<Closeable>()
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    // Receiver: what we already have, so a broken link or a pause continues where it stopped.
    private val resume = ResumeStore()
    @Volatile private var paused = false
    private val attemptThings = ArrayList<Closeable>()
    private var receiverId = 0L
    private var hostTransferId = 0L
    private var emaSpeed = 0.0
    private var lastNotifyAt = 0L
    private var heatTicks = 0
    private var heatTold = false
    private var historyWho = ""
    private var historyIn = true
    private lateinit var btnPause: Button
    private lateinit var doneBox: LinearLayout
    private lateinit var qualityView: TextView
    private lateinit var btnAddMore: Button

    // Queue: the files being shared now; a new id each time files are added.
    private class HostBatch(val items: List<Transfer.Item>, val id: Long)
    @Volatile private var batch = HostBatch(emptyList(), 0L)
    private var pickedItems: List<Transfer.Item>? = null
    private var addingMore = false
    private var autoMode = false
    private var hostBand = 0
    private var autoSwitched = false
    private val peerBreaks = AtomicInteger(0)
    @Volatile private var serversUp = false
    private var linkFreq = 0
    private var joinSsid = ""
    private var joinPass = ""
    private var lanJoin = false

    private val settings by lazy { getSharedPreferences("settings", Context.MODE_PRIVATE) }
    private fun flag(k: String) = settings.getBoolean(k, false)
    private fun setFlag(k: String, v: Boolean) = settings.edit().putBoolean(k, v).apply()

    private var progress = Progress()
    private var startedAt = 0L
    private var lastTickAt = 0L
    private var lastTickBytes = 0L

    // Sender ("host") state: one link, many receivers.
    private class Peer(val id: Long, val name: String) {
        @Volatile var p = Progress()
        @Volatile var status = "jud gaya"
        @Volatile var done = false
        @Volatile var ok = false
        @Volatile var attempt = 0
    }

    private val peers: MutableList<Peer> = Collections.synchronizedList(ArrayList())
    @Volatile private var hosting = false
    private var hostItems: List<Transfer.Item> = emptyList()
    private var hostSsid = ""
    private var hostPass = ""
    private var showingUrlQr = false
    private var hostLan = false
    private var hostReceiveOnly = false
    private val webSaved: MutableList<Pair<String, Uri>> = Collections.synchronizedList(ArrayList())
    private var hostAddress = ""
    private var lanQr = ""
    private var web: WebShare? = null

    private class Found(val uri: Uri, val name: String, val size: Long, val folder: String)

    // ---------------------------------------------------------------- screen

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        installCrashCatcher()
        val langChosen = Lang.load(this)
        buildScreen()
        p2p = getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
        channel = p2p?.initialize(this, mainLooper, null)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            // So the transfer can show in the notification bar while the screen is off.
            try {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFY)
            } catch (_: Exception) {
            }
        }
        if (!showLastCrash()) {
            say("Namaste! File bhejni hai ya leni hai?\nButton dabao, ya neeche likh ke bolo: \"video bhejo\".")
        }
        if (!langChosen) ui.postDelayed({ chooseLanguage(true) }, 300)
        else ui.post { handleShareIntent(intent) }
    }

    /** If the app dies, keep the reason in a small file and show it on the next start. */
    private fun installCrashCatcher() {
        val file = File(filesDir, "last_crash.txt")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                val sw = StringWriter()
                e.printStackTrace(PrintWriter(sw))
                file.writeText("CRASH in ${t.name}\n" + sw.toString().take(6000))
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(t, e)
        }
    }

    private fun showLastCrash(): Boolean {
        try {
            val file = File(filesDir, "last_crash.txt")
            if (file.exists()) {
                val textOfCrash = file.readText()
                file.delete()
                say(appFault("pichhli baar app achanak band ho gaya tha. Yeh app ki galti hai, aapke phone ki nahi. Neeche ka text app banane wale ko bhej do."))
                log(textOfCrash)
                showLog(true)
                return true
            }
        } catch (_: Throwable) {
        }
        return false
    }

    private fun log(line: String) {
        ui.post {
            logLines.add(line)
            while (logLines.size > 80) logLines.removeAt(0)
            logView.text = logLines.joinToString("\n")
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radiusDp: Int): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = dp(radiusDp).toFloat()
        return g
    }

    private fun text(size: Float, color: Int, bold: Boolean = false): TextView {
        val t = TextView(this)
        t.textSize = size
        t.setTextColor(color)
        t.gravity = Gravity.CENTER
        if (bold) t.typeface = Typeface.DEFAULT_BOLD
        return t
    }

    private fun button(label: String, bg: Int, fg: Int): Button {
        val b = Button(this)
        b.text = label
        b.isAllCaps = false
        b.textSize = 18f
        b.setTextColor(fg)
        b.background = rounded(bg, 14)
        return b
    }

    private fun outlined(fill: Int, stroke: Int, radiusDp: Int): GradientDrawable {
        val g = rounded(fill, radiusDp)
        g.setStroke(dp(1), stroke)
        return g
    }

    /** Button with an icon on the left. */
    private fun iconButton(label: String, icon: Int, bg: GradientDrawable, fg: Int): Button {
        val b = Button(this)
        b.text = label
        b.isAllCaps = false
        b.textSize = 16f
        b.typeface = Typeface.DEFAULT_BOLD
        b.setTextColor(fg)
        b.background = bg
        try {
            val d = getDrawable(icon)?.mutate()
            d?.setTint(fg)
            d?.setBounds(0, 0, dp(22), dp(22))
            b.setCompoundDrawables(d, null, null, null)
            b.compoundDrawablePadding = dp(8)
            b.setPadding(dp(18), 0, dp(18), 0)
        } catch (_: Throwable) {
        }
        return b
    }

    private fun icon(res: Int, tint: Int, sizeDp: Int): ImageView {
        val v = ImageView(this)
        v.setImageResource(res)
        v.setColorFilter(tint)
        v.layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        return v
    }

    private fun buildScreen() {
        val bg = Color.parseColor("#0B0F19")
        val surface = Color.parseColor("#151C2E")
        val mint = Color.parseColor("#00E68A")
        val grey = Color.parseColor("#9AA9BD")

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.gravity = Gravity.CENTER_HORIZONTAL
        root.setPadding(dp(20), dp(28), dp(20), dp(20))
        root.setBackgroundColor(bg)

        val wide = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )

        fun gap(h: Int): View {
            val v = View(this)
            v.layoutParams = LinearLayout.LayoutParams(1, dp(h))
            return v
        }

        // ---- header
        val title = text(28f, mint, true)
        title.text = "⚡ DropSwift"
        root.addView(title, wide)
        val tagline = text(13f, grey)
        tagline.text = "Fast. Secure. Original."
        root.addView(tagline, wide)
        root.addView(gap(14))

        // ---- Swifty + speech bubble
        val botRow = LinearLayout(this)
        botRow.orientation = LinearLayout.HORIZONTAL
        botRow.gravity = Gravity.CENTER_VERTICAL
        botView = ImageView(this)
        botView.setImageResource(R.drawable.bot)
        botRow.addView(botView, LinearLayout.LayoutParams(dp(96), dp(96)))
        statusView = TextView(this)
        statusView.textSize = 15f
        statusView.setTextColor(Color.WHITE)
        statusView.background = outlined(surface, Color.parseColor("#263650"), 16)
        statusView.setPadding(dp(16), dp(14), dp(16), dp(14))
        val bubbleParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        bubbleParams.leftMargin = dp(10)
        botRow.addView(statusView, bubbleParams)
        root.addView(botRow, wide)
        try {
            val bob = ObjectAnimator.ofFloat(botView, "translationY", 0f, -dp(6).toFloat())
            bob.duration = 900
            bob.repeatMode = ValueAnimator.REVERSE
            bob.repeatCount = ValueAnimator.INFINITE
            bob.start()
        } catch (_: Throwable) {
        }

        tipView = text(13f, Color.parseColor("#FFCA69"))
        tipView.visibility = View.GONE
        tipView.setPadding(0, dp(8), 0, 0)
        root.addView(tipView, wide)
        root.addView(gap(16))

        // ---- home: send / receive, search, recent, trust line
        homeBox = LinearLayout(this)
        homeBox.orientation = LinearLayout.VERTICAL
        root.addView(homeBox, wide)

        val actionRow = LinearLayout(this)
        actionRow.orientation = LinearLayout.HORIZONTAL
        btnSend = iconButton(t("Send files", "भेजो", "Send files"), R.drawable.ic_send, rounded(mint, 16), Color.parseColor("#04130C"))
        btnSend.setOnClickListener { onSendClicked() }
        val sendP = LinearLayout.LayoutParams(0, dp(58), 1f)
        sendP.rightMargin = dp(6)
        actionRow.addView(btnSend, sendP)
        btnReceive = iconButton(t("Receive files", "लो", "Receive files"), R.drawable.ic_receive, outlined(Color.parseColor("#1B2740"), Color.parseColor("#263650"), 16), Color.WHITE)
        btnReceive.setOnClickListener { onReceiveClicked() }
        val recvP = LinearLayout.LayoutParams(0, dp(58), 1f)
        recvP.leftMargin = dp(6)
        actionRow.addView(btnReceive, recvP)
        homeBox.addView(actionRow, wide)
        val quick = LinearLayout(this)
        quick.orientation = LinearLayout.HORIZONTAL
        fun chip(label: String, act: () -> Unit) {
            val c = text(12.5f, Color.parseColor("#C8D7E9"), true)
            c.text = label
            c.background = outlined(surface, Color.parseColor("#263650"), 14)
            c.setPadding(dp(4), dp(10), dp(4), dp(10))
            c.setOnClickListener { if (!active) act() }
            val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            lp.setMargins(dp(3), 0, dp(3), 0)
            quick.addView(c, lp)
        }
        chip("📁\n" + t("Aayi files", "आई फ़ाइलें", "Received")) { library.showReceived() }
        chip("🆕\n" + t("Naya phone", "नया फ़ोन", "New phone")) { showClone() }
        chip("📲\n" + t("App do", "ऐप दो", "Give app")) { shareApp() }
        chip("🔒\n" + t("Vault", "वॉल्ट", "Vault")) { library.openVault() }
        val qp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        qp.topMargin = dp(10)
        homeBox.addView(quick, qp)
        homeBox.addView(gap(14))

        // Talk to Swifty / find a file by name
        val askRow = LinearLayout(this)
        askRow.orientation = LinearLayout.HORIZONTAL
        askRow.gravity = Gravity.CENTER_VERTICAL
        askRow.background = outlined(surface, Color.parseColor("#263650"), 14)
        askRow.setPadding(dp(12), dp(4), dp(6), dp(4))
        askRow.addView(icon(R.drawable.ic_search, mint, 22))
        askInput = EditText(this)
        askInput.hint = t("File ka naam likho, ya Swifty se pucho...", "फ़ाइल का नाम लिखो, या Swifty से पूछो...", "Type a file name, or ask Swifty...")
        askInput.setHintTextColor(Color.parseColor("#71829B"))
        askInput.setTextColor(Color.WHITE)
        askInput.textSize = 15f
        askInput.setSingleLine(true)
        askInput.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        askInput.imeOptions = EditorInfo.IME_ACTION_SEND
        askInput.background = null
        askInput.setPadding(dp(10), dp(12), dp(8), dp(12))
        askInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                onAsk()
                true
            } else false
        }
        askRow.addView(askInput, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val btnAsk = button(t("Pucho", "पूछो", "Ask"), Color.parseColor("#263650"), mint)
        btnAsk.textSize = 14f
        btnAsk.setOnClickListener { onAsk() }
        askRow.addView(btnAsk, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)))
        homeBox.addView(askRow, wide)

        searchBox = LinearLayout(this)
        searchBox.orientation = LinearLayout.VERTICAL
        homeBox.addView(searchBox, wide)

        btnSendSelected = button("Send", mint, Color.parseColor("#04130C"))
        btnSendSelected.visibility = View.GONE
        btnSendSelected.setOnClickListener {
            if (!active && selected.isNotEmpty()) {
                pickedItems = null
                pickedUris = ArrayList(selected.keys)
                chooseSendWay()
            }
        }
        val sendSelParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52))
        sendSelParams.topMargin = dp(8)
        homeBox.addView(btnSendSelected, sendSelParams)
        homeBox.addView(gap(18))

        val recentHead = LinearLayout(this)
        recentHead.orientation = LinearLayout.HORIZONTAL
        recentHead.gravity = Gravity.CENTER_VERTICAL
        val recentTitle = TextView(this)
        recentTitle.text = t("Recent Transfers", "हाल के ट्रांसफ़र", "Recent Transfers")
        recentTitle.textSize = 18f
        recentTitle.typeface = Typeface.DEFAULT_BOLD
        recentTitle.setTextColor(Color.WHITE)
        recentHead.addView(recentTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val viewAll = TextView(this)
        viewAll.text = t("Sab dekho ›", "सब देखो ›", "View all ›")
        viewAll.textSize = 14f
        viewAll.setTextColor(mint)
        viewAll.setPadding(dp(8), dp(6), 0, dp(6))
        viewAll.setOnClickListener { showHistory() }
        recentHead.addView(viewAll)
        homeBox.addView(recentHead, wide)

        recentBox = LinearLayout(this)
        recentBox.orientation = LinearLayout.VERTICAL
        val recentP = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        recentP.topMargin = dp(8)
        homeBox.addView(recentBox, recentP)

        val trust = LinearLayout(this)
        trust.orientation = LinearLayout.HORIZONTAL
        trust.gravity = Gravity.CENTER_VERTICAL
        trust.background = outlined(surface, Color.parseColor("#1E3A30"), 14)
        trust.setPadding(dp(14), dp(12), dp(14), dp(12))
        trust.addView(icon(R.drawable.ic_shield, mint, 26))
        val trustText = TextView(this)
        trustText.text = t("Secure. Fast. Private.\nFile seedhi phone se phone, har file SHA-256 se jaanchi hui.", "सुरक्षित. तेज़. प्राइवेट.\nफ़ाइल सीधी फ़ोन से फ़ोन, हर फ़ाइल SHA-256 से जाँची हुई।", "Secure. Fast. Private.\nFiles go phone to phone, every file checked with SHA-256.")
        trustText.textSize = 13f
        trustText.setTextColor(grey)
        trustText.setPadding(dp(12), 0, 0, 0)
        trust.addView(trustText)
        val trustP = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        trustP.topMargin = dp(12)
        homeBox.addView(trust, trustP)

        val madeBy = text(12f, Color.parseColor("#71829B"))
        madeBy.text = "Made with ♥ by Himanshu"
        madeBy.setPadding(0, dp(14), 0, 0)
        madeBy.setOnClickListener { showAbout() }
        homeBox.addView(madeBy, wide)

        // ---- transfer area
        linkView = text(13f, Color.parseColor("#FFCA69"))
        root.addView(linkView, wide)
        root.addView(gap(8))

        qrView = ImageView(this)
        qrView.visibility = View.GONE
        qrView.background = rounded(Color.WHITE, 18)
        qrView.setPadding(dp(14), dp(14), dp(14), dp(14))
        root.addView(qrView, LinearLayout.LayoutParams(dp(270), dp(270)))

        altView = text(14f, Color.parseColor("#06B6D4"), true)
        altView.visibility = View.GONE
        altView.setPadding(dp(8), dp(10), dp(8), dp(10))
        altView.setOnClickListener { toggleBrowserQr() }
        root.addView(altView, wide)

        btnAddMore = button(t("+ Aur file jodo", "+ और फ़ाइल जोड़ो", "+ Add more files"), Color.parseColor("#263650"), Color.WHITE)
        btnAddMore.textSize = 15f
        btnAddMore.visibility = View.GONE
        btnAddMore.setOnClickListener {
            if (hosting && !hostReceiveOnly) {
                addingMore = true
                showPicker()
            }
        }
        val addParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48))
        addParams.topMargin = dp(6)
        root.addView(btnAddMore, addParams)

        // Success header
        successBox = LinearLayout(this)
        successBox.orientation = LinearLayout.VERTICAL
        successBox.gravity = Gravity.CENTER_HORIZONTAL
        successBox.visibility = View.GONE
        val checkCircle = ImageView(this)
        checkCircle.setImageResource(R.drawable.ic_check)
        checkCircle.setColorFilter(mint)
        val ring = GradientDrawable()
        ring.shape = GradientDrawable.OVAL
        ring.setColor(Color.parseColor("#0F2A22"))
        ring.setStroke(dp(4), mint)
        checkCircle.background = ring
        checkCircle.setPadding(dp(26), dp(26), dp(26), dp(26))
        successBox.addView(checkCircle, LinearLayout.LayoutParams(dp(120), dp(120)))
        successTitle = text(26f, Color.WHITE, true)
        successTitle.text = t("Transfer Complete", "ट्रांसफ़र पूरा", "Transfer Complete")
        successTitle.setPadding(0, dp(12), 0, 0)
        successBox.addView(successTitle, wide)
        root.addView(successBox, wide)

        bar = RingView(this)
        bar.max = 1000
        bar.caption = "TRANSFERRING..."
        bar.visibility = View.GONE
        val ringP = LinearLayout.LayoutParams(dp(210), dp(210))
        ringP.topMargin = dp(8)
        root.addView(bar, ringP)

        speedView = text(40f, mint, true)
        speedView.setOnClickListener { shareTheCode() }
        root.addView(speedView, wide)

        qualityView = text(13f, grey, true)
        root.addView(qualityView, wide)
        root.addView(gap(8))

        // File card: name, thin bar, percent
        fileCard = LinearLayout(this)
        fileCard.orientation = LinearLayout.VERTICAL
        fileCard.background = outlined(surface, Color.parseColor("#263650"), 16)
        fileCard.setPadding(dp(16), dp(12), dp(16), dp(14))
        fileCard.visibility = View.GONE
        fileName = TextView(this)
        fileName.textSize = 15f
        fileName.typeface = Typeface.DEFAULT_BOLD
        fileName.setTextColor(Color.WHITE)
        fileName.setSingleLine(true)
        fileName.ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        fileCard.addView(fileName, wide)
        val fileRow = LinearLayout(this)
        fileRow.orientation = LinearLayout.HORIZONTAL
        fileRow.gravity = Gravity.CENTER_VERTICAL
        fileBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        fileBar.max = 1000
        try {
            fileBar.progressTintList = android.content.res.ColorStateList.valueOf(mint)
            fileBar.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#263650"))
        } catch (_: Throwable) {
        }
        fileRow.addView(fileBar, LinearLayout.LayoutParams(0, dp(10), 1f))
        filePct = TextView(this)
        filePct.textSize = 13f
        filePct.setTextColor(mint)
        filePct.setPadding(dp(10), 0, 0, 0)
        fileRow.addView(filePct)
        val fileRowP = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        fileRowP.topMargin = dp(8)
        fileCard.addView(fileRow, fileRowP)
        root.addView(fileCard, wide)

        etaView = text(14f, grey)
        etaView.setPadding(0, dp(8), 0, 0)
        root.addView(etaView, wide)

        detailView = text(13f, grey)
        detailView.setPadding(0, dp(4), 0, 0)
        root.addView(detailView, wide)
        root.addView(gap(14))

        val ctrlRow = LinearLayout(this)
        ctrlRow.orientation = LinearLayout.HORIZONTAL
        btnPause = button(t("Ⅱ  Pause", "Ⅱ  रोको", "Ⅱ  Pause"), Color.TRANSPARENT, mint)
        btnPause.background = outlined(surface, Color.parseColor("#2E4A3E"), 14)
        btnPause.visibility = View.GONE
        btnPause.setOnClickListener { togglePause() }
        val pauseParams = LinearLayout.LayoutParams(0, dp(54), 1f)
        pauseParams.rightMargin = dp(6)
        ctrlRow.addView(btnPause, pauseParams)
        btnCancel = button(t("✕  Cancel", "✕  रद्द करो", "✕  Cancel"), Color.TRANSPARENT, Color.parseColor("#FF8A8A"))
        btnCancel.background = outlined(Color.parseColor("#2A1820"), Color.parseColor("#6B2A36"), 14)
        btnCancel.visibility = View.GONE
        btnCancel.setOnClickListener { stopEverything(Lang.tr(if (hosting) "Band kar diya." else "Theek hai, rok diya.")) }
        val cancelP = LinearLayout.LayoutParams(0, dp(54), 1f)
        cancelP.leftMargin = dp(6)
        ctrlRow.addView(btnCancel, cancelP)
        root.addView(ctrlRow, wide)

        doneBox = LinearLayout(this)
        doneBox.orientation = LinearLayout.VERTICAL
        doneBox.visibility = View.GONE
        val doneParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        doneParams.topMargin = dp(10)
        root.addView(doneBox, doneParams)

        receivedBox = LinearLayout(this)
        receivedBox.orientation = LinearLayout.VERTICAL
        root.addView(receivedBox, wide)

        root.addView(gap(18))
        logToggle = text(12f, Color.parseColor("#71829B"))
        logToggle.text = t("Show details", "विवरण दिखाओ", "Show details")
        logToggle.setPadding(dp(8), dp(8), dp(8), dp(8))
        logToggle.setOnClickListener { showLog(logView.visibility != View.VISIBLE) }
        root.addView(logToggle, wide)
        logView = TextView(this)
        logView.visibility = View.GONE
        logView.textSize = 11f
        logView.setTextColor(Color.parseColor("#71829B"))
        logView.setTextIsSelectable(true)
        root.addView(logView, wide)
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (e: Exception) {
            "?"
        }
        log("DropSwift build $version, Android ${Build.VERSION.RELEASE}, ${Build.MANUFACTURER} ${Build.MODEL}")

        val scroll = ScrollView(this)
        scroll.setBackgroundColor(bg)
        scroll.isFillViewport = true
        scroll.addView(root)

        // ---- bottom menu: Home / Transfers / Settings
        val nav = LinearLayout(this)
        nav.orientation = LinearLayout.HORIZONTAL
        nav.setBackgroundColor(Color.parseColor("#0E1424"))
        nav.setPadding(0, dp(6), 0, dp(6))
        fun navItem(label: String, res: Int, color: Int, onClick: () -> Unit) {
            val item = LinearLayout(this)
            item.orientation = LinearLayout.VERTICAL
            item.gravity = Gravity.CENTER
            item.addView(icon(res, color, 24))
            val t = TextView(this)
            t.text = label
            t.textSize = 12f
            t.setTextColor(color)
            t.gravity = Gravity.CENTER
            item.addView(t)
            item.setOnClickListener { onClick() }
            nav.addView(item, LinearLayout.LayoutParams(0, dp(52), 1f))
        }
        navItem(t("Home", "होम", "Home"), R.drawable.ic_home, mint) { scroll.smoothScrollTo(0, 0) }
        navItem(t("Transfers", "ट्रांसफ़र", "Transfers"), R.drawable.ic_transfers, grey) { showHistory() }
        navItem(t("Settings", "सेटिंग्स", "Settings"), R.drawable.ic_settings, grey) { showSettings() }

        val screen = LinearLayout(this)
        screen.orientation = LinearLayout.VERTICAL
        screen.setBackgroundColor(bg)
        screen.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        screen.addView(nav, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        setContentView(screen)
        refreshRecent()
    }

    /** Last 3 transfers on the home screen. */
    private fun refreshRecent() {
        recentBox.removeAllViews()
        val list = History.list(applicationContext).take(3)
        if (list.isEmpty()) {
            val empty = text(14f, Color.parseColor("#9AA9BD"))
            empty.text = t("📂\nAbhi koi transfer nahi.\nSend ya Receive dabao.", "📂\nअभी कोई ट्रांसफ़र नहीं।\nभेजो या लो दबाओ।", "📂\nNo transfers yet.\nTap Send or Receive.")
            empty.background = outlined(Color.parseColor("#151C2E"), Color.parseColor("#263650"), 16)
            empty.setPadding(dp(14), dp(18), dp(14), dp(18))
            recentBox.addView(empty)
            return
        }
        val fmt = SimpleDateFormat("d MMM, h:mm a", Locale.US)
        for (e in list) {
            val row = TextView(this)
            val mark = if (e.ok) "✓" else "✗"
            val dir = if (e.incoming) t("Aayi", "आई", "Received") else t("Bheji", "भेजी", "Sent")
            row.text = "$mark $dir · ${e.who}\n${e.files} file · ${size(e.bytes)} · ${fmt.format(Date(e.time))}"
            row.textSize = 13f
            row.setTextColor(if (e.ok) Color.parseColor("#C8D7E9") else Color.parseColor("#FF9A9A"))
            row.background = rounded(Color.parseColor("#151C2E"), 12)
            row.setPadding(dp(14), dp(10), dp(14), dp(10))
            if (e.uri.isNotEmpty()) row.setOnClickListener { openFile(Uri.parse(e.uri)) }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.bottomMargin = dp(6)
            recentBox.addView(row, lp)
        }
    }

    // ------------------------------------------------------------- the bot

    /** Swifty says something in the bubble. */
    private fun say(s: String) {
        val shown = Lang.tr(s)
        lastSaid = shown
        ui.post { statusView.text = shown }
        log("> $s")
    }

    private var lastSaid = ""
    /** Last thing that went wrong, so Swifty can explain it when asked. */
    private var lastProblem = ""

    private fun t(hinglish: String, hindi: String, english: String) = Lang.t(hinglish, hindi, english)

    private fun phoneFault(s: String): String {
        val m = t("Phone ki dikkat: ", "फ़ोन की दिक्कत: ", "Phone problem: ") + Lang.tr(s)
        lastProblem = m
        return m
    }

    private fun appFault(s: String): String {
        val m = t("App ki dikkat: ", "ऐप की दिक्कत: ", "App problem: ") + Lang.tr(s)
        lastProblem = m
        return m
    }

    private fun netFault(s: String): String {
        val m = t("Network ki dikkat: ", "नेटवर्क की दिक्कत: ", "Network problem: ") + Lang.tr(s)
        lastProblem = m
        return m
    }

    /** Turns a technical failure into plain words and says whose problem it is. */
    private fun diagnose(e: Throwable): String {
        val raw = (e.message ?: e.javaClass.simpleName)
        val m = raw.lowercase(Locale.US)
        return when {
            m.contains("cancel") -> "Theek hai, rok diya."
            m.contains("integrity failed") ->
                netFault("file raste mein kharab ho gayi (SHA-256 match nahi hua), isliye maine use hata diya. Dobara bhejo.")
            m.contains("not confirmed") ->
                netFault("saara data bhej diya, par aakhri second mein link toot gaya, isliye doosre phone se 'mil gaya' ki khabar nahi aayi. Doosre phone pe Download/DropSwift check karo.")
            m.contains("enospc") || m.contains("no space") ->
                phoneFault("phone ka storage bhar gaya. Thodi jagah khaali karke dobara lo.")
            m.contains("different dropswift version") || m.contains("old or foreign") ->
                appFault("dono phone pe alag-alag version hai. Dono pe naya DropSwift install karo.")
            m.contains("could not make a direct link") ->
                netFault("dono ke internet seedha link nahi banne de rahe. Aksar mobile data pe hota hai. Ek phone ko Wi-Fi pe laake dobara try karo.")
            m.contains("no internet") || m.contains("helper") || m.contains("unable to resolve host") ->
                phoneFault("internet nahi chal raha. Data ya Wi-Fi check karke dobara try karo.")
            m.contains("did not join in time") ->
                "Doosra phone juda hi nahi. Code sahi daala tha? Dobara try karo."
            m.contains("lan sender not found") ->
                netFault("bhejne wala phone is network pe nahi mila. Dono phone ek hi hotspot ya Wi-Fi pe hone chahiye. Lene wale phone ko pehle bhejne wale ke hotspot se jodo, phir QR scan karo.")
            m.contains("not reachable") ->
                netFault("bhejne wale phone tak pahunch nahi paya. Dono phone paas laao, bhejne wale pe QR khula rakho, phir dobara scan karo.")
            m.contains("address already in use") || m.contains("eaddrinuse") ->
                appFault("pichla transfer abhi poori tarah band nahi hua. 5 second ruk ke dobara try karo.")
            e is EOFException || m.contains("reset") || m.contains("broken pipe") || m.contains("timed out") ||
                m.contains("abort") || m.contains("socket closed") || m.contains("link closed") ||
                m.contains("link went silent") || m.contains("did not arrive completely") || m.contains("did not confirm") || m.contains("eof") ->
                netFault("beech mein link toot gaya. Phone door ho gaye, ya doosre phone pe app band ho gaya. Paas aake dobara bhejo.")
            e is SecurityException || m.contains("permission") || m.contains("cannot open") ->
                phoneFault("is file ko padhne ki ijazat nahi mili. File dobara chun ke bhejo.")
            m.contains("cannot create") || m.contains("cannot re-open") ->
                phoneFault("file save nahi ho payi. Storage mein jagah aur permission check karo.")
            else -> appFault("kuch gadbad hui ($raw). Yeh app ki galti lag rahi hai. 'Show details' ka text app banane wale ko bhej do.")
        }
    }

    private fun showTip(s: String?) {
        if (s == null) {
            tipView.visibility = View.GONE
        } else {
            tipView.text = s
            tipView.visibility = View.VISIBLE
            log("tip: $s")
        }
    }

    /** Things about the phone itself that can hurt a transfer. */
    private fun phoneCheck(receiving: Boolean): String? {
        val tips = ArrayList<String>()
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (pm.isPowerSaveMode) tips.add("Battery saver on hai, isse speed kam ho sakti hai.")
        } catch (_: Throwable) {
        }
        batteryTip()?.let { tips.add(it) }
        if (receiving) {
            try {
                val free = StatFs(Environment.getExternalStorageDirectory().path).availableBytes
                if (free < 2L * 1024 * 1024 * 1024) tips.add("Phone mein sirf ${size(free)} jagah bachi hai.")
            } catch (_: Throwable) {
            }
        }
        return if (tips.isEmpty()) null else "Swifty ki salah: " + tips.joinToString(" ")
    }

    /** Battery low (and not charging) or phone hot. */
    private fun batteryTip(): String? {
        return try {
            val bi = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
            val level = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            val plugged = bi.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            val temp = bi.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0
            val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1
            val out = ArrayList<String>()
            if (pct in 0..19 && !plugged) out.add("Battery $pct% hai, lamba transfer ho toh charger laga lo.")
            if (temp >= 42.0) out.add(String.format(Locale.US, "Phone garam hai (%.0f°C), isse speed kam ho sakti hai.", temp))
            if (out.isEmpty()) null else out.joinToString(" ")
        } catch (_: Throwable) {
            null
        }
    }

    /** Understands short Hindi/Hinglish/English requests typed to Swifty. Works offline. */
    private fun onAsk() {
        val raw = askInput.text.toString().trim()
        try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(askInput.windowToken, 0)
        } catch (_: Throwable) {
        }
        if (raw.isEmpty()) {
            say("Kuch likho, jaise \"video bhejo\", \"file leni hai\", \"door bhejna hai\", ya kisi file ka naam.")
            return
        }
        log("you: $raw")
        askInput.setText("")
        val q = " " + raw.lowercase(Locale.US).replace(Regex("[^a-z0-9\\u0900-\\u097f ]"), " ") + " "
        fun has(vararg words: String) = words.any { q.contains(" $it") }

        val wantsLang = has("language", "bhasha", "भाषा", "english", "hindi", "हिंदी", "hinglish", "angrezi", "अंग्रेज़ी")
        val wantsHelp = has("help", "madad", "मदद", "kaise", "kese", "कैसे", "kya kar", "samjha", "how")
        val wantsSlow = has("slow", "dheem", "dhim", "धीम", "late", "der ", "der laga", "atak", "अटक", "ruk", "hang", "jaldi nahi", "jaldi nhi")
        val wantsFail = has("nahi ho", "nhi ho", "nahi aa", "nhi aa", "नहीं हो", "नहीं आ", "jud nahi", "jud nhi", "connect nahi", "connect nhi",
            "not work", "not connect", "fail", "problem", "dikkat", "दिक्कत", "error", "kyu nahi", "kyon nahi", "kyun nahi", "scan nahi", "toot", "टूट")
        val wantsSpeed = has("speed", "स्पीड", "tez", "तेज़", "fast", "badh", "बढ़")
        val wantsFar = has("door", "dur ", "दूर", "internet", "इंटरनेट", "online", "far")
        val wantsApple = has("iphone", "ipad", "laptop", "लैपटॉप", "computer", "pc ", "mac ", "windows")
        val wantsWhere = has("kahan", "kaha ", "कहाँ", "where", "folder") && has("file", "फ़ाइल", "save", "gayi", "gaya", "aayi", "गई", "आई")
        val wantsReceive = has("receive", "lena", "leni", "लेनी", "लेना", "le lo", "lelo", "mangw", "aa rahi", "aane", "lunga", "lungi")
        val wantsSend = has("bhej", "भेज", "send", "share", "de do", "dedo", "dena", "transfer")
        val wantsGoogle = has("google", "search karo", "net pe dekh", "internet pe dekh")
        val wantsSafe = has("safe", "secure", "suraksh", "सुरक्ष", "hack", "privacy", "chori")
        val wantsHowMany = has("kitne phone", "kitne log", "how many", "ek saath kitne")
        val wantsNoNet = has("bina internet", "without internet", "net chahiye", "internet chahiye", "data lagega", "data lagta", "बिना इंटरनेट")
        val wantsWho = has("kisne banaya", "kisne bana", "who made", "creator", "किसने बनाया", "banane wala")
        val isQuestion = raw.contains("?") || has(
            "kya", "kyun", "kyu", "kyon", "kaise", "kese", "kab", "kaun", "kon", "kitna", "kitni", "kitne",
            "what", "why", "how", "when", "which", "who", "matlab", "meaning", "क्या", "क्यों", "कैसे"
        )

        when {
            wantsLang -> {
                when {
                    has("english", "angrezi", "अंग्रेज़ी") -> setLanguage(Lang.ENGLISH)
                    has("hinglish") -> setLanguage(Lang.HINGLISH)
                    has("hindi", "हिंदी") -> setLanguage(Lang.HINDI)
                    else -> chooseLanguage(false)
                }
            }
            wantsWho -> say(t("DropSwift Himanshu ne banaya hai.", "DropSwift को Himanshu ने बनाया है।", "DropSwift was made by Himanshu."))
            (wantsSlow || wantsFail) && active -> speedNow()
            wantsSlow || (wantsFail && (wantsReceive || has("scan", "qr", "jud", "connect", "aa ", "aati", "aata"))) -> receiveHelp()
            wantsFail && lastProblem.isNotEmpty() -> say(t("Pichhli dikkat yeh thi: ", "पिछली दिक्कत यह थी: ", "The last problem was: ") + lastProblem)
            active -> say("Abhi ek kaam chal raha hai. Khatam hone do, ya Cancel/Band karo dabao.")
            wantsGoogle -> openGoogle(raw.replace(Regex("(?i)google( pe| par| se)?|search karo|dhoondo|dhundo"), " ").trim())
            wantsSafe -> say("Paas wale mode mein file seedhi phone se phone jaati hai, kisi server pe nahi. Har baar naya random password wala link banta hai, sirf QR scan karne wala jud sakta hai, aur har file SHA-256 se jaanchi jaati hai.")
            wantsHowMany -> say("Ek QR ko 3 ya zyada phone scan kar sakte hain. Par speed un sab mein bant jaati hai, toh jitne zyada phone, har ek ko utni kam speed.")
            wantsNoNet -> say("Paas wale mode mein internet ya data bilkul nahi lagta, bas dono phone ka Wi-Fi on hona chahiye. Internet sirf 'Bahut door' wale mode mein lagta hai.")
            wantsWhere -> say("Aayi hui files phone ke Download/DropSwift folder mein hoti hain. Ho jaane ke baad list mein naam pe dabao toh seedha khul jayegi.")
            wantsApple -> say("iPhone ya laptop pe app nahi chahiye. Is phone pe Send files dabao, file chuno, 'Paas mein' chuno. Phir QR ke neeche 'iPhone ya laptop' dabao, main steps bataunga.")
            wantsSpeed -> speedHelp()
            wantsHelp && !wantsSend && !wantsReceive -> say("Bhejne ke liye: Send files dabao, file chuno, QR dikhega. Lene wala: Receive files dabake woh QR scan kare, file aa jayegi. Ek QR ko 3 ya zyada phone scan kar sakte hain.")
            wantsReceive && !wantsSend -> {
                if (wantsFar) {
                    say("Theek hai, internet se lete hain.")
                    startInternetReceive()
                } else {
                    say("Theek hai! Bhejne wale phone ka QR scan karo.")
                    ensureNearby { openScanner() }
                }
            }
            wantsSend -> {
                val name = fileWords(q)
                if (name.length >= 2) findFiles(name) else onSendClicked()
            }
            isQuestion && !wantsHelp -> offerGoogle(raw)
            else -> findFiles(raw)
        }
    }

    /** One check line: ✓ when fine, ✗ with what to do when not. */
    private class Check(val ok: Boolean, val text: String)

    /** Everything on this phone that can stop or slow a receive, in plain words. */
    private fun phoneChecks(): List<Check> {
        val out = ArrayList<Check>()
        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        if (p2p == null || channel == null) {
            out.add(Check(false, t("Is phone mein Wi-Fi Direct nahi hai. 'Hotspot ya same Wi-Fi' ya internet mode use karo.", "इस फ़ोन में Wi-Fi Direct नहीं है। 'हॉटस्पॉट या एक ही Wi-Fi' या इंटरनेट मोड इस्तेमाल करो।", "This phone has no Wi-Fi Direct. Use 'Hotspot or same Wi-Fi' or internet mode.")))
        }
        out.add(
            if (wifi.isWifiEnabled) Check(true, t("Wi-Fi on hai", "Wi-Fi चालू है", "Wi-Fi is on"))
            else Check(false, t("Wi-Fi band hai. On karo (internet ki zaroorat nahi).", "Wi-Fi बंद है। चालू करो (इंटरनेट की ज़रूरत नहीं)।", "Wi-Fi is off. Turn it on (no internet needed)."))
        )
        val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION
        out.add(
            if (checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED) Check(true, t("Paas ke phone ki ijazat mili hui hai", "पास के फ़ोन की इजाज़त मिली हुई है", "Nearby devices permission granted"))
            else Check(false, t("Paas ke phone dhoondne ki ijazat nahi di. Receive dabake 'Allow' karo.", "पास के फ़ोन ढूँढने की इजाज़त नहीं दी। Receive दबाकर 'Allow' करो।", "Nearby devices permission missing. Tap Receive and choose Allow."))
        )
        if (Build.VERSION.SDK_INT < 33) {
            try {
                val lm = getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
                val on = if (Build.VERSION.SDK_INT >= 28) lm.isLocationEnabled else true
                out.add(
                    if (on) Check(true, t("Location on hai", "लोकेशन चालू है", "Location is on"))
                    else Check(false, t("Location band hai. Is Android pe Wi-Fi Direct ke liye Location on chahiye.", "लोकेशन बंद है। इस Android पर Wi-Fi Direct के लिए लोकेशन चालू चाहिए।", "Location is off. This Android version needs Location on for Wi-Fi Direct."))
                )
            } catch (_: Throwable) {
            }
        }
        try {
            val info = wifi.connectionInfo
            val onRouter = info != null && info.networkId != -1
            if (onRouter) {
                val f = info.frequency
                out.add(
                    Check(
                        false,
                        t("Phone ghar ke Wi-Fi router se bhi juda hai (${if (f >= 4900) "5" else "2.4"} GHz). Isse link ka channel bant jata hai aur speed aadhi ho sakti hai. Transfer ke waqt router 'Forget/Disconnect' karo.",
                            "फ़ोन घर के Wi-Fi राउटर से भी जुड़ा है (${if (f >= 4900) "5" else "2.4"} GHz)। इससे चैनल बँट जाता है और स्पीड आधी हो सकती है। ट्रांसफ़र के समय राउटर से डिस्कनेक्ट करो।",
                            "This phone is also on a home router (${if (f >= 4900) "5" else "2.4"} GHz). That splits the radio and can halve the speed. Disconnect from the router while transferring.")
                    )
                )
            } else {
                out.add(Check(true, t("Kisi router se juda nahi (sabse tez)", "किसी राउटर से जुड़ा नहीं (सबसे तेज़)", "Not on a router (fastest)")))
            }
            if (!wifi.is5GHzBandSupported) {
                out.add(Check(false, t("Is phone mein 5 GHz nahi hai, toh speed 2.4 GHz tak hi rahegi (lagbhag 3-8 MB/s).", "इस फ़ोन में 5 GHz नहीं है, तो स्पीड 2.4 GHz तक ही रहेगी (लगभग 3-8 MB/s)।", "This phone has no 5 GHz, so speed stays at 2.4 GHz levels (about 3-8 MB/s).")))
            }
        } catch (_: Throwable) {
        }
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            out.add(
                if (pm.isPowerSaveMode) Check(false, t("Battery saver on hai. Band karo, yeh Wi-Fi ko dheema kar deta hai.", "बैटरी सेवर चालू है। बंद करो, यह Wi-Fi को धीमा कर देता है।", "Battery saver is on. Turn it off, it slows Wi-Fi."))
                else Check(true, t("Battery saver band hai", "बैटरी सेवर बंद है", "Battery saver is off"))
            )
        } catch (_: Throwable) {
        }
        try {
            val bi = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (bi != null) {
                val temp = bi.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0
                val level = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) * 100 / maxOf(1, bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100))
                if (temp >= 42.0) out.add(Check(false, t("Phone garam hai (${temp.toInt()}°C). Garam phone apni speed khud kam kar deta hai. Cover hatao, thanda hone do.", "फ़ोन गरम है (${temp.toInt()}°C)। गरम फ़ोन अपनी स्पीड खुद कम कर देता है। कवर हटाओ, ठंडा होने दो।", "The phone is hot (${temp.toInt()}°C) and throttles itself. Remove the case and let it cool.")))
                if (level in 0..15) out.add(Check(false, t("Battery $level% hai. Kam battery pe phone speed ghata deta hai, charger lagao.", "बैटरी $level% है। कम बैटरी पर फ़ोन स्पीड घटा देता है, चार्जर लगाओ।", "Battery is at $level%. Phones slow down on low battery; plug in.")))
            }
        } catch (_: Throwable) {
        }
        try {
            val free = StatFs(Environment.getExternalStorageDirectory().path).availableBytes
            out.add(
                if (free < 2L * 1024 * 1024 * 1024) Check(false, t("Sirf ${size(free)} jagah bachi hai. Badi file ke liye jagah khaali karo.", "सिर्फ़ ${size(free)} जगह बची है। बड़ी फ़ाइल के लिए जगह खाली करो।", "Only ${size(free)} free. Free up space for big files."))
                else Check(true, t("Jagah kaafi hai (${size(free)} khaali)", "जगह काफ़ी है (${size(free)} खाली)", "Enough space (${size(free)} free)"))
            )
        } catch (_: Throwable) {
        }
        return out
    }

    /** Swifty checks this phone and explains why receiving fails or is slow. */
    private fun receiveHelp() {
        val checks = phoneChecks()
        val bad = checks.filter { !it.ok }
        val sb = StringBuilder()
        for (c in checks) sb.append(if (c.ok) "✓  " else "✗  ").append(c.text).append("\n\n")
        if (lastProblem.isNotEmpty()) {
            sb.append(t("Pichhli baar: ", "पिछली बार: ", "Last time: ")).append(lastProblem).append("\n\n")
        }
        val last = History.list(applicationContext).firstOrNull()
        if (last != null && last.ok && last.mbps > 0) {
            sb.append(t("Pichhla transfer: ", "पिछला ट्रांसफ़र: ", "Last transfer: ")).append(String.format(Locale.US, "%.1f MB/s", last.mbps)).append("\n\n")
        }
        sb.append(
            t("Doosre phone pe bhi: DropSwift khula rakho, QR wali screen band mat karo, dono phone 1-2 m paas, beech mein deewar nahi. Dono pe same naya DropSwift ho.",
                "दूसरे फ़ोन पर भी: DropSwift खुला रखो, QR वाली स्क्रीन बंद मत करो, दोनों फ़ोन 1-2 मीटर पास, बीच में दीवार नहीं। दोनों पर एक ही नया DropSwift हो।",
                "On the other phone too: keep DropSwift and its QR screen open, keep the phones within 1-2 m with no wall between, and use the same new DropSwift on both.")
        )
        say(
            if (bad.isEmpty()) t("Is phone mein sab theek hai. Dikkat doosre phone ya doori mein ho sakti hai, neeche dekho.", "इस फ़ोन में सब ठीक है। दिक्कत दूसरे फ़ोन या दूरी में हो सकती है, नीचे देखो।", "Everything looks fine on this phone. The issue may be the other phone or distance; see below.")
            else t("${bad.size} cheez mili jo receive ko rok ya dheema kar sakti hain:\n", "${bad.size} चीज़ें मिलीं जो receive को रोक या धीमा कर सकती हैं:\n", "Found ${bad.size} thing(s) that can block or slow receiving:\n") + bad.joinToString("\n") { "✗ " + it.text }
        )
        Kit.ask(
            this, t("Swifty ki jaanch", "Swifty की जाँच", "Swifty's check-up"), sb.toString().trim(),
            t("Samajh gaya", "समझ गया", "Got it"), {},
            third = t("Wi-Fi settings kholo", "Wi-Fi सेटिंग्स खोलो", "Open Wi-Fi settings"), onThird = {
                try {
                    startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                } catch (_: Exception) {
                }
            }
        )
    }

    /** What speed to expect and how to get it. */
    private fun speedHelp() {
        val tips = t(
            "1) Paas wala mode, 5 GHz (ya Auto) chuno.\n2) Dono phone 1-2 m paas, beech mein deewar ya body nahi.\n3) Dono phone ghar ke Wi-Fi router se disconnect karo.\n4) Battery saver band, phone thanda.\n5) Jo phone naya/tez hai usse bhejo.\n6) Ek saath kai phone lenge toh speed bantegi.\n7) Bahut saari chhoti files ho toh folder bhejo.\n\nAsli speed phone ki Wi-Fi chip pe tikti hai: naye phone 60-100 MB/s, purane ya sasta Wi-Fi 10-30 MB/s, 2.4 GHz 3-8 MB/s.",
            "1) पास वाला मोड, 5 GHz (या ऑटो) चुनो।\n2) दोनों फ़ोन 1-2 मीटर पास, बीच में दीवार या शरीर नहीं।\n3) दोनों फ़ोन घर के Wi-Fi राउटर से हटाओ।\n4) बैटरी सेवर बंद, फ़ोन ठंडा।\n5) जो फ़ोन नया/तेज़ है उससे भेजो।\n6) एक साथ कई फ़ोन लेंगे तो स्पीड बँटेगी।\n7) बहुत सारी छोटी फ़ाइलें हों तो फ़ोल्डर भेजो।\n\nअसली स्पीड फ़ोन की Wi-Fi चिप पर टिकी है: नए फ़ोन 60-100 MB/s, पुराने 10-30 MB/s, 2.4 GHz 3-8 MB/s।",
            "1) Use nearby mode with 5 GHz (or Auto).\n2) Keep phones 1-2 m apart with no wall or body between.\n3) Disconnect both from the home router.\n4) Battery saver off, phone cool.\n5) Send from the newer/faster phone.\n6) Several receivers share the speed.\n7) For many small files, send the folder.\n\nReal speed depends on the phone's Wi-Fi chip: new phones 60-100 MB/s, older ones 10-30 MB/s, 2.4 GHz 3-8 MB/s."
        )
        say(t("Speed badhane ke tareeke neeche hain.", "स्पीड बढ़ाने के तरीके नीचे हैं।", "Ways to get more speed are below."))
        Kit.ask(this, t("Speed kaise badhaye", "स्पीड कैसे बढ़ाएँ", "Getting more speed"), tips, t("Theek hai", "ठीक है", "OK"), {},
            third = t("Mera phone jaancho", "मेरा फ़ोन जाँचो", "Check my phone"), onThird = { receiveHelp() })
    }

    /** During a transfer: explain the current speed. */
    private fun speedNow() {
        val bad = phoneChecks().filter { !it.ok }
        val now = String.format(Locale.US, "%.1f MB/s", emaSpeed)
        val band = if (linkFreq >= 4900) "5 GHz" else if (linkFreq > 0) "2.4 GHz" else "?"
        say(
            t("Abhi $now ($band). ", "अभी $now ($band)। ", "Now $now ($band). ") +
                (if (linkFreq in 1..4899) t("2.4 GHz link dheema hota hai; paas laake 5 GHz se bhejo. ", "2.4 GHz लिंक धीमा होता है; पास लाकर 5 GHz से भेजो। ", "2.4 GHz is slow; come closer and use 5 GHz. ") else "") +
                (if (bad.isEmpty()) t("Is phone mein koi rukawat nahi mili. Phone paas laao, doosre phone ki battery saver band karo.", "इस फ़ोन में कोई रुकावट नहीं मिली। फ़ोन पास लाओ, दूसरे फ़ोन का बैटरी सेवर बंद करो।", "Nothing on this phone is slowing it. Bring the phones closer and turn off battery saver on the other one.")
                else bad.joinToString(" ") { it.text })
        )
    }

    /** Swifty does not know the answer: offer to look it up on the web. */
    private fun offerGoogle(question: String) {
        say("Yeh mujhe pakka nahi pata. Google pe dhoond ke dikhaun?")
        Kit.ask(
            this, t("Google pe dhoondun?", "Google पर ढूँढूँ?", "Search Google?"), question,
            t("Haan, dhoondo", "हाँ, ढूँढो", "Yes, search"), { openGoogle(question) },
            t("Nahi", "नहीं", "No"), null
        )
    }

    private fun openGoogle(question: String) {
        if (question.length < 2) {
            say("Kya dhoondna hai? Likho, jaise \"google wifi direct kya hai\".")
            return
        }
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(question))))
            say("Google khol diya. Jawab dekh ke wapas aa jao.")
        } catch (e: Exception) {
            say(phoneFault("browser nahi khul raha. Internet aur browser app check karo."))
        }
    }

    /** During a transfer: speak up once if the speed falls far below what this link was giving. */
    private var peakSpeed = 0.0
    private var slowTicks = 0
    private var slowTold = false

    private fun watchSpeed(mbps: Double) {
        if (mbps > peakSpeed) peakSpeed = mbps
        if (peakSpeed < 5.0 || slowTold) return
        if (mbps < peakSpeed * 0.3) slowTicks++ else slowTicks = 0
        if (slowTicks >= 15) {
            slowTold = true
            showTip("Swifty: speed gir gayi hai (pehle ${peakSpeed.toInt()} MB/s thi). Dono phone paas laao aur beech mein kuch na ho.")
        }
    }

    /** Drops the command words so only the file name is left, e.g. "shaadi wali video bhejo" -> "shaadi". */
    private fun fileWords(t: String): String {
        val skip = setOf(
            "bhej", "bhejo", "bhejna", "bhejni", "bhejdo", "send", "share", "karo", "kar", "do", "de", "dedo", "dena",
            "file", "files", "wali", "wala", "wale", "ko", "ki", "ka", "ke", "mujhe", "muje", "hai", "he", "please", "plz",
            "yeh", "ye", "woh", "wo", "mera", "meri", "mere", "transfer", "is", "us", "abhi", "jaldi", "the", "a", "my",
            "video", "videos", "photo", "photos", "pic", "pics", "image", "song", "gaana", "gana", "pdf", "apk", "doc", "naam"
        )
        val kept = t.trim().split(Regex("\\s+")).filter { it.isNotEmpty() && it !in skip }
        return kept.joinToString(" ").trim()
    }

    private fun showLog(show: Boolean) {
        logView.visibility = if (show) View.VISIBLE else View.GONE
        logToggle.text = if (show) t("Hide details", "विवरण छुपाओ", "Hide details") else t("Show details", "विवरण दिखाओ", "Show details")
    }

    /** List of files that just arrived; tap one to open it. */
    private fun showReceived(items: List<Pair<String, Uri>>) {
        receivedBox.removeAllViews()
        if (items.isEmpty()) return
        val head = text(14f, Color.WHITE, true)
        head.text = t("Aayi hui files (dabao toh khulegi)", "आई हुई फ़ाइलें (दबाओ तो खुलेगी)", "Received files (tap to open)")
        head.setPadding(0, dp(14), 0, dp(6))
        receivedBox.addView(head)
        for ((name, uri) in items.take(200)) {
            val row = TextView(this)
            row.text = name
            row.textSize = 14f
            row.setTextColor(Color.parseColor("#C8D7E9"))
            row.background = rounded(Color.parseColor("#151C2E"), 10)
            row.setPadding(dp(12), dp(12), dp(12), dp(12))
            row.setOnClickListener { openFile(uri) }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(4)
            receivedBox.addView(row, lp)
        }
        if (items.size > 200) {
            val more = text(12f, Color.parseColor("#9AA9BD"))
            more.text = t("aur ${items.size - 200} files Download/DropSwift mein hain", "और ${items.size - 200} फ़ाइलें Download/DropSwift में हैं", "${items.size - 200} more files in Download/DropSwift")
            receivedBox.addView(more)
        }
    }

    private fun openFile(uri: Uri) {
        try {
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(uri, contentResolver.getType(uri) ?: "*/*")
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(i)
        } catch (e: Exception) {
            say(phoneFault("is file ko kholne wala koi app phone mein nahi hai."))
        }
    }

    private fun setBusy(busy: Boolean) {
        homeBox.visibility = if (busy || doneBox.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        if (!busy) refreshRecent()
        btnSend.isEnabled = !busy
        btnReceive.isEnabled = !busy
        btnSend.alpha = if (busy) 0.4f else 1f
        btnReceive.alpha = if (busy) 0.4f else 1f
        btnCancel.visibility = if (busy) View.VISIBLE else View.GONE
        btnCancel.text = t("✕  Cancel", "✕  रद्द करो", "✕  Cancel")
    }

    // --------------------------------------------------- find a file by name

    private fun findFiles(q: String) {
        if (active) return
        if (q.length < 2) {
            say("File ke naam ke kam se kam 2 akshar likho.")
            return
        }
        if (Build.VERSION.SDK_INT >= 30) {
            if (!Environment.isExternalStorageManager()) {
                say("File dhoondne ke liye mujhe phone ki files dekhne ki ijazat chahiye. Agli screen pe 'Allow access to all files' on karo, wapas aao, aur dobara bolo.")
                try {
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:$packageName")
                        )
                    )
                } catch (e: Exception) {
                    try {
                        startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    } catch (_: Exception) {
                        say(phoneFault("yeh phone files dekhne ki ijazat wali screen nahi khol raha. 'Send files' button se file chun lo."))
                    }
                }
                return
            }
        } else if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            afterPermission = { runSearch(q) }
            requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), REQ_PERMISSION)
            return
        }
        runSearch(q)
    }

    private fun runSearch(q: String) {
        say(t("\"$q\" dhoond raha hoon...", "\"$q\" ढूँढ रहा हूँ...", "Searching \"$q\"..."))
        thread(name = "ds-search") {
            val found = ArrayList<Found>()
            var error: Throwable? = null
            try {
                val base = MediaStore.Files.getContentUri("external")
                // Every word must appear in the name, in any order.
                val words = q.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(5)
                val where = words.joinToString(" AND ") { "_display_name LIKE ?" } + " AND _size > 0"
                val args = words.map { "%$it%" }.toTypedArray()
                contentResolver.query(
                    base,
                    arrayOf("_id", "_display_name", "_size", "relative_path"),
                    where,
                    args,
                    "date_modified DESC"
                )?.use { c ->
                    while (c.moveToNext() && found.size < 60) {
                        val name = c.getString(1) ?: continue
                        found.add(
                            Found(
                                ContentUris.withAppendedId(base, c.getLong(0)),
                                name, c.getLong(2), c.getString(3) ?: ""
                            )
                        )
                    }
                }
            } catch (e: Throwable) {
                error = e
            }
            ui.post { showSearchResults(q, found, error) }
        }
    }

    private fun showSearchResults(q: String, found: List<Found>, error: Throwable?) {
        searchBox.removeAllViews()
        selected.clear()
        refreshSendSelected()
        if (error != null) {
            say(appFault("file dhoondte waqt gadbad hui (${error.message}). 'Send files' button se file chun lo."))
            return
        }
        if (found.isEmpty()) {
            say(t("\"$q\" naam ki koi file nahi mili. Naam ka chhota hissa likh ke dekho.", "\"$q\" नाम की कोई फ़ाइल नहीं मिली। नाम का छोटा हिस्सा लिखकर देखो।", "No file named \"$q\". Try a shorter part of the name."))
            return
        }
        say(t("${found.size} file mili. Jo bhejni hai uspe dabao, phir neeche hara button dabao.", "${found.size} फ़ाइल मिली। जो भेजनी है उस पर दबाओ, फिर नीचे हरा बटन दबाओ।", "Found ${found.size}. Tap the ones to send, then the green button."))
        for (f in found) {
            val row = TextView(this)
            row.text = "${f.name}\n${size(f.size)}  -  ${f.folder}"
            row.textSize = 13f
            row.setTextColor(Color.parseColor("#C8D7E9"))
            row.background = rounded(Color.parseColor("#151C2E"), 10)
            row.setPadding(dp(12), dp(10), dp(12), dp(10))
            row.setOnClickListener {
                if (selected.containsKey(f.uri)) {
                    selected.remove(f.uri)
                    row.background = rounded(Color.parseColor("#151C2E"), 10)
                } else {
                    selected[f.uri] = f.name
                    row.background = rounded(Color.parseColor("#0F5C40"), 10)
                }
                refreshSendSelected()
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(4)
            searchBox.addView(row, lp)
        }
    }

    private fun refreshSendSelected() {
        if (selected.isEmpty()) {
            btnSendSelected.visibility = View.GONE
        } else {
            btnSendSelected.text = t("Chuni hui ${selected.size} file bhejo", "चुनी हुई ${selected.size} फ़ाइल भेजो", "Send ${selected.size} selected")
            btnSendSelected.visibility = View.VISIBLE
        }
    }

    // ------------------------------------------------------- start of a flow

    private fun onSendClicked() {
        if (active) return
        addingMore = false
        showPicker()
    }

    /** DropSwift's own picker (Photos / Videos / Music / Apps / Files). Also used by "+ Aur file jodo". */
    private fun showPicker() {
        val i = Intent(this, PickerActivity::class.java)
        i.putExtra(PickerActivity.EXTRA_ADDING, addingMore)
        try {
            startActivityForResult(i, REQ_INPICK)
        } catch (e: Exception) {
            showSystemPicker()
        }
    }

    /** The phone's own pickers (folders, cloud files, anything our picker can't see). */
    private fun showSystemPicker() {
        val adding = addingMore
        Kit.sheet(
            this, t("Phone ki apni list se chuno", "फ़ोन की अपनी लिस्ट से चुनो", "Pick with the phone's own picker"), null,
            listOf(
                Kit.Opt(R.drawable.ic_folder, t("Poora folder", "पूरा फ़ोल्डर", "Whole folder"), t("Andar ki saari files, folder ke saath", "अंदर की सारी फ़ाइलें, फ़ोल्डर के साथ", "Every file inside, keeping folders")) { pickFolder() },
                Kit.Opt(R.drawable.ic_search, t("Koi bhi file", "कोई भी फ़ाइल", "Any file"), t("Drive, SD card, Downloads...", "Drive, SD कार्ड, Downloads...", "Drive, SD card, Downloads..."), Kit.CYAN) { pickFiles() },
                Kit.Opt(R.drawable.ic_send, t("Photos aur videos (Google)", "फ़ोटो और वीडियो (Google)", "Photos and videos (Google)"), null, Kit.AMBER) { pickMedia() }
            ),
            onCancel = { if (adding) addingMore = false }
        )
    }

    private fun pickTyped(mimes: Array<String>) {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        i.putExtra(Intent.EXTRA_MIME_TYPES, mimes)
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        try {
            startActivityForResult(i, REQ_PICK)
        } catch (e: Exception) {
            pickFiles()
        }
    }

    private fun pickFolder() {
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_FOLDER)
        } catch (e: Exception) {
            say(phoneFault("folder chunne wali screen nahi khul rahi (${e.message})."))
        }
    }

    /** Every file inside a picked folder, with its path ("Trip/Day 1/a.jpg"). Runs on a worker thread. */
    private fun listFolder(tree: Uri): List<Transfer.Item> {
        val out = ArrayList<Transfer.Item>()
        val rootId = DocumentsContract.getTreeDocumentId(tree)
        var rootName = rootId.substringAfterLast('/').substringAfter(':').ifEmpty { "Folder" }
        try {
            contentResolver.query(
                DocumentsContract.buildDocumentUriUsingTree(tree, rootId),
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null
            )?.use { c -> if (c.moveToFirst()) c.getString(0)?.let { rootName = it } }
        } catch (_: Exception) {
        }
        fun walk(docId: String, path: String, depth: Int) {
            if (depth > 8 || out.size >= 20000) return
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            contentResolver.query(
                children,
                arrayOf(
                    DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                    DocumentsContract.Document.COLUMN_MIME_TYPE,
                    DocumentsContract.Document.COLUMN_SIZE
                ),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                        walk(id, "$path/$name", depth + 1)
                    } else {
                        out.add(Transfer.Item(DocumentsContract.buildDocumentUriUsingTree(tree, id), "$path/$name", c.getLong(3)))
                    }
                }
            }
        }
        walk(rootId, rootName, 0)
        return out
    }

    /** Queue: add files while already sharing. Phones already connected get only the new ones. */
    private fun appendItems(newItems: List<Transfer.Item>) {
        addingMore = false
        if (!hosting || newItems.isEmpty()) return
        val known = batch.items.map { it.uri }.toHashSet()
        val merged = batch.items + newItems.filter { it.uri !in known }
        setBatch(merged)
        web?.items = merged
        say(t("${merged.size - known.size} file aur jod di (kul ${merged.size}). Jude hue phone ko sirf nayi files jayengi, naye phone sab payenge.", "${merged.size - known.size} फ़ाइल और जोड़ दी (कुल ${merged.size})। जुड़े फ़ोन को सिर्फ़ नई फ़ाइलें जाएँगी, नए फ़ोन सब पाएँगे।", "Added ${merged.size - known.size} files (${merged.size} total). Connected phones get only the new ones."))
    }

    private fun setBatch(items: List<Transfer.Item>) {
        hostItems = items
        batch = HostBatch(items, SecureRandom().nextLong())
    }

    /** Files chosen for sending: a folder's list, or the picked files. Runs on a worker thread. */
    private fun chosenItems(uris: List<Uri>): List<Transfer.Item> = pickedItems ?: Transfer.describe(this, uris)

    private fun onReceiveClicked() {
        if (active) return
        val opts = ArrayList<Kit.Opt>()
        opts.add(
            Kit.Opt(
                R.drawable.ic_qr, t("Paas mein - QR scan karo", "पास में - QR स्कैन करो", "Nearby - scan QR"),
                t("Sabse tez. Internet nahi lagta.", "सबसे तेज़। इंटरनेट नहीं लगता।", "Fastest. No internet needed."), Kit.MINT, t("TEZ", "तेज़", "FAST")
            ) { ensureNearby { openScanner() } }
        )
        opts.add(
            Kit.Opt(
                R.drawable.ic_wifi, t("Aas-paas ke phone (bina QR)", "आस-पास के फ़ोन (बिना QR)", "Nearby phones (no QR)"),
                t("Bluetooth se dhoondo, us phone pe Allow", "Bluetooth से ढूँढो, उस फ़ोन पर Allow", "Find over Bluetooth, sender taps Allow"), Kit.CYAN, t("NAYA", "नया", "NEW")
            ) { radarReceive() }
        )
        for (r in recentSenders()) {
            val name = r.getString("n")
            opts.add(
                Kit.Opt(
                    R.drawable.ic_refresh, t("$name se dobara", "$name से दोबारा", "Again from $name"),
                    t("Bina QR, seedha judo", "बिना QR, सीधा जुड़ो", "No QR needed"), Kit.CYAN
                ) {
                    say(t("$name se jud raha hoon. Us phone pe Send karke QR wali screen khuli honi chahiye.", "$name से जुड़ रहा हूँ। उस फ़ोन पर Send करके QR वाली स्क्रीन खुली होनी चाहिए।", "Connecting to $name. Its QR screen must be open."))
                    ensureNearby { joinNearby(r.getString("s"), r.getString("p")) }
                }
            )
        }
        opts.add(
            Kit.Opt(
                R.drawable.ic_laptop, t("iPhone ya laptop se", "iPhone या लैपटॉप से", "From iPhone or laptop"),
                t("Unpe app nahi chahiye, browser se bhejo", "उन पर ऐप नहीं चाहिए, ब्राउज़र से भेजो", "No app needed there, they use a browser"), Kit.AMBER
            ) { ensureNearby { startHosting(WifiP2pConfig.GROUP_OWNER_BAND_5GHZ, true) } }
        )
        opts.add(
            Kit.Opt(
                R.drawable.ic_globe, t("Bahut door - internet code", "बहुत दूर - इंटरनेट कोड", "Far away - internet code"),
                t("Dono phone pe internet chahiye", "दोनों फ़ोन पर इंटरनेट चाहिए", "Both phones need internet"), Color.parseColor("#A78BFA")
            ) { startInternetReceive() }
        )
        opts.add(
            Kit.Opt(
                R.drawable.ic_help, t("Receive nahi ho raha?", "Receive नहीं हो रहा?", "Receiving not working?"),
                t("Swifty phone jaanch ke batayega", "Swifty फ़ोन जाँचकर बताएगा", "Swifty checks this phone and tells you"), Kit.RED
            ) { receiveHelp() }
        )
        Kit.sheet(this, t("File lo", "फ़ाइल लो", "Receive files"), t("Bhejne wala phone kahan hai?", "भेजने वाला फ़ोन कहाँ है?", "Where is the sending phone?"), opts)
    }

    /** Phones this phone received from before; tap one to join it again without a QR. */
    private fun recentSenders(): List<JSONObject> {
        val out = ArrayList<JSONObject>()
        try {
            val arr = JSONArray(settings.getString("recents", "[]"))
            for (i in 0 until arr.length()) out.add(arr.getJSONObject(i))
        } catch (_: Exception) {
        }
        return out
    }

    private fun rememberSender(ssid: String, pass: String, name: String) {
        if (ssid.isEmpty()) return
        val list = recentSenders().filter { it.optString("s") != ssid }.take(4)
        val arr = JSONArray()
        arr.put(JSONObject().put("s", ssid).put("p", pass).put("n", name.ifEmpty { "Pichhla phone" }).put("t", System.currentTimeMillis()))
        for (o in list) arr.put(o)
        settings.edit().putString("recents", arr.toString()).apply()
    }

    /** This phone's own link name and password; the same every time, so recent phones can join without a QR. */
    private fun myCreds(): Pair<String, String> {
        var ssid = settings.getString("my_ssid", null)
        var pass = settings.getString("my_pass", null)
        if (ssid == null || pass == null) {
            ssid = "DIRECT-DS-" + randomText(5)
            pass = randomText(12)
            settings.edit().putString("my_ssid", ssid).putString("my_pass", pass).apply()
        }
        return Pair(ssid, pass)
    }

    private fun autoBand(): Int {
        return try {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            if (wifi.is5GHzBandSupported) WifiP2pConfig.GROUP_OWNER_BAND_5GHZ else WifiP2pConfig.GROUP_OWNER_BAND_2GHZ
        } catch (_: Throwable) {
            WifiP2pConfig.GROUP_OWNER_BAND_AUTO
        }
    }

    /** Auto mode: if the 5 GHz link keeps breaking, move everyone to the longer-reaching 2.4 GHz link. */
    private fun autoSwitchTo24(gen: Int) {
        if (!autoMode || autoSwitched || !hosting || hostLan || hostBand != WifiP2pConfig.GROUP_OWNER_BAND_5GHZ) return
        autoSwitched = true
        hostBand = WifiP2pConfig.GROUP_OWNER_BAND_2GHZ
        say("Link baar-baar toot raha tha, isliye maine door tak chalne wala 2.4 GHz link bana diya. Jude hue phone apne-aap wapas judenge, jahan ruke the wahin se (speed kam hogi).")
        log("auto mode: switching link to 2.4 GHz")
        leaveGroup { if (gen == generation) createGroup(gen, hostSsid, hostPass, WifiP2pConfig.GROUP_OWNER_BAND_2GHZ) }
    }

    // ------------------------------------------------------------- name, share menu, app sharing, clone, send back, radar

    private val library by lazy { Library(this, { s -> say(s) }, { s -> log(s) }) }
    @Volatile private var backOwner: InetAddress? = null
    @Volatile private var backSecret = ""
    private var shareAppMode = false

    private fun myName(): String = settings.getString("name", null)?.takeIf { it.isNotBlank() } ?: "${Build.MANUFACTURER} ${Build.MODEL}"
    private fun myAvatar(): String = settings.getString("avatar", null) ?: "🙂"
    private fun myLabel(): String = "${myAvatar()} ${myName()}"

    private fun editName(after: () -> Unit) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        Kit.header(this, box, t("Mera naam aur avatar", "मेरा नाम और अवतार", "My name and avatar"), t("Doosre phone pe yahi dikhega", "दूसरे फ़ोन पर यही दिखेगा", "This is what other phones see"))
        val input = EditText(this)
        input.setText(settings.getString("name", "") ?: "")
        input.hint = "${Build.MANUFACTURER} ${Build.MODEL}"
        input.setHintTextColor(Kit.DIM)
        input.setTextColor(Color.WHITE)
        input.setSingleLine(true)
        input.background = Kit.round(this, Kit.CARD, 14, Kit.LINE)
        input.setPadding(dp(14), dp(12), dp(14), dp(12))
        box.addView(input, LinearLayout.LayoutParams(-1, -2))
        val faces = arrayOf("🙂", "😎", "🦁", "🐯", "🚀", "⚡", "🎮", "🎧", "🌸", "🔥", "👑", "🐼")
        var chosen = myAvatar()
        val grid = LinearLayout(this)
        grid.orientation = LinearLayout.VERTICAL
        grid.setPadding(0, dp(12), 0, 0)
        val cells = ArrayList<TextView>()
        var row: LinearLayout? = null
        for ((i, f) in faces.withIndex()) {
            if (i % 6 == 0) {
                row = LinearLayout(this)
                row.orientation = LinearLayout.HORIZONTAL
                grid.addView(row)
            }
            val c = text(26f, Color.WHITE)
            c.text = f
            c.setPadding(0, dp(8), 0, dp(8))
            c.background = Kit.round(this, if (f == chosen) Color.parseColor("#0F2A22") else Kit.CARD, 12, if (f == chosen) Kit.MINT else 0)
            c.setOnClickListener {
                chosen = f
                for (x in cells) x.background = Kit.round(this, if (x.text == f) Color.parseColor("#0F2A22") else Kit.CARD, 12, if (x.text == f) Kit.MINT else 0)
            }
            cells.add(c)
            val lp = LinearLayout.LayoutParams(0, -2, 1f)
            lp.setMargins(dp(3), dp(3), dp(3), dp(3))
            row!!.addView(c, lp)
        }
        box.addView(grid)
        val save = Kit.button(this, t("Save karo", "सेव करो", "Save"), Kit.MINT, Kit.INK)
        val sp = LinearLayout.LayoutParams(-1, dp(52))
        sp.topMargin = dp(14)
        box.addView(save, sp)
        val d = Kit.bottom(this, box)
        save.setOnClickListener {
            settings.edit().putString("name", input.text.toString().trim().take(24)).putString("avatar", chosen).apply()
            d.dismiss()
            say(t("Ab doosre phone pe dikhoge: ", "अब दूसरे फ़ोन पर दिखोगे: ", "Other phones will now see: ") + myLabel())
            after()
        }
        d.show()
    }

    /** Files shared to DropSwift from another app (Share → DropSwift). */
    private fun handleShareIntent(i: Intent?) {
        if (i == null) return
        val list = ArrayList<Uri>()
        when (i.action) {
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val u = i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (u != null) list.add(u)
                else {
                    val text = i.getStringExtra(Intent.EXTRA_TEXT)
                    if (!text.isNullOrEmpty()) {
                        val f = File(cacheDir, "DropSwift text.txt")
                        f.writeText(text)
                        if (active) {
                            say("Abhi ek kaam chal raha hai. Khatam hone do, ya Cancel/Band karo dabao.")
                            return
                        }
                        pickedItems = listOf(Transfer.Item(Uri.fromFile(f), "DropSwift text.txt", f.length()))
                        pickedUris = listOf(Uri.fromFile(f))
                        say(t("Text tayyar hai. Ab batao lene wale kahan hain.", "टेक्स्ट तैयार है। अब बताओ लेने वाले कहाँ हैं।", "Text ready. Where are the receivers?"))
                        chooseSendWay()
                        return
                    }
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                @Suppress("DEPRECATION")
                i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { list.addAll(it) }
            }
            else -> return
        }
        i.action = null
        if (list.isEmpty()) return
        if (active) {
            say("Abhi ek kaam chal raha hai. Khatam hone do, ya Cancel/Band karo dabao.")
            return
        }
        pickedItems = null
        pickedUris = list
        say(t("${list.size} file mili (Share se). Ab batao lene wale kahan hain.", "${list.size} फ़ाइल मिली (Share से)। अब बताओ लेने वाले कहाँ हैं।", "Got ${list.size} files from Share. Where are the receivers?"))
        chooseSendWay()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    /** Give DropSwift itself to a phone that doesn't have it: Wi-Fi QR for its camera, then a browser download. */
    private fun shareApp() {
        if (active) return
        val f = File(applicationInfo.sourceDir)
        pickedItems = listOf(Transfer.Item(Uri.fromFile(f), "DropSwift.apk", f.length()))
        pickedUris = listOf(Uri.fromFile(f))
        shareAppMode = true
        ensureNearby { startHosting(autoBand()) }
    }

    private fun shareAppSteps() {
        say(t("Jis phone mein DropSwift nahi hai:\n1) Uske camera se yeh QR scan karo aur Wi-Fi se Join karo (internet nahi chahiye).\n2) Phir neeche 'iPhone ya laptop' dabao, doosra QR dikhega. Use scan karo, browser khulega.\n3) DropSwift.apk pe tap karke install karo ('Unknown apps' allow karna padega).",
            "जिस फ़ोन में DropSwift नहीं है:\n1) उसके कैमरा से यह QR स्कैन करो और Wi-Fi से Join करो (इंटरनेट नहीं चाहिए)।\n2) फिर नीचे 'iPhone या लैपटॉप' दबाओ, दूसरा QR दिखेगा। उसे स्कैन करो, ब्राउज़र खुलेगा।\n3) DropSwift.apk पर टैप करके इंस्टॉल करो ('Unknown apps' की इजाज़त देनी होगी)।",
            "For a phone without DropSwift:\n1) Scan this QR with its camera and Join the Wi-Fi (no internet needed).\n2) Tap 'iPhone or laptop' below for a second QR; scan it and a browser opens.\n3) Tap DropSwift.apk and install (allow 'Unknown apps')."))
    }

    /** New phone: everything chosen goes in one transfer, keeping folders. */
    private fun showClone() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(16), dp(12), dp(16), dp(28))
        val intro = Kit.label(this, t("Purane phone se naye phone mein ek saath. Naye phone pe DropSwift → Receive.", "पुराने फ़ोन से नए फ़ोन में एक साथ। नए फ़ोन पर DropSwift → Receive।", "Everything from the old phone to the new one at once. On the new phone: DropSwift → Receive."), 14f, Kit.GREY)
        box.addView(intro)
        val g = Kit.group(this)
        val picks = booleanArrayOf(true, true, true, true, false, false)
        val rows = listOf(
            Triple(R.drawable.ic_phone, t("Contacts", "कॉन्टैक्ट्स", "Contacts"), t("Naye phone pe ek tap se import", "नए फ़ोन पर एक टैप से इंपोर्ट", "Import with one tap on the new phone")),
            Triple(R.drawable.ic_folder, t("Photos", "फ़ोटो", "Photos"), t("Album ke folder ke saath", "एल्बम के फ़ोल्डर के साथ", "Keeping album folders")),
            Triple(R.drawable.ic_send, t("Videos", "वीडियो", "Videos"), ""),
            Triple(R.drawable.ic_bolt, t("Music", "गाने", "Music"), ""),
            Triple(R.drawable.ic_search, t("Documents", "डॉक्यूमेंट", "Documents"), t("PDF, Word wagairah", "PDF, Word वगैरह", "PDF, Word and so on")),
            Triple(R.drawable.ic_phone, t("Apps", "ऐप्स", "Apps"), t("Sirf app, uska data nahi (Android ka niyam)", "सिर्फ़ ऐप, उसका डेटा नहीं (Android का नियम)", "App only, not its data (Android rule)"))
        )
        for ((i, r) in rows.withIndex()) {
            Kit.settingRow(this, g, r.first, r.second, r.third.ifEmpty { " " }, picks[i], { v -> picks[i] = v })
        }
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.topMargin = dp(14)
        box.addView(g, lp)
        val note = Kit.label(this, t("SMS, call history aur WhatsApp chats Android kisi app ko copy nahi karne deta. WhatsApp ke liye uska apna 'Chat transfer' use karo.", "SMS, कॉल हिस्ट्री और WhatsApp चैट Android किसी ऐप को कॉपी नहीं करने देता। WhatsApp के लिए उसका अपना 'Chat transfer' इस्तेमाल करो।", "Android doesn't let any app copy SMS, call history or WhatsApp chats. Use WhatsApp's own chat transfer."), 12.5f, Kit.DIM)
        note.setPadding(dp(4), dp(12), dp(4), 0)
        box.addView(note)
        val go = Kit.button(this, t("Files gino aur aage badho", "फ़ाइलें गिनो और आगे बढ़ो", "Count files and continue"), Kit.MINT, Kit.INK)
        val gp = LinearLayout.LayoutParams(-1, dp(54))
        gp.topMargin = dp(18)
        box.addView(go, gp)
        val page = Kit.page(this, t("Naya phone", "नया फ़ोन", "New phone"), box)
        go.setOnClickListener {
            page.dismiss()
            val need = ArrayList<String>()
            if (picks[0] && checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) need.add(Manifest.permission.READ_CONTACTS)
            val media = if (Build.VERSION.SDK_INT >= 33) listOf(
                Pair(1, Manifest.permission.READ_MEDIA_IMAGES), Pair(2, Manifest.permission.READ_MEDIA_VIDEO), Pair(3, Manifest.permission.READ_MEDIA_AUDIO)
            ) else listOf(Pair(1, Manifest.permission.READ_EXTERNAL_STORAGE))
            for ((k, p) in media) if (picks[k] && checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED && p !in need) need.add(p)
            if (need.isNotEmpty()) {
                afterPermission = { collectClone(picks) }
                requestPermissions(need.toTypedArray(), REQ_PERMISSION)
            } else collectClone(picks)
        }
    }

    private fun collectClone(picks: BooleanArray) {
        say(t("Saari files gin raha hoon...", "सारी फ़ाइलें गिन रहा हूँ...", "Counting everything..."))
        thread(name = "ds-clone") {
            val items = ArrayList<Transfer.Item>()
            val top = t("Naya phone", "नया फ़ोन", "New phone")
            if (picks[0]) {
                try {
                    val f = File(cacheDir, "Contacts.vcf")
                    var n = 0
                    f.outputStream().use { out ->
                        contentResolver.query(android.provider.ContactsContract.Contacts.CONTENT_URI, arrayOf(android.provider.ContactsContract.Contacts.LOOKUP_KEY), null, null, null)?.use { c ->
                            while (c.moveToNext()) {
                                val key = c.getString(0) ?: continue
                                try {
                                    val u = Uri.withAppendedPath(android.provider.ContactsContract.Contacts.CONTENT_VCARD_URI, key)
                                    contentResolver.openInputStream(u)?.use { it.copyTo(out) }
                                    n++
                                } catch (_: Throwable) {
                                }
                            }
                        }
                    }
                    if (n > 0) items.add(Transfer.Item(Uri.fromFile(f), "$top/Contacts ($n).vcf", f.length()))
                } catch (e: Throwable) {
                    log("clone contacts: ${e.message}")
                }
            }
            fun media(base: Uri, folder: String, where: String? = null) {
                try {
                    contentResolver.query(
                        base,
                        arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.RELATIVE_PATH),
                        "${MediaStore.MediaColumns.SIZE} > 0" + (if (where != null) " AND $where" else ""), null, null
                    )?.use { c ->
                        while (c.moveToNext()) {
                            val name = c.getString(1) ?: continue
                            if (name.startsWith(".")) continue
                            val rel = (c.getString(3) ?: "").trim('/')
                            if (rel.startsWith("Download/DropSwift")) continue
                            items.add(Transfer.Item(ContentUris.withAppendedId(base, c.getLong(0)), "$top/$folder/" + (if (rel.isEmpty()) "" else "$rel/") + name, c.getLong(2)))
                        }
                    }
                } catch (e: Throwable) {
                    log("clone $folder: ${e.message}")
                }
            }
            if (picks[1]) media(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "Photos")
            if (picks[2]) media(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "Videos")
            if (picks[3]) media(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "Music")
            if (picks[4]) media(MediaStore.Files.getContentUri("external"), "Documents", "${MediaStore.Files.FileColumns.MEDIA_TYPE}=${MediaStore.Files.FileColumns.MEDIA_TYPE_NONE}")
            if (picks[5]) {
                try {
                    val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    val seen = HashSet<String>()
                    for (ri in packageManager.queryIntentActivities(launch, 0)) {
                        val ai = ri.activityInfo?.applicationInfo ?: continue
                        if (!seen.add(ai.packageName) || ai.packageName == packageName) continue
                        val system = ai.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0 &&
                            ai.flags and android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP == 0
                        if (system || !ai.splitSourceDirs.isNullOrEmpty()) continue
                        val f = File(ai.sourceDir ?: continue)
                        if (!f.canRead()) continue
                        val label = try {
                            ai.loadLabel(packageManager).toString()
                        } catch (_: Throwable) {
                            ai.packageName
                        }
                        items.add(Transfer.Item(Uri.fromFile(f), "$top/Apps/" + label.replace(Regex("[\\\\/:*?\"<>|]"), "_") + ".apk", f.length()))
                    }
                } catch (e: Throwable) {
                    log("clone apps: ${e.message}")
                }
            }
            ui.post {
                if (items.isEmpty()) {
                    say(t("Kuch nahi mila. Ijazat di thi?", "कुछ नहीं मिला। इजाज़त दी थी?", "Nothing found. Was permission given?"))
                    return@post
                }
                pickedItems = items
                pickedUris = items.map { it.uri }
                say(t("${items.size} file tayyar (${size(items.sumOf { it.size })}). Naye phone pe Receive dabao.", "${items.size} फ़ाइल तैयार (${size(items.sumOf { it.size })})। नए फ़ोन पर Receive दबाओ।", "${items.size} files ready (${size(items.sumOf { it.size })}). Tap Receive on the new phone."))
                chooseSendWay()
            }
        }
    }

    /** Receiver sends files back to the sender over the same link (uploaded to its built-in web server, SHA-256 checked). */
    private fun sendBack(items: List<Transfer.Item>) {
        val owner = backOwner
        val secret = backSecret
        if (owner == null || secret.isEmpty() || !active) {
            say(t("Bhejne wala ab juda nahi hai. Ulta bhejne ke liye us phone pe Receive karo.", "भेजने वाला अब जुड़ा नहीं है। उल्टा भेजने के लिए उस फ़ोन पर Receive करो।", "The sender is no longer connected. To send back, start Receive on that phone."))
            return
        }
        say(t("Wapas bhej raha hoon...", "वापस भेज रहा हूँ...", "Sending back..."))
        thread(name = "ds-back") {
            var ok = 0
            val buf = ByteArray(1 shl 20)
            val started = SystemClock.elapsedRealtime()
            var bytes = 0L
            for ((idx, item) in items.withIndex()) {
                try {
                    val md = MessageDigest.getInstance("SHA-256")
                    contentResolver.openInputStream(item.uri)!!.use { i ->
                        while (true) {
                            val n = i.read(buf)
                            if (n < 0) break
                            md.update(buf, 0, n)
                        }
                    }
                    val hex = md.digest().joinToString("") { "%02x".format(it) }
                    val s = Socket()
                    s.connect(InetSocketAddress(owner, WebShare.PORT), 5000)
                    s.soTimeout = 60_000
                    s.sendBufferSize = Transfer.SOCKET_BUFFER
                    s.use {
                        val out = java.io.BufferedOutputStream(s.getOutputStream(), 256 * 1024)
                        val path = "/$secret/up/" + java.net.URLEncoder.encode(item.name.substringAfterLast('/'), "UTF-8").replace("+", "%20")
                        out.write("PUT $path HTTP/1.1\r\nHost: ${owner.hostAddress}\r\nUser-Agent: DropSwift ${myName()}\r\nContent-Length: ${item.size}\r\nX-Sha256: $hex\r\nConnection: close\r\n\r\n".toByteArray())
                        var sent = 0L
                        var lastSay = 0L
                        contentResolver.openInputStream(item.uri)!!.use { i ->
                            while (true) {
                                val n = i.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                sent += n
                                bytes += n
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastSay > 700) {
                                    lastSay = now
                                    val mbps = bytes / 1048576.0 / maxOf(0.001, (now - started) / 1000.0)
                                    val pct = if (item.size > 0) sent * 100 / item.size else 100
                                    ui.post { say(String.format(Locale.US, "↩ %d/%d  %s  %d%%  ·  %.1f MB/s", idx + 1, items.size, item.name.substringAfterLast('/'), pct, mbps)) }
                                }
                            }
                        }
                        out.flush()
                        val status = java.io.BufferedReader(java.io.InputStreamReader(s.getInputStream())).readLine() ?: ""
                        if (status.contains(" 200 ")) ok++ else log("send back ${item.name}: $status")
                    }
                } catch (e: Throwable) {
                    log("send back ${item.name}: ${e.message}")
                }
            }
            ui.post {
                say(
                    if (ok == items.size) t("Ho gaya! $ok file wapas bhej di, sab SHA-256 se jaanchi hui.", "हो गया! $ok फ़ाइल वापस भेज दी, सब SHA-256 से जाँची हुई।", "Done! Sent $ok files back, all checked with SHA-256.")
                    else t("$ok/${items.size} file wapas gayi. Baaki ke liye dobara try karo.", "$ok/${items.size} फ़ाइल वापस गई। बाकी के लिए दोबारा कोशिश करो।", "$ok/${items.size} sent back. Try again for the rest.")
                )
            }
        }
    }

    /** Sender: announce over Bluetooth so nearby phones can join without scanning (after Allow). */
    private fun startRadarSender(gen: Int) {
        if (gen != generation || !hosting) return
        if (!Radar.hasPermissions(this)) {
            if (settings.getBoolean("radar_asked", false)) return
            settings.edit().putBoolean("radar_asked", true).apply()
            afterPermission = { startRadarSender(gen) }
            requestPermissions(Radar.permissions(), REQ_PERMISSION)
            return
        }
        if (!Radar.isOn(this)) {
            log("radar: Bluetooth off, QR only")
            return
        }
        val link = if (hostLan) lanQr else wifiQr(hostSsid, hostPass)
        val ok = Radar.startSender(this, myLabel(), link, { s -> log(s) }) { who, answer ->
            if (gen != generation) return@startSender
            say(t("$who file lena chahta hai.", "$who फ़ाइल लेना चाहता है।", "$who wants to receive."))
            Kit.ask(
                this, t("$who judna chahta hai", "$who जुड़ना चाहता है", "$who wants to join"),
                t("Bluetooth se aaya. Allow karoge toh woh bina QR jud jayega.", "Bluetooth से आया। Allow करोगे तो वह बिना QR जुड़ जाएगा।", "Asked over Bluetooth. Allow and it joins without the QR."),
                t("Allow", "Allow", "Allow"), { answer(true) },
                t("Mana karo", "मना करो", "Deny"), { answer(false) },
                onCancel = { answer(false) }
            )
        }
        if (ok) linkView.text = linkView.text.toString() + (if (linkView.text.isNullOrEmpty()) "" else "  ·  ") + t("Bluetooth se bhi dikh raha hai", "Bluetooth से भी दिख रहा है", "Also visible over Bluetooth")
    }

    /** Receiver: list nearby DropSwift senders found over Bluetooth. */
    private fun radarReceive() {
        if (!Radar.hasPermissions(this)) {
            afterPermission = { radarReceive() }
            requestPermissions(Radar.permissions(), REQ_PERMISSION)
            return
        }
        if (!Radar.isOn(this)) {
            say(t("Bluetooth on karo (sirf phone dhoondne ke liye, file Wi-Fi se jayegi).", "Bluetooth चालू करो (सिर्फ़ फ़ोन ढूँढने के लिए, फ़ाइल Wi-Fi से जाएगी)।", "Turn on Bluetooth (only to find the phone; files go over Wi-Fi)."))
            try {
                startActivity(Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE))
            } catch (_: Throwable) {
            }
            return
        }
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        Kit.header(this, box, t("Aas-paas ke phone", "आस-पास के फ़ोन", "Nearby phones"), t("Bhejne wale phone pe Send karke QR wali screen khuli ho", "भेजने वाले फ़ोन पर Send करके QR वाली स्क्रीन खुली हो", "The sender must be on its QR screen"))
        val list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        box.addView(list)
        val searching = Kit.label(this, "📡  " + t("Dhoond raha hoon...", "ढूँढ रहा हूँ...", "Searching..."), 15f, Kit.GREY)
        searching.setPadding(0, dp(6), 0, dp(10))
        list.addView(searching)
        val d = Kit.bottom(this, box)
        d.setOnDismissListener { Radar.stopScan(this) }
        val started = Radar.startScan(this, { found ->
            list.removeAllViews()
            for (f in found) {
                val bars = if (f.rssi > -60) "▂▄▆█" else if (f.rssi > -75) "▂▄▆" else "▂▄"
                val lp = LinearLayout.LayoutParams(-1, -2)
                lp.bottomMargin = dp(8)
                list.addView(Kit.optRow(this, Kit.Opt(R.drawable.ic_phone, f.name, bars, Kit.MINT) {}) {
                    d.dismiss()
                    say(t("${f.name} se pooch raha hoon... Us phone pe 'Allow' dabao.", "${f.name} से पूछ रहा हूँ... उस फ़ोन पर 'Allow' दबाओ।", "Asking ${f.name}... Tap 'Allow' on that phone."))
                    Radar.ask(this, f, myLabel(), { s -> log(s) }) { text ->
                        if (text == null) say(t("${f.name} ne jawab nahi diya ya mana kiya. QR scan karke try karo.", "${f.name} ने जवाब नहीं दिया या मना किया। QR स्कैन करके कोशिश करो।", "${f.name} didn't answer or refused. Try scanning the QR."))
                        else ensureNearby { startJoining(text) }
                    }
                }, lp)
            }
            list.addView(searching)
        }, { s -> log(s) })
        if (!started) {
            say(t("Bluetooth se dhoondh nahi pa raha. QR scan karo.", "Bluetooth से ढूँढ नहीं पा रहा। QR स्कैन करो।", "Can't search over Bluetooth. Scan the QR."))
            return
        }
        d.show()
        ui.postDelayed({ Radar.stopScan(this) }, 30_000)
    }

    private fun showAbout() {
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (_: Exception) {
            "?"
        }
        Kit.ask(
            this, "⚡ DropSwift",
            t("Version $version\n\nBanaya: Himanshu\n\nPhone se phone file, bina internet. Har file SHA-256 se jaanchi hui, 100% original.",
                "वर्ज़न $version\n\nबनाया: Himanshu\n\nफ़ोन से फ़ोन फ़ाइल, बिना इंटरनेट। हर फ़ाइल SHA-256 से जाँची हुई, 100% ओरिजिनल।",
                "Version $version\n\nMade by Himanshu\n\nPhone-to-phone files without internet. Every file checked with SHA-256, 100% original."),
            t("Theek hai", "ठीक है", "OK"), {},
            third = "GitHub", onThird = {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/himanshu161106-crypto/dropswift")))
                } catch (_: Exception) {
                }
            }
        )
    }

    /** Language sheet. On first launch it can't be skipped; picking one rebuilds the screen in that language. */
    private fun chooseLanguage(first: Boolean) {
        val opts = listOf(
            Kit.Opt(R.drawable.ic_language, "Hinglish", "Hindi, English letters mein", Kit.MINT, if (Lang.code == Lang.HINGLISH && !first) "✓" else null) { setLanguage(Lang.HINGLISH) },
            Kit.Opt(R.drawable.ic_language, "हिंदी", "देवनागरी में", Kit.AMBER, if (Lang.code == Lang.HINDI && !first) "✓" else null) { setLanguage(Lang.HINDI) },
            Kit.Opt(R.drawable.ic_language, "English", "Everything in English", Kit.CYAN, if (Lang.code == Lang.ENGLISH && !first) "✓" else null) { setLanguage(Lang.ENGLISH) }
        )
        Kit.sheet(this, "Bhasha / भाषा / Language", "Swifty isi bhasha mein baat karega", opts, cancelable = !first)
    }

    private fun setLanguage(c: Int) {
        val changed = c != Lang.code || settings.getInt("lang", -1) < 0
        Lang.save(this, c)
        if (!changed) return
        if (active) {
            say(t("Bhasha badal di. Transfer khatam hone ke baad poori screen nayi bhasha mein dikhegi.", "भाषा बदल दी। ट्रांसफ़र खत्म होने के बाद पूरी स्क्रीन नई भाषा में दिखेगी।", "Language changed. The whole screen switches after this transfer."))
            return
        }
        recreate()
    }

    private fun showSettings() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(16), dp(12), dp(16), dp(28))
        val logo = text(30f, Kit.MINT, true)
        logo.text = "⚡ DropSwift"
        box.addView(logo, LinearLayout.LayoutParams(-1, -2))
        val tag = text(14f, Kit.GREY)
        tag.text = "Fast. Secure. Original."
        box.addView(tag, LinearLayout.LayoutParams(-1, -2))
        lateinit var page: android.app.Dialog

        Kit.section(this, box, t("General aur storage", "सामान्य और स्टोरेज", "General & storage"))
        val g1 = Kit.group(this)
        lateinit var nameSub: TextView
        nameSub = Kit.settingRow(this, g1, R.drawable.ic_phone, t("Mera naam aur avatar", "मेरा नाम और अवतार", "My name and avatar"), myLabel()) {
            editName { nameSub.text = myLabel() }
        }
        lateinit var saveSub: TextView
        saveSub = Kit.settingRow(this, g1, R.drawable.ic_folder, t("Files kahan save hon", "फ़ाइलें कहाँ सेव हों", "Save files to"), Storage.label(this)) {
            Kit.sheet(
                this, t("Files kahan save hon?", "फ़ाइलें कहाँ सेव हों?", "Where to save files?"), null,
                listOf(
                    Kit.Opt(R.drawable.ic_folder, "Download/DropSwift", t("Default, sabse aasaan", "डिफ़ॉल्ट, सबसे आसान", "Default, simplest")) {
                        Storage.setTree(this, null)
                        saveSub.text = Storage.label(this)
                        say("Ab files Download/DropSwift mein save hongi.")
                    },
                    Kit.Opt(R.drawable.ic_search, t("Apna folder chuno", "अपना फ़ोल्डर चुनो", "Choose a folder"), t("SD card ya koi bhi folder", "SD कार्ड या कोई भी फ़ोल्डर", "SD card or any folder"), Kit.CYAN) {
                        page.dismiss()
                        try {
                            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_SAVE_TREE)
                        } catch (e: Exception) {
                            say(phoneFault("folder chunne wali screen nahi khul rahi."))
                        }
                    }
                )
            )
        }
        Kit.settingRow(this, g1, R.drawable.ic_language, t("Bhasha", "भाषा", "Language"), Lang.names[Lang.code]) {
            page.dismiss()
            chooseLanguage(false)
        }
        Kit.settingRow(this, g1, R.drawable.ic_compress, "Compression", t("kamzor link pe chhota karke bhejo", "कमज़ोर लिंक पर छोटा करके भेजो", "shrink files on weak links"), flag("compress"), { v ->
            setFlag("compress", v)
            say(if (v) "Compression ON. Text, documents jaisi files chhoti hoke jayengi. Photo/video pe asar nahi (woh pehle se dabi hoti hain)." else "Compression OFF.")
        })
        Kit.settingRow(this, g1, R.drawable.ic_shield, "Encryption", t("extra suraksha (AES-256)", "अतिरिक्त सुरक्षा (AES-256)", "extra protection (AES-256)"), flag("encrypt"), { v ->
            setFlag("encrypt", v)
            say(if (v) "Encryption ON. Har tukda AES-256 se band hoke jayega (paas wale aur hotspot mode mein). Link pehle se password se surakshit hai; yeh upar se ek aur parat hai." else "Encryption OFF. Wi-Fi link phir bhi password se surakshit hai.")
        })
        Kit.settingRow(this, g1, R.drawable.ic_bell_off, "Silent mode", t("chhupa notification, bina vibration", "छुपा नोटिफ़िकेशन, बिना वाइब्रेशन", "quiet notification, no vibration"), flag("silent"), { v ->
            setFlag("silent", v)
            say(if (v) "Silent mode ON. Notification chhupa rahega aur vibration nahi hoga. Android ka niyam hai ki background transfer ke liye notification poori tarah hat nahi sakta." else "Silent mode OFF.")
        })
        box.addView(g1, LinearLayout.LayoutParams(-1, -2))

        Kit.section(this, box, t("Suraksha aur phone", "सुरक्षा और फ़ोन", "Security & devices"))
        val g2 = Kit.group(this)
        Kit.settingRow(this, g2, R.drawable.ic_key, t("Mera DropSwift password badlo", "मेरा DropSwift पासवर्ड बदलो", "Change my DropSwift password"), t("Purane jude phone ko naya QR chahiye hoga", "पुराने जुड़े फ़ोन को नया QR चाहिए होगा", "Phones that joined before will need a new QR")) {
            Kit.ask(
                this, t("Password badlun?", "पासवर्ड बदलूँ?", "Change password?"),
                t("Jin phone ne pehle tumhara QR scan kiya hai, woh ab bina QR nahi jud payenge.", "जिन फ़ोन ने पहले तुम्हारा QR स्कैन किया है, वे अब बिना QR नहीं जुड़ पाएँगे।", "Phones that scanned your QR before won't be able to join without a new QR."),
                t("Haan, badlo", "हाँ, बदलो", "Yes, change it"), {
                    settings.edit().remove("my_ssid").remove("my_pass").apply()
                    myCreds()
                    say("Naya password ban gaya. Purane jude phone ab bina QR nahi jud sakte.")
                },
                t("Nahi", "नहीं", "No"), null, danger = true
            )
        }
        lateinit var recentSub: TextView
        val n = recentSenders().size
        recentSub = Kit.settingRow(this, g2, R.drawable.ic_phone, t("Yaad rakhe phone bhool jao ($n)", "याद रखे फ़ोन भूल जाओ ($n)", "Forget remembered phones ($n)"), t("Bina QR judne wale phone", "बिना QR जुड़ने वाले फ़ोन", "Phones that can join without a QR")) {
            settings.edit().remove("recents").apply()
            recentSub.text = t("Sab bhool gaya", "सब भूल गया", "All forgotten")
            say("Yaad rakhe phone bhool gaya.")
        }
        Kit.settingRow(this, g2, R.drawable.ic_history, t("Transfer history saaf karo", "ट्रांसफ़र हिस्ट्री साफ़ करो", "Clear transfer history"), t("Pichhle transfer ki list", "पिछले ट्रांसफ़र की लिस्ट", "The list of past transfers")) {
            History.clear(applicationContext)
            refreshRecent()
            say("History saaf kar di.")
        }
        box.addView(g2, LinearLayout.LayoutParams(-1, -2))

        Kit.section(this, box, t("Madad", "मदद", "Help"))
        val g3 = Kit.group(this)
        Kit.settingRow(this, g3, R.drawable.ic_help, t("Receive nahi ho raha / dheema hai", "Receive नहीं हो रहा / धीमा है", "Receiving fails or is slow"), t("Swifty phone jaanch ke batayega", "Swifty फ़ोन जाँचकर बताएगा", "Swifty checks this phone")) {
            page.dismiss()
            receiveHelp()
        }
        Kit.settingRow(this, g3, R.drawable.ic_bolt, t("Speed kaise badhaye", "स्पीड कैसे बढ़ाएँ", "How to get more speed"), t("Sabse tez transfer ke tareeke", "सबसे तेज़ ट्रांसफ़र के तरीके", "Tips for the fastest transfer")) {
            page.dismiss()
            speedHelp()
        }
        box.addView(g3, LinearLayout.LayoutParams(-1, -2))

        Kit.section(this, box, t("Aur kaam", "और काम", "More"))
        val g5 = Kit.group(this)
        Kit.settingRow(this, g5, R.drawable.ic_folder, t("Aayi hui files", "आई हुई फ़ाइलें", "Received files"), t("Photo, video, gaane, apps alag-alag", "फ़ोटो, वीडियो, गाने, ऐप्स अलग-अलग", "Photos, videos, music, apps by type")) { page.dismiss(); library.showReceived() }
        Kit.settingRow(this, g5, R.drawable.ic_key, t("Vault (PIN wali chhupi files)", "वॉल्ट (PIN वाली छुपी फ़ाइलें)", "Vault (PIN-locked files)"), t("Gallery mein nahi dikhti", "गैलरी में नहीं दिखतीं", "Hidden from the gallery")) { page.dismiss(); library.openVault() }
        Kit.settingRow(this, g5, R.drawable.ic_delete, t("Duplicate photo hatao", "डुप्लिकेट फ़ोटो हटाओ", "Remove duplicate photos"), t("Ek jaisi copies dhoondh ke jagah khaali", "एक जैसी कॉपी ढूँढकर जगह खाली", "Find exact copies and free space")) { page.dismiss(); library.findDuplicates() }
        Kit.settingRow(this, g5, R.drawable.ic_phone, t("Naya phone (sab kuch shift)", "नया फ़ोन (सब कुछ शिफ़्ट)", "New phone (move everything)"), t("Contacts, photo, video, gaane, apps", "कॉन्टैक्ट्स, फ़ोटो, वीडियो, गाने, ऐप्स", "Contacts, photos, videos, music, apps")) { page.dismiss(); showClone() }
        Kit.settingRow(this, g5, R.drawable.ic_send, t("DropSwift doosre ko do", "DropSwift दूसरे को दो", "Give DropSwift to a friend"), t("Bina internet, unke browser se install", "बिना इंटरनेट, उनके ब्राउज़र से इंस्टॉल", "No internet, installs from their browser")) { page.dismiss(); shareApp() }
        box.addView(g5, LinearLayout.LayoutParams(-1, -2))

        Kit.section(this, box, "About")
        val g4 = Kit.group(this)
        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (_: Exception) {
            "?"
        }
        Kit.settingRow(this, g4, R.drawable.ic_info, "About DropSwift", "Version $version  •  " + t("Tez, surakshit P2P file sharing", "तेज़, सुरक्षित P2P फ़ाइल शेयरिंग", "Fast, secure P2P file sharing")) { showAbout() }
        box.addView(g4, LinearLayout.LayoutParams(-1, -2))

        val trust = LinearLayout(this)
        trust.orientation = LinearLayout.HORIZONTAL
        trust.gravity = Gravity.CENTER
        trust.setPadding(0, dp(22), 0, 0)
        trust.addView(icon(R.drawable.ic_shield, Kit.MINT, 16))
        val tt = text(12.5f, Kit.GREY)
        tt.text = "  " + t("Secure. Fast. Private. Har file SHA-256 se jaanchi hui.", "सुरक्षित. तेज़. प्राइवेट. हर फ़ाइल SHA-256 से जाँची हुई।", "Secure. Fast. Private. Every file checked with SHA-256.")
        trust.addView(tt)
        box.addView(trust, LinearLayout.LayoutParams(-1, -2))
        val made = text(13f, Kit.DIM)
        made.text = "Made with ♥ by Himanshu"
        made.setPadding(0, dp(16), 0, 0)
        box.addView(made, LinearLayout.LayoutParams(-1, -2))

        page = Kit.page(this, t("Settings", "सेटिंग्स", "Settings"), box)
    }

    /** After files are chosen: how to reach the receivers. */
    private fun chooseSendWay() {
        if (active || pickedUris.isEmpty()) return
        Kit.sheet(
            this, t("Lene wale kahan hain?", "लेने वाले कहाँ हैं?", "Where are the receivers?"),
            t("${pickedUris.size} file tayyar", "${pickedUris.size} फ़ाइल तैयार", "${pickedUris.size} files ready"),
            listOf(
                Kit.Opt(R.drawable.ic_bolt, t("Auto - app khud chunega", "ऑटो - ऐप खुद चुनेगा", "Auto - app decides"), t("QR dikhao. Link tootne pe door wala link khud", "QR दिखाओ। लिंक टूटे तो दूर वाला लिंक खुद", "Shows a QR, switches to long range if needed"), Kit.MINT, t("BEST", "सबसे अच्छा", "BEST")) {
                    ensureNearby { startHosting(autoBand(), auto = true) }
                },
                Kit.Opt(R.drawable.ic_wifi, t("Paas mein - 5 GHz", "पास में - 5 GHz", "Nearby - 5 GHz"), t("Sabse tez, 5-10 m tak", "सबसे तेज़, 5-10 मीटर तक", "Fastest, up to 5-10 m"), Kit.CYAN) {
                    ensureNearby { startHosting(WifiP2pConfig.GROUP_OWNER_BAND_5GHZ) }
                },
                Kit.Opt(R.drawable.ic_wifi, t("Door tak - 2.4 GHz", "दूर तक - 2.4 GHz", "Long range - 2.4 GHz"), t("Dheema, par 20 m tak", "धीमा, पर 20 मीटर तक", "Slower, reaches about 20 m"), Kit.AMBER) {
                    ensureNearby { startHosting(WifiP2pConfig.GROUP_OWNER_BAND_2GHZ) }
                },
                Kit.Opt(R.drawable.ic_wifi, t("Hotspot apne-aap", "हॉटस्पॉट अपने-आप", "Auto hotspot"), t("Sirf tab jab 'Auto' na chale. Phone aksar 2.4 GHz chunta hai, isliye dheema.", "सिर्फ़ तब जब 'ऑटो' न चले। फ़ोन अक्सर 2.4 GHz चुनता है, इसलिए धीमा।", "Only if 'Auto' fails. Phones often pick 2.4 GHz, so it's slower."), Color.parseColor("#F472B6")) {
                    ensureHotspot { startHotspotHosting() }
                },
                Kit.Opt(R.drawable.ic_phone, t("Pehle se khula hotspot / same Wi-Fi", "पहले से खुला हॉटस्पॉट / एक ही Wi-Fi", "Existing hotspot / same Wi-Fi"), t("Dono phone pehle se ek network pe", "दोनों फ़ोन पहले से एक नेटवर्क पर", "Both phones already on one network"), Kit.GREY) {
                    startLanHosting()
                },
                Kit.Opt(R.drawable.ic_globe, t("Bahut door - internet code", "बहुत दूर - इंटरनेट कोड", "Far away - internet code"), t("Dono pe internet chahiye", "दोनों पर इंटरनेट चाहिए", "Both need internet"), Color.parseColor("#A78BFA")) {
                    askCode()
                }
            )
        )
    }

    /** Wi-Fi on + permission, needed only for the nearby modes. */
    private fun ensureNearby(then: () -> Unit) {
        if (p2p == null || channel == null) {
            say(phoneFault("is phone mein Wi-Fi Direct nahi hai, toh paas wala mode nahi chalega. Internet wala mode use karo."))
            return
        }
        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        if (!wifi.isWifiEnabled) {
            say(phoneFault("Wi-Fi band hai. Wi-Fi on karo, phir dobara button dabao."))
            try {
                startActivity(Intent(Settings.Panel.ACTION_WIFI))
            } catch (_: Exception) {
            }
            return
        }
        val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES
        else Manifest.permission.ACCESS_FINE_LOCATION
        if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
            afterPermission = then
            requestPermissions(arrayOf(perm), REQ_PERMISSION)
            return
        }
        then()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        if (code != REQ_PERMISSION) return
        val next = afterPermission
        afterPermission = null
        if (results.isNotEmpty() && results.all { it == PackageManager.PERMISSION_GRANTED }) next?.invoke()
        else say(phoneFault("ijazat nahi mili. Bina ijazat ke yeh kaam nahi ho sakta. Dobara button dabao aur Allow karo."))
    }

    private fun pickMedia() {
        log("opening photo picker")
        val i: Intent
        if (Build.VERSION.SDK_INT >= 33) {
            i = Intent(MediaStore.ACTION_PICK_IMAGES)
            i.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, MediaStore.getPickImagesMaxLimit())
        } else {
            i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            i.addCategory(Intent.CATEGORY_OPENABLE)
            i.type = "*/*"
            i.putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*"))
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        try {
            startActivityForResult(i, REQ_PICK)
        } catch (e: Exception) {
            pickFiles()
        }
    }

    private fun pickFiles() {
        log("opening file picker")
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        i.type = "*/*"
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        try {
            startActivityForResult(i, REQ_PICK)
        } catch (e: Exception) {
            say(phoneFault("file chunne wali screen nahi khul rahi (${e.message})."))
        }
    }

    private fun openScanner() {
        val scan = IntentIntegrator(this)
        scan.setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
        scan.setPrompt("Bhejne wale phone ka QR scan karo")
        scan.setBeepEnabled(false)
        scan.setOrientationLocked(true)
        try {
            scan.initiateScan()
            log("scanner opened")
        } catch (e: Exception) {
            say(appFault("scanner nahi khula (${e.message})."))
        }
    }

    private fun askCode() {
        val input = EditText(this)
        input.hint = "jaise: abcd efgh"
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        input.setSingleLine(true)
        val holder = LinearLayout(this)
        holder.setPadding(dp(20), dp(8), dp(20), 0)
        holder.addView(
            input,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        )
        say("Lene wale phone pe: Receive files → 'Bahut door - internet code se'. Jo code aaye woh yahan daalo.")
        AlertDialog.Builder(this)
            .setTitle(t("Lene wale phone ka code daalo", "लेने वाले फ़ोन का कोड डालो", "Enter the receiver's code"))
            .setView(holder)
            .setPositiveButton(t("Bhejo", "भेजो", "Send")) { _, _ ->
                val code = input.text.toString().lowercase(Locale.US).filter { it in 'a'..'z' || it in '0'..'9' }
                if (code.length < 6) say("Code galat lag raha hai. Lene wale phone pe jo code dikh raha hai wahi daalo.")
                else startInternetSend(code)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        log("back from screen $requestCode, result $resultCode")
        if (requestCode == REQ_SAVE_TREE) {
            val t = data?.data
            if (resultCode == RESULT_OK && t != null) {
                Storage.setTree(this, t)
                say(t("Ab files yahan save hongi: ", "अब फ़ाइलें यहाँ सेव होंगी: ", "Files will now be saved in: ") + Storage.label(this))
            }
            return
        }
        if (requestCode == REQ_FOLDER) {
            val t = data?.data
            if (resultCode != RESULT_OK || t == null) {
                addingMore = false
                say("Koi folder nahi chuna.")
                return
            }
            say("Folder ki files gin raha hoon...")
            thread(name = "ds-folder") {
                val items = try {
                    listFolder(t)
                } catch (e: Throwable) {
                    emptyList()
                }
                ui.post {
                    if (items.isEmpty()) {
                        addingMore = false
                        say("Is folder mein koi file nahi mili.")
                    } else if (addingMore) {
                        appendItems(items)
                    } else {
                        pickedItems = items
                        pickedUris = items.map { it.uri }
                        say(t("Folder mein ${items.size} file hain (${size(items.sumOf { it.size })}). Ab batao lene wale kahan hain.", "फ़ोल्डर में ${items.size} फ़ाइल हैं (${size(items.sumOf { it.size })})। अब बताओ लेने वाले कहाँ हैं।", "${items.size} files in the folder (${size(items.sumOf { it.size })}). Where are the receivers?"))
                        chooseSendWay()
                    }
                }
            }
            return
        }
        if (requestCode == Library.REQ_DELETE) {
            if (resultCode == RESULT_OK) say(t("${library.pendingDelete.size} duplicate photo hata di.", "${library.pendingDelete.size} डुप्लिकेट फ़ोटो हटा दीं।", "Removed ${library.pendingDelete.size} duplicate photos."))
            return
        }
        if (requestCode == REQ_BACKPICK) {
            val uris = data?.getParcelableArrayListExtra<Uri>(PickerActivity.EXTRA_URIS)
            val names = data?.getStringArrayListExtra(PickerActivity.EXTRA_NAMES)
            val sizes = data?.getLongArrayExtra(PickerActivity.EXTRA_SIZES)
            if (resultCode == RESULT_OK && uris != null && names != null && sizes != null && uris.size == names.size && sizes.size == uris.size) {
                sendBack(uris.indices.map { Transfer.Item(uris[it], names[it], sizes[it]) })
            }
            return
        }
        if (requestCode == REQ_INPICK) {
            if (resultCode == PickerActivity.RESULT_SYSTEM_PICKER) {
                showSystemPicker()
                return
            }
            val uris = data?.getParcelableArrayListExtra<Uri>(PickerActivity.EXTRA_URIS)
            val names = data?.getStringArrayListExtra(PickerActivity.EXTRA_NAMES)
            val sizes = data?.getLongArrayExtra(PickerActivity.EXTRA_SIZES)
            if (resultCode != RESULT_OK || uris.isNullOrEmpty() || names == null || sizes == null || names.size != uris.size || sizes.size != uris.size) {
                addingMore = false
                say("Koi file nahi chuni. Jab ready ho, dobara button dabao.")
                return
            }
            val items = uris.indices.map { Transfer.Item(uris[it], names[it], sizes[it]) }
            if (addingMore) {
                appendItems(items)
                return
            }
            pickedItems = items
            pickedUris = uris
            say(t("${items.size} file chuni (${size(items.sumOf { it.size })}). Ab batao lene wale kahan hain.", "${items.size} फ़ाइल चुनी (${size(items.sumOf { it.size })})। अब बताओ लेने वाले कहाँ हैं।", "${items.size} files picked (${size(items.sumOf { it.size })}). Where are the receivers?"))
            chooseSendWay()
            return
        }
        if (requestCode == REQ_PICK) {
            if (resultCode != RESULT_OK || data == null) {
                addingMore = false
                say("Koi file nahi chuni. Jab ready ho, dobara button dabao.")
                return
            }
            val list = ArrayList<Uri>()
            val clip = data.clipData
            if (clip != null) {
                for (i in 0 until clip.itemCount) list.add(clip.getItemAt(i).uri)
            } else {
                data.data?.let { list.add(it) }
            }
            if (list.isEmpty()) return
            if (addingMore) {
                thread(name = "ds-describe") {
                    val items = Transfer.describe(this, list)
                    ui.post { appendItems(items) }
                }
                return
            }
            pickedItems = null
            pickedUris = list
            say(t("${list.size} file chuni. Ab batao lene wale kahan hain.", "${list.size} फ़ाइल चुनी। अब बताओ लेने वाले कहाँ हैं।", "${list.size} files picked. Where are the receivers?"))
            chooseSendWay()
            return
        }
        val result = IntentIntegrator.parseActivityResult(requestCode, resultCode, data)
        if (result != null) {
            val contents = result.contents
            if (contents == null) say("QR scan nahi hua. Camera ko bhejne wale phone ke QR ke saamne rakho aur dobara try karo.")
            else startJoining(contents)
            return
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    private fun randomText(n: Int): String {
        val rnd = SecureRandom()
        val letters = "abcdefghjkmnpqrstuvwxyz23456789"
        val sb = StringBuilder()
        for (i in 0 until n) sb.append(letters[rnd.nextInt(letters.length)])
        return sb.toString()
    }

    private fun wifiQr(ssid: String, pass: String) = "WIFI:T:WPA;S:$ssid;P:$pass;;"

    /** Reads a standard Wi-Fi QR ("WIFI:T:WPA;S:..;P:..;;"). Returns name and password. */
    private fun parseWifiQr(text: String): Pair<String, String>? {
        if (!text.startsWith("WIFI:")) return null
        var ssid: String? = null
        var pass: String? = null
        val body = text.substring(5)
        val fields = ArrayList<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < body.length) {
            val ch = body[i]
            if (ch == '\\' && i + 1 < body.length) {
                cur.append(body[i + 1])
                i += 2
                continue
            }
            if (ch == ';') {
                fields.add(cur.toString())
                cur.setLength(0)
            } else {
                cur.append(ch)
            }
            i++
        }
        if (cur.isNotEmpty()) fields.add(cur.toString())
        for (f in fields) {
            if (f.startsWith("S:")) ssid = f.substring(2)
            if (f.startsWith("P:")) pass = f.substring(2)
        }
        val s = ssid ?: return null
        val p = pass ?: return null
        return Pair(s, p)
    }

    private fun showQr(content: String) {
        try {
            val bmp = BarcodeEncoder().encodeBitmap(content, BarcodeFormat.QR_CODE, 700, 700)
            qrView.setImageBitmap(bmp)
            qrView.visibility = View.VISIBLE
        } catch (e: Exception) {
            say(appFault("QR nahi ban paya (${e.message})."))
        }
    }

    // ---------------------------------------------- nearby: sender is the host

    private fun startHosting(band: Int, receiveOnly: Boolean = false, auto: Boolean = false) {
        val uris = if (receiveOnly) emptyList() else pickedUris
        if (!receiveOnly && uris.isEmpty()) return
        val gen = beginSession()
        hosting = true
        hostReceiveOnly = receiveOnly
        autoMode = auto
        hostBand = band
        showTip(phoneCheck(false))
        say("Link bana raha hoon...")
        thread(name = "ds-describe") {
            val items = if (receiveOnly) emptyList() else chosenItems(uris)
            ui.post {
                if (gen != generation) return@post
                setBatch(items)
                val (ssid, pass) = myCreds()
                val routerFreq = routerFrequency()
                // On the router's own 5 GHz channel the Wi-Fi chip does not have to keep hopping
                // between two channels, which can halve the speed.
                val sameChannel = band == WifiP2pConfig.GROUP_OWNER_BAND_5GHZ && routerFreq in 5000..5899
                if (sameChannel) log("phone is on a router at $routerFreq MHz, making the link on the same channel")
                leaveGroup {
                    if (gen == generation) createGroup(gen, ssid, pass, band, if (sameChannel) routerFreq else 0)
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun createGroup(gen: Int, ssid: String, pass: String, band: Int, freq: Int = 0) {
        val m = p2p
        val c = channel
        if (m == null || c == null) return
        val b = WifiP2pConfig.Builder()
            .setNetworkName(ssid)
            .setPassphrase(pass)
            .enablePersistentMode(false)
        if (freq > 0) b.setGroupOperatingFrequency(freq) else b.setGroupOperatingBand(band)
        val cfg = b.build()
        m.createGroup(c, cfg, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                if (gen != generation) return
                log("direct link created, band request $band")
                onHostReady(gen, ssid, pass)
            }

            override fun onFailure(reason: Int) {
                if (gen != generation) return
                log("create link failed, band request $band, freq request $freq, code $reason")
                if (freq > 0) {
                    // Channel not allowed for a link on this phone; fall back to just the band.
                    ui.postDelayed({ if (gen == generation) createGroup(gen, ssid, pass, band) }, 400)
                } else if (band != WifiP2pConfig.GROUP_OWNER_BAND_AUTO) {
                    // Some phones refuse a forced band; let the phone choose.
                    ui.postDelayed({
                        if (gen == generation) createGroup(gen, ssid, pass, WifiP2pConfig.GROUP_OWNER_BAND_AUTO)
                    }, 400)
                } else if (autoMode) {
                    log("auto mode: Wi-Fi Direct refused, opening a hotspot instead")
                    say(t("Wi-Fi Direct nahi bana, isliye hotspot khol raha hoon...", "Wi-Fi Direct नहीं बना, इसलिए हॉटस्पॉट खोल रहा हूँ...", "Wi-Fi Direct failed, opening a hotspot instead..."))
                    ensureHotspot { startHotspotHosting() }
                } else {
                    stopEverything(phoneFault("phone seedha link nahi bana pa raha (code $reason). Wi-Fi ek baar band karke on karo, phir dobara try karo."))
                }
            }
        })
    }

    private fun onHostReady(gen: Int, ssid: String, pass: String) {
        if (serversUp) {
            // Link made again (auto mode switched band): servers are still running.
            showLinkBand(gen, 0)
            return
        }
        hostSsid = ssid
        hostPass = pass
        showingUrlQr = false
        showQr(wifiQr(ssid, pass))
        altView.text = t("iPhone ya laptop pe lena hai? Yahan dabao", "iPhone या लैपटॉप पर लेना है? यहाँ दबाओ", "Receiving on iPhone or laptop? Tap here")
        altView.visibility = View.VISIBLE
        btnCancel.text = t("✕  Band karo", "✕  बंद करो", "✕  Stop sharing")
        if (!hostReceiveOnly) btnAddMore.visibility = View.VISIBLE
        if (autoMode) log("auto mode: link on band $hostBand")
        if (hostReceiveOnly) {
            say("Ready! iPhone: 1) camera se yeh QR scan karke Wi-Fi Join karo. 2) Neeche 'iPhone ya laptop' dabao aur doosra QR scan karo. 3) Safari ke page pe 'Is phone ko file bhejo' se file chuno.")
        } else {
            say("Ready! Lene wale phone pe DropSwift → Receive → yeh QR scan karo. 3 ya zyada phone bhi ek-ek karke scan kar sakte hain.")
        }
        if (shareAppMode) shareAppSteps()
        showLinkBand(gen, 0)
        startServers(gen, pass)
    }

    /** Addresses of this phone on its hotspot or on the Wi-Fi it has joined. */
    private fun lanAddresses(): List<String> {
        val out = ArrayList<String>()
        try {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                if (!ni.isUp || ni.isLoopback) continue
                val n = ni.name.lowercase(Locale.US)
                if (n.startsWith("p2p") || n.startsWith("rmnet") || n.startsWith("ccmni") ||
                    n.startsWith("dummy") || n.startsWith("tun")
                ) continue
                for (a in ni.inetAddresses) {
                    if (a is Inet4Address && a.isSiteLocalAddress) a.hostAddress?.let { out.add(it) }
                }
            }
        } catch (_: Throwable) {
        }
        return out
    }

    // ------------------------------------------------------------- auto hotspot (no internet)

    private var hotspot: WifiManager.LocalOnlyHotspotReservation? = null
    private var hotspotCallback: android.net.ConnectivityManager.NetworkCallback? = null

    /** Location/nearby permission the hotspot needs; on Android 12 and older Location must also be on. */
    private fun ensureHotspot(then: () -> Unit) {
        val perm = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION
        if (checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) {
            afterPermission = { ensureHotspot(then) }
            requestPermissions(arrayOf(perm), REQ_PERMISSION)
            return
        }
        if (Build.VERSION.SDK_INT < 33) {
            val on = try {
                (getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager).isLocationEnabled
            } catch (_: Throwable) {
                true
            }
            if (!on) {
                say(phoneFault(t("hotspot ke liye Location on chahiye (Android ka niyam). Location on karke dobara try karo.", "हॉटस्पॉट के लिए लोकेशन चालू चाहिए (Android का नियम)। लोकेशन चालू करके दोबारा कोशिश करो।", "Android needs Location on for the hotspot. Turn it on and try again.")))
                try {
                    startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                } catch (_: Exception) {
                }
                return
            }
        }
        then()
    }

    /** Sender: the app opens its own hotspot (no internet shared), receivers join it from the QR. */
    @SuppressLint("MissingPermission")
    private fun startHotspotHosting() {
        val uris = pickedUris
        if (uris.isEmpty()) return
        val gen = beginSession()
        hosting = true
        hostLan = true
        showTip(phoneCheck(false))
        say(t("Hotspot khol raha hoon (bina internet)...", "हॉटस्पॉट खोल रहा हूँ (बिना इंटरनेट)...", "Opening a hotspot (no internet)..."))
        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val items = java.util.concurrent.atomic.AtomicReference<List<Transfer.Item>?>(null)
        thread(name = "ds-describe") { items.set(chosenItems(uris)) }
        try {
            wifi.startLocalOnlyHotspot(object : WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(reservation: WifiManager.LocalOnlyHotspotReservation) {
                    if (gen != generation) {
                        try {
                            reservation.close()
                        } catch (_: Throwable) {
                        }
                        return
                    }
                    hotspot = reservation
                    var ssid = ""
                    var pass = ""
                    val band = ""
                    try {
                        if (Build.VERSION.SDK_INT >= 30) {
                            val c = reservation.softApConfiguration
                            @Suppress("DEPRECATION")
                            ssid = c.ssid ?: ""
                            pass = c.passphrase ?: ""
                        } else {
                            @Suppress("DEPRECATION")
                            val c = reservation.wifiConfiguration
                            @Suppress("DEPRECATION")
                            ssid = c?.SSID?.trim('"') ?: ""
                            @Suppress("DEPRECATION")
                            pass = c?.preSharedKey?.trim('"') ?: ""
                        }
                    } catch (e: Throwable) {
                        log("hotspot config read failed: ${e.message}")
                    }
                    if (ssid.isEmpty()) {
                        stopEverything(phoneFault(t("hotspot khula par uska naam nahi mila. 'Auto' ya 'Paas mein' mode use karo.", "हॉटस्पॉट खुला पर उसका नाम नहीं मिला। 'ऑटो' या 'पास में' मोड इस्तेमाल करो।", "the hotspot opened but its name was unreadable. Use 'Auto' or 'Nearby' mode.")))
                        return
                    }
                    log("hotspot up: $ssid, band $band")
                    hostSsid = ssid
                    // The hotspot's own address appears a moment after it starts.
                    thread(name = "ds-hotspot-ip") {
                        var ips: List<String> = emptyList()
                        val until = SystemClock.elapsedRealtime() + 6000
                        while (SystemClock.elapsedRealtime() < until && gen == generation) {
                            ips = lanAddresses()
                            if (ips.isNotEmpty()) break
                            Thread.sleep(300)
                        }
                        while (items.get() == null && gen == generation) Thread.sleep(100)
                        ui.post {
                            if (gen != generation) return@post
                            setBatch(items.get() ?: emptyList())
                            val secret = randomText(12)
                            hostPass = secret
                            hostAddress = ips.firstOrNull() ?: "192.168.43.1"
                            showingUrlQr = false
                            lanQr = "DSHOT1\n$ssid\n$pass\n${ips.joinToString(",")}\n${Transfer.PORT}\n$secret"
                            showQr(lanQr)
                            altView.text = t("Laptop ya iPhone? Yahan dabao", "लैपटॉप या iPhone? यहाँ दबाओ", "Laptop or iPhone? Tap here")
                            altView.visibility = View.VISIBLE
                            btnCancel.text = t("✕  Band karo", "✕  बंद करो", "✕  Stop sharing")
                            btnAddMore.visibility = View.VISIBLE
                            linkView.text = t("Hotspot: $ssid  ·  password: $pass", "हॉटस्पॉट: $ssid  ·  पासवर्ड: $pass", "Hotspot: $ssid  ·  password: $pass") + (if (band.isNotEmpty()) "  ·  $band" else "")
                            log("hotspot host on ${ips.joinToString(",")}")
                            say(t("Ready! Hotspot khul gaya, internet nahi lagega. Lene wale phone pe DropSwift → Receive → 'Paas mein' → yeh QR scan karo. Phone 'Connect' poochhe toh Connect dabao.",
                                "तैयार! हॉटस्पॉट खुल गया, इंटरनेट नहीं लगेगा। लेने वाले फ़ोन पर DropSwift → Receive → 'पास में' → यह QR स्कैन करो। फ़ोन 'Connect' पूछे तो Connect दबाओ।",
                                "Ready! Hotspot is on, no internet used. On the receiver: DropSwift → Receive → 'Nearby' → scan this QR. Tap Connect if the phone asks."))
                            startServers(gen, secret)
                        }
                    }
                }

                override fun onStopped() {
                    log("hotspot stopped by the phone")
                    if (gen == generation && hosting) stopEverything(phoneFault(t("phone ne hotspot band kar diya. Dobara Send karo.", "फ़ोन ने हॉटस्पॉट बंद कर दिया। दोबारा Send करो।", "the phone turned the hotspot off. Send again.")))
                }

                override fun onFailed(reason: Int) {
                    log("hotspot failed, code $reason")
                    if (gen != generation) return
                    val why = when (reason) {
                        WifiManager.LocalOnlyHotspotCallback.ERROR_INCOMPATIBLE_MODE -> t("phone ka normal hotspot pehle se on hai. Use band karo, ya 'Hotspot pehle se khula / same Wi-Fi' chuno.", "फ़ोन का सामान्य हॉटस्पॉट पहले से चालू है। उसे बंद करो, या 'पहले से खुला हॉटस्पॉट / एक ही Wi-Fi' चुनो।", "the normal hotspot is already on. Turn it off, or choose 'Existing hotspot / same Wi-Fi'.")
                        WifiManager.LocalOnlyHotspotCallback.ERROR_TETHERING_DISALLOWED -> t("is phone pe hotspot ki manaahi hai (company ya parental setting).", "इस फ़ोन पर हॉटस्पॉट की मनाही है (कंपनी या पैरेंटल सेटिंग)।", "hotspots are blocked on this phone (work or parental setting).")
                        else -> t("phone hotspot nahi khol paya (code $reason).", "फ़ोन हॉटस्पॉट नहीं खोल पाया (कोड $reason)।", "the phone couldn't open a hotspot (code $reason).")
                    }
                    stopEverything(phoneFault(why + t(" 'Paas mein' (Wi-Fi Direct) mode try karo.", " 'पास में' (Wi-Fi Direct) मोड आज़माओ।", " Try 'Nearby' (Wi-Fi Direct) mode.")))
                }
            }, ui)
        } catch (e: Throwable) {
            stopEverything(phoneFault(t("hotspot nahi khula (${e.message}). 'Paas mein' mode try karo.", "हॉटस्पॉट नहीं खुला (${e.message})। 'पास में' मोड आज़माओ।", "couldn't open the hotspot (${e.message}). Try 'Nearby' mode.")))
        }
    }

    /** Receiver: join the sender's hotspot from the QR, then receive over it. */
    private fun joinHotspot(text: String) {
        val parts = text.split("\n")
        if (parts.size < 6) {
            say("QR theek se nahi padha gaya. Dobara scan karo.")
            return
        }
        val ssid = parts[1]
        val pass = parts[2]
        val ips = parts[3].split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val port = parts[4].trim().toIntOrNull() ?: Transfer.PORT
        val secret = parts[5].trim()
        val gen = beginSession()
        lanJoin = true
        historyWho = ssid
        showTip(phoneCheck(true))
        linkView.text = t("Hotspot se jud raha hoon: $ssid", "हॉटस्पॉट से जुड़ रहा हूँ: $ssid", "Joining hotspot: $ssid")
        say(t("Bhejne wale ke hotspot se jud raha hoon... Phone 'Connect' poochhe toh Connect dabao.", "भेजने वाले के हॉटस्पॉट से जुड़ रहा हूँ... फ़ोन 'Connect' पूछे तो Connect दबाओ।", "Joining the sender's hotspot... Tap Connect if the phone asks."))
        requestHotspot(gen, ssid, pass, ips, port, secret, false)
    }

    private fun requestHotspot(gen: Int, ssid: String, pass: String, ips: List<String>, port: Int, secret: String, wpa3: Boolean) {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val spec = try {
            val b = android.net.wifi.WifiNetworkSpecifier.Builder().setSsid(ssid)
            if (pass.isNotEmpty()) {
                if (wpa3) b.setWpa3Passphrase(pass) else b.setWpa2Passphrase(pass)
            }
            b.build()
        } catch (e: Throwable) {
            stopEverything("QR theek se nahi padha gaya. Dobara scan karo.")
            return
        }
        val req = android.net.NetworkRequest.Builder()
            .addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(spec)
            .build()
        var started = false
        val cb = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) {
                if (gen != generation) return
                cm.bindProcessToNetwork(network)
                log("joined hotspot $ssid (${if (wpa3) "WPA3" else "WPA2"})")
                if (started) return
                started = true
                val gw = try {
                    val lp = cm.getLinkProperties(network)
                    val list = ArrayList<String>()
                    if (Build.VERSION.SDK_INT >= 30) lp?.dhcpServerAddress?.hostAddress?.let { list.add(it) }
                    lp?.routes?.forEach { r -> r.gateway?.let { g -> if (g is Inet4Address && !g.isAnyLocalAddress) g.hostAddress?.let { list.add(it) } } }
                    list
                } catch (_: Throwable) {
                    emptyList<String>()
                }
                val all = (ips + gw).distinct()
                log("looking for sender at ${all.joinToString(",")}")
                ui.post {
                    if (gen != generation) return@post
                    say("Jud gaya. File ka intezaar...")
                    receiveLoop(gen, port, secret, null, "lan sender not found") { probeLan(gen, all, port) }
                }
            }

            override fun onUnavailable() {
                ui.post {
                    if (gen != generation) return@post
                    hotspotCallback = null
                    if (!wpa3 && pass.isNotEmpty()) {
                        log("WPA2 join failed, trying WPA3")
                        requestHotspot(gen, ssid, pass, ips, port, secret, true)
                    } else {
                        stopEverything(netFault(t("bhejne wale ke hotspot se jud nahi paya. 'Connect' dabaya tha? Phone paas laao aur dobara scan karo.", "भेजने वाले के हॉटस्पॉट से जुड़ नहीं पाया। 'Connect' दबाया था? फ़ोन पास लाओ और दोबारा स्कैन करो।", "couldn't join the sender's hotspot. Did you tap Connect? Come closer and scan again.")))
                    }
                }
            }

            override fun onLost(network: android.net.Network) {
                log("hotspot link lost")
            }

            var bandTold = false
            override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) {
                val wi = caps.transportInfo as? android.net.wifi.WifiInfo ?: return
                val f = wi.frequency
                if (f <= 0 || bandTold) return
                bandTold = true
                linkFreq = f
                log("hotspot band: $f MHz, link ${wi.linkSpeed} Mbps")
                if (f < 4900) ui.post {
                    if (gen == generation) showTip(t(
                        "Bhejne wale phone ne hotspot 2.4 GHz pe khola (yeh phone khud chunta hai), isliye speed kam rahegi (lagbhag 3-8 MB/s). Tez chahiye toh bhejne wale pe 'Auto' ya 'Paas mein - 5 GHz' chuno, usme 50-90 MB/s aata hai.",
                        "भेजने वाले फ़ोन ने हॉटस्पॉट 2.4 GHz पर खोला (यह फ़ोन खुद चुनता है), इसलिए स्पीड कम रहेगी (लगभग 3-8 MB/s)। तेज़ चाहिए तो भेजने वाले पर 'ऑटो' या 'पास में - 5 GHz' चुनो, उसमें 50-90 MB/s आता है।",
                        "The sender's phone opened its hotspot on 2.4 GHz (the phone decides this), so speed stays low (about 3-8 MB/s). For speed, choose 'Auto' or 'Nearby - 5 GHz' on the sender: 50-90 MB/s."))
                }
            }
        }
        hotspotCallback = cb
        try {
            cm.requestNetwork(req, cb, 45_000)
        } catch (e: Throwable) {
            hotspotCallback = null
            stopEverything(phoneFault(t("phone hotspot se judne nahi de raha (${e.message}).", "फ़ोन हॉटस्पॉट से जुड़ने नहीं दे रहा (${e.message})।", "the phone won't join the hotspot (${e.message}).")))
        }
    }

    /** Close the hotspot (sender) or leave it (receiver). */
    private fun endHotspot() {
        try {
            hotspot?.close()
        } catch (_: Throwable) {
        }
        hotspot = null
        val cb = hotspotCallback
        hotspotCallback = null
        if (cb != null) {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            try {
                cm.bindProcessToNetwork(null)
            } catch (_: Throwable) {
            }
            try {
                cm.unregisterNetworkCallback(cb)
            } catch (_: Throwable) {
            }
        }
    }

    /** Sender side for hotspot / same Wi-Fi: no Wi-Fi Direct link, the network already exists. */
    private fun startLanHosting() {
        val uris = pickedUris
        if (uris.isEmpty()) return
        val ips = lanAddresses()
        if (ips.isEmpty()) {
            say(phoneFault("yeh phone kisi Wi-Fi pe nahi hai aur hotspot bhi band hai. Phone ka hotspot on karo (hotspot settings mein band 5 GHz chuno), ya dono phone ek hi Wi-Fi se jodo. Phir dobara try karo."))
            return
        }
        val gen = beginSession()
        hosting = true
        hostLan = true
        showTip(phoneCheck(false))
        say("Tayyar kar raha hoon...")
        thread(name = "ds-describe") {
            val items = chosenItems(uris)
            ui.post {
                if (gen != generation) return@post
                setBatch(items)
                val secret = randomText(12)
                hostPass = secret
                hostSsid = ""
                hostAddress = ips[0]
                showingUrlQr = false
                lanQr = "DSLAN1\n${ips.joinToString(",")}\n${Transfer.PORT}\n$secret"
                showQr(lanQr)
                altView.text = t("Laptop ya iPhone (isi network pe)? Yahan dabao", "लैपटॉप या iPhone (इसी नेटवर्क पर)? यहाँ दबाओ", "Laptop or iPhone (same network)? Tap here")
                altView.visibility = View.VISIBLE
                btnCancel.text = t("✕  Band karo", "✕  बंद करो", "✕  Stop sharing")
                btnAddMore.visibility = View.VISIBLE
                linkView.text = "Hotspot / same Wi-Fi mode: ${ips.joinToString(", ")}"
                log("lan host on ${ips.joinToString(",")}")
                say("Ready! Lene wala phone pehle isi hotspot ya Wi-Fi se juda ho. Phir uspe DropSwift → Receive → 'Paas mein' → yeh QR scan karo.")
                startServers(gen, secret)
            }
        }
    }

    private fun startServers(gen: Int, pass: String) {
        serversUp = true
        holdWifi()
        startHostTicker(gen)
        ui.postDelayed({ startRadarSender(gen) }, 600)

        thread(name = "ds-host") {
            try {
                val server = ServerSocket()
                track(server)
                server.reuseAddress = true
                server.receiveBufferSize = Transfer.SOCKET_BUFFER
                server.bind(InetSocketAddress(Transfer.PORT))
                Transfer.serve(server, pass, { c -> track(c) }) { id, name, sockets ->
                    if (gen == generation) servePeer(gen, id, name, sockets)
                }
            } catch (e: Throwable) {
                log("host failed: ${e.message}")
                ui.post { if (gen == generation) stopEverything(diagnose(e)) }
            }
        }
        try {
            val w = WebShare(applicationContext, hostItems, pass) { name, uri ->
                webSaved.add(Pair(name, uri))
                log("browser upload saved: $name")
                ui.post {
                    if (gen == generation) {
                        showReceived(synchronized(webSaved) { ArrayList(webSaved) })
                        say(t("$name aa gayi (browser se). Download/DropSwift mein save hai.", "$name आ गई (ब्राउज़र से)। Download/DropSwift में सेव है।", "$name arrived (from browser). Saved in Download/DropSwift."))
                    }
                }
            }
            w.start { c -> track(c) }
            track(w)
            web = w
        } catch (e: Throwable) {
            log("browser share failed: ${e.message}")
        }
    }

    /** Runs on its own thread for each receiver that joins (or joins again after a break, or checks for new files). */
    private fun servePeer(gen: Int, id: Long, name: String, sockets: List<Socket>) {
        val peer = synchronized(peers) {
            peers.firstOrNull { it.id == id } ?: Peer(id, name).also { peers.add(it) }
        }
        val b = batch
        val opt = Transfer.SendOptions(
            b.id, myLabel(), hostPass, flag("compress"), flag("encrypt")
        )
        val p = Progress()
        val my = synchronized(peer) {
            peer.attempt++
            peer.attempt
        }
        val wasOk = peer.ok
        var real = false
        val t0 = SystemClock.elapsedRealtime()
        var ok = false
        var status = ""
        try {
            Transfer.send(this, sockets, b.items, opt, p) { newBytes ->
                // A phone that already has everything is only checking for new files: stay quiet.
                if (newBytes > 0 || !wasOk) {
                    real = true
                    synchronized(peer) {
                        if (peer.attempt == my) {
                            peer.p = p
                            peer.done = false
                            peer.ok = false
                            peer.status = "bhej raha hoon"
                        }
                    }
                    val again = my > 1
                    log("receiver ${if (again) "again" else "joined"}: $name, ${size(newBytes)} to send")
                    ui.post {
                        if (gen == generation) say(
                            if (wasOk) "$name ko nayi files bhej raha hoon..."
                            else if (again) "$name wapas juda. Jahan ruka tha wahin se bhej raha hoon..."
                            else "$name jud gaya, bhej raha hoon... Aur phone bhi scan kar sakte hain."
                        )
                    }
                }
            }
            ok = true
            status = "pahunch gayi, 100% match"
        } catch (e: Throwable) {
            status = diagnose(e)
            if (real) log("receiver $name stopped: ${e.javaClass.simpleName}: ${e.message}")
        }
        if (!real) return
        // A newer try from the same phone has taken over; let that one report.
        if (peer.attempt != my) return
        peer.ok = ok
        peer.status = status
        peer.done = true
        if (!ok && peerBreaks.incrementAndGet() >= 2) ui.post { if (gen == generation) autoSwitchTo24(gen) }
        val secs = (SystemClock.elapsedRealtime() - t0) / 1000.0
        val dataSecs = p.dataNanos / 1e9
        val sent = p.done.get() - p.resumedBytes
        val avg = if (dataSecs > 0) sent / 1048576.0 / dataSecs else 0.0
        log(String.format(
            Locale.US, "result %s: %s | %.1f MB/s while sending, %s sent (%s on the wire) in %.1f s, %s already there, %.1f s total with check | per connection: Wi-Fi %.1f s, storage %.1f s",
            name, if (ok) "ok" else "stopped", avg, size(sent), size(p.wireBytes.get()), dataSecs, size(p.resumedBytes), secs,
            p.netNanos.get() / 1e9 / p.streams, p.diskNanos.get() / 1e9 / p.streams
        ))
        History.add(
            applicationContext,
            History.Entry(System.currentTimeMillis(), false, name, b.items.size, p.total, avg, ok, status.take(120), "")
        )
        ui.post { if (gen == generation) onPeerFinished() }
    }

    private fun onPeerFinished() {
        val list = synchronized(peers) { ArrayList(peers) }
        if (list.isEmpty() || list.any { !it.done }) return
        val ok = list.count { it.ok }
        if (ok == list.size) {
            say(t("Ho gaya! $ok phone ko bhej diya, sab mein 100% match. Aur phone ho toh QR scan karwao, warna Band karo dabao.", "हो गया! $ok फ़ोन को भेज दिया, सब में 100% मेल। और फ़ोन हो तो QR स्कैन करवाओ, वरना बंद करो दबाओ।", "Done! Sent to $ok phone(s), all 100% matched. More phones can scan the QR, or tap Stop."))
        } else {
            val bad = list.first { !it.ok }
            say(t("${ok}/${list.size} phone ko pahunchi. ${bad.name} ruka hua hai: ${bad.status} Woh phone apne-aap wapas judne ki koshish karega; QR khula rakho.", "${ok}/${list.size} फ़ोन को पहुँची। ${bad.name} रुका हुआ है: ${bad.status} वह फ़ोन अपने-आप वापस जुड़ने की कोशिश करेगा; QR खुला रखो।", "Delivered to ${ok}/${list.size}. ${bad.name} is stuck: ${bad.status} It will try to reconnect; keep the QR open."))
        }
    }

    private fun toggleBrowserQr() {
        if (!hosting) return
        showingUrlQr = !showingUrlQr
        val url = "http://${if (hostLan) hostAddress else WebShare.groupAddress()}:${WebShare.PORT}/$hostPass/"
        if (hostLan) {
            if (showingUrlQr) {
                showQr(url)
                altView.text = t("Wapas DropSwift wala QR dikhao", "वापस DropSwift वाला QR दिखाओ", "Show the DropSwift QR again")
                say(t("Laptop ya iPhone isi hotspot/Wi-Fi pe ho toh yeh QR scan karo, ya browser mein $url kholo.", "लैपटॉप या iPhone इसी हॉटस्पॉट/Wi-Fi पर हो तो यह QR स्कैन करो, या ब्राउज़र में $url खोलो।", "With the laptop or iPhone on this hotspot/Wi-Fi, scan this QR or open $url in a browser."))
            } else {
                showQr(lanQr)
                altView.text = t("Laptop ya iPhone (isi network pe)? Yahan dabao", "लैपटॉप या iPhone (इसी नेटवर्क पर)? यहाँ दबाओ", "Laptop or iPhone (same network)? Tap here")
                say("Lene wala phone isi network pe ho, phir DropSwift se yeh QR scan kare.")
            }
            return
        }
        if (showingUrlQr) {
            showQr(url)
            altView.text = t("Wapas Wi-Fi wala QR dikhao", "वापस Wi-Fi वाला QR दिखाओ", "Show the Wi-Fi QR again")
            say(t("iPhone: 1) Pehle 'wapas' dabake Wi-Fi wala QR camera se scan karo, Join dabao. 2) Phir yeh QR scan karo, Safari khulega, file pe tap karo.\nLaptop: Wi-Fi list mein \"$hostSsid\" chuno, password \"$hostPass\", phir browser mein $url kholo.", "iPhone: 1) पहले 'वापस' दबाकर Wi-Fi वाला QR कैमरा से स्कैन करो, Join दबाओ। 2) फिर यह QR स्कैन करो, Safari खुलेगा, फ़ाइल पर टैप करो।\nलैपटॉप: Wi-Fi लिस्ट में \"$hostSsid\" चुनो, पासवर्ड \"$hostPass\", फिर ब्राउज़र में $url खोलो।", "iPhone: 1) Tap 'back', scan the Wi-Fi QR with the camera and Join. 2) Then scan this QR; Safari opens, tap a file.\nLaptop: pick \"$hostSsid\" in the Wi-Fi list, password \"$hostPass\", then open $url in a browser."))
        } else {
            showQr(wifiQr(hostSsid, hostPass))
            altView.text = t("iPhone ya laptop pe lena hai? Yahan dabao", "iPhone या लैपटॉप पर लेना है? यहाँ दबाओ", "Receiving on iPhone or laptop? Tap here")
            say("Yeh QR DropSwift wale phone aur iPhone camera dono scan kar sakte hain.")
        }
    }

    private fun startHostTicker(gen: Int) {
        startedAt = SystemClock.elapsedRealtime()
        lastTickAt = startedAt
        lastTickBytes = 0
        ui.postDelayed(object : Runnable {
            override fun run() {
                if (gen != generation || !hosting) return
                hostTick()
                ui.postDelayed(this, 400)
            }
        }, 400)
    }

    private fun hostTick() {
        val list = synchronized(peers) { ArrayList(peers) }
        val w = web
        val now = SystemClock.elapsedRealtime()
        val moved = list.sumOf { it.p.done.get() } + (w?.bytes?.get() ?: 0L) + (w?.upBytes?.get() ?: 0L)
        val dt = (now - lastTickAt) / 1000.0
        if (dt > 0 && (list.any { !it.done } || (w?.active?.get() ?: 0) > 0 || (w?.upActive?.get() ?: 0) > 0)) {
            val inst = maxOf(0.0, (moved - lastTickBytes) / 1048576.0 / dt)
            emaSpeed = if (emaSpeed <= 0) inst else emaSpeed * 0.8 + inst * 0.2
            speedView.text = String.format(Locale.US, "%.1f MB/s", inst)
        }
        lastTickAt = now
        lastTickBytes = moved
        val lines = ArrayList<String>()
        for (peer in list) {
            val total = peer.p.total
            val pct = if (total > 0) peer.p.done.get() * 100 / total else 0
            lines.add(
                if (peer.done) "${peer.name}: ${if (peer.ok) t("pahunch gayi ✓ 100% Original Verified", "पहुँच गई ✓ 100% Original Verified", "delivered ✓ 100% Original Verified") else t("ruka hua (wapas jud sakta hai)", "रुका हुआ (वापस जुड़ सकता है)", "paused (can reconnect)")}"
                else if (total > 0 && pct >= 100) "${peer.name}: " + t("woh jaanch kar raha hai...", "वह जाँच कर रहा है...", "checking...")
                else "${peer.name}: $pct%"
            )
        }
        if (w != null && (w.active.get() > 0 || w.finished.get() > 0)) {
            lines.add("${w.lastClient.ifEmpty { "Browser" }}: ${w.active.get()} download chal rahe, ${w.finished.get()} poore, ${size(w.bytes.get())}")
        }
        if (w != null && (w.upActive.get() > 0 || w.uploaded.get() > 0)) {
            lines.add("Browser se aayi: ${w.uploaded.get()} file, ${size(w.upBytes.get())}")
        }
        detailView.text = if (lines.isEmpty()) t("Abhi koi juda nahi", "अभी कोई जुड़ा नहीं", "No one connected yet") else lines.joinToString("\n")
        val running = list.filter { !it.done }
        if (running.isNotEmpty()) {
            val total = running.sumOf { it.p.total }
            val done = running.sumOf { it.p.done.get() }
            bar.visibility = View.VISIBLE
            if (total > 0) bar.progress = ((done * 1000) / total).toInt().coerceIn(0, 1000)
            val left = total - done
            val eta = if (emaSpeed > 0.3 && left > 0) etaText(left / 1048576.0 / emaSpeed) else ""
            if (eta.isNotEmpty()) detailView.text = detailView.text.toString() + "\n" + t("Baaki: ", "बाकी: ", "Left: ") + eta
            val pct = if (total > 0) (done * 100 / total).toInt() else 0
            if (emaSpeed > 0) showQuality(emaSpeed / running.size)
            notifyMaybe("Bhej raha hoon: ${running.size} phone, $pct%" + (if (eta.isNotEmpty()) ", $eta baaki" else ""), pct)
        } else {
            notifyMaybe("QR tayyar hai, lene wale ka intezaar", -1)
        }
    }

    /** Strong / Medium / Weak. Signal strength when on a hotspot or router; otherwise judged from speed. */
    private fun showQuality(speed: Double) {
        var rssi = 0
        if (lanJoin || hostLan) {
            try {
                val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                rssi = wifi.connectionInfo?.rssi ?: 0
            } catch (_: Throwable) {
            }
        }
        val level: Int
        val how: String
        if (rssi in -100..-1) {
            level = if (rssi >= -60) 2 else if (rssi >= -70) 1 else 0
            how = "$rssi dBm"
        } else {
            val fast = linkFreq >= 4900 || (linkFreq == 0 && !hostLan)
            level = if (speed >= (if (fast) 40.0 else 5.0)) 2 else if (speed >= (if (fast) 10.0 else 2.0)) 1 else 0
            how = t("speed se andaza", "स्पीड से अंदाज़ा", "estimated from speed")
        }
        val label = arrayOf(t("Kamzor", "कमज़ोर", "Weak"), t("Theek", "ठीक", "Medium"), t("Strong", "मज़बूत", "Strong"))[level]
        val color = arrayOf("#FF7A7A", "#FFCA69", "#00E68A")[level]
        qualityView.text = "Link: $label ($how)"
        qualityView.setTextColor(Color.parseColor(color))
    }

    private fun notifyMaybe(text: String, pct: Int) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastNotifyAt < 1000) return
        lastNotifyAt = now
        TransferService.update(applicationContext, text, pct)
    }

    private fun etaText(secs: Double): String {
        val s = secs.toLong()
        return when {
            s < 1 -> ""
            s < 60 -> "$s sec"
            s < 3600 -> "${s / 60} min ${s % 60} sec"
            else -> "${s / 3600} ghante ${(s % 3600) / 60} min"
        }
    }

    // ---------------------------------------------- nearby: receiver joins

    @SuppressLint("MissingPermission")
    private fun startJoining(qr: String) {
        val text = qr.trim()
        if (text.startsWith("DSWIFT1")) {
            say(appFault("bhejne wale phone pe purana DropSwift hai. Dono phone pe naya version install karo."))
            return
        }
        if (text.startsWith("DSLAN1")) {
            joinLan(text)
            return
        }
        if (text.startsWith("DSHOT1")) {
            joinHotspot(text)
            return
        }
        val wifi = parseWifiQr(text)
        if (wifi == null || !wifi.first.startsWith("DIRECT-DS-")) {
            say("Yeh DropSwift ka QR nahi hai. Bhejne wale phone pe Send files → file chuno → 'Paas mein'. Jo QR aata hai woh scan karo.")
            return
        }
        joinNearby(wifi.first, wifi.second)
    }

    /** Joins a sender's Wi-Fi Direct link (from a QR or from the recent list). */
    @SuppressLint("MissingPermission")
    private fun joinNearby(ssid: String, pass: String) {
        val m = p2p
        val c = channel
        if (m == null || c == null) return
        val gen = beginSession()
        joinSsid = ssid
        joinPass = pass
        showTip(phoneCheck(true))
        say("Bhejne wale phone se jud raha hoon...")

        leaveGroup {
            if (gen != generation) return@leaveGroup
            val cfg = try {
                WifiP2pConfig.Builder().setNetworkName(ssid).setPassphrase(pass).build()
            } catch (e: Exception) {
                stopEverything("QR theek se nahi padha gaya. Dobara scan karo.")
                return@leaveGroup
            }
            m.connect(c, cfg, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    if (gen != generation) return
                    log("join request accepted, waiting for link")
                    waitForOwner(gen, SystemClock.elapsedRealtime() + 40_000) { owner ->
                        if (gen != generation) return@waitForOwner
                        if (owner == null) {
                            stopEverything(netFault("bhejne wale phone se jud nahi paya. Dono phone paas rakho, uska QR khula rakho, aur dobara scan karo."))
                        } else {
                            showLinkBand(gen, 0)
                            runJoin(gen, owner, ssid, pass)
                        }
                    }
                }

                override fun onFailure(reason: Int) {
                    if (gen != generation) return
                    stopEverything(phoneFault("phone judne nahi de raha (code $reason). Wi-Fi ek baar band karke on karo, phir dobara try karo."))
                }
            })
        }
    }

    /** Receiver side for hotspot / same Wi-Fi. */
    private fun joinLan(text: String) {
        val parts = text.split("\n")
        if (parts.size < 4) {
            say("QR theek se nahi padha gaya. Dobara scan karo.")
            return
        }
        val ips = parts[1].split(",").map { it.trim() }.filter { it.isNotEmpty() }
        val port = parts[2].trim().toIntOrNull() ?: Transfer.PORT
        val secret = parts[3].trim()
        val gen = beginSession()
        lanJoin = true
        historyWho = "Hotspot / same Wi-Fi"
        showTip(phoneCheck(true))
        linkView.text = "Hotspot / same Wi-Fi mode"
        say("Bhejne wale phone ko network pe dhoond raha hoon...")
        receiveLoop(gen, port, secret, null, "lan sender not found") { probeLan(gen, ips, port) }
    }

    /** Finds the sender on the hotspot / Wi-Fi. Runs on a worker thread. */
    private fun probeLan(gen: Int, ips: List<String>, port: Int): InetAddress? {
        val deadline = SystemClock.elapsedRealtime() + 15_000
        while (SystemClock.elapsedRealtime() < deadline && gen == generation) {
            for (ip in ips) {
                val probe = Socket()
                try {
                    probe.connect(InetSocketAddress(ip, port), 1200)
                    try {
                        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                        val info = wifi.connectionInfo
                        val line = "Network: ${info.frequency} MHz, link ${info.linkSpeed} Mbps"
                        log(line)
                        ui.post { if (gen == generation) linkView.text = line }
                    } catch (_: Throwable) {
                    }
                    return InetAddress.getByName(ip)
                } catch (_: Exception) {
                } finally {
                    try {
                        probe.close()
                    } catch (_: Exception) {
                    }
                }
            }
            Thread.sleep(500)
        }
        return null
    }

    /** Joins the sender's Wi-Fi Direct link again if it dropped. Runs on a worker thread. */
    @SuppressLint("MissingPermission")
    private fun p2pOwnerBlocking(gen: Int, ssid: String, pass: String): InetAddress? {
        val latch = CountDownLatch(1)
        var result: InetAddress? = null
        ui.post {
            val m = p2p
            val c = channel
            if (m == null || c == null || gen != generation) {
                latch.countDown()
                return@post
            }
            m.requestConnectionInfo(c) { info ->
                val owner = info?.groupOwnerAddress
                if (info != null && info.groupFormed && owner != null) {
                    result = owner
                    latch.countDown()
                } else {
                    try {
                        val cfg = WifiP2pConfig.Builder().setNetworkName(ssid).setPassphrase(pass).build()
                        m.connect(c, cfg, object : WifiP2pManager.ActionListener {
                            override fun onSuccess() {
                                waitForOwner(gen, SystemClock.elapsedRealtime() + 30_000) { o ->
                                    result = o
                                    latch.countDown()
                                }
                            }

                            override fun onFailure(reason: Int) {
                                log("rejoin link failed, code $reason")
                                latch.countDown()
                            }
                        })
                    } catch (_: Throwable) {
                        latch.countDown()
                    }
                }
            }
        }
        latch.await(40, TimeUnit.SECONDS)
        return result
    }

    private fun trackAttempt(c: Closeable) {
        synchronized(attemptThings) { attemptThings.add(c) }
    }

    /** Closes only the current try's connections (used by Pause and after a failed try). */
    private fun closeAttempt() {
        val copy: List<Closeable>
        synchronized(attemptThings) {
            copy = ArrayList(attemptThings)
            attemptThings.clear()
        }
        thread(name = "ds-close-try") {
            for (c in copy) {
                try {
                    c.close()
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun retryable(e: Throwable): Boolean {
        val m = (e.message ?: "").lowercase(Locale.US)
        if (e is SecurityException) return false
        return !(m.contains("cancel") || m.contains("different dropswift version") || m.contains("old or foreign") ||
            m.contains("enospc") || m.contains("no space") || m.contains("cannot create") || m.contains("permission"))
    }

    private fun togglePause() {
        if (!active || hosting) return
        if (!paused) {
            paused = true
            btnPause.text = t("▶  Resume", "▶  फिर शुरू", "▶  Resume")
            say("Pause kar diya. Jo aa chuka hai woh safe hai. Resume dabao toh wahin se shuru hoga.")
            closeAttempt()
        } else {
            paused = false
            btnPause.text = t("Ⅱ  Pause", "Ⅱ  रोको", "Ⅱ  Pause")
            say("Resume kar raha hoon...")
        }
    }

    /** Asks what to do with files already on the phone. Called on a worker thread; waits up to 25 s, then skips. */
    private fun askDuplicates(names: List<String>): Int {
        val latch = CountDownLatch(1)
        var answer = Transfer.DUP_SKIP
        ui.post {
            val shown = names.take(5).joinToString("\n") + (if (names.size > 5) "\n...aur ${names.size - 5}" else "")
            say(t("${names.size} file pehle se phone mein hain. Skip karun ya replace?", "${names.size} फ़ाइल पहले से फ़ोन में हैं। छोड़ूँ या बदलूँ?", "${names.size} files are already on this phone. Skip or replace?"))
            try {
                Kit.ask(
                    this, t("${names.size} file pehle se hain", "${names.size} फ़ाइल पहले से हैं", "${names.size} files already here"),
                    t("Same naam aur size:\n$shown\n\n25 second mein na chuna toh skip kar dunga.", "एक जैसा नाम और साइज़:\n$shown\n\n25 सेकंड में न चुना तो छोड़ दूँगा।", "Same name and size:\n$shown\n\nIf you don't choose in 25 seconds I'll skip them."),
                    t("Skip karo", "छोड़ दो", "Skip"), {
                        answer = Transfer.DUP_SKIP
                        latch.countDown()
                    },
                    t("Dono rakho", "दोनों रखो", "Keep both"), {
                        answer = Transfer.DUP_KEEP_BOTH
                        latch.countDown()
                    },
                    t("Replace karo", "बदल दो", "Replace"), {
                        answer = Transfer.DUP_REPLACE
                        latch.countDown()
                    },
                    onCancel = { latch.countDown() }
                )
            } catch (_: Throwable) {
                latch.countDown()
            }
        }
        latch.await(25, TimeUnit.SECONDS)
        return answer
    }

    /**
     * Receiver: join, receive, and if the link breaks, join again and continue where it stopped.
     * After a batch it keeps checking for files the sender adds (queue) until the sender stops.
     * A sender that is never found fails straight away.
     */
    private fun receiveLoop(
        gen: Int, port: Int, secret: String, firstOwner: InetAddress?, notFound: String,
        reacquire: () -> InetAddress?
    ) {
        val device = myLabel()
        receiverId = SecureRandom().nextLong()
        historyIn = true
        thread(name = "ds-join") {
            var owner = firstOwner
            var tries = 0
            var started = false
            var waiting = false
            var batches = 0
            var pollFails = 0
            var endedQuietly = false
            var error: Throwable? = null
            while (gen == generation) {
                try {
                    val o = owner ?: reacquire() ?: throw java.io.IOException(notFound)
                    owner = o
                    backOwner = o
                    backSecret = secret
                    val sockets = Transfer.join(o, port, secret, device, receiverId) { c ->
                        track(c)
                        trackAttempt(c)
                    }
                    pollFails = 0
                    if (!started) {
                        started = true
                        ui.post {
                            if (gen == generation) {
                                onTransferStarted("File aa rahi hai...")
                                btnPause.visibility = View.VISIBLE
                            }
                        }
                    } else if (!waiting && tries > 0) {
                        ui.post { if (gen == generation) say("Wapas jud gaya. Jahan ruka tha wahin se le raha hoon...") }
                    }
                    val n = Transfer.receive(
                        this, sockets, progress, resume, secret, { names -> askDuplicates(names) }
                    ) {
                        if (waiting) {
                            waiting = false
                            ui.post {
                                if (gen == generation) {
                                    onTransferStarted("Nayi files aa rahi hain...")
                                    doneBox.visibility = View.GONE
                                    btnPause.visibility = View.VISIBLE
                                }
                            }
                        }
                    }
                    tries = 0
                    if (n > 0 || batches == 0) {
                        batches++
                        ui.post { if (gen == generation) onBatchDone("Download/DropSwift mein save ho gayi", true) }
                    }
                    waiting = true
                    Thread.sleep(4000)
                } catch (e: Throwable) {
                    closeAttempt()
                    if (gen != generation) return@thread
                    if (paused) {
                        while (paused && gen == generation) Thread.sleep(300)
                        if (gen != generation) return@thread
                        tries = 0
                        continue
                    }
                    if (waiting) {
                        // Just checking for new files and the sender is gone: it has stopped sharing.
                        pollFails++
                        if (pollFails >= 4) {
                            endedQuietly = true
                            break
                        }
                        Thread.sleep(3000)
                        owner = null
                        continue
                    }
                    if (!started || !retryable(e) || tries >= MAX_RETRY) {
                        error = e
                        break
                    }
                    tries++
                    log("try $tries failed: ${e.javaClass.simpleName}: ${e.message}")
                    val msg = if (e is Transfer.Corrupt)
                        "Kuch file raste mein kharab hui. Sirf woh file dobara mangwa raha hoon... ($tries/$MAX_RETRY)"
                    else
                        "Link toot gaya. 3 second mein dobara jod raha hoon, jo aa chuka hai woh dobara nahi aayega... ($tries/$MAX_RETRY)"
                    ui.post { if (gen == generation) say(msg) }
                    Thread.sleep(3000)
                    owner = null
                }
            }
            if (endedQuietly) {
                ui.post { if (gen == generation) stopEverything("Bhejne wale ne share band kar diya. Jo files aayi thi woh sab save hain.") }
            } else {
                ui.post { if (gen == generation) onTransferEnded(error, "Download/DropSwift mein save ho gayi") }
            }
        }
    }

    private fun waitForOwner(gen: Int, deadline: Long, cb: (InetAddress?) -> Unit) {
        val m = p2p
        val c = channel
        if (m == null || c == null || gen != generation) {
            cb(null)
            return
        }
        m.requestConnectionInfo(c) { info ->
            val owner = info?.groupOwnerAddress
            if (info != null && info.groupFormed && owner != null) {
                cb(owner)
            } else if (SystemClock.elapsedRealtime() > deadline) {
                cb(null)
            } else {
                ui.postDelayed({ waitForOwner(gen, deadline, cb) }, 200)
            }
        }
    }

    private fun runJoin(gen: Int, owner: InetAddress, ssid: String, pass: String) {
        say("Jud gaya. File ka intezaar...")
        historyWho = "Paas wala phone"
        receiveLoop(gen, Transfer.PORT, pass, owner, "sender not reachable") { p2pOwnerBlocking(gen, ssid, pass) }
    }

    // --------------------------------------------------------- internet mode

    private fun startInternetReceive() {
        if (active) return
        val gen = beginSession()
        historyWho = "Internet"
        historyIn = true
        showTip(phoneCheck(true))
        val code = randomText(8)
        shareCode = code
        speedView.text = code.substring(0, 4) + " " + code.substring(4)
        linkView.text = t("Internet mode. Code pe dabao toh share ho jayega.", "इंटरनेट मोड। कोड पर दबाओ तो शेयर हो जाएगा।", "Internet mode. Tap the code to share it.")
        say("Yeh code bhejne wale ko batao. Woh Send files → file chun ke 'Bahut door - internet code se' chunega aur yeh code daalega. Is screen ko khula rakho.")
        val link = InternetLink(applicationContext) { line -> log(line) }
        track(link)
        thread(name = "ds-net-receive") {
            var error: Throwable? = null
            try {
                link.receive(code, progress) {
                    ui.post { if (gen == generation) onTransferStarted("Internet se file aa rahi hai...") }
                }
            } catch (e: Throwable) {
                error = e
            }
            ui.post { if (gen == generation) onTransferEnded(error, "Download/DropSwift mein save ho gayi") }
        }
    }

    private fun startInternetSend(code: String) {
        val uris = pickedUris
        if (uris.isEmpty()) return
        val gen = beginSession()
        historyWho = "Internet"
        historyIn = false
        showTip(phoneCheck(false))
        linkView.text = "Internet mode"
        say("Internet se doosre phone ko dhoond raha hoon... Dono phone pe internet on rakho.")
        val link = InternetLink(applicationContext) { line -> log(line) }
        track(link)
        thread(name = "ds-net-send") {
            var error: Throwable? = null
            try {
                val items = chosenItems(uris)
                progress.total = items.sumOf { it.size }
                link.send(code, items, progress) {
                    ui.post { if (gen == generation) onTransferStarted("Internet se file ja rahi hai...") }
                }
            } catch (e: Throwable) {
                error = e
            }
            ui.post { if (gen == generation) onTransferEnded(error, "Pahunch gayi") }
        }
    }

    private fun shareTheCode() {
        val code = shareCode ?: return
        if (transferring) return
        try {
            val i = Intent(Intent.ACTION_SEND)
            i.type = "text/plain"
            i.putExtra(Intent.EXTRA_TEXT, "DropSwift code: $code")
            startActivity(Intent.createChooser(i, "Code share karo"))
        } catch (_: Exception) {
        }
    }

    // ------------------------------------------------------- shared plumbing

    private fun beginSession(): Int {
        generation++
        active = true
        transferring = false
        hosting = false
        hostLan = false
        hostReceiveOnly = false
        webSaved.clear()
        peers.clear()
        web = null
        progress = Progress()
        shareCode = null
        speedView.text = ""
        detailView.text = ""
        linkView.text = ""
        altView.visibility = View.GONE
        receivedBox.removeAllViews()
        searchBox.removeAllViews()
        selected.clear()
        refreshSendSelected()
        showTip(null)
        bar.visibility = View.GONE
        qrView.visibility = View.GONE
        doneBox.visibility = View.GONE
        doneBox.removeAllViews()
        successBox.visibility = View.GONE
        fileCard.visibility = View.GONE
        etaView.text = ""
        paused = false
        btnPause.text = t("Ⅱ  Pause", "Ⅱ  रोको", "Ⅱ  Pause")
        btnPause.visibility = View.GONE
        emaSpeed = 0.0
        heatTicks = 0
        heatTold = false
        historyWho = ""
        autoMode = false
        autoSwitched = false
        peerBreaks.set(0)
        serversUp = false
        linkFreq = 0
        joinSsid = ""
        joinPass = ""
        lanJoin = false
        addingMore = false
        qualityView.text = ""
        btnAddMore.visibility = View.GONE
        resume.received.clear()
        resume.senderName = ""
        setBusy(true)
        TransferService.silent = flag("silent")
        TransferService.start(applicationContext, "DropSwift tayyar ho raha hai")
        return generation
    }

    private fun track(c: Closeable) {
        synchronized(openThings) { openThings.add(c) }
    }

    private fun closeAll() {
        val copy: List<Closeable>
        synchronized(openThings) {
            copy = ArrayList(openThings)
            openThings.clear()
        }
        // Closing a socket can touch the network, so keep it off the screen thread.
        thread(name = "ds-close") {
            for (c in copy) {
                try {
                    c.close()
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun leaveGroup(then: () -> Unit) {
        val m = p2p
        val c = channel
        if (m == null || c == null) {
            then()
            return
        }
        try {
            m.removeGroup(c, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    ui.postDelayed({ then() }, 300)
                }

                override fun onFailure(reason: Int) {
                    then()
                }
            })
        } catch (_: Throwable) {
            then()
        }
    }

    /** Shows whether the direct link came up on 5 GHz (fast) or 2.4 GHz (slow). */
    @SuppressLint("MissingPermission")
    private fun showLinkBand(gen: Int, tries: Int) {
        val m = p2p
        val c = channel
        if (m == null || c == null || gen != generation) return
        m.requestGroupInfo(c) { group ->
            if (gen != generation) return@requestGroupInfo
            val f = group?.frequency ?: 0
            if (f > 0) {
                linkFreq = f
                val band = when {
                    f >= 5925 -> "6 GHz"
                    f >= 4900 -> "5 GHz"
                    else -> "2.4 GHz (slow band)"
                }
                var line = "Link: $band, $f MHz" + (if (group?.isGroupOwner == true) " (this phone made the link)" else "")
                try {
                    val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                    val info = wifi.connectionInfo
                    log("router check: networkId ${info?.networkId}, freq ${info?.frequency}, speed ${info?.linkSpeed} Mbps")
                    if (info != null && info.frequency > 0 && info.frequency != f) {
                        line += "\nRouter: ${info.frequency} MHz"
                        showTip("Swifty ki salah: phone router se bhi juda hai aur woh alag channel pe hai, isse speed aadhi ho sakti hai. Router se disconnect karke bhejo.")
                    }
                } catch (_: Exception) {
                }
                linkView.text = line
                log(line.replace("\n", " | "))
            } else if (tries < 20) {
                ui.postDelayed({ showLinkBand(gen, tries + 1) }, 700)
            }
        }
    }

    /** Frequency of the router this phone is connected to, or 0 if none. */
    private fun routerFrequency(): Int {
        return try {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val f = wifi.connectionInfo?.frequency ?: 0
            if (f > 0) f else 0
        } catch (_: Throwable) {
            0
        }
    }

    private fun holdWifi() {
        if (wakeLock == null) {
            try {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dropswift:transfer")
                wl.setReferenceCounted(false)
                wl.acquire(6 * 60 * 60 * 1000L)
                wakeLock = wl
            } catch (_: Exception) {
            }
        }
        if (wifiLock != null) return
        try {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val lock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "dropswift")
            lock.setReferenceCounted(false)
            lock.acquire()
            wifiLock = lock
        } catch (_: Exception) {
        }
    }

    private fun onTransferStarted(word: String) {
        transferring = true
        holdWifi()
        qrView.visibility = View.GONE
        altView.visibility = View.GONE
        successBox.visibility = View.GONE
        bar.visibility = View.VISIBLE
        bar.progress = 0
        bar.caption = if (historyIn) t("RECEIVING...", "आ रही है...", "RECEIVING...") else t("TRANSFERRING...", "जा रही है...", "TRANSFERRING...")
        fileCard.visibility = View.VISIBLE
        say(word)
        startedAt = SystemClock.elapsedRealtime()
        lastTickAt = startedAt
        lastTickBytes = 0
        peakSpeed = 0.0
        slowTicks = 0
        slowTold = false
        val gen = generation
        ui.postDelayed(object : Runnable {
            override fun run() {
                if (gen != generation || !transferring) return
                tick()
                ui.postDelayed(this, 300)
            }
        }, 300)
    }

    private fun tick() {
        val total = progress.total
        if (progress.phase == "verify") {
            val v = progress.verifyDone.get()
            speedView.text = t("Jaanch...", "जाँच...", "Checking...")
            if (total > 0) bar.progress = ((v * 1000) / total).toInt().coerceIn(0, 1000)
            detailView.text = t("File 100% sahi hai ya nahi, SHA-256 se jaanch rahe hain", "फ़ाइल 100% सही है या नहीं, SHA-256 से जाँच रहे हैं", "Checking every file is 100% intact with SHA-256") + "\n${size(v)} / ${size(total)}"
            notifyMaybe("Jaanch rahe hain (SHA-256)...", if (total > 0) (v * 100 / total).toInt() else -1)
            return
        }
        val now = SystemClock.elapsedRealtime()
        val done = progress.done.get()
        val dt = (now - lastTickAt) / 1000.0
        if (dt > 0) {
            val mbps = maxOf(0.0, (done - lastTickBytes) / 1048576.0 / dt)
            speedView.text = if (paused) t("Ruka hua", "रुका हुआ", "Paused") else String.format(Locale.US, "%.1f MB/s", mbps)
            if (!paused) {
                emaSpeed = if (emaSpeed <= 0) mbps else emaSpeed * 0.8 + mbps * 0.2
                watchSpeed(mbps)
                showQuality(emaSpeed)
            }
        }
        lastTickAt = now
        lastTickBytes = done
        if (total > 0) bar.progress = ((done * 1000) / total).toInt().coerceIn(0, 1000)
        val pct = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
        val left = total - done
        val eta = if (!paused && emaSpeed > 0.3 && left > 0) etaText(left / 1048576.0 / emaSpeed) else ""
        fileName.text = progress.file.ifEmpty { "..." }
        fileBar.progress = if (total > 0) ((done * 1000) / total).toInt().coerceIn(0, 1000) else 0
        filePct.text = "$pct%"
        etaView.text = if (paused) t("⏸ Rok diya. Resume dabao", "⏸ रोक दिया। Resume दबाओ", "⏸ Paused. Tap Resume") else if (eta.isNotEmpty()) "⏱ " + t("$eta baaki", "$eta बाकी", "$eta left") else ""
        var line = "${size(done)} / ${size(total)}  ·  ${progress.streams} streams" +
            (if (linkFreq >= 4900) " · 5 GHz" else if (linkFreq > 0) " · 2.4 GHz" else "")
        if (progress.resumedBytes > 0) line += "\n(${size(progress.resumedBytes)} pehle se tha, dobara nahi aaya)"
        detailView.text = line
        notifyMaybe(
            (if (paused) "Ruka hua: " else if (historyIn) "Aa rahi hai: " else "Ja rahi hai: ") + "$pct%" +
                (if (eta.isNotEmpty()) ", $eta baaki" else ""),
            pct
        )
        heatTicks++
        if (heatTicks % 100 == 0 && !heatTold) {
            batteryTip()?.let {
                heatTold = true
                showTip("Swifty: $it")
            }
        }
    }

    private fun onTransferEnded(error: Throwable?, okWord: String) {
        if (error == null) {
            onBatchDone(okWord, false)
        } else {
            transferring = false
            log("failed: ${error.javaClass.simpleName}: ${error.message}")
            speedView.text = ""
            qualityView.text = ""
            val why = diagnose(error)
            say(why)
            if (!why.startsWith("Theek hai, rok diya")) {
                History.add(
                    applicationContext,
                    History.Entry(
                        System.currentTimeMillis(), historyIn, historyWho.ifEmpty { "Phone" },
                        progress.files.get(), progress.done.get(), 0.0, false, why.take(120), ""
                    )
                )
            }
        }
        // Give the last bytes a moment to leave before the link is dropped.
        val gen = generation
        ui.postDelayed({ if (gen == generation) finishSession() }, 1500)
    }

    /** One batch arrived (or was sent) completely. [keepOpen]: the receiver stays to get files added later. */
    private fun onBatchDone(okWord: String, keepOpen: Boolean) {
        val wasTransferring = transferring
        transferring = false
        val secs = if (wasTransferring) (SystemClock.elapsedRealtime() - startedAt) / 1000.0 else 0.0
        val done = progress.done.get()
        val sentNow = maxOf(0L, done - progress.resumedBytes)
        bar.progress = 1000
        bar.visibility = View.GONE
        fileCard.visibility = View.GONE
        etaView.text = ""
        successBox.visibility = View.VISIBLE
        successTitle.text = t("Transfer Complete", "ट्रांसफ़र पूरा", "Transfer Complete")
        val avg = if (secs > 0) sentNow / 1048576.0 / secs else 0.0
        speedView.text = String.format(Locale.US, "%.1f MB/s", avg)
        qualityView.text = ""
        val checked = progress.verified.get()
        val integrity = if (checked > 0) "✓ 100% Original Verified (SHA-256) – $checked file" else okWord
        val skippedNote = if (progress.resumedBytes > 0) "\n(${size(progress.resumedBytes)} pehle se tha, dobara nahi aaya)" else ""
        val firstName = progress.saved.firstOrNull()?.first ?: progress.file
        detailView.text = String.format(
            Locale.US, "%s\n%s • %d file • %.1f s\n" + t("Speed (jaanch mila ke)", "स्पीड (जाँच मिलाकर)", "Speed (including check)"),
            integrity, firstName, progress.files.get(), secs
        ) + skippedNote
        val from = resume.senderName
        if (from.isNotEmpty() && historyIn) historyWho = from
        say(
            t("Ho gaya! ", "हो गया! ", "Done! ") + (if (checked > 0) "$integrity. " else "") + Lang.tr(okWord) +
                (if (keepOpen) t(" Bhejne wala aur file jodega toh apne-aap aa jayengi. Ho gaya toh 'Band karo' dabao.", " भेजने वाला और फ़ाइल जोड़ेगा तो अपने-आप आ जाएँगी। हो गया तो 'बंद करो' दबाओ।", " If the sender adds more files they'll arrive automatically. Tap Stop when finished.") else "")
        )
        val savedNow = ArrayList(progress.saved)
        showReceived(savedNow)
        showDoneButtons(savedNow)
        btnPause.visibility = View.GONE
        if (keepOpen) btnCancel.text = t("✕  Band karo", "✕  बंद करो", "✕  Stop sharing")
        if (!flag("silent")) {
            try {
                window.decorView.performHapticFeedback(
                    if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS
                )
            } catch (_: Throwable) {
            }
        }
        if (!lanJoin && joinSsid.isNotEmpty()) rememberSender(joinSsid, joinPass, from)
        notifyMaybe(if (keepOpen) "Ho gaya. Aur files ka intezaar..." else "Ho gaya", 100)
        History.add(
            applicationContext,
            History.Entry(
                System.currentTimeMillis(), historyIn, historyWho.ifEmpty { "Phone" },
                maxOf(checked, savedNow.size), done, avg, true,
                if (checked > 0) "100% verified" else "", savedNow.firstOrNull()?.second?.toString() ?: ""
            )
        )
        log(String.format(
            Locale.US, "result: %.1f MB/s avg, %s new (%s on the wire) in %.1f s, %s already there | %d connections | per connection: Wi-Fi %.1f s, storage %.1f s | verified %d",
            avg, size(sentNow), size(progress.wireBytes.get()), secs, size(progress.resumedBytes), progress.streams,
            progress.netNanos.get() / 1e9 / progress.streams, progress.diskNanos.get() / 1e9 / progress.streams, checked
        ))
    }

    /** After a successful receive: Open file / Share / Done. */
    private fun showDoneButtons(saved: List<Pair<String, Uri>>) {
        doneBox.removeAllViews()
        if (saved.isEmpty()) return
        val open = button(t("Kholo  →", "खोलो  →", "Open file  →"), Color.parseColor("#00E68A"), Color.parseColor("#04130C"))
        open.textSize = 17f
        open.typeface = Typeface.DEFAULT_BOLD
        open.setOnClickListener { openFile(saved[0].second) }
        doneBox.addView(open, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56)))
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val share = button(t("Share", "शेयर", "Share"), Color.parseColor("#263650"), Color.WHITE)
        share.setOnClickListener { shareFiles(saved.map { it.second }) }
        val sp = LinearLayout.LayoutParams(0, dp(52), 1f)
        sp.rightMargin = dp(6)
        row.addView(share, sp)
        val done = button(t("Ho gaya", "हो गया", "Done"), Color.parseColor("#1B2740"), Color.parseColor("#C8D7E9"))
        done.setOnClickListener {
            doneBox.visibility = View.GONE
            successBox.visibility = View.GONE
            receivedBox.removeAllViews()
            speedView.text = ""
            detailView.text = ""
            linkView.text = ""
            qualityView.text = ""
            bar.visibility = View.GONE
            homeBox.visibility = if (active) View.GONE else View.VISIBLE
            refreshRecent()
            say("Namaste! File bhejni hai ya leni hai?")
        }
        val dp2 = LinearLayout.LayoutParams(0, dp(52), 1f)
        dp2.leftMargin = dp(6)
        row.addView(done, dp2)
        val rp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        rp.topMargin = dp(10)
        doneBox.addView(row, rp)
        val vcf = saved.firstOrNull { it.first.endsWith(".vcf", true) }
        if (vcf != null) {
            val imp = button(t("👥  Contacts import karo", "👥  कॉन्टैक्ट्स इंपोर्ट करो", "👥  Import contacts"), Color.parseColor("#263650"), Color.WHITE)
            imp.setOnClickListener {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(vcf.second, "text/x-vcard").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                } catch (_: Exception) {
                    say(Lang.tr("is file ko kholne wala koi app phone mein nahi hai."))
                }
            }
            val ip = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52))
            ip.topMargin = dp(10)
            doneBox.addView(imp, ip)
        }
        if (historyIn && active && backOwner != null) {
            val back = button(t("↩  Wapas bhejo", "↩  वापस भेजो", "↩  Send back"), Color.parseColor("#1B2740"), Kit.CYAN)
            back.setOnClickListener {
                try {
                    startActivityForResult(Intent(this, PickerActivity::class.java), REQ_BACKPICK)
                } catch (_: Exception) {
                }
            }
            val bp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52))
            bp.topMargin = dp(10)
            doneBox.addView(back, bp)
        }
        doneBox.visibility = View.VISIBLE
    }

    private fun shareFiles(uris: List<Uri>) {
        try {
            val i = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            }
            i.type = "*/*"
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(i, "Share karo"))
        } catch (_: Exception) {
            say(phoneFault("share karne wala koi app nahi mila."))
        }
    }

    private fun showHistory() {
        val list = History.list(applicationContext)
        if (list.isEmpty()) {
            say("Abhi tak koi transfer nahi hua. Pehla transfer karo, yahan dikhega.")
            return
        }
        val fmt = SimpleDateFormat("d MMM, h:mm a", Locale.US)
        val opts = list.map { e ->
            val dir = if (e.incoming) t("Aayi", "आई", "Received") else t("Bheji", "भेजी", "Sent")
            val speed = if (e.ok && e.mbps > 0) String.format(Locale.US, " · %.1f MB/s", e.mbps) else ""
            Kit.Opt(
                if (e.incoming) R.drawable.ic_receive else R.drawable.ic_send,
                "$dir · ${e.who}",
                "${e.files} file · ${size(e.bytes)}$speed · ${fmt.format(Date(e.time))}" + (if (!e.ok && e.note.isNotEmpty()) "\n${e.note}" else ""),
                if (e.ok) Kit.MINT else Kit.RED,
                if (e.ok) "✓" else "✗"
            ) {
                if (e.uri.isNotEmpty()) openFile(Uri.parse(e.uri))
            }
        } + Kit.Opt(R.drawable.ic_delete, t("History saaf karo", "हिस्ट्री साफ़ करो", "Clear history"), null, Kit.RED) {
            History.clear(applicationContext)
            refreshRecent()
            say("History saaf kar di.")
        }
        Kit.sheet(this, t("Pichhle transfer", "पिछले ट्रांसफ़र", "Past transfers"), t("Dabao toh file khulegi", "दबाओ तो फ़ाइल खुलेगी", "Tap to open the file"), opts)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (active) {
            // Going back would stop the transfer; keep it running in the background instead.
            moveTaskToBack(true)
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    private fun finishSession() {
        generation++
        active = false
        transferring = false
        hosting = false
        shareCode = null
        web = null
        try {
            wifiLock?.release()
        } catch (_: Exception) {
        }
        wifiLock = null
        try {
            wakeLock?.release()
        } catch (_: Exception) {
        }
        wakeLock = null
        paused = false
        btnPause.visibility = View.GONE
        btnAddMore.visibility = View.GONE
        serversUp = false
        qualityView.text = ""
        TransferService.stop(applicationContext)
        // No half files left behind: anything not finished and checked is deleted.
        val leftover = resume.state
        resume.state = null
        if (leftover != null) {
            val ctx = applicationContext
            thread(name = "ds-cleanup") { leftover.discardUnfinished(ctx) }
        }
        closeAll()
        endHotspot()
        Radar.stopSender(this)
        Radar.stopScan(this)
        Radar.cancelAsk()
        shareAppMode = false
        backOwner = null
        backSecret = ""
        leaveGroup { }
        qrView.visibility = View.GONE
        altView.visibility = View.GONE
        setBusy(false)
    }

    private fun stopEverything(message: String) {
        finishSession()
        bar.visibility = View.GONE
        speedView.text = ""
        linkView.text = ""
        say(message)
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
        return String.format(Locale.US, "%.2f %s", v, units[i])
    }

    override fun onDestroy() {
        generation++
        TransferService.stop(applicationContext)
        resume.state?.let { st ->
            resume.state = null
            val ctx = applicationContext
            thread(name = "ds-cleanup") { st.discardUnfinished(ctx) }
        }
        try {
            wakeLock?.release()
        } catch (_: Exception) {
        }
        closeAll()
        leaveGroup { }
        super.onDestroy()
    }

    companion object {
        private const val REQ_PERMISSION = 11
        private const val REQ_PICK = 12
        private const val REQ_INPICK = 16
        private const val REQ_BACKPICK = 17
        private const val REQ_NOTIFY = 13
        private const val REQ_FOLDER = 14
        private const val REQ_SAVE_TREE = 15
        private const val MAX_RETRY = 5
    }
}
