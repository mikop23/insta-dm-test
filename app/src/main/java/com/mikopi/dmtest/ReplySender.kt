package com.mikopi.dmtest

import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import java.util.concurrent.ConcurrentHashMap

enum class SendResult { SENT, NO_HANDLE, CANCELED, ERROR }

object ReplySender {
    private const val ECHO_WINDOW_MS = 3 * 60 * 1000L

    /** 방금 보낸 메시지들 (인스타가 다시 띄우는 에코 알림 걸러내기용) */
    private val recent = ConcurrentHashMap<String, MutableList<Pair<String, Long>>>()

    fun send(ctx: Context, key: String, text: String): SendResult {
        val h = Handles.get(key) ?: return SendResult.NO_HANDLE
        val remoteInputs = h.action.remoteInputs ?: return SendResult.NO_HANDLE

        val fillIn = Intent()
        val results = Bundle()
        for (ri in remoteInputs) if (ri.allowFreeFormInput) results.putCharSequence(ri.resultKey, text)
        RemoteInput.addResultsToIntent(remoteInputs, fillIn, results)
        RemoteInput.setResultsSource(fillIn, RemoteInput.SOURCE_FREE_FORM_INPUT)

        val now = System.currentTimeMillis()
        // send() 전에 등록: 에코 알림이 send() 리턴보다 먼저 올 수 있음
        recent.getOrPut(key) { mutableListOf() }.let { synchronized(it) { it += text to now } }
        return try {
            h.action.actionIntent.send(ctx, 0, fillIn)
            Repo.addOutgoing(key, text, now)
            SendResult.SENT
        } catch (e: PendingIntent.CanceledException) {
            forgetEcho(key, text)
            Handles.remove(key)
            SendResult.CANCELED
        } catch (e: Exception) {
            forgetEcho(key, text)
            SendResult.ERROR
        }
    }

    /** 이 내용이 방금 내가 보낸 거면 true (한 번만 소비) */
    fun consumeEcho(key: String, text: String): Boolean {
        val list = recent[key] ?: return false
        val now = System.currentTimeMillis()
        synchronized(list) {
            list.removeAll { now - it.second > ECHO_WINDOW_MS }
            val i = list.indexOfFirst { it.first == text }
            if (i < 0) return false
            list.removeAt(i)
            return true
        }
    }

    private fun forgetEcho(key: String, text: String) {
        recent[key]?.let { synchronized(it) { it.removeAll { p -> p.first == text } } }
    }

    fun copyToClipboard(ctx: Context, text: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("dm", text))
    }

    /** 대비책: 클립보드 복사 + 인스타 열기 (화면에서 보낼 때만) */
    fun fallback(ctx: Context, text: String) {
        copyToClipboard(ctx, text)
        ctx.packageManager.getLaunchIntentForPackage(IG_PACKAGE)?.let {
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(it)
        }
    }
}
