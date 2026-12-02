package com.scm.party

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import org.json.JSONObject
import java.util.UUID

/** Explicit lookup before editing; no account is created merely by entering an ID. */
@Composable
internal fun RegistrationDialog(token: String, initialId: Long?, onDismiss: () -> Unit,
                                onSubmit: (JSONObject) -> Unit) {
    var id by remember { mutableStateOf(initialId?.toString().orEmpty()) }
    var preview by remember { mutableStateOf<JSONObject?>(null) }
    var nickname by remember { mutableStateOf("") }
    var tag by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var confirmed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    suspend fun load() {
        val uid = id.toLongOrNull()?.takeIf { it > 0 } ?: run { error = "Введите Telegram ID"; return }
        busy = true; error = ""; preview = null; confirmed = false
        try {
            val result = request("/admin/registration/preview", token, true, JSONObject().put("user_id", uid))
            nickname = result.optString("nickname"); tag = result.optString("tag"); preview = result
        } catch (e: CancellationException) { throw e }
        catch (e: ApiError) { error = e.detail.ifBlank { "Запрос отклонён сервером" } }
        catch (e: Exception) { error = "Не удалось проверить регистрацию" }
        finally { busy = false }
    }
    LaunchedEffect(initialId) { if (initialId != null) load() }
    ScmDialog(onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(scmTr("Регистрация пользователя")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value=id,onValueChange={id=it.filter(Char::isDigit).take(19);preview=null;confirmed=false},
                    enabled=!busy,label={Text("Telegram ID")},singleLine=true,modifier=Modifier.fillMaxWidth())
                ScmOutline(enabled=!busy && id.toLongOrNull()?.let { it > 0 } == true,onClick={scope.launch{load()}}) { Text(scmTr("Проверить ID")) }
                preview?.let { p ->
                    Text(if(p.optBoolean("exists")) "Редактирование существующего профиля" else "Новый пользователь · без записи в сбор")
                    if (p.optString("profile_tag").isNotEmpty() && p.optString("registry_tag").isNotEmpty() &&
                        (p.optString("profile_tag") != p.optString("registry_tag") || p.optString("profile_nickname") != p.optString("registry_nickname"))) {
                        Text(scmTr("Данные расходятся: профиль ")+"${p.optString("profile_nickname")} / ${p.optString("profile_tag")}; реестр ${p.optString("registry_nickname")} / ${p.optString("registry_tag")}. Сохранение согласует обе записи.", color=MaterialTheme.colorScheme.error)
                    }
                    OutlinedTextField(value=nickname,onValueChange={nickname=it.take(30);confirmed=false},label={Text(scmTr("Игровой ник"))},singleLine=true,modifier=Modifier.fillMaxWidth())
                    OutlinedTextField(value=tag,onValueChange={tag=it.take(20);confirmed=false},label={Text(scmTr("Игровой тег"))},singleLine=true,modifier=Modifier.fillMaxWidth())
                    Text(scmTr("Баланс, места, чеки и история не изменяются. Убедитесь, что ID принадлежит этому игроку."))
                    Row { Checkbox(checked=confirmed,onCheckedChange={confirmed=it}); Text(scmTr("Подтверждаю ID, ник и тег"),modifier=Modifier.padding(top=12.dp)) }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = { ScmButton(enabled=!busy && preview!=null && confirmed && nickname.isNotBlank() && tag.isNotBlank(),onClick={
            val p=preview ?: return@ScmButton
            onSubmit(JSONObject().put("user_id",p.getLong("user_id")).put("snapshot",p.getString("snapshot"))
                .put("nickname",nickname.trim()).put("tag",tag.trim()).put("request_id",UUID.randomUUID().toString().replace("-","")))
        }) { Text(scmTr("Сохранить")) } },
        dismissButton = { TextButton(enabled=!busy,onClick=onDismiss) { Text(scmTr("Отмена")) } })
}
