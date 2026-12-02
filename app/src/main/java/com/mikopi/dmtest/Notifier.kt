package com.mikopi.dmtest

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput

object Notifier {
    const val CHANNEL = "dm"
    const val EXTRA_CONV = "conv"
    const val KEY_TEXT = "reply_text"

    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "DM", NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }

    private fun canNotify(ctx: Context) =
        Build.VERSION.SDK_INT < 33 ||
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun id(key: String) = key.hashCode()

    /** 대화방별 알림 (최근 메시지 + 바로 답장 버튼). silent=true면 소리 없이 내용만 갱신 */
    fun show(ctx: Context, key: String, silent: Boolean) {
        if (!canNotify(ctx)) return
        ensureChannel(ctx)
        val title = Repo.title(key) ?: "DM"
        val me = Person.Builder().setName("나").build()
        val style = NotificationCompat.MessagingStyle(me)
        val msgs = Repo.messages(key, limit = 8)
        val isGroup = msgs.any { !it.outgoing && it.sender != title }
        if (isGroup) style.setConversationTitle(title).setGroupConversation(true)
        for (m in msgs) {
            val p = if (m.outgoing) null else Person.Builder().setName(m.sender).build()
            style.addMessage(m.text.ifEmpty { "📷 사진" }, m.time, p)
        }

        val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val openPi = PendingIntent.getActivity(
            ctx, id(key),
            Intent(ctx, MainActivity::class.java)
                .putExtra(EXTRA_CONV, key)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val replyPi = PendingIntent.getBroadcast(
            ctx, id(key),
            Intent(ctx, ReplyReceiver::class.java).putExtra(EXTRA_CONV, key),
            PendingIntent.FLAG_UPDATE_CURRENT or mutable
        )
        val reply = NotificationCompat.Action.Builder(android.R.drawable.ic_menu_send, "답장", replyPi)
            .addRemoteInput(RemoteInput.Builder(KEY_TEXT).setLabel("메시지").build())
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .build()

        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setStyle(style)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(openPi)
            .setAutoCancel(true)
            .addAction(reply)
            .setSilent(silent)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(id(key), n)
        } catch (_: SecurityException) {
        }
    }

    fun showFailed(ctx: Context, key: String, text: String) {
        if (!canNotify(ctx)) return
        val openIg = ctx.packageManager.getLaunchIntentForPackage(IG_PACKAGE)
        val pi = openIg?.let {
            PendingIntent.getActivity(ctx, id(key) + 1, it, PendingIntent.FLAG_IMMUTABLE)
        }
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("${Repo.title(key) ?: "DM"}에게 전송 실패")
            .setContentText("복사해뒀어. 인스타에서 붙여넣기 해줘: $text")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(id(key), n)
        } catch (_: SecurityException) {
        }
    }

    fun cancel(ctx: Context, key: String) = NotificationManagerCompat.from(ctx).cancel(id(key))
}

/** 내 앱 알림의 '답장'으로 보낸 메시지 처리 */
class ReplyReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val key = intent.getStringExtra(Notifier.EXTRA_CONV) ?: return
        val text = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(Notifier.KEY_TEXT)?.toString()?.trim()
        if (text.isNullOrEmpty()) return
        Repo.init(ctx)
        if (ReplySender.send(ctx, key, text) == SendResult.SENT) {
            Notifier.show(ctx, key, silent = true) // 보낸 메시지 포함해서 알림 갱신
        } else {
            ReplySender.copyToClipboard(ctx, text)
            Notifier.showFailed(ctx, key, text)
        }
    }
}
