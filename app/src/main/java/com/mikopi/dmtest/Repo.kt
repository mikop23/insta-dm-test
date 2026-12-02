package com.mikopi.dmtest

import android.content.ContentValues
import android.content.Context
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class Conversation(
    val key: String,
    val title: String,
    val lastText: String?,
    val lastTime: Long,
    val unread: Int,
)

data class Message(
    val id: Long,
    val convKey: String,
    val sender: String,
    val text: String,
    val time: Long,
    val outgoing: Boolean,
    val media: String? = null, // 저장된 미리보기 이미지 경로
)

private class Db(ctx: Context) : SQLiteOpenHelper(ctx, "dm.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE conv(
                key TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                last_text TEXT,
                last_time INTEGER NOT NULL DEFAULT 0,
                unread INTEGER NOT NULL DEFAULT 0)"""
        )
        db.execSQL(
            """CREATE TABLE msg(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                conv_key TEXT NOT NULL,
                sender TEXT NOT NULL,
                text TEXT NOT NULL,
                time INTEGER NOT NULL,
                outgoing INTEGER NOT NULL,
                dedup TEXT UNIQUE,
                media TEXT)"""
        )
        db.execSQL("CREATE INDEX msg_conv ON msg(conv_key, time)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) db.execSQL("ALTER TABLE msg ADD COLUMN media TEXT")
    }
}

/** 대화/메시지 저장소. 바뀔 때마다 version이 올라가고, 화면은 그걸 보고 다시 읽음. */
object Repo {
    private var db: Db? = null
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    /** 지금 화면에 열려 있는 대화 (그 대화는 안읽음 카운트/알림 안 함) */
    @Volatile
    var openConv: String? = null

    @Synchronized
    fun init(ctx: Context) {
        if (db == null) {
            db = Db(ctx.applicationContext)
            cleanupJunk()
        }
    }

    /** 예전 버전에서 잘못 잡힌 '전송 중/업로드 중' 대화방 정리 */
    private fun cleanupJunk() {
        val junk = "title LIKE '%전송 중%' OR title LIKE '%업로드 중%'"
        w.execSQL("DELETE FROM msg WHERE conv_key IN (SELECT key FROM conv WHERE $junk)")
        w.execSQL("DELETE FROM conv WHERE $junk")
        // 예전 버전에서 저장된 빈 말풍선 지우기
        val blank = mutableListOf<Long>()
        w.rawQuery("SELECT id, text FROM msg WHERE media IS NULL", null).use { c ->
            while (c.moveToNext()) if (cleanText(c.getString(1)).isEmpty()) blank += c.getLong(0)
        }
        blank.forEach { w.execSQL("DELETE FROM msg WHERE id=?", arrayOf(it)) }
    }

    /** 눈에 안 보이는 문자(제로폭 공백 등)까지 제거 */
    fun cleanText(s: String?): String =
        (s ?: "").replace(Regex("[\\u200B-\\u200D\\uFEFF\\u2060\\uFFFC]"), "").trim()

    fun incomingDedup(key: String, sender: String, text: String, time: Long, hasMedia: Boolean) =
        "in|$key|$sender|$time|$text" + if (hasMedia) "|img" else ""

    fun hasMsg(dedup: String): Boolean =
        DatabaseUtils.longForQuery(w, "SELECT COUNT(*) FROM msg WHERE dedup=?", arrayOf(dedup)) > 0

    fun deleteConv(key: String) {
        w.rawQuery("SELECT media FROM msg WHERE conv_key=? AND media IS NOT NULL", arrayOf(key)).use { c ->
            while (c.moveToNext()) java.io.File(c.getString(0)).delete()
        }
        w.execSQL("DELETE FROM msg WHERE conv_key=?", arrayOf(key))
        w.execSQL("DELETE FROM conv WHERE key=?", arrayOf(key))
        bump()
    }

    private val w: SQLiteDatabase get() = db!!.writableDatabase

    fun bump() = _version.update { it + 1 }

    fun upsertConv(key: String, title: String?) {
        w.execSQL("INSERT OR IGNORE INTO conv(key, title) VALUES(?, ?)", arrayOf(key, title ?: "알 수 없음"))
        if (title != null) w.execSQL("UPDATE conv SET title=? WHERE key=?", arrayOf(title, key))
    }

    /** 받은 메시지 저장. 이미 있던 메시지면 false (알림 갱신 때 같은 메시지가 또 옴) */
    fun addIncoming(key: String, sender: String, text: String, time: Long, media: String? = null): Boolean {
        val cv = ContentValues().apply {
            put("conv_key", key); put("sender", sender); put("text", text)
            put("time", time); put("outgoing", 0)
            put("dedup", incomingDedup(key, sender, text, time, media != null))
            if (media != null) put("media", media)
        }
        if (w.insertWithOnConflict("msg", null, cv, SQLiteDatabase.CONFLICT_IGNORE) == -1L) return false
        updateLast(key, text.ifEmpty { "📷 사진" }, time)
        if (openConv != key) w.execSQL("UPDATE conv SET unread=unread+1 WHERE key=?", arrayOf(key))
        bump()
        return true
    }

    fun addOutgoing(key: String, text: String, time: Long) {
        val cv = ContentValues().apply {
            put("conv_key", key); put("sender", "나"); put("text", text)
            put("time", time); put("outgoing", 1)
            put("dedup", "out|$key|$time|$text")
        }
        w.insertWithOnConflict("msg", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
        updateLast(key, text, time)
        bump()
    }

    private fun updateLast(key: String, text: String, time: Long) {
        w.execSQL(
            "UPDATE conv SET last_text=?, last_time=? WHERE key=? AND last_time<=?",
            arrayOf<Any>(text, time, key, time)
        )
    }

    /** 인스타 화면에서 읽은 메시지 저장 (인스타에서 이미 봤으니 안읽음 카운트 안 올림) */
    fun addFromScreen(key: String, outgoing: Boolean, sender: String, text: String, time: Long) {
        val cv = ContentValues().apply {
            put("conv_key", key); put("sender", sender); put("text", text)
            put("time", time); put("outgoing", if (outgoing) 1 else 0)
            put("dedup", "scr|$key|$outgoing|$time|$text")
        }
        if (w.insertWithOnConflict("msg", null, cv, SQLiteDatabase.CONFLICT_IGNORE) == -1L) return
        updateLast(key, text, time)
        bump()
    }

    /** 제목으로 대화방 찾기 (인스타 대화방 ID로 만든 방 우선) */
    fun findKeyByTitle(title: String): String? =
        w.rawQuery(
            "SELECT key FROM conv WHERE title=? ORDER BY (key LIKE 'title:%') ASC, last_time DESC LIMIT 1",
            arrayOf(title)
        ).use { if (it.moveToFirst()) it.getString(0) else null }

    /** 화면에서 먼저 만든 임시 대화방(title:이름)을 진짜 대화방으로 합치기 */
    fun mergeConv(from: String, to: String) {
        if (from == to) return
        w.execSQL("UPDATE msg SET conv_key=? WHERE conv_key=?", arrayOf(to, from))
        w.execSQL("DELETE FROM conv WHERE key=?", arrayOf(from))
        w.rawQuery(
            "SELECT text, time, media FROM msg WHERE conv_key=? ORDER BY time DESC, id DESC LIMIT 1", arrayOf(to)
        ).use {
            if (it.moveToFirst()) {
                val t = it.getString(0).ifEmpty { "📷 사진" }
                w.execSQL("UPDATE conv SET last_text=?, last_time=? WHERE key=?", arrayOf<Any>(t, it.getLong(1), to))
            }
        }
        bump()
    }

    fun markRead(key: String) {
        val unread = DatabaseUtils.longForQuery(
            w, "SELECT COALESCE((SELECT unread FROM conv WHERE key=?), 0)", arrayOf(key)
        )
        if (unread > 0) {
            w.execSQL("UPDATE conv SET unread=0 WHERE key=?", arrayOf(key))
            bump()
        }
    }

    fun title(key: String): String? =
        w.rawQuery("SELECT title FROM conv WHERE key=?", arrayOf(key)).use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    fun conversations(): List<Conversation> =
        w.rawQuery(
            "SELECT key, title, last_text, last_time, unread FROM conv ORDER BY last_time DESC", null
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Conversation(c.getString(0), c.getString(1), c.getString(2), c.getLong(3), c.getInt(4))
                )
            }
        }

    fun messages(key: String, limit: Int = 1000): List<Message> =
        w.rawQuery(
            """SELECT * FROM (SELECT id, conv_key, sender, text, time, outgoing, media FROM msg
               WHERE conv_key=? ORDER BY time DESC, id DESC LIMIT $limit) ORDER BY time, id""",
            arrayOf(key)
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Message(
                        c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4),
                        c.getInt(5) == 1, c.getString(6),
                    )
                )
            }
        }
}
