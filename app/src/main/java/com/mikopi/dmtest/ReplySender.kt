package com.mikopi.dmtest

import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast

object ReplySender {

    /** 저장해둔 답장 버튼에 텍스트를 넣어 실행. true = 인텐트 전달 성공 (실제 전송 여부는 인스타에서 확인 필요) */
    fun send(ctx: Context, h: ReplyHandle, text: String): Boolean {
        val fillIn = Intent()
        val results = Bundle()
        for (ri in h.remoteInputs) {
            if (ri.allowFreeFormInput) results.putCharSequence(ri.resultKey, text)
        }
        RemoteInput.addResultsToIntent(h.remoteInputs, fillIn, results)
        RemoteInput.setResultsSource(fillIn, RemoteInput.SOURCE_FREE_FORM_INPUT)

        val state = if (h.removedAt == null) "알림 살아있음"
        else "알림 삭제 ${(System.currentTimeMillis() - h.removedAt!!) / 1000}초 후, 사유: ${h.removeReason}"

        return try {
            h.action.actionIntent.send(ctx, 0, fillIn)
            ReplyStore.log("✅ 인텐트 전달 성공 → ${h.title} [$state] : $text")
            ReplyStore.addMessage(
                ChatMsg(h.convKey, "나", text, System.currentTimeMillis(), outgoing = true)
            )
            true
        } catch (e: PendingIntent.CanceledException) {
            ReplyStore.log("❌ 인텐트 취소됨 → ${h.title} [$state]")
            fallback(ctx, text)
            false
        } catch (e: Exception) {
            ReplyStore.log("❌ 오류 ${e.javaClass.simpleName}: ${e.message} [$state]")
            fallback(ctx, text)
            false
        }
    }

    /** 대비책: 클립보드 복사 + 인스타 앱 열기 */
    private fun fallback(ctx: Context, text: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("dm", text))
        Toast.makeText(ctx, "복사했어. 인스타에서 붙여넣기 해줘", Toast.LENGTH_LONG).show()
        ctx.packageManager.getLaunchIntentForPackage(DmListenerService.IG_PACKAGE)?.let {
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(it)
        }
    }
}
