package com.mikopi.dmtest

import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val timeFmt = SimpleDateFormat("a h:mm", Locale.KOREA)
private val dateFmt = SimpleDateFormat("M월 d일", Locale.KOREA)

fun fmtTime(t: Long): String {
    if (t <= 0) return ""
    val a = Calendar.getInstance().apply { timeInMillis = t }
    val b = Calendar.getInstance()
    val sameDay = a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
        a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)
    return if (sameDay) timeFmt.format(Date(t)) else dateFmt.format(Date(t))
}

// ───────────── 대화 목록 ─────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationListScreen(
    version: Int,
    listenerOn: Boolean,
    hideIg: Boolean,
    onToggleHide: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    readerOn: Boolean,
    onOpenA11y: () -> Unit,
    onOpenDump: () -> Unit,
    onOpen: (String) -> Unit,
) {
    val convs = remember(version) { Repo.conversations() }
    var toDelete by remember { mutableStateOf<Conversation?>(null) }
    Scaffold(topBar = { TopAppBar(title = { Text("DM", fontWeight = FontWeight.Bold) }) }) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize()) {
            if (!listenerOn) item {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("알림 접근 권한이 꺼져 있어", fontWeight = FontWeight.Bold)
                        Text("켜야 인스타 DM을 받아올 수 있어", fontSize = 14.sp)
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = onOpenSettings) { Text("설정 열기") }
                    }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("인스타 원래 알림 숨기기", fontSize = 15.sp)
                        Text(
                            "이 앱 알림만 보이게 (실험 기능)",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = hideIg, onCheckedChange = onToggleHide)
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("인스타 화면 읽기 (실험)", fontSize = 15.sp)
                        Text(
                            if (readerOn) "켜짐 · 인스타 대화방 열고 덤프 확인" else "꺼짐 · 접근성 설정에서 켜야 해",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(onClick = onOpenA11y) { Text("설정") }
                    TextButton(onClick = onOpenDump) { Text("덤프") }
                }
                HorizontalDivider()
            }
            if (convs.isEmpty()) item {
                Text(
                    "아직 받은 DM이 없어.\n인스타 DM 알림이 오면 여기에 대화방이 생겨.",
                    modifier = Modifier.padding(24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(convs, key = { it.key }) { c ->
                ConversationRow(
                    c,
                    canReply = Handles.get(c.key) != null,
                    onClick = { onOpen(c.key) },
                    onLongClick = { toDelete = c },
                )
            }
        }
    }

    toDelete?.let { c ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("대화방 삭제") },
            text = { Text("'${c.title}' 대화 기록을 이 앱에서 지울까? (인스타 DM은 그대로야)") },
            confirmButton = {
                TextButton(onClick = { Repo.deleteConv(c.key); toDelete = null }) { Text("삭제") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("취소") } },
        )
    }
}

@Composable
private fun Avatar(name: String, size: Int = 52) {
    Box(
        Modifier.size(size.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.take(1),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            fontWeight = FontWeight.Bold,
            fontSize = (size / 2.4).sp,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationRow(c: Conversation, canReply: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(c.title)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                c.title,
                fontWeight = if (c.unread > 0) FontWeight.Bold else FontWeight.Medium,
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                c.lastText ?: "",
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (c.unread > 0) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(fmtTime(c.lastTime), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!canReply) Text("답장불가 ", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                if (c.unread > 0) Badge { Text("${c.unread}") }
            }
        }
    }
}

// ───────────── 채팅방 ─────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    key: String,
    version: Int,
    onBack: () -> Unit,
    onSend: (String) -> Unit,
) {
    val title = remember(version, key) { Repo.title(key) ?: "DM" }
    val msgs = remember(version, key) { Repo.messages(key) }
    val canReply = remember(version, key) { Handles.get(key) != null }
    var input by rememberSaveable(key) { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(key, version) { Repo.markRead(key) }
    LaunchedEffect(key, msgs.size) {
        if (msgs.isNotEmpty()) listState.animateScrollToItem(msgs.size - 1)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
                    }
                },
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Avatar(title, size = 36)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(title, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (canReply) "답장 가능" else "답장 불가 · 새 DM이 오면 가능",
                                fontSize = 12.sp,
                                color = if (canReply) MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 2.dp) {
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text(if (canReply) "메시지 입력" else "보내면 복사 후 인스타가 열려") },
                        shape = RoundedCornerShape(24.dp),
                        maxLines = 5,
                    )
                    IconButton(
                        onClick = {
                            val t = input.trim()
                            if (t.isNotEmpty()) {
                                onSend(t)
                                input = ""
                            }
                        },
                        enabled = input.isNotBlank(),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "보내기")
                    }
                }
            }
        },
    ) { pad ->
        LazyColumn(
            state = listState,
            modifier = Modifier.padding(pad).fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(msgs, key = { it.id }) { m -> Bubble(m, showSender = !m.outgoing && m.sender != title) }
        }
    }
}

