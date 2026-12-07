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
    var tester by remember(token) { mutableStateOf(false) }
    LaunchedEffect(token) {
        try { val result = cityAccess(token); allowed = result.optBoolean("allowed"); tester = result.optBoolean("tester") }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { allowed = false }
    }
    ScmActionTile("SCM City", if (allowed && tester) "Тестовый запуск" else if (allowed) "Альфа-тест · подготовка игры" else "В разработке", R.drawable.ic_scm_settings) {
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
            for ((mode, label) in listOf("off" to "Выключено", "admins" to "Закрытое тестирование", "all" to "Все пользователи")) {
                Row(Modifier.fillMaxWidth().padding(4.dp)) {
                    RadioButton(selected = current.optString("mode") == mode, enabled = !busy, onClick = { scope.launch { load(mode) } })
                    Text(label)
                }
            }
        }
    }
    ScmOutline({ scope.launch { load() } }, Modifier.fillMaxWidth(), !busy) { Text("Обновить") }
    if (manage && current?.optBoolean("can_manage") == true) { ScmCityTesters(token); ScmCityIntegrityPanel(token) }
    if (!manage && current?.optBoolean("allowed") == true) ScmCityGarage(token)
}


@Composable private fun ScmCityTesters(token: String) {
    var query by remember(token) { mutableStateOf("") }
    var data by remember(token) { mutableStateOf<JSONObject?>(null) }
    var busy by remember(token) { mutableStateOf(false) }
    var error by remember(token) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    suspend fun refresh(uid: Long? = null, enabled: Boolean = false) {
        busy = true
        error = ""
        try {
            val path = "/api/city/testers?q=" + java.net.URLEncoder.encode(query.trim(), "UTF-8")
            data = request(path, token, uid != null, uid?.let { JSONObject().put("uid",it).put("enabled",enabled) })
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = "Не удалось обновить список тестировщиков" }
        finally { busy = false }
    }
    LaunchedEffect(token) { refresh() }
    ScmSection("Тестировщики", "Персональный доступ к SCM City")
    OutlinedTextField(query, { query = it.take(80) }, label = { Text("Ник или ID") }, singleLine = true, modifier = Modifier.fillMaxWidth())
    ScmOutline({ scope.launch { refresh() } }, Modifier.fillMaxWidth(), !busy) { Text("Найти") }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (error.isNotBlank()) ScmBanner(error,true)
    for ((key,title) in listOf("testers" to "Назначенные тестировщики", "players" to "Результаты поиска")) {
        Text(title)
        val rows = data?.optJSONArray(key)
        for (i in 0 until (rows?.length() ?: 0)) {
            val row = rows?.optJSONObject(i) ?: continue
            val uid = row.optLong("uid")
            val assigned = row.optBoolean("tester")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(row.optString("nick")+" · "+uid, Modifier.weight(1f))
                TextButton(enabled = !busy && uid > 0, onClick = { scope.launch { refresh(uid,!assigned) } }) {
                    Text(if (assigned) "Отозвать" else "Назначить")
                }
            }
        }
    }
}

@Composable private fun ScmCityIntegrityPanel(token:String) {
    var events by remember(token){mutableStateOf<List<JSONObject>>(emptyList())}
    var error by remember(token){mutableStateOf("")}
    var busy by remember(token){mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    suspend fun refresh(){
        busy=true;error=""
        try {
            val rows=request("/api/city/integrity",token).getJSONArray("events")
            events=(0 until rows.length()).map{rows.getJSONObject(it)}.sortedByDescending{it.optDouble("received")}
        } catch(e:CancellationException){throw e}
        catch(e:Exception){error="Не удалось загрузить журнал античита"}
        finally{busy=false}
    }
    LaunchedEffect(token){refresh()}
    ScmSection("SCM Anti-Cheat","Неподтверждённые сигналы безопасности")
    ScmOutline({scope.launch{refresh()}},Modifier.fillMaxWidth(),!busy){Text("Обновить журнал")}
    if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if(error.isNotBlank()) ScmBanner(error,true)
    if(!busy && error.isBlank() && events.isEmpty()) Text("Нет зарегистрированных событий")
    for(event in events){
        val date=java.text.DateFormat.getDateTimeInstance().format(java.util.Date((event.optDouble("received",0.0)*1000).toLong()))
        Text("ID "+event.optLong("uid")+" · "+date)
        Text(event.optString("code"),style=MaterialTheme.typography.bodySmall)
        HorizontalDivider()
    }
}
