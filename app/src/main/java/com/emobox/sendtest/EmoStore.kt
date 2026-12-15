package com.emobox.sendtest

import android.Manifest
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.LruCache
import android.util.Size
import android.widget.ImageView
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** 큰 분류 (이모티콘 / 사진갤러리 / 명절·국경일 / 나만의 사진) */
class Cat(val key: String, val label: String, val defaultSubs: List<String>)

/** 내가 넣어 정리한 그림 한 장. 그림 파일은 하나, 이름·분류·종류는 꼬리표로 붙는다. */
class Emo(
    val id: String,
    var file: String,
    var name: String,
    var cat: String,
    var sub: String,
    var fav: Boolean = false,
    var used: Long = 0L,
    val added: Long = System.currentTimeMillis(),
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("file", file).put("name", name)
        .put("cat", cat).put("sub", sub).put("fav", fav).put("used", used).put("added", added)

    companion object {
        fun from(o: JSONObject) = Emo(
            o.getString("id"), o.getString("file"), o.optString("name"),
            o.optString("cat", EmoStore.MINE), o.optString("sub", "기타"),
            o.optBoolean("fav"), o.optLong("used"), o.optLong("added"),
        )
    }
}

/** 휴대폰 사진갤러리(앨범)에 있는 사진 한 장 */
class Photo(val id: Long, val name: String, val bucket: String, val mime: String) {
    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("bucket", bucket).put("mime", mime)

    companion object {
        fun from(o: JSONObject) = Photo(o.getLong("id"), o.optString("name"), o.optString("bucket"), o.optString("mime", "image/jpeg"))
    }
}

object EmoStore {
    const val FAV = "fav"
    const val EMOJI = "emoji"
    const val GALLERY = "gallery"
    const val HOLIDAY = "holiday"
    const val MINE = "mine"

    val CATS = listOf(
        Cat(EMOJI, "이모티콘", listOf("인사", "감사", "사랑", "웃음", "축하·응원", "위로·사과", "대답", "기타")),
        Cat(GALLERY, "사진갤러리", emptyList()),
        Cat(HOLIDAY, "명절·국경일", listOf("설날", "추석", "새해", "크리스마스", "어버이날", "스승의날", "국경일", "생일", "기타")),
        Cat(MINE, "나만의 사진", listOf("가족", "친구", "반려동물", "여행", "음식", "기타")),
    )

    /** 내가 직접 정리하는 분류 (사진갤러리는 휴대폰 앨범을 그대로 보여 준다) */
    val OWN_CATS: List<Cat> get() = CATS.filter { it.key != GALLERY }

    fun catLabel(key: String): String =
        if (key == FAV) "즐겨찾기" else CATS.firstOrNull { it.key == key }?.label ?: key

    private val SAMPLES = mapOf(
        "01_rabbit_hello.png" to Triple("안녕하세요", EMOJI, "인사"),
        "02_bear_chuseok.png" to Triple("추석 잘 보내요", HOLIDAY, "추석"),
        "03_chick_thanks.gif" to Triple("고마워요 (움직임)", EMOJI, "감사"),
        "04_rabbit_love.png" to Triple("사랑해", EMOJI, "사랑"),
        "05_chick_lol.png" to Triple("ㅋㅋㅋㅋ 웃음", EMOJI, "웃음"),
        "06_bear_congrats.png" to Triple("축하해요", EMOJI, "축하·응원"),
        "07_chick_cheer.png" to Triple("힘내요 화이팅", EMOJI, "축하·응원"),
        "08_bear_ok.png" to Triple("알겠어요", EMOJI, "대답"),
        "09_rabbit_sorry.png" to Triple("미안해요", EMOJI, "위로·사과"),
        "10_rabbit_newyear.png" to Triple("새해 복 많이 받으세요", HOLIDAY, "새해"),
        "11_chick_xmas.png" to Triple("메리 크리스마스", HOLIDAY, "크리스마스"),
        "12_bear_parents.png" to Triple("사랑합니다 부모님", HOLIDAY, "어버이날"),
        "13_chick_birthday.png" to Triple("생일 축하해", HOLIDAY, "생일"),
        "14_photo_family.jpg" to Triple("우리집 강아지 (견본)", MINE, "반려동물"),
    )

    val io = Executors.newFixedThreadPool(3)
    val main = Handler(Looper.getMainLooper())

    private var items: MutableList<Emo>? = null

