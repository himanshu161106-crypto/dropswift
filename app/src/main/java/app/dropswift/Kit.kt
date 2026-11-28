package app.dropswift

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/** DropSwift's look: bottom sheets, rows and switches shared by every screen. */
object Kit {
    val BG = Color.parseColor("#0B0F19")
    val SHEET = Color.parseColor("#111827")
    val CARD = Color.parseColor("#151C2E")
    val LINE = Color.parseColor("#263650")
    val MINT = Color.parseColor("#00E68A")
    val CYAN = Color.parseColor("#06B6D4")
    val AMBER = Color.parseColor("#FFCA69")
    val RED = Color.parseColor("#FF8A8A")
    val GREY = Color.parseColor("#9AA9BD")
    val DIM = Color.parseColor("#71829B")
    val INK = Color.parseColor("#04130C")

    class Opt(
        val icon: Int,
        val title: String,
        val sub: String? = null,
        val tint: Int = MINT,
        val badge: String? = null,
        val onClick: () -> Unit
    )

    fun dp(a: Activity, v: Int) = (v * a.resources.displayMetrics.density).toInt()

    fun round(a: Activity, color: Int, r: Int, stroke: Int = 0): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = dp(a, r).toFloat()
        if (stroke != 0) g.setStroke(dp(a, 1), stroke)
        return g
    }

    private fun topRound(a: Activity): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(SHEET)
        val r = dp(a, 26).toFloat()
        g.cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        return g
    }

    fun label(a: Activity, s: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val t = TextView(a)
        t.text = s
        t.textSize = size
        t.setTextColor(color)
        if (bold) t.typeface = Typeface.DEFAULT_BOLD
        return t
    }

    /** Icon inside a soft rounded square. */
    fun badgeIcon(a: Activity, res: Int, tint: Int, box: Int = 42): View {
        val iv = ImageView(a)
        iv.setImageResource(res)
        iv.setColorFilter(tint)
        val pad = dp(a, 10)
        iv.setPadding(pad, pad, pad, pad)
        iv.background = round(a, (tint and 0x00FFFFFF) or 0x22000000, 12)
        iv.layoutParams = LinearLayout.LayoutParams(dp(a, box), dp(a, box))
        return iv
    }

    /** A dialog that slides up from the bottom. */
    fun bottom(a: Activity, content: View, cancelable: Boolean = true): Dialog {
        val d = Dialog(a)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val holder = LinearLayout(a)
        holder.orientation = LinearLayout.VERTICAL
        holder.background = topRound(a)
        holder.setPadding(dp(a, 18), dp(a, 10), dp(a, 18), dp(a, 22))
        val handle = View(a)
        handle.background = round(a, LINE, 3)
        val hp = LinearLayout.LayoutParams(dp(a, 44), dp(a, 5))
        hp.gravity = Gravity.CENTER_HORIZONTAL
        hp.bottomMargin = dp(a, 14)
        holder.addView(handle, hp)
        val scroll = ScrollView(a)
        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(content)
        holder.addView(scroll, LinearLayout.LayoutParams(-1, -2))
        d.setContentView(holder)
        d.setCancelable(cancelable)
        d.setCanceledOnTouchOutside(cancelable)
        d.window?.let { w ->
            w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            w.setGravity(Gravity.BOTTOM)
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            w.setWindowAnimations(android.R.style.Animation_InputMethod)
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            w.setDimAmount(0.6f)
        }
        return d
    }

    fun header(a: Activity, box: LinearLayout, title: String, sub: String?) {
        box.addView(label(a, title, 21f, Color.WHITE, true))
        if (!sub.isNullOrEmpty()) {
            val s = label(a, sub, 13.5f, GREY)
            s.setPadding(0, dp(a, 4), 0, 0)
            box.addView(s)
        }
        val gap = View(a)
        box.addView(gap, LinearLayout.LayoutParams(1, dp(a, 14)))
    }

    /** One tappable option row: icon, title, small text, arrow. */
    fun optRow(a: Activity, o: Opt, onTap: () -> Unit): View {
        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.background = round(a, CARD, 16, LINE)
        row.setPadding(dp(a, 14), dp(a, 13), dp(a, 12), dp(a, 13))
        row.addView(badgeIcon(a, o.icon, o.tint))
        val texts = LinearLayout(a)
        texts.orientation = LinearLayout.VERTICAL
        texts.setPadding(dp(a, 14), 0, dp(a, 8), 0)
        val titleRow = LinearLayout(a)
        titleRow.orientation = LinearLayout.HORIZONTAL
        titleRow.gravity = Gravity.CENTER_VERTICAL
        titleRow.addView(label(a, o.title, 16f, Color.WHITE, true))
        if (o.badge != null) {
            val b = label(a, o.badge, 10.5f, INK, true)
            b.background = round(a, o.tint, 8)
            b.setPadding(dp(a, 7), dp(a, 2), dp(a, 7), dp(a, 2))
            val bp = LinearLayout.LayoutParams(-2, -2)
            bp.leftMargin = dp(a, 8)
            titleRow.addView(b, bp)
        }
        texts.addView(titleRow)
        if (!o.sub.isNullOrEmpty()) {
            val s = label(a, o.sub, 12.5f, GREY)
            s.setPadding(0, dp(a, 3), 0, 0)
            texts.addView(s)
        }
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        val chev = ImageView(a)
        chev.setImageResource(R.drawable.ic_chevron)
        chev.setColorFilter(DIM)
        row.addView(chev, LinearLayout.LayoutParams(dp(a, 22), dp(a, 22)))
        row.isClickable = true
        row.setOnClickListener { onTap() }
        return row
    }

    /** Bottom sheet with a title and a list of options. */
    fun sheet(a: Activity, title: String, sub: String?, opts: List<Opt>, cancelable: Boolean = true, onCancel: (() -> Unit)? = null): Dialog {
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        header(a, box, title, sub)
        lateinit var d: Dialog
        for (o in opts) {
            val lp = LinearLayout.LayoutParams(-1, -2)
            lp.bottomMargin = dp(a, 10)
            box.addView(optRow(a, o) {
                d.setOnCancelListener(null)
                d.dismiss()
                o.onClick()
            }, lp)
        }
        d = bottom(a, box, cancelable)
        if (onCancel != null) d.setOnCancelListener { onCancel() }
        d.show()
        return d
    }

    fun button(a: Activity, s: String, fill: Int, fg: Int, stroke: Int = 0): Button {
        val b = Button(a)
        b.text = s
        b.isAllCaps = false
        b.textSize = 15.5f
        b.typeface = Typeface.DEFAULT_BOLD
        b.setTextColor(fg)
        b.background = round(a, fill, 14, stroke)
        b.stateListAnimator = null
        return b
    }

    /** Question with up to three buttons, as a bottom sheet. */
    fun ask(
        a: Activity, title: String, msg: String?,
        yes: String, onYes: () -> Unit,
        no: String? = null, onNo: (() -> Unit)? = null,
        third: String? = null, onThird: (() -> Unit)? = null,
        onCancel: (() -> Unit)? = null,
        danger: Boolean = false
    ): Dialog {
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        header(a, box, title, msg)
        lateinit var d: Dialog
        fun add(b: Button, act: (() -> Unit)?) {
            b.setOnClickListener {
                d.setOnCancelListener(null)
                d.dismiss()
                act?.invoke()
            }
            val lp = LinearLayout.LayoutParams(-1, dp(a, 52))
            lp.topMargin = dp(a, 8)
            box.addView(b, lp)
        }
        add(button(a, yes, if (danger) Color.parseColor("#3A1A22") else MINT, if (danger) RED else INK, if (danger) Color.parseColor("#6B2A36") else 0), onYes)
        if (third != null) add(button(a, third, CARD, Color.WHITE, LINE), onThird)
        if (no != null) add(button(a, no, Color.TRANSPARENT, GREY), onNo)
        d = bottom(a, box)
        if (onCancel != null) d.setOnCancelListener { onCancel() }
        d.show()
        return d
    }

    /** A rounded group of settings rows with thin lines between them. */
    fun group(a: Activity): LinearLayout {
        val g = LinearLayout(a)
        g.orientation = LinearLayout.VERTICAL
        g.background = round(a, CARD, 16, LINE)
        return g
    }

    fun divider(a: Activity, g: LinearLayout) {
        val v = View(a)
        v.setBackgroundColor(LINE)
        val lp = LinearLayout.LayoutParams(-1, 1)
        lp.leftMargin = dp(a, 62)
        g.addView(v, lp)
    }

    /** Settings row; trailing is an arrow, or a switch when [checked] is given. Returns the sub text view. */
    fun settingRow(
        a: Activity, g: LinearLayout, icon: Int, title: String, sub: String,
        checked: Boolean? = null, onChange: ((Boolean) -> Unit)? = null, onTap: (() -> Unit)? = null
    ): TextView {
        if (g.childCount > 0) divider(a, g)
        val row = LinearLayout(a)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(a, 16), dp(a, 14), dp(a, 14), dp(a, 14))
        val iv = ImageView(a)
        iv.setImageResource(icon)
        iv.setColorFilter(GREY)
        row.addView(iv, LinearLayout.LayoutParams(dp(a, 26), dp(a, 26)))
        val texts = LinearLayout(a)
        texts.orientation = LinearLayout.VERTICAL
        texts.setPadding(dp(a, 20), 0, dp(a, 8), 0)
        texts.addView(label(a, title, 16f, Color.WHITE))
        val s = label(a, sub, 12.5f, GREY)
        s.setPadding(0, dp(a, 2), 0, 0)
        texts.addView(s)
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        if (checked != null) {
            val sw = Switch(a)
            sw.isChecked = checked
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            sw.thumbTintList = ColorStateList(states, intArrayOf(Color.WHITE, GREY))
            sw.trackTintList = ColorStateList(states, intArrayOf(MINT, Color.parseColor("#2A3550")))
            sw.setOnCheckedChangeListener { _, v -> onChange?.invoke(v) }
            row.addView(sw)
            row.setOnClickListener { sw.toggle() }
        } else {
            val chev = ImageView(a)
            chev.setImageResource(R.drawable.ic_chevron)
            chev.setColorFilter(DIM)
            row.addView(chev, LinearLayout.LayoutParams(dp(a, 22), dp(a, 22)))
            row.setOnClickListener { onTap?.invoke() }
        }
        g.addView(row, LinearLayout.LayoutParams(-1, -2))
        return s
    }

    fun section(a: Activity, box: LinearLayout, name: String) {
        val t = label(a, name.uppercase(), 13f, GREY)
        t.letterSpacing = 0.06f
        t.setPadding(dp(a, 4), dp(a, 22), 0, dp(a, 10))
        box.addView(t)
    }

    /** Full-screen page with a back arrow, used for Settings. */
    fun page(a: Activity, title: String, body: View): Dialog {
        val d = Dialog(a, android.R.style.Theme_Material_NoActionBar)
        val root = LinearLayout(a)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(BG)
        val bar = LinearLayout(a)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.setPadding(dp(a, 8), dp(a, 10), dp(a, 16), dp(a, 10))
        val back = ImageView(a)
        back.setImageResource(R.drawable.ic_back)
        back.setColorFilter(Color.WHITE)
        back.setPadding(dp(a, 12), dp(a, 12), dp(a, 12), dp(a, 12))
        back.setOnClickListener { d.dismiss() }
        bar.addView(back, LinearLayout.LayoutParams(dp(a, 48), dp(a, 48)))
        bar.addView(label(a, title, 24f, Color.WHITE, true))
        root.addView(bar)
        val line = View(a)
        line.setBackgroundColor(Color.parseColor("#1A2336"))
        root.addView(line, LinearLayout.LayoutParams(-1, 1))
        val scroll = ScrollView(a)
        scroll.addView(body)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        d.setContentView(root)
        d.window?.setWindowAnimations(android.R.style.Animation_Activity)
        d.show()
        return d
    }
}
