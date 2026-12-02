package com.mikopi.dmtest

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Rect
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 1단계(확인용): 인스타 화면 구조를 텍스트로 덤프만 함.
 * 클릭/입력 같은 조작은 전혀 안 함.
 */
class InstaReaderService : AccessibilityService() {

    companion object {
        /** 최근 덤프 5개 (앱 전환하는 순간 화면이 덮어쓰지 않게 여러 개 보관) */
        val dumps = java.util.concurrent.CopyOnWriteArrayList<String>()

        fun isEnabled(ctx: Context): Boolean {
            val enabled = Settings.Secure.getString(
                ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabled.split(':').any { it.startsWith("${ctx.packageName}/") }
        }

        private const val MAX_LINES = 1500
    }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var pendingSince = 0L
    private val run = Runnable { pendingSince = 0L; scan() }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.packageName?.toString() != IG_PACKAGE) return
        val now = System.currentTimeMillis()
        if (pendingSince == 0L) pendingSince = now
        handler.removeCallbacks(run)
        // 화면이 0.7초 멈추면 읽기. 릴스 재생/입력중 표시처럼 계속 바뀌는 화면이면 최대 2초마다 강제로 읽기
        if (now - pendingSince >= 2000) handler.post(run) else handler.postDelayed(run, 700)
    }

    private fun scan() {
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != IG_PACKAGE) return
        try {
            ScreenSync.process(applicationContext, root)
        } catch (_: Exception) {
        }
        dump(root)
    }

    private fun dump(root: AccessibilityNodeInfo) {
        val now = System.currentTimeMillis()

        val sb = StringBuilder()
        val time = SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(Date(now))
        sb.append("# 덤프 $time  (깊이 | 클래스 | id | text | desc | 위치)\n")
        var lines = 0
        val rect = Rect()

        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || lines >= MAX_LINES) return
            val cls = n.className?.toString()?.substringAfterLast('.') ?: "?"
            val id = n.viewIdResourceName?.substringAfter(":id/") ?: ""
            val text = n.text?.toString()?.replace("\n", "⏎") ?: ""
            val desc = n.contentDescription?.toString()?.replace("\n", "⏎") ?: ""
            n.getBoundsInScreen(rect)
            // 텍스트/설명/id 중 하나라도 있는 노드만 기록 (빈 레이아웃은 생략)
            if (text.isNotEmpty() || desc.isNotEmpty() || id.isNotEmpty()) {
                sb.append("  ".repeat(depth.coerceAtMost(20)))
                    .append(depth).append(" | ").append(cls)
                    .append(" | ").append(id)
                    .append(" | ").append(text.take(120))
                    .append(" | ").append(desc.take(120))
                    .append(" | ").append(rect.left).append(',').append(rect.top)
                    .append('-').append(rect.right).append(',').append(rect.bottom)
                    .append('\n')
                lines++
            }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }

        walk(root, 0)
        if (lines >= MAX_LINES) sb.append("... (잘림)\n")
        val dump = sb.toString()
        // 시간 줄 빼고 내용이 같으면 저장 안 함
        if (dumps.firstOrNull()?.substringAfter('\n') == dump.substringAfter('\n')) return
        dumps.add(0, dump)
        while (dumps.size > 5) dumps.removeAt(dumps.size - 1)
        Repo.bump()
    }

    override fun onInterrupt() {}
}
