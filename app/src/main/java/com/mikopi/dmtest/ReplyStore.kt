package com.mikopi.dmtest

import android.app.Notification
import android.app.RemoteInput
import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** 인스타 알림에서 뽑아둔 답장 버튼. 알림이 지워져도 여기 계속 들고 있음. */
data class ReplyHandle(
    val convKey: String,
    val title: String,
    val action: Notification.Action,
    val remoteInputs: Array<RemoteInput>,
    val capturedAt: Long,
    val notificationKey: String,
    @Volatile var removedAt: Long? = null,
    @Volatile var removeReason: String? = null,
)

data class ChatMsg(
    val convKey: String,
    val sender: String,
    val text: String,
    val time: Long,
    val outgoing: Boolean,
)

/** 테스트용이라 전부 메모리에만 저장 (앱 프로세스 죽으면 초기화). */
object ReplyStore {
    val handles = ConcurrentHashMap<String, ReplyHandle>()
    val messages: MutableList<ChatMsg> = Collections.synchronizedList(mutableListOf())
    val logs: MutableList<String> = Collections.synchronizedList(mutableListOf())

    private val seen = Collections.synchronizedSet(mutableSetOf<String>())
    private val listeners = mutableListOf<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.KOREA)

    /** 같은 메시지가 알림 갱신 때마다 다시 들어오므로 (대화+보낸사람+시각+내용)으로 중복 제거 */
    fun addMessage(m: ChatMsg): Boolean {
        val key = "${m.convKey}|${m.sender}|${m.time}|${m.text}"
        if (!seen.add(key)) return false
        messages.add(m)
        notifyChanged()
        return true
    }

    fun log(s: String) {
        synchronized(logs) {
            logs.add(0, "[${fmt.format(Date())}] $s")
            while (logs.size > 300) logs.removeAt(logs.size - 1)
        }
        notifyChanged()
    }

    fun time(t: Long): String = fmt.format(Date(t))

    fun addListener(l: () -> Unit) = synchronized(listeners) { listeners.add(l) }
    fun removeListener(l: () -> Unit) = synchronized(listeners) { listeners.remove(l) }

    private fun notifyChanged() {
        main.post {
            val copy = synchronized(listeners) { listeners.toList() }
            copy.forEach { it() }
        }
    }
}
