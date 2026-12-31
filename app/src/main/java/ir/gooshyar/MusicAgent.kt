package ir.gooshyar

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

data class MusicLookupResult(val found: Boolean, val message: String)

object MusicAgent {
    fun playLocal(context: Context, query: String): MusicLookupResult {
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
            else Manifest.permission.READ_EXTERNAL_STORAGE
        if (context.checkSelfPermission(permission) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            return MusicLookupResult(false, "برای جست‌وجوی آهنگ‌های گوشی، مجوز دسترسی به فایل‌های صوتی لازم است.")
        }
        val words = query.trim().split(Regex("\\s+")).filter { it.length > 1 }.take(5)
        if (words.isEmpty()) return MusicLookupResult(false, "اسم آهنگ یا خواننده را متوجه نشدم.")
        val selection = words.joinToString(" AND ") { " (${MediaStore.Audio.Media.TITLE} LIKE ? OR ${MediaStore.Audio.Media.ARTIST} LIKE ? OR ${MediaStore.Audio.Media.DISPLAY_NAME} LIKE ?)" }
        val args = words.flatMap { listOf("%$it%", "%$it%", "%$it%") }.toTypedArray()
        val projection = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST)
        return runCatching {
            context.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, selection, args,
                "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC")?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID))
                    val title = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)).orEmpty()
                    val artist = cursor.getString(cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)).orEmpty()
                    val uri: Uri = Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id.toString())
                    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "audio/*")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    MusicLookupResult(true, "دارم «$title» از فایل‌های گوشی پخش می‌کنم${if (artist.isBlank()) "" else "، اثر $artist"}.")
                } else MusicLookupResult(false, "«$query» را در فایل‌های صوتی گوشی پیدا نکردم. برای جست‌وجوی اینترنتی یا دریافت از منبع مجاز باید جداگانه اقدام کنیم.")
            } ?: MusicLookupResult(false, "به فهرست فایل‌های صوتی دسترسی پیدا نکردم.")
        }.getOrElse { MusicLookupResult(false, "جست‌وجوی آهنگ با خطا روبه‌رو شد: ${it.message ?: "خطای نامشخص"}") }
    }

    fun openWebSearch(context: Context, query: String) {
        val intent = Intent(Intent.ACTION_WEB_SEARCH).putExtra(android.app.SearchManager.QUERY, "$query دانلود رسمی")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
