package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AppDatabase
import com.example.data.SessionEntity
import com.example.data.TranscriptEntity
import org.junit.Assert.assertNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The v1 -> v2 bump (timestamp index) must keep saved history. The real builder also has
 * fallbackToDestructiveMigration(), which would silently wipe the table if no migration matched.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TranscriptDatabaseMigrationTest {

    private val dbName = "migration-test.db"
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(dbName)
    }

    @After
    fun tearDown() {
        context.deleteDatabase(dbName)
    }

    @Test
    fun `migration from v1 keeps saved transcripts and adds the timestamp index`() {
        // Build a v1 database exactly as Room created it (same table, no index)
        val dbFile = context.getDatabasePath(dbName).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { v1 ->
            v1.execSQL("CREATE TABLE IF NOT EXISTS `transcripts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `originalText` TEXT NOT NULL, `translatedText` TEXT NOT NULL, `sourceLanguage` TEXT NOT NULL, `targetLanguage` TEXT NOT NULL, `timestamp` INTEGER NOT NULL)")
            v1.execSQL("INSERT INTO transcripts (originalText, translatedText, sourceLanguage, targetLanguage, timestamp) VALUES ('こんにちは', 'Hello', 'ja', 'en', 1000)")
            v1.version = 1
        }

        // No destructive fallback here: if the migration were missing or wrong, this would throw
        val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3)
            .allowMainThreadQueries()
            .build()
        try {
            val rows = runBlocking { db.transcriptDao().getAllTranscripts().first() }
            assertEquals(1, rows.size)
            assertEquals("Hello", rows[0].translatedText)
            assertNull(rows[0].sessionId)

            db.openHelper.readableDatabase
                .query("SELECT name FROM sqlite_master WHERE type = 'index' AND name = 'index_transcripts_timestamp'")
                .use { cursor -> assertEquals(1, cursor.count) }
        } finally {
            db.close()
        }
    }

    @Test
    fun `v2 flat history survives and each new exact session has one entry`() = runBlocking {
        val dbFile = context.getDatabasePath(dbName).apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { old ->
            old.execSQL("CREATE TABLE transcripts (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, originalText TEXT NOT NULL, translatedText TEXT NOT NULL, sourceLanguage TEXT NOT NULL, targetLanguage TEXT NOT NULL, timestamp INTEGER NOT NULL)")
            old.execSQL("CREATE INDEX index_transcripts_timestamp ON transcripts (timestamp)")
            old.execSQL("INSERT INTO transcripts (originalText,translatedText,sourceLanguage,targetLanguage,timestamp) VALUES ('legacy','原记录','en','zh',1)")
            old.version = 2
        }
        val db = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_2_3).build()
        try {
            val dao = db.transcriptDao()
            dao.insertSession(SessionEntity("one", 1000))
            dao.insertSession(SessionEntity("two", 2000))
            dao.insert(TranscriptEntity(originalText = "Please bring the latest drawing.", translatedText = "请带上最新图纸。", sourceLanguage = "en", targetLanguage = "zh", timestamp = 1300, sessionId = "one"))
            dao.insert(TranscriptEntity(originalText = "我们明天九点开会。", translatedText = "We meet at nine tomorrow.", sourceLanguage = "zh", targetLanguage = "en", timestamp = 1100, sessionId = "one"))
            dao.finishSession("one", 1700)
            assertEquals(listOf("two", "one"), dao.observeSessions().first().map { it.id })
            assertEquals(listOf(0, 2), dao.observeSessions().first().map { it.captionCount })
            // Inserts came from the serial final-caption collector. Backwards wall-clock values
            // (1300 then 1100 here) must not reverse the order of a spoken session.
            assertEquals(listOf("en", "zh"), dao.observeSession("one").first().map { it.sourceLanguage })
            assertEquals("legacy", dao.observeLegacyCaptions().first().single().originalText)
            dao.deleteSession("one")
            assertEquals(emptyList<TranscriptEntity>(), dao.observeSession("one").first())
            assertEquals("legacy", dao.observeLegacyCaptions().first().single().originalText)
        } finally { db.close() }
    }
}
