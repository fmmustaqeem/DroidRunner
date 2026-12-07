package io.github.m96chan.droidrunner.ui

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.ClipboardManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.m96chan.droidrunner.terminal.TerminalService
import io.github.m96chan.droidrunner.runtime.RuntimeInstaller

private val TerminalBackground = Color(0xFF101418)
private val TerminalText = Color.White
private val TerminalInput = Color(0xFF39FF14)
private val TerminalGreen = Color(0xFF75D69C)
private const val TERMINAL_HISTORY_PREFS = "fm_droid_terminal_history"
private const val TERMINAL_HISTORY_KEY = "output_lines"
private const val TERMINAL_LIGHT_THEME_KEY = "light_theme"
private const val TERMINAL_HISTORY_LIMIT = 1200

@Composable
fun TerminalScreen(
    runtime: RuntimeInstaller,
    nativeLibraryDir: String,
    cacheDir: java.io.File,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val historyPrefs = remember(context) {
        context.getSharedPreferences(TERMINAL_HISTORY_PREFS, android.content.Context.MODE_PRIVATE)
    }
    val savedHistory = remember(historyPrefs) {
        historyPrefs.getString(TERMINAL_HISTORY_KEY, null)
            ?.takeIf { it.isNotEmpty() }
            ?.split('\n')
            ?.takeLast(TERMINAL_HISTORY_LIMIT)
            .orEmpty()
    }
    // "Clear screen" only clears this display buffer. The persisted transcript
    // remains intact and is restored the next time the Terminal is opened.
    val lines = remember(historyPrefs) { mutableStateListOf<String>().apply { addAll(savedHistory) } }
    val history = remember(historyPrefs) { mutableStateListOf<String>().apply { addAll(savedHistory) } }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val appendLine: (String) -> Unit = { line ->
        mainHandler.post {
            lines.add(line)
            history.add(line)
            if (lines.size > TERMINAL_HISTORY_LIMIT) {
                repeat(lines.size - TERMINAL_HISTORY_LIMIT) { lines.removeAt(0) }
            }
            if (history.size > TERMINAL_HISTORY_LIMIT) {
                repeat(history.size - TERMINAL_HISTORY_LIMIT) { history.removeAt(0) }
            }
        }
    }
    var input by remember { mutableStateOf(TextFieldValue("")) }
    var status by remember { mutableStateOf("Starting shell…") }
    var sessionGeneration by remember { mutableStateOf(0) }
    var lightTheme by remember { mutableStateOf(historyPrefs.getBoolean(TERMINAL_LIGHT_THEME_KEY, false)) }
    val scroll = rememberScrollState()
    val keyboard = LocalSoftwareKeyboardController.current
    val clipboard = remember(context) { context.getSystemService(ClipboardManager::class.java) }
    var terminalService by remember { mutableStateOf<TerminalService?>(null) }
    val outputListener = remember {
        TerminalService.OutputListener { line ->
            when {
                line.startsWith("Ubuntu shell ready") -> status = "Connected · Ubuntu / PRoot · background service"
                line == "[shell exited]" -> status = "Shell exited"
                line == "[terminal stopped]" -> status = "Stopped"
            }
            appendLine(line)
        }
    }
    val serviceConnection = remember(context, outputListener) {
        object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                val connected = (binder as? TerminalService.LocalBinder)?.getService() ?: return
                terminalService = connected
                connected.addOutputListener(outputListener)
                status = if (connected.isRunning()) {
                    "Connected · Ubuntu / PRoot · background service"
                } else {
                    "Stopped"
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                terminalService = null
                status = "Terminal service reconnecting…"
            }
        }
    }
    val background = if (lightTheme) Color(0xFFF4F6F8) else TerminalBackground
    val outputBackground = if (lightTheme) Color.White else Color(0xFF080B0E)
    val outputText = if (lightTheme) Color(0xFF18212B) else TerminalText
    val commandText = if (lightTheme) Color(0xFF087A24) else TerminalInput
    LaunchedEffect(sessionGeneration, terminalService) {
        if (sessionGeneration > 0) {
            runCatching { terminalService?.startShell() ?: error("Terminal service is not connected.") }
                .onSuccess { status = "Connected · Ubuntu / PRoot · background service" }
                .onFailure {
                    status = "Unable to start: ${it.message}"
                    appendLine(status)
                }
        }
    }

    androidx.compose.runtime.DisposableEffect(context, serviceConnection, outputListener) {
        val intent = Intent(context, TerminalService::class.java)
        runCatching {
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent)
            else context.startService(intent)
        }.onFailure {
            status = "Unable to start terminal service: ${it.message}"
            appendLine(status)
        }
        val bound = runCatching {
            context.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        onDispose {
            terminalService?.removeOutputListener(outputListener)
            if (bound) runCatching { context.unbindService(serviceConnection) }
        }
    }

    LaunchedEffect(history.toList()) {
        historyPrefs.edit()
            .putString(TERMINAL_HISTORY_KEY, history.takeLast(TERMINAL_HISTORY_LIMIT).joinToString("\n"))
            .apply()
    }
    LaunchedEffect(lightTheme) {
        historyPrefs.edit().putBoolean(TERMINAL_LIGHT_THEME_KEY, lightTheme).apply()
    }
    LaunchedEffect(lines.size) {
        scroll.animateScrollTo(scroll.maxValue)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(background)
            .imePadding()
            .navigationBarsPadding()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Linux Terminal", color = TerminalGreen)
            OutlinedButton(onClick = onBack) { Text("Dashboard") }
        }
        Text(status, color = TerminalGreen)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = {
                val text = lines.joinToString("\n")
                if (text.isNotEmpty()) {
                    clipboard.setPrimaryClip(ClipData.newPlainText("Terminal output", text))
                }
            }) { Text("Copy all") }
            OutlinedButton(onClick = {
                val pasted = clipboard.primaryClip
                    ?.takeIf { it.itemCount > 0 }
                    ?.getItemAt(0)
                    ?.coerceToText(context)
                    ?.toString()
                if (!pasted.isNullOrEmpty()) {
                    input = TextFieldValue(input.text + pasted)
                }
            }) { Text("Paste") }
            OutlinedButton(onClick = { lines.clear() }) { Text("Clear screen") }
            OutlinedButton(onClick = { lightTheme = !lightTheme }) {
                Text(if (lightTheme) "Dark" else "Light")
            }
        }
        SelectionContainer {
            Column(
                Modifier.weight(1f).fillMaxWidth().background(outputBackground)
                    .verticalScroll(scroll).padding(8.dp),
            ) {
                lines.forEach { line ->
                    val lineColor = if (line.startsWith("$ ")) commandText else outputText
                    Text(
                        line,
                        color = lineColor,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                textStyle = TextStyle(
                    color = commandText,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.sp,
                ),
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("Ubuntu command") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    val command = input.text
                    if (command.isNotBlank()) {
                        appendLine("$ $command")
                        runCatching { terminalService?.send(command) ?: error("Terminal service is not connected.") }
                            .onFailure { appendLine("[send error] ${it.message}") }
                        input = TextFieldValue("")
                    }
                    keyboard?.hide()
                }),
            )
            Button(onClick = {
                val command = input.text
                if (command.isNotBlank()) {
                    appendLine("$ $command")
                    runCatching { terminalService?.send(command) ?: error("Terminal service is not connected.") }
                        .onFailure { appendLine("[send error] ${it.message}") }
                    input = TextFieldValue("")
                }
            }) { Text("Run") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (status == "Stopped" || status.startsWith("Unable to start") || status == "Shell exited") {
                Button(onClick = {
                    status = "Starting shell…"
                    sessionGeneration += 1
                }) { Text("Start Shell") }
            } else {
                OutlinedButton(onClick = {
                    runCatching { terminalService?.stopShell() ?: error("Terminal service is not connected.") }
                        .onFailure { appendLine("[stop error] ${it.message}") }
                    status = "Stopped"
                }) { Text("Stop shell") }
            }
        }
    }
}
