package com.canonreader.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.core.content.edit
import com.canonreader.app.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The corpus ships inside the APK as assets/canon.db.gz (built by pipeline/build.py).
 * On first launch, and whenever the app's version code changes, it is unpacked into
 * the app's files directory and queried through views alongside the durable personal library.
 */
@Singleton
class CanonDatabase @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val mutex = Mutex()

    @Volatile
    private var db: SQLiteDatabase? = null

    suspend fun get(): SQLiteDatabase {
        db?.let { return it }
        return mutex.withLock {
            db ?: withContext(Dispatchers.IO) { install() }.also { db = it }
        }
    }

    private fun install(): SQLiteDatabase {
        val file = File(context.filesDir, DB_NAME)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val installedVersion = prefs.getInt(KEY_VERSION, -1)
        if (!file.exists() || installedVersion != BuildConfig.VERSION_CODE) {
            val tmp = File(context.filesDir, "$DB_NAME.tmp")
            openBundledDatabase().use { input ->
                tmp.outputStream().use { output -> input.copyTo(output, 1 shl 16) }
            }
            if (file.exists()) file.delete()
            check(tmp.renameTo(file)) { "Couldn't install the bundled library" }
            prefs.edit { putInt(KEY_VERSION, BuildConfig.VERSION_CODE) }
        }
        return SQLiteDatabase.openOrCreateDatabase(File(context.noBackupFilesDir, "personal.db"), null).apply {
            // ATTACH disables WAL. Views belong only to this connection, never to the APK DB.
            execSQL("ATTACH DATABASE ? AS bundled", arrayOf(file.path))
            execSQL("CREATE TABLE IF NOT EXISTS my_books(id TEXT PRIMARY KEY, author_id TEXT, name TEXT, title TEXT, post_count INTEGER, words INTEGER, cover TEXT, custom TEXT)")
            execSQL("CREATE TABLE IF NOT EXISTS my_posts(id INTEGER PRIMARY KEY, author_id TEXT, work_id TEXT, work_seq INTEGER, title TEXT, section TEXT, excerpt TEXT, html TEXT, words INTEGER, illustration TEXT, custom TEXT, UNIQUE(work_id,work_seq))")
            execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS my_search USING fts4(content='', title, body, tokenize=unicode61)")
            execSQL("""CREATE TEMP VIEW authors AS
                SELECT * FROM bundled.authors UNION ALL
                SELECT author_id, name, '', 'Personal library', 100000 + min(rowid), sum(post_count), sum(words)
                FROM my_books GROUP BY author_id""")
            execSQL("""CREATE TEMP VIEW works AS
                SELECT * FROM bundled.works UNION ALL
                SELECT id, author_id, title, NULL, NULL, 100000 + rowid, post_count, words FROM my_books""")
            execSQL("""CREATE TEMP VIEW posts AS
                SELECT * FROM bundled.posts UNION ALL
                SELECT id, author_id, work_id, work_seq, title, section, excerpt, html, words FROM my_posts""")
        }
    }

    /**
     * The build tools may un-gzip `.gz` assets while packaging, so the corpus can land
     * in the APK as either canon.db.gz or plain canon.db.
     */
    private fun openBundledDatabase(): InputStream = try {
        GZIPInputStream(context.assets.open(ASSET_NAME).buffered(1 shl 16))
    } catch (e: FileNotFoundException) {
        context.assets.open(DB_NAME).buffered(1 shl 16)
    }

    private companion object {
        const val ASSET_NAME = "canon.db.gz"
        const val DB_NAME = "canon.db"
        const val PREFS = "canon_db"
        const val KEY_VERSION = "installed_version_code"
    }
}