    fun prefs(ctx: Context): SharedPreferences = ctx.getSharedPreferences("emo", Context.MODE_PRIVATE)
    fun dir(ctx: Context): File = File(ctx.filesDir, "emo").apply { mkdirs() }
    private fun clipDir(ctx: Context): File = File(dir(ctx), "clip").apply { mkdirs() }
    private fun indexFile(ctx: Context): File = File(ctx.filesDir, "emo_index.json")
    private fun newId(): String = "e" + System.nanoTime().toString(36)

    // ---------------- 내 그림 목록 ----------------

    @Synchronized
    fun all(ctx: Context): MutableList<Emo> {
        items?.let { return it }
        val app = ctx.applicationContext
        val list = mutableListOf<Emo>()
        val idx = indexFile(app)
        if (idx.exists()) runCatching {
            val arr = JSONArray(idx.readText())
            for (i in 0 until arr.length()) list += Emo.from(arr.getJSONObject(i))
        }
        val d = dir(app)
        if (!idx.exists()) {
            app.assets.list("samples")?.forEach { name ->
                val out = File(d, name)
                if (!out.exists()) app.assets.open("samples/$name").use { i -> out.outputStream().use { o -> i.copyTo(o) } }
            }
        }
        // 그림 파일과 목록 맞추기
        list.removeAll { !File(d, it.file).exists() }
        val known = list.map { it.file }.toHashSet()
        d.listFiles()?.filter { it.isFile && it.name !in known }?.sortedBy { it.name }?.forEach { f ->
            val s = SAMPLES[f.name]
            list += Emo(newId(), f.name, s?.first ?: f.nameWithoutExtension, s?.second ?: MINE, s?.third ?: "기타")
        }
        items = list
        persist(app)
        return list
    }

