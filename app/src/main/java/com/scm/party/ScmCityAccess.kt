package com.scm.party

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

private suspend fun cityAccess(token: String, mode: String? = null): JSONObject =
    request("/api/city/access", token, mode != null, mode?.let { JSONObject().put("mode", it) })

@Composable internal fun ScmCityHomeCard(token: String, open: () -> Unit) {
    var allowed by remember(token) { mutableStateOf(false) }
    LaunchedEffect(token) {
        try { allowed = cityAccess(token).optBoolean("allowed") }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { allowed = false }
    }
    ScmActionTile("SCM City", if (allowed) "Альфа-тест · подготовка игры" else "В разработке", R.drawable.ic_scm_settings) {
        if (allowed) open()
    }
}

@Composable internal fun ScmCityAccessPanel(token: String, manage: Boolean) {
    var status by remember(token) { mutableStateOf<JSONObject?>(null) }
    var error by remember(token) { mutableStateOf("") }
    var busy by remember(token) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    suspend fun load(mode: String? = null) {
        busy = true
        error = ""
        try { status = cityAccess(token, mode) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { status = null; error = "Не удалось проверить доступ SCM City" }
        finally { busy = false }
    }
    LaunchedEffect(token) { load() }
    ScmSection("SCM City", "Нативная игра в разработке")
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (error.isNotBlank()) ScmBanner(error, true)
    val current = status
    if (current != null) {
        Text(if (current.optBoolean("allowed")) "Доступ разрешён. Игровой движок ещё не готов." else "В разработке")
        if (!manage && current.optBoolean("allowed")) {
            val context = androidx.compose.ui.platform.LocalContext.current
            ScmButton({ context.startActivity(android.content.Intent(context, ScmCityActivity::class.java)) }, Modifier.fillMaxWidth()) { Text("Запустить альфа-тест") }
        }
        if (manage && current.optBoolean("can_manage")) {
            for ((mode, label) in listOf("off" to "Выключено", "admins" to "Администраторы", "all" to "Все пользователи")) {
                Row(Modifier.fillMaxWidth().padding(4.dp)) {
                    RadioButton(selected = current.optString("mode") == mode, enabled = !busy, onClick = { scope.launch { load(mode) } })
                    Text(label)
                }
            }
        }
    }
    ScmOutline({ scope.launch { load() } }, Modifier.fillMaxWidth(), !busy) { Text("Обновить") }
}
