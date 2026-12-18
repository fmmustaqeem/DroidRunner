package io.github.m96chan.droidrunner.ui

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.m96chan.droidrunner.ui.theme.BtopColors

/** Local-only Wakil Workflow registry/template/history. It does not execute external actions. */
@Composable
fun WorkflowWorkspaceScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("wakil_workflows", Context.MODE_PRIVATE) }
    var tab by remember { mutableStateOf("Home") }
    var appName by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var workflowName by remember { mutableStateOf("") }
    var stage by remember { mutableStateOf("") }
    var source by remember { mutableStateOf("Notes") }
    var destination by remember { mutableStateOf("Files") }
    var message by remember { mutableStateOf("") }
    var revision by remember { mutableIntStateOf(0) }
    val stages = remember { mutableStateListOf<String>() }
    fun read(key: String) = runCatching { JSONArray(prefs.getString(key, "[]")) }.getOrElse { JSONArray() }
    fun appNames(): List<String> = (0 until read("apps").length()).mapNotNull { read("apps").optJSONObject(it)?.optString("name") }.ifEmpty { listOf("Notes", "Files") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Wakil Workflow", style = MaterialTheme.typography.headlineSmall, color = BtopColors.Text)
            OutlinedButton(onClick = onClose) { Text("Back") }
        }
        Text("Local-first · Manual approval · No external actions", color = BtopColors.Dim)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("Home", "Workflows", "Apps", "Admin", "Logs").forEach { OutlinedButton(onClick = { tab = it }) { Text(it) } }
        }
        when (tab) {
            "Home" -> {
                Text("Saved workflows: " + read("workflows").length() + " · Apps: " + read("apps").length() + " · Audit entries: " + read("run_logs").length())
                Text("Workflow plans are saved locally. Recording a run does not execute stages or launch other apps.")
                Button(onClick = { tab = "Workflows" }) { Text("Create workflow") }
                Button(onClick = { tab = "Apps" }) { Text("Manage app library") }
            }
            "Apps" -> {
                Text("Registered apps", style = MaterialTheme.typography.titleLarge)
                (0 until read("apps").length()).forEach { i ->
                    val item = read("apps").optJSONObject(i) ?: JSONObject()
                    Text(item.optString("name") + " · " + item.optString("category") + " · " + item.optString("status"))
                }
                Button(onClick = { tab = "Admin" }) { Text("Add app") }
            }
            "Admin" -> {
                OutlinedTextField(appName, { appName = it }, label = { Text("App name") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(category, { category = it }, label = { Text("Category") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(url, { url = it }, label = { Text("Optional HTTPS URL") }, modifier = Modifier.fillMaxWidth())
                Button(onClick = {
                    val n = appName.trim(); val u = url.trim(); val all = read("apps")
                    when {
                        n.isEmpty() -> message = "App name is required."
                        u.isNotEmpty() && (!u.startsWith("https://", true) || android.net.Uri.parse(u).host.isNullOrBlank()) -> message = "Enter a valid HTTPS URL or leave blank."
                        (0 until all.length()).any { all.optJSONObject(it)?.optString("name").equals(n, true) } -> message = "App already exists."
                        else -> { all.put(JSONObject().put("name", n).put("category", category.ifBlank { "General" }).put("url", u).put("status", "MANUAL ONLY")); prefs.edit().putString("apps", all.toString()).apply(); appName = ""; category = ""; url = ""; message = "App saved locally."; revision++ }
                    }
                }) { Text("Save app") }
                Text("Registry entries are informational only. They do not grant account access or connector permissions.")
            }
            "Workflows" -> {
                OutlinedTextField(workflowName, { workflowName = it }, label = { Text("Workflow name") }, modifier = Modifier.fillMaxWidth())
                Text("Source: " + source); Row { appNames().forEach { OutlinedButton(onClick = { source = it }) { Text(it) } } }
                Text("Destination: " + destination); Row { appNames().forEach { OutlinedButton(onClick = { destination = it }) { Text(it) } } }
                OutlinedTextField(stage, { stage = it }, label = { Text("Stage description") }, modifier = Modifier.fillMaxWidth())
                Button(onClick = { if (stage.isNotBlank()) { stages.add(stage.trim()); stage = "" } }) { Text("Add stage") }
                stages.forEachIndexed { index, value -> Text((index + 1).toString() + ". " + value) }
                Button(onClick = {
                    if (workflowName.isBlank() || stages.isEmpty()) message = "Enter a name and at least one stage."
                    else { val all = read("workflows"); val item = JSONObject().put("name", workflowName.trim()).put("source", source).put("destination", destination).put("stages", JSONArray(stages.toList())); val old = (0 until all.length()).firstOrNull { all.optJSONObject(it)?.optString("name") == workflowName.trim() }; if (old == null) all.put(item) else all.put(old, item); prefs.edit().putString("workflows", all.toString()).apply(); message = "Workflow saved locally; not executed."; revision++ }
                }) { Text("Save workflow") }
                Button(onClick = { stages.clear() }) { Text("Clear stages") }
                (0 until read("workflows").length()).forEach { i -> val w = read("workflows").optJSONObject(i) ?: JSONObject(); Text(w.optString("name") + " · " + w.optString("source") + " → " + w.optString("destination")) }
            }
            "Logs" -> {
                Text("Run history records metadata only; it does not run workflow steps.")
                (0 until read("run_logs").length()).reversed().forEach { i -> val item = read("run_logs").optJSONObject(i) ?: JSONObject(); Text(item.optString("time") + " · " + item.optString("name") + " · " + item.optString("status")) }
                Button(onClick = {
                    if (stages.isEmpty()) message = "Add at least one stage first."
                    else { val all = read("run_logs"); all.put(JSONObject().put("time", System.currentTimeMillis().toString()).put("name", workflowName.ifBlank { "Untitled workflow" }).put("status", "RECORDED ONLY").put("source", source).put("destination", destination).put("stageCount", stages.size)); prefs.edit().putString("run_logs", all.toString()).apply(); message = "Audit entry recorded; nothing executed."; revision++ }
                }) { Text("Record test run") }
            }
        }
        if (message.isNotEmpty()) Text(message, color = BtopColors.Cyan)
        if (revision < 0) Text("")
    }
}