    @Synchronized
    fun persist(ctx: Context) {
        val list = items ?: return
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        val idx = indexFile(ctx.applicationContext)
        val tmp = File(idx.path + ".tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(idx)
    }

    /** 분류 안의 종류 목록: 기본 + 내가 만든 것 + 그림에 붙어 있는 것 ('기타'는 맨 뒤) */
    fun subs(ctx: Context, cat: String): List<String> {
        val base = CATS.firstOrNull { it.key == cat }?.defaultSubs ?: emptyList()
        val custom = readList(prefs(ctx).getString("subs_$cat", null))
        val used = all(ctx).filter { it.cat == cat }.map { it.sub }
        val res = LinkedHashSet<String>()
        (base + custom + used).forEach { if (it.isNotBlank()) res += it }
        if (res.remove("기타")) res += "기타"
        return res.toList()
    }

    fun addSub(ctx: Context, cat: String, sub: String) {
        val custom = readList(prefs(ctx).getString("subs_$cat", null)).toMutableList()
        if (sub !in custom) custom += sub
        prefs(ctx).edit().putString("subs_$cat", JSONArray(custom).toString()).apply()
    }

    private fun readList(s: String?): List<String> = try {
        if (s == null) emptyList() else JSONArray(s).let { a -> (0 until a.length()).map { a.getString(it) } }
    } catch (e: Exception) {
        emptyList()
    }

    fun list(ctx: Context, cat: String, sub: String?): List<Emo> = all(ctx)
        .filter { (if (cat == FAV) it.fav else it.cat == cat) && (sub == null || it.sub == sub) }
        .sortedWith(compareByDescending<Emo> { it.used }.thenByDescending { it.added })

    fun search(ctx: Context, q: String): List<Emo> = all(ctx)
        .filter { matches(q, it.name, it.sub, catLabel(it.cat)) }
        .sortedWith(compareByDescending<Emo> { it.used }.thenByDescending { it.added })

    fun addEmo(ctx: Context, f: File, name: String, cat: String, sub: String): Emo {
        val e = Emo(newId(), f.name, name, cat, sub)
        all(ctx).add(e)
        persist(ctx)
        return e
    }

    fun delete(ctx: Context, e: Emo) {
        File(dir(ctx), e.file).delete()
        all(ctx).remove(e)
        persist(ctx)
    }

    fun markUsed(ctx: Context, e: Emo) {
        e.used = System.currentTimeMillis()
        persist(ctx)
    }

    // ---------------- 최근 사용 ----------------

    fun markPhotoUsed(ctx: Context, p: Photo) {
        val arr = runCatching { JSONArray(prefs(ctx).getString("recent_photos", "[]")) }.getOrDefault(JSONArray())
        val out = JSONArray().put(JSONObject().put("p", p.toJson()).put("t", System.currentTimeMillis()))
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.getJSONObject("p").getLong("id") != p.id && out.length() < 15) out.put(o)
        }
        prefs(ctx).edit().putString("recent_photos", out.toString()).apply()
    }

    /** 최근 쓴 그림·사진 (가장 최근이 앞) */
    fun recent(ctx: Context, max: Int = 15): List<Any> {
        val own: List<Pair<Any, Long>> = all(ctx).filter { it.used > 0 }.map { Pair<Any, Long>(it, it.used) }
        val photos = mutableListOf<Pair<Any, Long>>()
        if (hasMediaPermission(ctx)) runCatching {
            val arr = JSONArray(prefs(ctx).getString("recent_photos", "[]"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                photos += Pair<Any, Long>(Photo.from(o.getJSONObject("p")), o.getLong("t"))
            }
        }
        return (own + photos).sortedByDescending { it.second }.take(max).map { it.first }
    }

    // ---------------- 복사 (붙여넣기용) ----------------

    /** 그림을 클립보드에 '그림'으로 복사한다. 카톡 입력창을 길게 눌러 '붙여넣기'로 넣는다. */
    fun copy(ctx: Context, item: Any, done: (Boolean) -> Unit) {
        val app = ctx.applicationContext
        io.execute {
            val f: File? = try {
                when (item) {
                    is Emo -> File(dir(app), item.file).takeIf { it.exists() }
                    is Photo -> photoToFile(app, item)
                    else -> null
                }
            } catch (e: Exception) {
                prefs(app).edit().putString("last_error", "copy file: ${e.javaClass.simpleName} ${e.message}").apply()
                null
            }
            main.post {
                var ok = false
                if (f != null) try {
                    val clip = ClipData(ClipDescription("이모", arrayOf(mime(f))), ClipData.Item(uri(app, f)))
                    app.getSystemService(ClipboardManager::class.java).setPrimaryClip(clip)
                    when (item) {
                        is Emo -> markUsed(app, item)
                        is Photo -> markPhotoUsed(app, item)
                    }
                    ok = true
                } catch (e: Exception) {
                    prefs(app).edit().putString("last_error", "clip: ${e.javaClass.simpleName} ${e.message}").apply()
                }
                done(ok)
            }
        }
    }

    /** 갤러리 사진은 다른 앱이 읽을 수 있도록 앱 안에 복사본을 만들어 쓴다 (최근 12장만 보관) */
    private fun photoToFile(ctx: Context, p: Photo): File {
        val f = File(clipDir(ctx), "p_${p.id}.${extFor(p.mime)}")
        if (!f.exists() || f.length() == 0L) {
            ctx.contentResolver.openInputStream(p.uri)!!.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        }
        f.setLastModified(System.currentTimeMillis())
        clipDir(ctx).listFiles()?.sortedByDescending { it.lastModified() }?.drop(12)?.forEach { it.delete() }
        return f
    }

    fun uri(ctx: Context, f: File): Uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)

    fun mime(f: File): String = when (f.extension.lowercase()) {
        "gif" -> "image/gif"
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "heic", "heif" -> "image/heic"
        else -> "image/png"
    }

    fun extFor(mime: String): String = when {
        "gif" in mime -> "gif"
        "png" in mime -> "png"
        "webp" in mime -> "webp"
        "heic" in mime || "heif" in mime -> "heic"
        else -> "jpg"
    }

    // ---------------- 가져오기·저장 ----------------

    /** 다른 앱(갤러리·카톡 공유)의 그림을 앱 안으로 복사. (파일, 원래 이름) */
    fun importUri(ctx: Context, src: Uri): Pair<File, String>? = try {
        val cr = ctx.contentResolver
        val type = cr.getType(src) ?: "image/jpeg"
        var display = "이름 없음"
        runCatching {
            cr.query(src, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.let { display = it.substringBeforeLast('.') }
            }
        }
        val f = File(dir(ctx), "my_${System.currentTimeMillis()}_${(1000..9999).random()}.${extFor(type)}")
        cr.openInputStream(src)!!.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        Pair(f, display)
    } catch (e: Exception) {
        null
    }

    val canSaveToAlbum: Boolean get() = Build.VERSION.SDK_INT >= 29

    /** 휴대폰 앨범의 '이모_종류' 폴더에도 저장 → 카톡 갤러리에서도 그 폴더로 찾을 수 있다 */
    fun saveToAlbum(ctx: Context, f: File, sub: String): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        return try {
            val folder = "이모_" + sub.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            val v = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, f.name)
                put(MediaStore.Images.Media.MIME_TYPE, mime(f))
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + folder)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val cr = ctx.contentResolver
            val u = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v) ?: return false
            cr.openOutputStream(u)?.use { o -> f.inputStream().use { it.copyTo(o) } }
            v.clear()
            v.put(MediaStore.Images.Media.IS_PENDING, 0)
            cr.update(u, v, null, null)
            true
        } catch (e: Exception) {
            false
        }
    }

    // ---------------- 휴대폰 사진갤러리 ----------------

    fun mediaPermission(): String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE

    fun hasMediaPermission(ctx: Context): Boolean =
        ctx.checkSelfPermission(mediaPermission()) == PackageManager.PERMISSION_GRANTED

    /** 앨범(폴더) 목록과 사진 수, 최근 사진이 있는 폴더가 앞 */
    fun buckets(ctx: Context): List<Pair<String, Int>> {
        val counts = LinkedHashMap<String, Int>()
        ctx.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Images.Media.BUCKET_DISPLAY_NAME),
            null, null, MediaStore.Images.Media.DATE_ADDED + " DESC",
        )?.use { c ->
            while (c.moveToNext()) {
                val b = c.getString(0) ?: continue
                counts[b] = (counts[b] ?: 0) + 1
            }
        }
        return counts.entries.map { Pair(it.key, it.value) }
    }

    /** 사진 목록. bucket = 폴더 이름(null이면 전체), q = 사진 이름·폴더 이름 검색 */
    fun photos(ctx: Context, bucket: String?, q: String?, limit: Int = 400): List<Photo> {
        val sel = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (bucket != null) {
            sel += "${MediaStore.Images.Media.BUCKET_DISPLAY_NAME} = ?"
            args += bucket
        }
        if (!q.isNullOrBlank()) {
            sel += "(${MediaStore.Images.Media.DISPLAY_NAME} LIKE ? OR ${MediaStore.Images.Media.BUCKET_DISPLAY_NAME} LIKE ?)"
            args += "%$q%"
            args += "%$q%"
        }
        val out = mutableListOf<Photo>()
        ctx.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf(
                MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.BUCKET_DISPLAY_NAME, MediaStore.Images.Media.MIME_TYPE,
            ),
            if (sel.isEmpty()) null else sel.joinToString(" AND "),
            if (args.isEmpty()) null else args.toTypedArray(),
            MediaStore.Images.Media.DATE_ADDED + " DESC",
        )?.use { c ->
            while (c.moveToNext() && out.size < limit) {
                out += Photo(c.getLong(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "image/jpeg")
            }
        }
        return out
    }

    // ---------------- 미리보기 그림 (빠르게) ----------------

    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private fun keyOf(item: Any): String = when (item) {
        is Emo -> "e:" + item.file
        is Photo -> "p:" + item.id
        else -> item.toString()
    }

    fun loadThumb(ctx: Context, item: Any, px: Int, iv: ImageView) {
        val key = keyOf(item)
        iv.tag = key
        val hit = cache.get(key)
        if (hit != null) {
            iv.setImageBitmap(hit)
            return
        }
        iv.setImageDrawable(null)
        val app = ctx.applicationContext
        io.execute {
            val bm = try {
                decode(app, item, px)
            } catch (e: Throwable) {
                null
            }
            if (bm != null) cache.put(key, bm)
            main.post { if (iv.tag == key) iv.setImageBitmap(bm) }
        }
    }

    private fun decode(ctx: Context, item: Any, px: Int): Bitmap? = when (item) {
        is Emo -> decodeFile(File(dir(ctx), item.file), px)
        is Photo -> if (Build.VERSION.SDK_INT >= 29) {
            ctx.contentResolver.loadThumbnail(item.uri, Size(px, px), null)
        } else {
            @Suppress("DEPRECATION")
            MediaStore.Images.Thumbnails.getThumbnail(ctx.contentResolver, item.id, MediaStore.Images.Thumbnails.MINI_KIND, null)
        }
        else -> null
    }

    private fun decodeFile(f: File, px: Int): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        var s = 1
        while (o.outWidth / (s * 2) >= px && o.outHeight / (s * 2) >= px) s *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s })
    }

    // ---------------- 검색 (초성 포함) ----------------

    private const val CHO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"

    private fun cho(s: String): String = buildString {
        for (ch in s) {
            val c = ch.code - 0xAC00
            append(if (c in 0 until 11172) CHO[c / 588] else ch)
        }
    }

    /** 'ㄱㅅ'처럼 초성만 넣어도 찾는다 */
    fun matches(q: String, vararg fields: String): Boolean {
        val n = q.replace(" ", "").lowercase()
        if (n.isEmpty()) return true
        val isCho = n.all { it in 'ㄱ'..'ㅎ' }
        return fields.any { f ->
            val t = f.replace(" ", "").lowercase()
            if (isCho) cho(t).contains(n) else t.contains(n)
        }
    }
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun Context.round(color: Int, radiusDp: Int): GradientDrawable =
    GradientDrawable().apply { setColor(color); cornerRadius = dp(radiusDp).toFloat() }
