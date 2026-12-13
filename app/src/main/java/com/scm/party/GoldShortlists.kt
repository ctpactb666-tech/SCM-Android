package com.scm.party

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal fun shortlistDate(seconds:Long):String=if(seconds<=0)"" else Instant.ofEpochSecond(seconds).atZone(ZoneId.of("Europe/Moscow")).format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
internal fun shortlistCopy(ctx:Context,tag:String):Boolean{
    if(tag.isBlank()||tag=="—")return false
    return runCatching{
        val clipboard=ctx.getSystemService(ClipboardManager::class.java)
        val clip=ClipData.newPlainText("Игровой тег SCM",tag)
        if(android.os.Build.VERSION.SDK_INT>=33)clip.description.extras=android.os.PersistableBundle().apply{putBoolean("android.content.extra.IS_SENSITIVE",true)}
        clipboard.setPrimaryClip(clip)
        Toast.makeText(ctx,"Тег скопирован",Toast.LENGTH_SHORT).show()
        true
    }.getOrDefault(false)
}
internal fun shortlistRoleDetails(row:JSONObject):String{
    val role=row.str("role")
    val title=when(role){"donat"->"Дилер";"ruby"->"Спонсор";"guest"->"Гость";else->roleLabel(role)}
    val counts=mutableListOf<String>()
    if(row.has("tickets")&&!row.isNull("tickets")&&(role=="donat"||row.optInt("tickets")>0))counts.add("Билеты: ${row.optInt("tickets")}")
    if(row.has("diamonds")&&!row.isNull("diamonds")&&(role=="ruby"||row.optInt("diamonds")>0))counts.add("Алмазы: ${row.optInt("diamonds")}")
    if(counts.isEmpty()&&role in listOf("donat","ruby"))counts.add("Количество не сохранено")
    return (listOf(title)+counts).joinToString(" · ")
}
internal fun shortlistText(data:JSONObject,tagsOnly:Boolean=false):String{
    val rows=data.rows("participants")
    if(tagsOnly)return rows.filter{!it.optBoolean("done")}.map{it.str("tag")}.filter{it.isNotBlank()&&it!="—"}.joinToString("\n")
    return buildString{
        append("SCM Party · Сбор №").append(data.optInt("slot")).append("\n")
        append(if(data.str("status")=="finished")"Завершённый сбор" else "Текущий сбор").append(" · ").append(shortlistDate(data.optLong("created"))).append("\n")
        for(kind in listOf("donat","ruby","guest")){
            val group=rows.filter{it.str("role")==kind}
            if(group.isEmpty())continue
            append("\n").append(roleLabel(kind)).append("\n")
            for(r in group)append(if(r.optBoolean("done"))"[x] " else "[ ] ").append(r.str("nick")).append(" — ").append(r.str("tag")).append(" · ").append(shortlistRoleDetails(r)).append("\n")
        }
    }
}
internal fun overlaySettings(ctx:Context){
    try{ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+ctx.packageName)))}
    catch(_:Exception){ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))}
}
internal object GoldOverlayPreference {
    private fun prefs(ctx:Context)=ctx.getSharedPreferences("scm_overlay_preferences",Context.MODE_PRIVATE)
    fun enabled(ctx:Context,uid:Long)=uid>0&&prefs(ctx).getBoolean("enabled_$uid",false)
    fun automatic(ctx:Context,uid:Long)=enabled(ctx,uid)&&prefs(ctx).getBoolean("auto_$uid",true)
    fun setAutomatic(ctx:Context,uid:Long,value:Boolean){prefs(ctx).edit().putBoolean("auto_$uid",value).apply();if(value)GoldPush.enqueue(ctx)else GoldOverlayAuto.cancel(ctx)}
    fun set(ctx:Context,uid:Long,value:Boolean){
        if(uid<=0)return
        prefs(ctx).edit().putBoolean("enabled_$uid",value).apply()
        if(!value){GoldOverlayAuto.cancel(ctx);ctx.stopService(Intent(ctx,GoldRosterOverlay::class.java))}else GoldPush.enqueue(ctx)
    }
}
@Composable internal fun GoldOverlayPermission(uid:Long){
    if(uid<=0)return
    val ctx=LocalContext.current
    var allowed by remember{mutableStateOf(Settings.canDrawOverlays(ctx))}
    LaunchedEffect(Unit){while(true){allowed=Settings.canDrawOverlays(ctx);kotlinx.coroutines.delay(1000)}}
    var enabled by remember(uid){mutableStateOf(GoldOverlayPreference.enabled(ctx,uid))}
    LaunchedEffect(uid){while(true){enabled=GoldOverlayPreference.enabled(ctx,uid);kotlinx.coroutines.delay(1000)}}
    ScmSettingSwitch("Игровой оверлей","Плавающий список участников поверх игры",enabled){value->
        GoldOverlayPreference.set(ctx,uid,value);enabled=value
        if(value&&!allowed)overlaySettings(ctx)
    }
    if(enabled){var automatic by remember(uid){mutableStateOf(GoldOverlayPreference.automatic(ctx,uid))};ScmSettingSwitch("Оверлей за 10 минут","Автоматически открыть список перед сбором",automatic){automatic=it;GoldOverlayPreference.setAutomatic(ctx,uid,it)};if(automatic&&!ScmNotifications.exact(ctx))ScmActionTile("Точные напоминания","Разрешите точные будильники Android",R.drawable.ic_scm_calendar){runCatching{ctx.startActivity(ScmNotifications.exactSettings(ctx))}}}
    if(enabled)ScmActionTile("Поверх других приложений",if(allowed)"Разрешено" else "Требуется разрешение Android",R.drawable.ic_scm_staff){overlaySettings(ctx)}
    if(enabled)Text("Снимки экрана: используйте обычную комбинацию кнопок Android. Оверлей не блокирует снимки; ограничения самой игры сохраняются.",style=MaterialTheme.typography.bodySmall)
    GoldOverlayTestPanel(enabled,allowed){
        try {
            ContextCompat.startForegroundService(ctx,Intent(ctx,GoldRosterOverlay::class.java).setAction(GoldOverlayDemo.ACTION).putExtra("actor",uid))
        } catch (_:Exception) {
            Toast.makeText(ctx,"Не удалось открыть тестовый оверлей",Toast.LENGTH_LONG).show()
        }
    }
}
@Composable internal fun GoldOverlayTestPanel(enabled:Boolean,allowed:Boolean,onTest:()->Unit){
    ScmCard(Modifier.fillMaxWidth()){
        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            ScmSection("Тест игрового оверлея","12 учебных участников · без записи в базу")
            Text("Проверьте копирование тега, галочки, фильтры, прокрутку, масштаб текста, размер и сворачивание в значок у края экрана.",style=MaterialTheme.typography.bodySmall)
            if(!enabled||!allowed)Text(scmTr("Включите оверлей и выдайте разрешение Android."),style=MaterialTheme.typography.bodySmall)
            ScmButton(onTest,Modifier.fillMaxWidth(),enabled&&allowed){Text(scmTr("Запустить тест оверлея"))}
        }
    }
}
@Composable internal fun GoldShortlists(token:String,role:String,uid:Long){
    if(!isStaffRole(role))return
    val ctx=LocalContext.current;val scope=rememberCoroutineScope()
    var slot by remember(token){mutableIntStateOf(1)}
    var selected by remember(token,slot){mutableStateOf<String?>(null)}
    var data by remember(token,slot){mutableStateOf<JSONObject?>(null)}
    var history by remember(token,slot){mutableStateOf<List<JSONObject>>(emptyList())}
    var showHistory by remember{mutableStateOf(false)}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    var export by remember{mutableStateOf<String?>(null)}
    var exportBytes by remember{mutableStateOf<ByteArray?>(null)}
    suspend fun task(f:suspend ()->Unit){if(busy)return;busy=true;error="";try{f()}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{busy=false}}
    suspend fun load(){
        val body=json("slot" to slot);selected?.let{body.put("round",it)}
        data=goldAction(token,"collections","shortlist",body)
        history=goldAction(token,"collections","shortlist_history",json("slot" to slot)).rows("rows")
    }
    val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")){uri->
        val content=export;export=null
        if(uri!=null&&content!=null)scope.launch{task{withContext(Dispatchers.IO){ctx.contentResolver.openOutputStream(uri)?.use{it.write(content.toByteArray(Charsets.UTF_8))}?:error("Не удалось сохранить список")}}}
    }
    fun writeExport(uri:Uri?){
        val content=exportBytes;exportBytes=null
        if(uri!=null&&content!=null)scope.launch{task{withContext(Dispatchers.IO){ctx.contentResolver.openOutputStream(uri)?.use{it.write(content)}?:error("Не удалось сохранить список")}}}
    }
    val saveJson=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")){uri->writeExport(uri)}
    val saveExcel=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")){uri->writeExport(uri)}
    LaunchedEffect(token,slot,selected){data=null;busy=false;task{load()}}
    LaunchedEffect(token,slot,selected){if(selected==null)while(true){kotlinx.coroutines.delay(2000);if(!busy){try{data=goldAction(token,"collections","shortlist",json("slot" to slot))}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}}}}
    ScmSection("Короткие списки","Только подтверждённые участники")
    ScmTabStrip(listOf("Сбор №1","Сбор №2"),slot-1,!busy){slot=it+1}
    if(error.isNotBlank())ScmBanner(error,true)
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    ScmOutline({scope.launch{task{load()}}},Modifier.fillMaxWidth(),!busy){Text(scmTr("Обновить список"))}
    ScmOutline({showHistory=!showHistory},Modifier.fillMaxWidth()){Text(if(showHistory)"Скрыть историю" else "Завершённые сборы")}
    if(showHistory){
        ScmActionTile("Текущий или последний сбор","Вернуться к актуальному списку",R.drawable.ic_scm_calendar,!busy){selected=null}
        history.forEach{r->ScmActionTile(shortlistDate(r.optLong("created")),"Завершённый сбор №$slot",R.drawable.ic_scm_log,!busy){selected=r.str("round_key")}}
        if(history.isEmpty())Text(scmTr("Сохранённых завершённых сборов пока нет."))
    }
    GoldOverlayPermission(uid)
    data?.let{d->
        val rows=d.rows("participants");val count=rows.count{it.optBoolean("done")}
        ScmSection(if(d.str("status")=="finished")"Завершённый сбор" else if(d.str("status")=="active")"Текущий сбор" else "Список отсутствует","Добавлено: $count / ${rows.size}")
        if(d.str("status")=="finished")Text(shortlistDate(d.optLong("created")))
        if(rows.isEmpty())Text(scmTr("Нет подтверждённых участников."))
        if(rows.isNotEmpty()){
            ScmButton({
                if(!GoldOverlayPreference.enabled(ctx,uid)){error="Включите игровой оверлей в настройках ниже."}
                else if(!Settings.canDrawOverlays(ctx)){overlaySettings(ctx)}
                else try{ContextCompat.startForegroundService(ctx,Intent(ctx,GoldRosterOverlay::class.java).putExtra("slot",slot).putExtra("round",d.str("round")).putExtra("actor",uid))}
                catch(_:Exception){error="Не удалось открыть игровой список. Проверьте разрешения."}
            },Modifier.fillMaxWidth(),!busy&&d.str("round").isNotBlank()){Text(scmTr("Отобразить список поверх игры"))}
            ScmOutline({shortlistCopy(ctx,shortlistText(d,true))},Modifier.fillMaxWidth(),!busy&&rows.any{!it.optBoolean("done")&&it.str("tag").isNotBlank()}){Text(scmTr("Копировать оставшиеся теги"))}
            ScmOutline({export=shortlistText(d);save.launch("SCM-slot-$slot-list.txt")},Modifier.fillMaxWidth(),!busy){Text(scmTr("Скачать список TXT"))}
            if(d.str("status")=="active"&&d.str("round").isNotBlank()){
                ScmOutline({scope.launch{task{
                    val result=goldHttp("/reports/final_export",token,json("slot" to slot,"round" to d.str("round"),"format" to "json"),max=50*1024*1024)
                    require(result.mime=="application/json"&&runCatching{JSONObject(result.bytes.toString(Charsets.UTF_8))}.isSuccess){"Сервер вернул некорректный JSON"}
                    exportBytes=result.bytes
                    saveJson.launch("SCM-slot-$slot-list.json")
                }}},Modifier.fillMaxWidth(),!busy){Text("Экспорт JSON")}
                ScmOutline({scope.launch{task{
                    val result=goldHttp("/reports/final_export",token,json("slot" to slot,"round" to d.str("round"),"format" to "xlsx"),max=50*1024*1024)
                    require(result.mime=="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"&&result.bytes.size>=4&&result.bytes[0]==0x50.toByte()&&result.bytes[1]==0x4b.toByte()){ "Сервер вернул некорректный Excel" }
                    exportBytes=result.bytes
                    saveExcel.launch("SCM-slot-$slot-list.xlsx")
                }}},Modifier.fillMaxWidth(),!busy){Text("Экспорт Excel")}
            }
            rows.forEach{r->
                val done=r.optBoolean("done")
                ScmCard(Modifier.fillMaxWidth().alpha(if(done).45f else 1f)){Column(Modifier.padding(8.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                        Column(Modifier.weight(1f)){Text(r.str("nick"),color=GoldLight);Text(r.str("tag").ifBlank{"Тег не указан"});Text(shortlistRoleDetails(r),style=MaterialTheme.typography.bodySmall)}
                        Checkbox(checked=done,enabled=!busy&&d.str("round").isNotBlank(),onCheckedChange={value->scope.launch{task{
                            goldAction(token,"collections","shortlist_mark",json("slot" to slot,"round" to d.str("round"),"uid" to r.optLong("uid"),"done" to value));load()
                        }}})
                    }
                    ScmOutline({shortlistCopy(ctx,r.str("tag"))},Modifier.align(androidx.compose.ui.Alignment.End),!done&&!busy&&r.str("tag").isNotBlank()&&r.str("tag")!="—"){Text(if(done)"Добавлен" else "Копировать тег")}
                }}
            }
        }
    }
}
