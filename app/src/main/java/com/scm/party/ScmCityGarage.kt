package com.scm.party

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject

@Composable internal fun ScmCityGarage(token: String) {
    var catalog by remember(token) { mutableStateOf<JSONObject?>(null) }
    var snapshot by remember(token) { mutableStateOf<JSONObject?>(null) }
    var selected by remember(token) { mutableStateOf<JSONObject?>(null) }
    var busy by remember(token) { mutableStateOf(true) }
    var error by remember(token) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    suspend fun refresh() {
        busy=true
        error=""
        try {
            catalog=request("/api/city/catalog",token)
            snapshot=request("/api/city/state",token)
        } catch(e: CancellationException) { throw e }
        catch(_: Exception) { snapshot=null; error="Не удалось загрузить гараж" }
        finally { busy=false }
    }
    LaunchedEffect(token) { refresh() }
    Text("Гараж и автосалон",style=MaterialTheme.typography.titleLarge)
    if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
    val state=snapshot?.optJSONObject("state")
    val cars=state?.optJSONArray("cars")
    val stored=state?.optJSONArray("garaged")
    val garaged=(0 until (stored?.length() ?: 0)).mapNotNull { stored?.optString(it) }.toSet()
    val fuel=state?.optJSONObject("fuel")
    val active=snapshot?.optJSONObject("self")?.optString("driving").orEmpty()
    fun store(id: String) {
        busy=true
        scope.launch {
            try {
                request("/api/city/action",token,true,JSONObject().put("action","store_car").put("item",id))
                refresh()
            } catch(e:CancellationException){throw e}
            catch(_:Exception){refresh();error="Не удалось убрать автомобиль. Проверьте его состояние."}
            finally{busy=false}
        }
    }
    val owned=(0 until (cars?.length() ?: 0)).mapNotNull { cars?.optString(it) }.toSet()
    val items=catalog?.optJSONArray("items")
    if(state!=null && items!=null) {
        Text("Баланс: "+snapshot?.optString("balance")+" Е")
        Text("Мои автомобили: "+owned.size)
        for(i in 0 until items.length()) {
            val item=items.optJSONObject(i) ?: continue
            if(item.optString("kind")!="car") continue
            val id=item.optString("id")
            val price=item.optLong("price",-1)
            Row(Modifier.fillMaxWidth().padding(vertical=4.dp),horizontalArrangement=Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text(item.optString("name"))
                    Text(if(id !in owned) "$price Е" else if(id==active) "За рулём" else if(id in garaged) "В гараже" else "В городе")
                    if(id in owned) Text("Топливо: "+(fuel?.optDouble(id,100.0) ?: 100.0).toInt()+"%")
                }
                if(id !in owned) TextButton(enabled=!busy && price>=0,onClick={selected=item}) { Text("Купить") }
                else Column {
                    TextButton(enabled=!busy,onClick={
                        context.startActivity(android.content.Intent(context,ScmCityActivity::class.java).putExtra("owned_model",id))
                    }) { Text("Тест-драйв") }
                    if(id !in garaged) TextButton(enabled=!busy,onClick={store(id)}) { Text("В гараж") }
                }
            }
        }
    }
    OutlinedButton(enabled=!busy,onClick={scope.launch{refresh()}}) { Text("Обновить гараж") }
    selected?.let { item ->
        AlertDialog(onDismissRequest={selected=null},title={Text("Подтверждение покупки")},
            text={Text(item.optString("name")+" — "+item.optLong("price")+" Е. Покупка списывает реальные игровые Е.")},
            dismissButton={TextButton(onClick={selected=null}){Text("Отмена")}},
            confirmButton={TextButton(enabled=!busy,onClick={
                selected=null
                busy=true
                scope.launch {
                    try {
                        request("/api/city/action",token,true,JSONObject().put("action","buy").put("item",item.optString("id")).put("expected_price",item.optLong("price")))
                        refresh()
                    } catch(e:CancellationException){throw e}
                    catch(_:Exception){refresh();error="Покупка не подтверждена. Проверьте гараж перед повтором."}
                    finally{busy=false}
                }
            }){Text("Подтвердить")}})
    }
}
