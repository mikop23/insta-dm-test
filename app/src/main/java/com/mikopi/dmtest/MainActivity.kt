package com.mikopi.dmtest

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** 테스트용 화면: 대화(핸들) 고르기 → 텍스트 입력 → 보내기, 아래에 메시지/로그 표시 */
class MainActivity : Activity() {

    private lateinit var permText: TextView
    private lateinit var convGroup: RadioGroup
    private lateinit var input: EditText
    private lateinit var msgText: TextView
    private lateinit var logText: TextView
    private var selectedKey: String? = null

    private val refresh: () -> Unit = { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (12 * resources.displayMetrics.density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        root.addView(TextView(this).apply {
            text = "DM 핸들 테스트"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 0, 0, pad)
        })

        permText = TextView(this)
        root.addView(permText)
        root.addView(Button(this).apply {
            text = "알림 접근 권한 설정 열기"
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
        })

        root.addView(header("대화 (답장 핸들)"))
        convGroup = RadioGroup(this)
        convGroup.setOnCheckedChangeListener { g, id ->
            selectedKey = g.findViewById<RadioButton>(id)?.tag as? String
        }
        root.addView(convGroup)

        input = EditText(this).apply { hint = "보낼 메시지" }
        root.addView(input, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(Button(this).apply {
            text = "보내기"
            setOnClickListener { onSend() }
        })

        root.addView(header("메시지 기록"))
        msgText = TextView(this)
        root.addView(msgText)

        root.addView(header("로그"))
        logText = TextView(this).apply { textSize = 12f }
        root.addView(logText)

        val scroll = ScrollView(this).apply { addView(root) }
        // 안드로이드 15+ edge-to-edge: 상단바/하단바/키보드 영역만큼 여백
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val b = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            v.setPadding(b.left, b.top, b.right, b.bottom)
            insets
        }
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        ReplyStore.addListener(refresh)
        render()
    }

    override fun onPause() {
        super.onPause()
        ReplyStore.removeListener(refresh)
    }

    private fun onSend() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        val h = selectedKey?.let { ReplyStore.handles[it] }
        if (h == null) {
            ReplyStore.log("대화를 먼저 골라줘")
            return
        }
        if (ReplySender.send(this, h, text)) input.setText("")
    }

    private fun render() {
        val enabled = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        permText.text = if (enabled) "✅ 알림 접근 허용됨" else "⚠️ 알림 접근 권한 필요"

        // 대화 목록
        convGroup.setOnCheckedChangeListener(null)
        convGroup.clearCheck() // 이전 선택 id가 남아있으면 새 버튼 체크가 바로 풀리는 버그 방지
        convGroup.removeAllViews()
        for (h in ReplyStore.handles.values.sortedByDescending { it.capturedAt }) {
            val status = if (h.removedAt == null) "알림 있음"
            else "알림 삭제됨 ${ReplyStore.time(h.removedAt!!)} (${h.removeReason})"
            val rb = RadioButton(this).apply {
                id = h.convKey.hashCode()
                tag = h.convKey
                text = "${h.title}  ·  핸들 ${ReplyStore.time(h.capturedAt)}  ·  $status"
            }
            convGroup.addView(rb)
        }
        selectedKey?.let { key ->
            if (ReplyStore.handles.containsKey(key)) convGroup.check(key.hashCode())
        }
        convGroup.setOnCheckedChangeListener { g, id ->
            selectedKey = g.findViewById<RadioButton>(id)?.tag as? String
        }

        // 선택한 대화의 메시지
        val msgs = synchronized(ReplyStore.messages) {
            ReplyStore.messages.filter { selectedKey == null || it.convKey == selectedKey }
        }.sortedBy { it.time }
        msgText.text = if (msgs.isEmpty()) "(없음)" else msgs.joinToString("\n") {
            val who = if (it.outgoing) "나 →" else "${it.sender}:"
            "${ReplyStore.time(it.time)} $who ${it.text}"
        }

        logText.text = synchronized(ReplyStore.logs) { ReplyStore.logs.joinToString("\n") }
    }

    private fun header(t: String) = TextView(this).apply {
        text = t
        textSize = 16f
        setTypeface(typeface, Typeface.BOLD)
        setPadding(0, 32, 0, 8)
    }
}
