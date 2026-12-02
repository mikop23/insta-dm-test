package com.mikopi.dmtest

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat

class MainActivity : ComponentActivity() {

    private var openConv by mutableStateOf<String?>(null)
    private var listenerOn by mutableStateOf(false)
    private var hideIg by mutableStateOf(false)
    private var readerOn by mutableStateOf(false)
    private var showDump by mutableStateOf(false)
    private var isResumedNow = false
    private lateinit var prefs: AppPrefs

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Repo.init(this)
        Notifier.ensureChannel(this)
        prefs = AppPrefs(this)
        hideIg = prefs.hideIg
        openConv = savedInstanceState?.getString("open") ?: intent.getStringExtra(Notifier.EXTRA_CONV)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        setContent {
            val dark = isSystemInDarkTheme()
            val ctx = LocalContext.current
            val scheme = when {
                Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(ctx)
                Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(ctx)
                dark -> darkColorScheme()
                else -> lightColorScheme()
            }
            MaterialTheme(colorScheme = scheme) {
                val version by Repo.version.collectAsState()
                val key = openConv
                BackHandler(enabled = key != null) { open(null) }
                BackHandler(enabled = showDump) { showDump = false }
                if (showDump) {
                    DumpScreen(version = version, onBack = { showDump = false }, onShare = { share(it) })
                } else if (key == null) {
                    ConversationListScreen(
                        version = version,
                        listenerOn = listenerOn,
                        hideIg = hideIg,
                        onToggleHide = { hideIg = it; prefs.hideIg = it },
                        onOpenSettings = {
                            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        },
                        readerOn = readerOn,
                        onOpenA11y = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                        onOpenDump = { showDump = true },
                        onOpen = { open(it) },
                    )
                } else {
                    ChatScreen(key = key, version = version, onBack = { open(null) }, onSend = { send(key, it) })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(Notifier.EXTRA_CONV)?.let { open(it) }
    }

    override fun onResume() {
        super.onResume()
        isResumedNow = true
        listenerOn = NotificationManagerCompat.getEnabledListenerPackages(this).contains(packageName)
        readerOn = InstaReaderService.isEnabled(this)
        syncOpen()
    }

    override fun onPause() {
        super.onPause()
        isResumedNow = false
        syncOpen()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("open", openConv)
    }

    private fun open(key: String?) {
        openConv = key
        syncOpen()
    }

    private fun syncOpen() {
        val key = if (isResumedNow) openConv else null
        Repo.openConv = key
        if (key != null) Notifier.cancel(this, key)
    }

    private fun send(key: String, text: String) {
        when (ReplySender.send(this, key, text)) {
            SendResult.SENT -> {}
            SendResult.NO_HANDLE -> fail(text, "답장 핸들이 없어서")
            SendResult.CANCELED -> fail(text, "인스타가 답장 버튼을 만료시켜서")
            SendResult.ERROR -> fail(text, "오류가 나서")
        }
    }

    private fun share(text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(send, "덤프 공유"))
    }

    private fun fail(text: String, why: String) {
        Toast.makeText(this, "$why 못 보냈어. 복사해뒀으니 인스타에서 붙여넣기 해줘", Toast.LENGTH_LONG).show()
        ReplySender.fallback(this, text)
    }
}