@Composable
private fun Bubble(m: Message, showSender: Boolean) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (m.outgoing) Arrangement.End else Arrangement.Start,
    ) {
        Column(horizontalAlignment = if (m.outgoing) Alignment.End else Alignment.Start) {
            if (showSender) Text(
                m.sender,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, bottom = 2.dp),
            )
            if (m.media != null) MediaThumb(m.media)
            if (m.text.isNotEmpty()) Surface(
                color = if (m.outgoing) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceVariant,
                contentColor = if (m.outgoing) MaterialTheme.colorScheme.onPrimary
                else MaterialTheme.colorScheme.onSurfaceVariant,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.widthIn(max = 280.dp),
            ) {
                Text(m.text, modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp), fontSize = 15.sp)
            }
            Text(
                fmtTime(m.time),
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 1.dp),
            )
        }
    }
}


// ───────────── 덤프 확인 화면 ─────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DumpScreen(version: Int, onBack: () -> Unit, onShare: (String) -> Unit) {
    val dumps = remember(version) { InstaReaderService.dumps.toList() }
    var idx by remember { mutableStateOf(0) }
    val cur = dumps.getOrNull(idx)
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
                    }
                },
                title = { Text("인스타 화면 덤프") },
                actions = { TextButton(onClick = { cur?.let(onShare) }, enabled = cur != null) { Text("공유") } },
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            Row(Modifier.padding(horizontal = 8.dp)) {
                dumps.forEachIndexed { i, d ->
                    TextButton(onClick = { idx = i }) {
                        Text(
                            d.lineSequence().first().removePrefix("# 덤프 ").take(8),
                            fontWeight = if (i == idx) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }
            val syncLog = remember(version) { ScreenSync.log.toList() }
            Text("동기화 로그", fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 12.dp))
            Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                if (syncLog.isEmpty()) Text("(아직 없음)", fontSize = 12.sp)
                syncLog.take(8).forEach { Text(it, fontSize = 11.sp) }
            }
            HorizontalDivider()
            if (cur == null) {
                Text(
                    "아직 덤프가 없어.\n인스타에서 DM 대화방을 열고 메시지가 보이는 상태로 잠깐 있다가 돌아와.",
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                LazyColumn(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
                    items(cur.lines()) { line ->
                        Text(
                            line,
                            fontSize = 10.sp,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}


@Composable
private fun MediaThumb(path: String) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val bmp by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(null, path) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(path, o)
            var sample = 1
            while (o.outWidth / sample > 800) sample *= 2
            android.graphics.BitmapFactory.decodeFile(
                path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
            )
        }
    }
    bmp?.let {
        androidx.compose.foundation.Image(
            bitmap = it.asImageBitmap(),
            contentDescription = "미리보기",
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier
                .width(200.dp)
                .height((200f * it.height / it.width.coerceAtLeast(1)).coerceIn(80f, 360f).dp)
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = {
                    // 탭하면 인스타 열기 (릴스/게시물은 인스타에서 봐야 함)
                    ctx.packageManager.getLaunchIntentForPackage(IG_PACKAGE)?.let { i -> ctx.startActivity(i) }
                }),
        )
        Spacer(Modifier.height(4.dp))
    }
}
