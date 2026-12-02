package com.mikopi.dmtest

import android.content.Context
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 인스타 DM 대화방 화면에 보이는 메시지를 읽어서 DB에 합침 (읽기만 함).
 *
 * 규칙 (덤프로 확인):
 *  - 상대 메시지: 왼쪽(x < 화면폭 20%)에서 시작
 *  - 내 메시지: 오른쪽 끝(x > 화면폭 95%)에 붙음
 *  - 답장 인용문, '회원님이 보낸 답장', '두 번 누르세요', 읽음 표시, 시간 구분선은 제외
 *  - 화면엔 시간이 없으므로 DB 마지막 메시지들과 순서를 맞춰서 그 뒤만 새로 넣음
 *  - 대화방 맨 아래(최신)를 보고 있을 때만 동기화
 */
object ScreenSync {
    private const val P = "com.instagram.android:id/"

    private val SKIP_IDS = setOf(
        "context_reply_context_message_container",   // 답장 인용 원문
        "direct_context_reply_context_info_text_view", // '회원님이 보낸 답장'
        "pills_view_container",
        "message_pills_container",
        "message_content_shortcut_buttons_container",
    )

    data class Item(val outgoing: Boolean, val text: String, val top: Int, val comparable: Boolean)

    /** 디버깅용: 최근 동기화 결과 */
    val log = java.util.concurrent.CopyOnWriteArrayList<String>()
    private fun note(msg: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.KOREA).format(java.util.Date())
        if (log.firstOrNull()?.substringAfter(' ') == msg) return
        log.add(0, "$t $msg")
        while (log.size > 30) log.removeAt(log.size - 1)
        Repo.bump()
    }

    fun process(ctx: Context, root: AccessibilityNodeInfo) {
        val list = root.findAccessibilityNodeInfosByViewId(P + "message_list").firstOrNull() ?: return
        val titleNode = root.findAccessibilityNodeInfosByViewId(P + "header_title").firstOrNull()
        val title = (titleNode?.text ?: titleNode?.contentDescription)
            ?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        if (title == null) { note("❌ 대화방 이름(header_title) 못 찾음"); return }

        val rootRect = Rect().also { root.getBoundsInScreen(it) }
        val listRect = Rect().also { list.getBoundsInScreen(it) }
        val w = rootRect.width().takeIf { it > 0 } ?: return

        val items = mutableListOf<Item>()
        var seenState = false
        var maxBottom = 0
        val r = Rect()

        fun add(outgoing: Boolean, text: String, comparable: Boolean) {
            items += Item(outgoing, text, r.top, comparable)
            if (r.bottom > maxBottom) maxBottom = r.bottom
        }

        fun direction(): Boolean? = when {
            r.left < w * 0.2 -> false              // 상대
            r.right >= w * 0.95 && r.left > w * 0.25 -> true // 나
            else -> null
        }

        fun walk(n: AccessibilityNodeInfo?) {
            if (n == null) return
            val id = n.viewIdResourceName?.removePrefix(P)
            if (id == "seen_state_text") { seenState = true; return }
            if (id != null && id in SKIP_IDS) return
            n.getBoundsInScreen(r)

            // 사진/동영상/공유 게시물
            if (id == "media_container") {
                val desc = n.contentDescription?.toString().orEmpty()
                if (desc.isNotEmpty()) {
                    val text = when {
                        "동영상" in desc -> "🎬 동영상"
                        "사진" in desc -> "📷 사진"
                        else -> "📎 $desc"
                    }
                    add(desc.startsWith("회원님"), text, comparable = false)
                }
                return
            }
            if (id == "reel_share_item_view" || id == "message_content_portrait_xma_container") {
                direction()?.let { add(it, "📎 공유한 릴스/게시물", comparable = false) }
                return
            }

            val cls = n.className?.toString().orEmpty()
            val raw = n.text?.toString()
            if (cls.endsWith("TextView") && !raw.isNullOrBlank()) {
                val t = Repo.cleanText(raw)
                val fullWidth = r.left <= 5 && r.right >= w - 5 // 시간 구분선
                if (t.isNotEmpty() && !fullWidth && "두 번 누르세요" !in t) {
                    direction()?.let { add(it, t, comparable = true) }
                }
                return
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(list)
        if (items.isEmpty()) { note("❌ [$title] 메시지 0개 읽힘 (위치 판정 실패?) 화면폭=$w"); return }

        // 맨 아래(최신)를 보고 있을 때만
        val atBottom = seenState || maxBottom >= listRect.bottom - 200
        if (!atBottom) {
            note("⏸ [$title] 맨 아래 아님 (마지막=$maxBottom, 목록끝=${listRect.bottom}) → 건너뜀")
            return
        }

        items.sortBy { it.top }
        Repo.init(ctx)
        val found = Repo.findKeyByTitle(title)
        val key = found ?: "title:$title".also { Repo.upsertConv(it, title) }

        val newOnes = findNew(items, Repo.messages(key, limit = 40))
        val summary = items.joinToString(" / ") { (if (it.outgoing) "나:" else "상대:") + it.text.take(10) }
        note(
            "✅ [$title] ${if (found == null) "새 대화방" else "기존 대화방"} · 화면 ${items.size}개 · 새로 ${newOnes.size}개\n   화면: $summary"
        )
        if (newOnes.isEmpty()) return
        val base = System.currentTimeMillis()
        newOnes.forEachIndexed { i, it ->
            Repo.addFromScreen(key, it.outgoing, if (it.outgoing) "나" else title, it.text, base + i)
        }
    }

    private fun comparableDb(m: Message) =
        m.media == null && !m.text.endsWith("보냈습니다") && !m.text.startsWith("📎") &&
            !m.text.startsWith("📷") && !m.text.startsWith("🎬")

    /** 화면 목록 중 DB에 아직 없는 '뒤쪽' 메시지들 */
    private fun findNew(screen: List<Item>, db: List<Message>): List<Item> {
        val dbComp = db.filter(::comparableDb).map { it.outgoing to it.text }
        val compIdx = screen.indices.filter { screen[it].comparable }
        val scrComp = compIdx.map { screen[it].outgoing to screen[it].text }

        if (dbComp.isEmpty()) return if (db.isEmpty()) screen else screen.filter { s ->
            db.none { it.outgoing == s.outgoing && it.text == s.text }
        }

        // 화면 메시지 중 DB 마지막 메시지들(최대 3개)과 연속으로 일치하는 가장 뒤쪽 지점 찾기
        for (e in scrComp.indices.reversed()) {
            val need = minOf(e + 1, dbComp.size, 3)
            val match = (0 until need).all { i -> scrComp[e - i] == dbComp[dbComp.size - 1 - i] }
            if (match) return screen.subList(compIdx[e] + 1, screen.size)
        }
        // 겹치는 지점이 없으면 보수적으로: 최근 DB에 없는 것만
        val dbSet = db.map { it.outgoing to it.text }.toSet()
        return screen.filter { (it.outgoing to it.text) !in dbSet }
    }
}
