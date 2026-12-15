package com.emobox.sendtest

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.io.File

/**
 * 나만의 이모 — 앱 화면
 *  · 떠 있는 버튼 켜기/끄기
 *  · ＋ 그림·사진 추가 (이름·분류·종류 정하고 저장)
 *  · 분류별로 보기, 그림을 눌러 복사·즐겨찾기·이름/분류 바꾸기·삭제
 */
class MainActivity : Activity() {

    private val ink = Color.parseColor("#1C2240")
    private val muted = Color.parseColor("#666D8F")
    private val accent = Color.parseColor("#FF5C7A")

    private lateinit var picker: PickerView
    private lateinit var bubbleBtn: Button
    private lateinit var bubbleState: TextView
    private var wantBubble = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        EmoStore.all(this)
        buildUi()
        handleIncoming(intent)
        if (EmoStore.prefs(this).getBoolean("bubble_on", false) && Settings.canDrawOverlays(this) && !BubbleService.running) {
            startBubble(quiet = true)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncoming(intent)
    }

    override fun onResume() {
        super.onResume()
        if (wantBubble && Settings.canDrawOverlays(this) && !BubbleService.running) {
            wantBubble = false
            startBubble()
        }
        updateBubbleUi()
        picker.reload()
    }

    // ---------------- 화면 ----------------

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#EEF1F9"))
            setPadding(dp(16), dp(16), dp(16), dp(8))
            fitsSystemWindows = true
        }
        setContentView(root)

        root.addView(TextView(this).apply {
            text = "나만의 이모"
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(ink)
        })
        root.addView(TextView(this).apply {
            text = "카톡에서 분홍 ‘이모’ 버튼 → 그림 누르기 → 입력창을 길게 눌러 ‘붙여넣기’"
            textSize = 13.5f
            setTextColor(muted)
            setPadding(0, dp(2), 0, dp(10))
        })

        // 떠 있는 버튼
        val card = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = round(Color.WHITE, 16)
            setPadding(dp(14), dp(8), dp(8), dp(8))
        }
        bubbleState = TextView(this).apply { textSize = 13.5f; setTextColor(ink) }
        card.addView(bubbleState, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bubbleBtn = Button(this).apply {
            isAllCaps = false
            textSize = 14f
            setOnClickListener { toggleBubble() }
        }
        card.addView(bubbleBtn)
        root.addView(card, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // 추가
        root.addView(Button(this).apply {
            text = "＋ 그림·사진 추가"
            isAllCaps = false
            textSize = 15f
            setTextColor(Color.WHITE)
            background = round(accent, 14)
            setOnClickListener { pickImages() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)).apply { topMargin = dp(10) })

        // 그림 고르기
        picker = PickerView(this, false, object : PickerView.Listener {
            override fun onPick(item: Any) = showItemMenu(item)
            override fun onLongPick(item: Any) = showItemMenu(item)
            override fun onNeedMediaPermission() = askMedia()
        })
        val box = LinearLayout(this).apply {
            background = round(Color.WHITE, 18)
            setPadding(dp(12), dp(12), dp(12), dp(4))
        }
        box.addView(picker, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT))
        root.addView(box, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = dp(10) })
    }

    private fun updateBubbleUi() {
        if (BubbleService.running) {
            bubbleState.text = "떠 있는 버튼: 켜짐\n카톡 화면 오른쪽의 분홍 버튼을 누르세요"
            bubbleBtn.text = "끄기"
        } else {
            bubbleState.text = "떠 있는 버튼: 꺼짐\n켜면 카톡 위에 분홍 ‘이모’ 버튼이 떠요"
            bubbleBtn.text = "켜기"
        }
    }

    // ---------------- 떠 있는 버튼 ----------------

    private fun toggleBubble() {
        if (BubbleService.running) {
            stopService(Intent(this, BubbleService::class.java))
            EmoStore.prefs(this).edit().putBoolean("bubble_on", false).apply()
            bubbleBtn.postDelayed({ updateBubbleUi() }, 200)
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            AlertDialog.Builder(this)
                .setTitle("처음 한 번만 허용해 주세요")
                .setMessage("다음 화면에서 ‘나만의 이모’의 ‘다른 앱 위에 표시’를 켠 뒤, 뒤로 가기를 누르세요.\n돌아오면 버튼이 자동으로 켜져요.")
                .setPositiveButton("허용하러 가기") { _, _ ->
                    wantBubble = true
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                }
                .setNegativeButton("취소", null)
                .show()
            return
        }
        startBubble()
    }

    private fun startBubble(quiet: Boolean = false) {
        if (Build.VERSION.SDK_INT >= 33 && !EmoStore.prefs(this).getBoolean("asked_notif", false) &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            EmoStore.prefs(this).edit().putBoolean("asked_notif", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 20)
        }
        try {
            startForegroundService(Intent(this, BubbleService::class.java))
            EmoStore.prefs(this).edit().putBoolean("bubble_on", true).apply()
            if (!quiet) toast("켜졌어요. 카톡을 열어 분홍 ‘이모’ 버튼을 눌러 보세요")
        } catch (e: Exception) {
            EmoStore.prefs(this).edit().putString("last_error", "start: ${e.javaClass.simpleName}: ${e.message}").apply()
            if (!quiet) toast("버튼을 켜지 못했어요: ${e.javaClass.simpleName}")
        }
        bubbleBtn.postDelayed({ updateBubbleUi() }, 300)
    }

    // ---------------- 사진 접근 ----------------

    private fun askMedia() {
        val perm = EmoStore.mediaPermission()
        val p = EmoStore.prefs(this)
        if (p.getBoolean("asked_media", false) && !shouldShowRequestPermissionRationale(perm)) {
            toast("설정 → 권한 → 사진(저장공간)을 ‘허용’으로 바꿔 주세요")
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            return
        }
        p.edit().putBoolean("asked_media", true).apply()
        requestPermissions(arrayOf(perm), 30)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 30) {
            if (EmoStore.hasMediaPermission(this)) picker.showCat(EmoStore.GALLERY) else picker.reload()
        }
    }

    // ---------------- 그림 메뉴 ----------------

    private fun showItemMenu(item: Any) {
        when (item) {
            is Emo -> {
                val albumLabel = if (EmoStore.canSaveToAlbum) "휴대폰 앨범(이모_${item.sub})에 저장" else null
                val opts = listOfNotNull(
                    "복사하기 (붙여넣기용)",
                    if (item.fav) "즐겨찾기 해제" else "★ 즐겨찾기에 추가",
                    "이름·분류 바꾸기",
                    albumLabel,
                    "삭제",
                )
                AlertDialog.Builder(this)
                    .setTitle(item.name)
                    .setItems(opts.toTypedArray()) { _, w ->
                        when (opts[w]) {
                            opts[0] -> copy(item)
                            opts[1] -> {
                                item.fav = !item.fav
                                EmoStore.persist(this)
                                picker.reload()
                                toast(if (item.fav) "즐겨찾기에 넣었어요" else "즐겨찾기에서 뺐어요")
                            }
                            opts[2] -> editDialog("이름·분류 바꾸기", item.name, item.cat, item.sub, album = null) { name, cat, sub, _ ->
                                item.name = name
                                item.cat = cat
                                item.sub = sub
                                EmoStore.persist(this)
                                picker.showCat(cat, sub)
                                toast("‘${EmoStore.catLabel(cat)} › $sub’로 옮겼어요")
                            }
                            albumLabel -> EmoStore.io.execute {
                                val ok = EmoStore.saveToAlbum(this, File(EmoStore.dir(this), item.file), item.sub)
                                runOnUiThread { toast(if (ok) "휴대폰 앨범 ‘이모_${item.sub}’에 저장했어요" else "앨범에 저장하지 못했어요") }
                            }
                            "삭제" -> AlertDialog.Builder(this)
                                .setMessage("‘${item.name}’을(를) 지울까요?")
                                .setPositiveButton("삭제") { _, _ ->
                                    EmoStore.delete(this, item)
                                    picker.reload()
                                    toast("지웠어요")
                                }
                                .setNegativeButton("취소", null)
                                .show()
                        }
                    }
                    .show()
            }
            is Photo -> {
                val opts = arrayOf("복사하기 (붙여넣기용)", "내 분류에 저장 (이름·분류 정하기)")
                AlertDialog.Builder(this)
                    .setTitle(item.name.ifBlank { "사진" })
                    .setItems(opts) { _, w ->
                        if (w == 0) copy(item) else savePhoto(item)
                    }
                    .show()
            }
        }
    }

    private fun copy(item: Any) {
        EmoStore.copy(this, item) { ok ->
            toast(if (ok) "복사했어요 👉 카톡 입력창을 길게 눌러 ‘붙여넣기’" else "복사하지 못했어요")
            picker.reload()
        }
    }

    private fun savePhoto(p: Photo) {
        EmoStore.io.execute {
            val r = EmoStore.importUri(this, p.uri)
            runOnUiThread {
                if (r == null) {
                    toast("사진을 가져오지 못했어요")
                } else {
                    askAndSave(listOf(r.first), r.second, defaultCat = EmoStore.MINE, album = false)
                }
            }
        }
    }

    // ---------------- 추가하기 ----------------

    private fun pickImages() {
        try {
            startActivityForResult(
                Intent(Intent.ACTION_GET_CONTENT).apply {
                    type = "image/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    addCategory(Intent.CATEGORY_OPENABLE)
                },
                10,
            )
        } catch (e: Exception) {
            toast("사진 고르기 화면을 열 수 없어요")
        }
    }

    @Deprecated("Activity 기본 API 사용")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 10 || resultCode != RESULT_OK || data == null) return
        val uris = mutableListOf<Uri>()
        data.clipData?.let { c -> for (i in 0 until c.itemCount) c.getItemAt(i).uri?.let { uris += it } }
        if (uris.isEmpty()) data.data?.let { uris += it }
        importAndAsk(uris)
    }

    /** 카톡 등에서 ‘공유 → 나만의 이모’로 들어온 그림 */
    private fun handleIncoming(i: Intent?) {
        if (i == null) return
        if (i.getBooleanExtra("askMedia", false)) {
            i.removeExtra("askMedia")
            askMedia()
        }
        val uris = mutableListOf<Uri>()
        when (i.action) {
            Intent.ACTION_SEND -> streamOf(i)?.let { uris += it }
            Intent.ACTION_SEND_MULTIPLE -> streamListOf(i)?.let { uris += it }
            else -> return
        }
        i.action = null
        importAndAsk(uris)
    }

    @Suppress("DEPRECATION")
    private fun streamOf(i: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else i.getParcelableExtra(Intent.EXTRA_STREAM)

    @Suppress("DEPRECATION")
    private fun streamListOf(i: Intent): List<Uri>? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else i.getParcelableArrayListExtra(Intent.EXTRA_STREAM)

    private fun importAndAsk(uris: List<Uri>) {
        if (uris.isEmpty()) return
        EmoStore.io.execute {
            val got = uris.mapNotNull { EmoStore.importUri(this, it) }
            runOnUiThread {
                if (got.isEmpty()) {
                    toast("그림을 가져오지 못했어요")
                } else {
                    if (got.size < uris.size) toast("${uris.size - got.size}장은 가져오지 못했어요")
                    askAndSave(got.map { it.first }, got.first().second, defaultCat = EmoStore.EMOJI, album = EmoStore.canSaveToAlbum)
                }
            }
        }
    }

    /** 저장할 때 이름·분류·종류를 고른다. 취소하면 가져온 파일은 지운다. */
    private fun askAndSave(files: List<File>, defaultName: String, defaultCat: String, album: Boolean) {
        val title = if (files.size > 1) "그림 ${files.size}장 저장" else "그림 저장"
        var saved = false
        editDialog(title, defaultName, defaultCat, null, album = album, onDismiss = {
            if (!saved) files.forEach { it.delete() }
        }) { name, cat, sub, toAlbum ->
            saved = true
            files.forEachIndexed { i, f ->
                EmoStore.addEmo(this, f, if (files.size > 1) "$name ${i + 1}" else name, cat, sub)
            }
            if (toAlbum) EmoStore.io.execute { files.forEach { EmoStore.saveToAlbum(this, it, sub) } }
            picker.showCat(cat, sub)
            toast("${files.size}장 저장했어요 · ${EmoStore.catLabel(cat)} › $sub" + if (toAlbum) " · 휴대폰 앨범 ‘이모_$sub’에도" else "")
        }
    }

    /**
     * 이름·분류·종류 입력창.
     * album: null이면 앨범 저장 칸을 숨기고, true/false는 처음 체크 상태.
     */
    private fun editDialog(
        title: String,
        name0: String,
        cat0: String,
        sub0: String?,
        album: Boolean?,
        onDismiss: () -> Unit = {},
        onSave: (name: String, cat: String, sub: String, toAlbum: Boolean) -> Unit,
    ) {
        val cats = EmoStore.OWN_CATS
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), dp(4))
        }
        fun label(s: String) = TextView(this).apply {
            text = s
            textSize = 13f
            setTextColor(muted)
            setPadding(0, dp(12), 0, dp(2))
        }

        box.addView(label("이름 (검색할 때 쓰여요)"))
        val nameEt = EditText(this).apply {
            setText(name0)
            setSingleLine()
            setSelectAllOnFocus(true)
        }
        box.addView(nameEt)

        box.addView(label("분류"))
        val catSp = Spinner(this)
        catSp.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, cats.map { it.label })
        catSp.setSelection(cats.indexOfFirst { it.key == cat0 }.coerceAtLeast(0))
        box.addView(catSp)

        box.addView(label("종류"))
        val subSp = Spinner(this)
        box.addView(subSp)
        var subs = listOf<String>()
        fun curCat() = cats[catSp.selectedItemPosition.coerceIn(0, cats.size - 1)].key
        fun fillSubs(select: String?) {
            subs = EmoStore.subs(this, curCat())
            subSp.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, subs + "＋ 새 종류 만들기")
            subSp.setSelection(subs.indexOf(select).coerceAtLeast(0))
        }
        fillSubs(sub0)

        catSp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            var first = true
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (first) {
                    first = false
                    return
                }
                fillSubs(null)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        subSp.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position != subs.size) return
                val et = EditText(this@MainActivity).apply { hint = "예: 회사, 등산, 손주"; setSingleLine() }
                val wrap = LinearLayout(this@MainActivity).apply { setPadding(dp(22), dp(8), dp(22), 0); addView(et) }
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("새 종류 만들기 · ${EmoStore.catLabel(curCat())}")
                    .setView(wrap)
                    .setPositiveButton("만들기") { _, _ ->
                        val n = et.text.toString().trim()
                        if (n.isEmpty()) {
                            subSp.setSelection(0)
                        } else {
                            EmoStore.addSub(this@MainActivity, curCat(), n)
                            fillSubs(n)
                        }
                    }
                    .setNegativeButton("취소") { _, _ -> subSp.setSelection(0) }
                    .setOnCancelListener { subSp.setSelection(0) }
                    .show()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        val albumCb = CheckBox(this).apply {
            text = "휴대폰 앨범에도 저장 (사진 → 이모_종류 폴더)\n카톡 갤러리에서도 그 폴더로 찾을 수 있어요"
            textSize = 13.5f
            isChecked = album == true
            visibility = if (album != null && EmoStore.canSaveToAlbum) View.VISIBLE else View.GONE
            setPadding(0, dp(6), 0, dp(6))
        }
        box.addView(albumCb)

        AlertDialog.Builder(this)
            .setTitle(title)
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("저장") { _, _ ->
                val sub = subs.getOrElse(subSp.selectedItemPosition) { subs.lastOrNull() ?: "기타" }
                val name = nameEt.text.toString().trim().ifEmpty { "이름 없음" }
                onSave(name, curCat(), sub, albumCb.visibility == View.VISIBLE && albumCb.isChecked)
            }
            .setNegativeButton("취소", null)
            .setOnDismissListener { onDismiss() }
            .show()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
