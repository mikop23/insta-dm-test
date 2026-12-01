package com.mikopi.dmtest

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat

class DmListenerService : NotificationListenerService() {

    companion object {
        const val IG_PACKAGE = "com.instagram.android"
    }

    override fun onListenerConnected() {
        ReplyStore.log("알림 리스너 연결됨")
    }

    override fun onListenerDisconnected() {
        ReplyStore.log("알림 리스너 연결 끊김")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != IG_PACKAGE) return
        val n = sbn.notification
        // 묶음 요약 알림은 건너뜀 (개별 대화 알림만 처리)
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val extras = n.extras
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        val title = (style?.conversationTitle
            ?: extras.getCharSequence(Notification.EXTRA_TITLE))?.toString() ?: "(제목 없음)"
        // 대화 구분 키: 인스타가 shortcutId를 주면 그걸, 없으면 제목(상대 이름)
        val convKey = n.shortcutId ?: title

        // 1) 답장 버튼(자유 입력 RemoteInput 달린 Action) 찾아서 저장
        val replyAction = n.actions?.firstOrNull { a ->
            a.remoteInputs?.any { it.allowFreeFormInput } == true
        }
        if (replyAction != null) {
            val isNew = ReplyStore.handles[convKey] == null
            ReplyStore.handles[convKey] = ReplyHandle(
                convKey = convKey,
                title = title,
                action = replyAction,
                remoteInputs = replyAction.remoteInputs,
                capturedAt = System.currentTimeMillis(),
                notificationKey = sbn.key,
            )
            ReplyStore.log("답장 핸들 ${if (isNew) "저장" else "갱신"}: $title")
        } else {
            ReplyStore.log("답장 버튼 없는 알림: $title / ${extras.getCharSequence(Notification.EXTRA_TEXT)}")
        }

        // 2) 메시지 내용 저장
        if (style != null) {
            for (m in style.messages) {
                val text = m.text?.toString() ?: continue
                val sender = m.person?.name?.toString()
                if (sender == null) {
                    // person == null 은 '나'가 보낸 메시지 (알림 에코) → 내 앱 기록엔 안 넣음
                    ReplyStore.log("에코 무시(내 메시지): $text")
                    continue
                }
                ReplyStore.addMessage(ChatMsg(convKey, sender, text, m.timestamp, outgoing = false))
            }
        } else {
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return
            ReplyStore.addMessage(ChatMsg(convKey, title, text, sbn.postTime, outgoing = false))
        }
    }

    override fun onNotificationRemoved(
        sbn: StatusBarNotification,
        rankingMap: RankingMap,
        reason: Int,
    ) {
        if (sbn.packageName != IG_PACKAGE) return
        val h = ReplyStore.handles.values.firstOrNull { it.notificationKey == sbn.key } ?: return
        // 핵심: 핸들을 지우지 않고 '삭제됨' 표시만 함
        h.removedAt = System.currentTimeMillis()
        h.removeReason = reasonName(reason)
        ReplyStore.log("알림 사라짐: ${h.title} (사유: ${h.removeReason}) → 핸들은 유지")
    }

    private fun reasonName(r: Int) = when (r) {
        REASON_CLICK -> "알림 탭"
        REASON_CANCEL -> "내가 스와이프로 지움"
        REASON_CANCEL_ALL -> "모두 지우기"
        REASON_APP_CANCEL -> "인스타가 지움(앱에서 읽음 등)"
        REASON_APP_CANCEL_ALL -> "인스타가 전부 지움"
        REASON_GROUP_SUMMARY_CANCELED -> "묶음 알림 지워짐"
        REASON_TIMEOUT -> "시간 초과"
        else -> "기타($r)"
    }
}
