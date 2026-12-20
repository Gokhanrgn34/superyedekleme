package com.gokhan.superyedekleme

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Ekran görüntülerindeki koyu gri + yeşil temanın kodla çizilmiş hali. */
object Ui {
    val BG: Int = Color.parseColor("#303030")
    val CARD: Int = Color.parseColor("#4F4F4F")
    val BTN: Int = Color.parseColor("#5A5A5C")
    val BAR: Int = Color.parseColor("#69AD5F")
    val BAR_DARK: Int = Color.parseColor("#4F8D47")
    val BLUE: Int = Color.parseColor("#3C8DC9")
    val ORANGE: Int = Color.parseColor("#E8903A")
    val LINE: Int = Color.parseColor("#666666")
    val GRAY: Int = Color.parseColor("#888888")

    const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density + 0.5f).toInt()

    fun lp(c: Context, w: Int, h: Int, l: Int = 0, t: Int = 0, r: Int = 0, b: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(w, h).apply { setMargins(dp(c, l), dp(c, t), dp(c, r), dp(c, b)) }

    fun rounded(color: Int, radiusPx: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radiusPx
        }

    fun ripple(base: Drawable): RippleDrawable =
        RippleDrawable(ColorStateList.valueOf(Color.parseColor("#44FFFFFF")), base, null)

    fun text(c: Context, s: String, sp: Float = 16f, color: Int = Color.WHITE): TextView =
        TextView(c).apply {
            text = s
            textSize = sp
            setTextColor(color)
        }

    fun button(c: Context, label: String, onClick: () -> Unit): Button =
        Button(c).apply {
            text = label.uppercase(Store.TR)
            isAllCaps = false
            textSize = 16f
            setTextColor(Color.WHITE)
            background = ripple(rounded(BTN, dp(c, 3).toFloat()))
            stateListAnimator = null
            minHeight = dp(c, 54)
            minimumHeight = dp(c, 54)
            setOnClickListener { onClick() }
        }

    fun card(c: Context): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(CARD, dp(c, 24).toFloat())
            setPadding(dp(c, 16), dp(c, 16), dp(c, 16), dp(c, 16))
        }

    /** Araç çubuğu + kaydırılabilir içerik alanı kurar, içerik kutusunu döndürür. */
    fun screen(act: Activity, title: String, back: Boolean, actionIcon: Int = 0, onAction: (() -> Unit)? = null): LinearLayout {
        act.window.statusBarColor = BAR_DARK
        act.window.navigationBarColor = BG

        val root = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
        }
        val bar = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(BAR)
            setPadding(dp(act, 16), 0, dp(act, 16), 0)
        }
        if (back) {
            val iv = ImageView(act).apply {
                setImageResource(R.drawable.ic_back)
                setOnClickListener { act.finish() }
            }
            bar.addView(iv, lp(act, dp(act, 28), dp(act, 28), r = 24))
        }
        bar.addView(text(act, title, 22f), LinearLayout.LayoutParams(0, WRAP, 1f))
        if (actionIcon != 0 && onAction != null) {
            val ai = ImageView(act).apply {
                setImageResource(actionIcon)
                setPadding(dp(act, 8), dp(act, 8), dp(act, 8), dp(act, 8))
                background = ripple(rounded(0x00000000, 0f))
                setOnClickListener { onAction() }
            }
            bar.addView(ai, LinearLayout.LayoutParams(dp(act, 44), dp(act, 44)))
        }
        root.addView(bar, LinearLayout.LayoutParams(MATCH, dp(act, 56)))

        val content = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(act, 12), dp(act, 12), dp(act, 12), dp(act, 24))
        }
        val sv = ScrollView(act).apply { addView(content) }
        root.addView(sv, LinearLayout.LayoutParams(MATCH, MATCH))
        act.setContentView(root)
        return content
    }
}
