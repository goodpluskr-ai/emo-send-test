package com.emobox.sendtest

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * 그림 고르기 화면 (떠 있는 창과 앱 화면이 함께 쓴다)
 *
 *  검색창
 *  최근 사용 한 줄
 *  [즐겨찾기] [이모티콘] [사진갤러리] [명절·국경일] [나만의 사진]   ← 큰 분류
 *  [전체] [인사] [감사] …                                       ← 종류 목록 (사진갤러리는 폴더 목록)
 *  그림 격자
 */
@SuppressLint("ViewConstructor")
class PickerView(
    context: Context,
    private val inPanel: Boolean,
    private val listener: Listener,
) : LinearLayout(context) {

    interface Listener {
        fun onPick(item: Any)
        fun onLongPick(item: Any)
        fun onClose() {}
        fun onNeedMediaPermission()
    }

    private val ink = Color.parseColor("#1C2240")
    private val muted = Color.parseColor("#666D8F")
    private val accent = Color.parseColor("#FF5C7A")
    private val soft = Color.parseColor("#EEF1F9")
    private val star = Color.parseColor("#F0A800")

    private val tabKeys = listOf(EmoStore.FAV, EmoStore.EMOJI, EmoStore.GALLERY, EmoStore.HOLIDAY, EmoStore.MINE)
    private var cat: String = EmoStore.prefs(context).getString("last_cat", EmoStore.EMOJI) ?: EmoStore.EMOJI
    private var sub: String? = null
    private var query = ""
    private var gen = 0

    private val search = EditText(context)
    private val recentLabel = TextView(context)
    private val recentRow = LinearLayout(context)
    private val recentScroll = HorizontalScrollView(context)
    private val tabRow = LinearLayout(context)
    private val tabScroll = HorizontalScrollView(context)
    private val subRow = LinearLayout(context)
    private val subScroll = HorizontalScrollView(context)
    private val info = TextView(context)
    private val actionBtn = Button(context)
    private val grid = GridView(context)
    private val itemAdapter = ItemAdapter()
    private val tabViews = mutableMapOf<String, TextView>()
    private val refreshLater = Runnable { refresh() }

    init {
        orientation = VERTICAL

        // 검색
        val top = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        search.apply {
            hint = "검색: 이름·종류·폴더 (초성 ㄱㅅ도 돼요)"
            textSize = 15f
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = context.round(soft, 14)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setTextColor(ink)
            setHintTextColor(muted)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    query = s?.toString()?.trim() ?: ""
                    removeCallbacks(refreshLater)
                    postDelayed(refreshLater, 250)
                }
            })
            setOnEditorActionListener { v, _, _ ->
                context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(v.windowToken, 0)
                true
            }
        }
        top.addView(search, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        if (inPanel) {
            top.addView(TextView(context).apply {
                text = "✕"
                textSize = 22f
                setTextColor(muted)
                setPadding(dp(14), dp(4), dp(6), dp(4))
                contentDescription = "닫기"
                setOnClickListener { listener.onClose() }
            })
        }
        addView(top, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // 최근 사용
        recentLabel.apply {
            text = "최근 사용"
            textSize = 12.5f
            setTextColor(muted)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(2), dp(10), 0, dp(4))
        }
        addView(recentLabel)
        recentScroll.isHorizontalScrollBarEnabled = false
        recentScroll.addView(recentRow)
        addView(recentScroll, LayoutParams(LayoutParams.MATCH_PARENT, dp(58)))

        // 큰 분류
        tabScroll.isHorizontalScrollBarEnabled = false
        tabScroll.addView(tabRow)
        tabKeys.forEach { key ->
            val t = TextView(context).apply {
                text = if (key == EmoStore.FAV) "★ 즐겨찾기" else EmoStore.catLabel(key)
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(14), dp(9), dp(14), dp(9))
                setOnClickListener { selectCat(key) }
            }
            tabViews[key] = t
            tabRow.addView(t, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
        }
        addView(tabScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })

        // 종류 목록
        subScroll.isHorizontalScrollBarEnabled = false
        subScroll.addView(subRow)
        addView(subScroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        // 안내 + 버튼
        val infoRow = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        info.apply {
            textSize = 12.5f
            setTextColor(muted)
            setPadding(dp(2), dp(8), 0, dp(6))
        }
        infoRow.addView(info, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        actionBtn.apply {
            isAllCaps = false
            textSize = 13f
            visibility = GONE
        }
        infoRow.addView(actionBtn)
        addView(infoRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // 그림 격자
        grid.apply {
            numColumns = GridView.AUTO_FIT
            columnWidth = dp(if (inPanel) 74 else 84)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            verticalSpacing = dp(8)
            horizontalSpacing = dp(8)
            adapter = itemAdapter
            setOnItemClickListener { _, _, pos, _ -> listener.onPick(itemAdapter.items[pos]) }
            setOnItemLongClickListener { _, _, pos, _ -> listener.onLongPick(itemAdapter.items[pos]); true }
        }
        addView(grid, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        refresh()
    }

    // ---------------- 바깥에서 부르는 것 ----------------

    fun reload() = refresh()

    fun showCat(key: String, subName: String? = null) {
        search.setText("")
        query = ""
        cat = key
        sub = subName
        EmoStore.prefs(context).edit().putString("last_cat", key).apply()
        refresh()
    }

    // ---------------- 화면 갱신 ----------------

    private fun selectCat(key: String) {
        if (key == cat) {
            sub = null
        } else {
            cat = key
            sub = null
            EmoStore.prefs(context).edit().putString("last_cat", key).apply()
        }
        refresh()
        grid.setSelection(0)
    }

    private fun refresh() {
        val g = ++gen
        val searching = query.isNotEmpty()
        actionBtn.visibility = GONE
        tabScroll.visibility = if (searching) GONE else VISIBLE
        subScroll.visibility = if (searching) GONE else VISIBLE
        fillRecent(!searching)
        styleTabs()

        if (searching) {
            val own = EmoStore.search(context, query)
            setItems(own)
            if (EmoStore.hasMediaPermission(context)) {
                info.text = "‘$query’ 찾는 중…"
                val q = query
                EmoStore.io.execute {
                    val ph = runCatching { EmoStore.photos(context, null, q, 200) }.getOrDefault(emptyList())
                    post {
                        if (g != gen) return@post
                        setItems(own + ph)
                        info.text = "‘$q’ 검색 결과 ${own.size + ph.size}개 · 내 이모 ${own.size} · 갤러리 사진 ${ph.size}"
                    }
                }
            } else {
                info.text = "‘$query’ 검색 결과 ${own.size}개"
            }
            return
        }

        if (cat == EmoStore.GALLERY) {
            showGallery(g)
            return
        }

        if (cat == EmoStore.FAV) {
            subScroll.visibility = GONE
        } else {
            val subs = EmoStore.subs(context, cat)
            if (sub != null && sub !in subs) sub = null
            fillSubs(subs.map { Pair(it, EmoStore.list(context, cat, it).size) }, EmoStore.list(context, cat, null).size)
        }
        val list = EmoStore.list(context, cat, sub)
        setItems(list)
        info.text = when {
            list.isNotEmpty() -> "${EmoStore.catLabel(cat)}${sub?.let { " › $it" } ?: ""} · ${list.size}개" +
                if (inPanel) " · 누르면 복사" else ""
            cat == EmoStore.FAV -> if (inPanel) "즐겨찾기가 비어 있어요. 그림을 길게 누르면 여기에 모여요."
            else "즐겨찾기가 비어 있어요. 그림을 누르고 ‘즐겨찾기에 추가’를 고르세요."
            sub != null -> "‘$sub’에 아직 그림이 없어요." + if (inPanel) "" else " ＋ 추가로 넣어 보세요."
            else -> "아직 비어 있어요." + if (inPanel) " 앱에서 ＋ 추가로 넣어 보세요." else " ＋ 추가로 넣어 보세요."
        }
    }

    private fun showGallery(g: Int) {
        if (!EmoStore.hasMediaPermission(context)) {
            subScroll.visibility = GONE
            setItems(emptyList())
            info.text = "휴대폰 사진을 보려면 사진 접근을 허용해 주세요."
            actionBtn.text = "허용하기"
            actionBtn.visibility = VISIBLE
            actionBtn.setOnClickListener { listener.onNeedMediaPermission() }
            return
        }
        info.text = "사진 불러오는 중…"
        val want = sub
        EmoStore.io.execute {
            val buckets = runCatching { EmoStore.buckets(context) }.getOrDefault(emptyList())
            val b = want?.takeIf { s -> buckets.any { it.first == s } }
            val ph = runCatching { EmoStore.photos(context, b, null) }.getOrDefault(emptyList())
            post {
                if (g != gen) return@post
                sub = b
                fillSubs(buckets, buckets.sumOf { it.second })
                setItems(ph)
                info.text = when {
                    ph.isEmpty() -> "사진이 없어요."
                    b == null -> "사진갤러리 › 최근 사진 ${ph.size}장 · 위에서 폴더를 고르세요"
                    else -> "사진갤러리 › $b · ${ph.size}장"
                } + if (inPanel && ph.isNotEmpty()) " · 누르면 복사" else ""
            }
        }
    }

    private fun styleTabs() {
        tabViews.forEach { (key, t) ->
            val on = key == cat
            t.background = context.round(if (on) accent else soft, 12)
            t.setTextColor(if (on) Color.WHITE else ink)
        }
    }

    private fun fillSubs(subs: List<Pair<String, Int>>, total: Int) {
        subScroll.visibility = VISIBLE
        subRow.removeAllViews()
        subRow.addView(chip("전체", total, sub == null) { sub = null; refresh() })
        subs.forEach { (name, n) ->
            subRow.addView(chip(name, n, sub == name) { sub = name; refresh() })
        }
    }

    private fun chip(label: String, n: Int, on: Boolean, click: () -> Unit) = TextView(context).apply {
        text = "$label $n"
        textSize = 14f
        setPadding(dp(12), dp(6), dp(12), dp(6))
        background = context.round(if (on) ink else Color.WHITE, 16).apply {
            if (!on) setStroke(dp(1), Color.parseColor("#DFE3F1"))
        }
        setTextColor(if (on) Color.WHITE else ink)
        setOnClickListener { click() }
        layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) }
    }

    private fun fillRecent(show: Boolean) {
        recentRow.removeAllViews()
        val list = if (show) EmoStore.recent(context) else emptyList()
        recentLabel.visibility = if (list.isEmpty()) GONE else VISIBLE
        recentScroll.visibility = if (list.isEmpty()) GONE else VISIBLE
        list.forEach { item ->
            val iv = ImageView(context).apply {
                background = context.round(soft, 12)
                clipToOutline = true
                scaleType = if (item is Photo) ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
                if (item is Emo) setPadding(dp(3), dp(3), dp(3), dp(3))
                contentDescription = (item as? Emo)?.name ?: (item as? Photo)?.name
                setOnClickListener { listener.onPick(item) }
                setOnLongClickListener { listener.onLongPick(item); true }
            }
            EmoStore.loadThumb(context, item, dp(112), iv)
            recentRow.addView(iv, LayoutParams(dp(54), dp(54)).apply { marginEnd = dp(6) })
        }
    }

    private fun setItems(list: List<Any>) {
        itemAdapter.items = list
        itemAdapter.notifyDataSetChanged()
    }

    private fun dp(v: Int) = context.dp(v)

    // ---------------- 격자 ----------------

    private inner class ItemAdapter : BaseAdapter() {
        var items: List<Any> = emptyList()
        override fun getCount() = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val cell = (convertView as? Cell) ?: Cell(parent.context)
            cell.bind(items[position])
            return cell
        }
    }

    private inner class Cell(ctx: Context) : LinearLayout(ctx) {
        val img = ImageView(ctx)
        val mark = TextView(ctx)
        val name = TextView(ctx)

        init {
            orientation = VERTICAL
            val frame = FrameLayout(ctx)
            img.background = ctx.round(soft, 14)
            img.clipToOutline = true
            frame.addView(img, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, ctx.dp(if (inPanel) 70 else 80)))
            mark.text = "★"
            mark.textSize = 14f
            mark.setTextColor(star)
            mark.setShadowLayer(3f, 0f, 0f, Color.WHITE)
            frame.addView(mark, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END,
            ).apply { setMargins(0, ctx.dp(2), ctx.dp(5), 0) })
            addView(frame, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            name.textSize = 11.5f
            name.setTextColor(muted)
            name.gravity = Gravity.CENTER
            name.setSingleLine()
            name.ellipsize = TextUtils.TruncateAt.END
            name.setPadding(0, ctx.dp(2), 0, 0)
            addView(name, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }

        fun bind(item: Any) {
            when (item) {
                is Emo -> {
                    name.text = item.name
                    mark.visibility = if (item.fav) VISIBLE else GONE
                    img.scaleType = ImageView.ScaleType.FIT_CENTER
                    img.setPadding(context.dp(4), context.dp(4), context.dp(4), context.dp(4))
                }
                is Photo -> {
                    name.text = item.name
                    mark.visibility = GONE
                    img.scaleType = ImageView.ScaleType.CENTER_CROP
                    img.setPadding(0, 0, 0, 0)
                }
            }
            EmoStore.loadThumb(context, item, context.dp(160), img)
        }
    }
}
