package com.mikopi.dmtest

import android.app.Notification
import android.content.Context
import java.util.concurrent.ConcurrentHashMap

/** 인스타 알림에서 뽑은 답장 버튼. PendingIntent라 DB엔 저장 못 하고 메모리에만 있음. */
class ReplyHandle(
    val action: Notification.Action,
    val sbnKey: String,
    val capturedAt: Long = System.currentTimeMillis(),
) {
    @Volatile
    var removedAt: Long? = null
}

object Handles {
    private val map = ConcurrentHashMap<String, ReplyHandle>()

    fun get(key: String): ReplyHandle? = map[key]

    fun put(key: String, h: ReplyHandle) {
        map[key] = h
        Repo.bump()
    }

    fun remove(key: String) {
        map.remove(key)
        Repo.bump()
    }

    /** 인스타 알림이 사라져도 핸들은 그대로 둠 (테스트로 확인: 지운 뒤에도 답장 됨) */
    fun markRemoved(sbnKey: String) {
        map.values.filter { it.sbnKey == sbnKey }.forEach { it.removedAt = System.currentTimeMillis() }
    }
}

class AppPrefs(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** 인스타 원래 알림을 숨기고 이 앱 알림만 보기 */
    var hideIg: Boolean
        get() = p.getBoolean("hide_ig", false)
        set(v) = p.edit().putBoolean("hide_ig", v).apply()

    /** 인스타 알림에 찍히는 '내 이름' (에코 걸러낼 때 씀, 자동 학습) */
    var selfName: String?
        get() = p.getString("self_name", null)
        set(v) = p.edit().putString("self_name", v).apply()
}
