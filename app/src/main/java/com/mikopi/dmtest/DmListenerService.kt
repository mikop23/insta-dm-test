package com.mikopi.dmtest

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat

const val IG_PACKAGE = "com.instagram.android"

class DmListenerService : NotificationListenerService() {

    override fun onListenerConnected() {
        Repo.init(applicationContext)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != IG_PACKAGE) return
        Repo.init(applicationContext)
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        // '메시지 전송 중… / 미디어 업로드 중…' 같은 진행 알림은 DM 아님
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return

        val extras = n.extras
        if (extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0) > 0 ||
            extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
        ) return
        val notifTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        // 대화방 구분: 인스타가 주는 대화방 ID(shortcutId). 없으면 제목으로.
        val convKey = n.shortcutId ?: "title:${notifTitle ?: return}"

        // 1) 답장 버튼 저장 (최신 걸로 계속 갱신)
        val replyAction = n.actions?.firstOrNull { a ->
            a.remoteInputs?.any { it.allowFreeFormInput } == true
        }
        val styleCheck = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        // 메시지 형식도 아니고 답장 버튼도 없으면 DM 알림이 아님 (전송 상태, 시스템 알림 등)
        if (styleCheck == null && replyAction == null) return
        if (replyAction != null) Handles.put(convKey, ReplyHandle(replyAction, sbn.key))

        // 2) 받은 메시지만 골라내기 (내 메시지/에코는 버림)
        val prefs = AppPrefs(this)
        val style = styleCheck
        val styleSelf = style?.user?.name?.toString()
        val knownTitle = Repo.title(convKey)
        val incoming = mutableListOf<Triple<String, String, Long>>() // 보낸사람, 내용, 시각

        if (style != null) {
            for (m in style.messages) {
                val text = m.text?.toString() ?: continue
                val sender = m.person?.name?.toString()
                if (sender == null || sender == styleSelf || sender == prefs.selfName) continue
                if (ReplySender.consumeEcho(convKey, text)) {
                    // 방금 내가 보낸 거랑 같은 내용 → 에코. 상대 이름이 아니면 '내 이름'으로 학습
                    if (sender != knownTitle) prefs.selfName = sender
                    continue
                }
                incoming += Triple(sender, text, m.timestamp)
            }
        } else {
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            if (text != null && notifTitle != null && notifTitle != prefs.selfName) {
                if (!ReplySender.consumeEcho(convKey, text)) incoming += Triple(notifTitle, text, sbn.postTime)
            }
        }

        // 3) 대화방 제목: 그룹이면 그룹 이름, 1:1이면 상대 이름. 에코만 온 알림이면 기존 제목 유지
        val title = style?.conversationTitle?.toString()
            ?: incoming.lastOrNull()?.first
            ?: if (knownTitle == null) notifTitle else null
        Repo.upsertConv(convKey, title)

        var added = 0
        for ((s, t, time) in incoming) if (Repo.addIncoming(convKey, s, t, time)) added++

        // 4) 새 메시지면 내 앱 알림 (그 대화방 보고 있으면 생략)
        if (added > 0 && Repo.openConv != convKey) Notifier.show(this, convKey, silent = false)
        Repo.bump()

        // 5) 설정 켜져 있으면 인스타 원래 알림 숨김 (핸들은 이미 저장했음)
        if (replyAction != null && prefs.hideIg) cancelNotification(sbn.key)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap, reason: Int) {
        if (sbn.packageName != IG_PACKAGE) return
        Handles.markRemoved(sbn.key)
    }
}
