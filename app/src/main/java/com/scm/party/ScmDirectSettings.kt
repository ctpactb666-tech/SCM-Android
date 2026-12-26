package com.scm.party

import android.content.Context
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Device-local transfer preferences. Transport must enforce these before automatic receiving. */
internal class ScmDirectPreferences(context:Context){
    private val prefs=context.getSharedPreferences("scm_direct_transfer_v1",Context.MODE_PRIVATE)
    enum class Kind{PHOTO,VIDEO,AUDIO,FILE}
    fun autoDownload(kind:Kind,unmetered:Boolean):Boolean=prefs.getBoolean("auto_${unmetered}_${kind.name}",unmetered||kind==Kind.PHOTO||kind==Kind.AUDIO||kind==Kind.VIDEO)
    fun setAutoDownload(kind:Kind,unmetered:Boolean,value:Boolean){prefs.edit().putBoolean("auto_${unmetered}_${kind.name}",value).apply()}
    fun gallery(kind:Kind):Boolean=kind in listOf(Kind.PHOTO,Kind.VIDEO)&&prefs.getBoolean("gallery_${kind.name}",false)
    fun setGallery(kind:Kind,value:Boolean){require(kind==Kind.PHOTO||kind==Kind.VIDEO);prefs.edit().putBoolean("gallery_${kind.name}",value).apply()}
    fun background():Boolean=prefs.getBoolean("background",true)
    fun setBackground(value:Boolean){prefs.edit().putBoolean("background",value).apply()}
}
@Composable internal fun ScmDirectSettingsContent(){
    val ctx=LocalContext.current
    val prefs=remember(ctx){ScmDirectPreferences(ctx)}
    val kinds=listOf(ScmDirectPreferences.Kind.PHOTO to "Фотографии",ScmDirectPreferences.Kind.VIDEO to "Видео",ScmDirectPreferences.Kind.AUDIO to "Аудио и голосовые",ScmDirectPreferences.Kind.FILE to "Документы и файлы")
    Column(Modifier.fillMaxWidth().padding(horizontal=8.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    ScmSection("Автозагрузка медиа","Выберите файлы, которые можно загружать автоматически в личных чатах.")
                    var wifi by remember{mutableStateOf(true)}
                    ScmTabStrip(listOf("Wi-Fi",scmTr("Мобильная сеть")),if(wifi)0 else 1){wifi=it==0}
                    listOf(true to "Wi-Fi без тарификации",false to "Мобильная и тарифицируемая сеть").filter{it.first==wifi}.forEach{(unmetered,label)->
                        Surface(Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surface.copy(alpha=.94f)){
                            Column(Modifier.padding(12.dp)){
                                Text(scmTr(label),style=MaterialTheme.typography.titleMedium)
                                Text(scmTr(if(unmetered)"Автозагрузка до 100 МБ" else "Автозагрузка до 12 МиБ"),style=MaterialTheme.typography.bodySmall)
                                kinds.forEach{(kind,name)->
                                    var enabled by remember(kind,unmetered){mutableStateOf(prefs.autoDownload(kind,unmetered))}
                                    ScmDirectToggle(name,enabled){enabled=it;prefs.setAutoDownload(kind,unmetered,it)}
                                }
                            }
                        }
                    }
                    Surface(Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surface.copy(alpha=.94f)){
                        Column(Modifier.padding(12.dp)){
                            Text(scmTr("Сохранение в галерею"),style=MaterialTheme.typography.titleMedium)
                            Text(scmTr("Только для полученных фото и видео"),style=MaterialTheme.typography.bodySmall)
                            kinds.take(2).forEach{(kind,name)->
                                var enabled by remember(kind){mutableStateOf(prefs.gallery(kind))}
                                ScmDirectToggle(name,enabled){enabled=it;prefs.setGallery(kind,it)}
                            }
                            Text(scmTr("Копии в галерее находятся вне защищённого хранилища SCM."),style=MaterialTheme.typography.bodySmall)
                        }
                    }
                    Surface(Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surface.copy(alpha=.94f)){
                        Column(Modifier.padding(12.dp)){
                            var enabled by remember{mutableStateOf(prefs.background())}
                            ScmDirectToggle("Фоновая передача",enabled){
                                enabled=it;prefs.setBackground(it)
                                if(it)GoldBackgroundDelivery.startIfEnabled(ctx)
                            }
                            var sound by remember{mutableStateOf(ScmDirectDelivery.soundEnabled(ctx))}
                            var status by remember{mutableStateOf(GoldBackgroundDelivery.status(ctx))}
                            LaunchedEffect(enabled){
                                while(true){
                                    sound=ScmDirectDelivery.soundEnabled(ctx)
                                    status=GoldBackgroundDelivery.status(ctx)
                                    kotlinx.coroutines.delay(3000)
                                }
                            }
                            if(enabled){
                                Text(status,style=MaterialTheme.typography.bodyMedium)
                                if(!GoldBackgroundDelivery.running)OutlinedButton(onClick={
                                    GoldBackgroundDelivery.setEnabled(ctx,true)
                                    status=GoldBackgroundDelivery.status(ctx)
                                }){Text(scmTr("Включить фоновую доставку"))}
                            }
                            OutlinedButton(onClick={
                                runCatching{ctx.startActivity(ScmDirectDelivery.channelSettings(ctx))}.onFailure{
                                    runCatching{ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+ctx.packageName)))}
                                }
                            }){Text(scmTr(if(sound)"Звук личных сообщений" else "Настроить уведомления личных сообщений"))}
                            Text(scmTr("Для доставки при свёрнутом приложении нужны фоновая служба и разрешение на уведомления. Android может приостановить службу."),style=MaterialTheme.typography.bodySmall)
                        }
                    }
    }
}
@Composable private fun ScmDirectToggle(label:String,enabled:Boolean,onChange:(Boolean)->Unit){
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(value=enabled,role=Role.Switch,onValueChange=onChange),verticalAlignment=Alignment.CenterVertically){
        Text(scmTr(label),Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
        Switch(checked=enabled,onCheckedChange=null,modifier=Modifier.heightIn(min=48.dp),colors=SwitchDefaults.colors(checkedThumbColor=androidx.compose.ui.graphics.Color(0xFFE9CC85),checkedTrackColor=androidx.compose.ui.graphics.Color(0xFF216C4E)))
    }
}

@Composable internal fun ScmPrivacySettings(uid:Long,token:String=""){
    val ctx=LocalContext.current
    val prefs=remember(ctx,uid){ctx.getSharedPreferences("scm_privacy_draft_$uid",Context.MODE_PRIVATE)}
    val labels=listOf("Кто может писать мне","Кто видит мою фотографию","Кто видит время посещения","Кто видит информацию обо мне","Кто может делиться моим профилем","Кто видит мой номер телефона","Кто видит дату рождения","Кто видит мою текущую активность","Кто видит мои подарки","Кто видит мои достижения","Кто видит мой рейтинг")
    if(uid<=0){Text("Настройки конфиденциальности доступны после входа в аккаунт.");return}
    val fields=mapOf(0 to "direct",1 to "avatar",2 to "online",3 to "bio",8 to "gifts",9 to "badge")
    var policy by remember(uid,token){mutableStateOf<Map<String,Boolean>?>(null)}
    var savingRule by remember(uid,token){mutableStateOf(false)}
    var visibilityError by remember(uid,token){mutableStateOf(false)}
    var attempt by remember(uid,token){mutableIntStateOf(0)}
    val scope=rememberCoroutineScope()
    fun applyPolicy(response:org.json.JSONObject){
        val row=response.getJSONObject("visibility")
        val verified=fields.values.filter{it!="direct"}.associateWith{row.getBoolean(it)}.toMutableMap()
        if(response.has("accept_direct"))verified["direct"]=response.getBoolean("accept_direct")
        policy=verified
        prefs.edit().putString("rule_2",if(verified["online"]==true)"all" else "none").apply()
    }
    LaunchedEffect(uid,token,attempt){
        visibilityError=false
        try {
            require(token.isNotBlank())
            applyPolicy(goldAction(token,"chat","visibility_get"))
        } catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){visibilityError=true}
    }
    var selected by remember(uid,token){mutableStateOf<Int?>(null)}
    var values by remember(ctx,uid){mutableStateOf(labels.indices.map{when(prefs.getString("rule_$it",null)){"all"->"all";"none"->"none";else->"unset"}})}
    Column(Modifier.fillMaxWidth().padding(horizontal=8.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Text("Личное общение и профиль",style=MaterialTheme.typography.titleMedium)
        Text("Видимость в чатах SCM. При скрытии данные остаются доступны вам и администрации. Ранее загруженные копии могут остаться на других устройствах.",style=MaterialTheme.typography.bodySmall)
        if(visibilityError){
            Text("Не удалось подтвердить настройки на сервере.",color=MaterialTheme.colorScheme.error)
            TextButton(onClick={attempt++}){Text("Повторить")}
        }else if(policy==null||savingRule)LinearProgressIndicator(Modifier.fillMaxWidth())
        fields.forEach { (index,field) ->
            val shown=policy?.get(field)
            val title=when(index){0->"Принимать новые личные сообщения";2->"Статус онлайн в общем чате";9->"Значок достижений в профиле";else->labels[index]}
            if(index==0&&policy!=null&&shown==null)Text("Для управления входящими сообщениями требуется обновление сервера.")
            if(shown!=null)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){
                    Text(title)
                    Text(if(index==0) (if(shown)"Все, кроме заблокированных" else "Никто. Уже отправленные сообщения могут дойти. Открытые соединения закроются после проверки сервера.") else if(shown)"Все участники SCM" else "Только я и администрация",style=MaterialTheme.typography.bodySmall)
                }
                Switch(checked=shown,enabled=!savingRule&&!visibilityError,onCheckedChange={next->
                    savingRule=true
                    scope.launch{
                        try { applyPolicy(goldAction(token,"chat","visibility_set",json("field" to field,"visible" to next))) }
                        catch(e:kotlinx.coroutines.CancellationException){throw e}
                        catch(_:Exception){policy=null;visibilityError=true}
                        finally{savingRule=false}
                    }
                })
            }
        }
        Text("Черновики на этом устройстве",style=MaterialTheme.typography.titleSmall)
        Text("Следующие правила пока не ограничивают доступ других участников.",style=MaterialTheme.typography.bodySmall)
        Text("Игровые аккаунты доступны владельцу и администрации. Балансы и билеты — владельцу, модераторам и суперадминистраторам. Эти правила не изменяются настройками профиля.",style=MaterialTheme.typography.bodySmall)
        labels.forEachIndexed{i,label->
            if(i in fields)return@forEachIndexed
            GoldProfileRow(label,when(values[i]){"all"->"Черновик: все участники SCM";"none"->if(i in listOf(0,4))"Черновик: никто" else "Черновик: только я и уполномоченная администрация";else->"Черновик не задан"},R.drawable.scm_city_lock){selected=i}
            HorizontalDivider(color=MaterialTheme.colorScheme.onSurface.copy(alpha=.12f))
        }
        Text("Заблокированные участники",style=MaterialTheme.typography.titleSmall)
        ScmBlockedParticipants(uid,token)
    }
    selected?.let{i->
        AlertDialog(onDismissRequest={selected=null},title={Text(labels[i])},text={
            Column{
                listOf("all" to "Все участники SCM","none" to (if(i in listOf(0,4))"Никто" else "Только я и уполномоченная администрация"),"unset" to "Не задано").forEach{(key,label)->
                    Row(verticalAlignment=Alignment.CenterVertically){
                        RadioButton(selected=values[i]==key,onClick={values=values.toMutableList().apply{set(i,key)};prefs.edit().putString("rule_$i",key).apply();selected=null})
                        Text(label)
                    }
                }
            }
        },confirmButton={TextButton(onClick={selected=null}){Text(scmTr("Закрыть"))}})
    }
}

@Composable private fun ScmBlockedParticipants(uid:Long,token:String) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var peers by remember(uid,token){mutableStateOf<List<Long>?>(null)}
    var names by remember(uid,token){mutableStateOf<Map<Long,String>>(emptyMap())}
    var failed by remember(uid,token){mutableStateOf(false)}
    var refresh by remember(uid,token){mutableIntStateOf(0)}
    var confirm by remember(uid,token){mutableStateOf<Long?>(null)}
    var saving by remember(uid,token){mutableStateOf(false)}
    var page by remember(uid,token){mutableIntStateOf(0)}
    LaunchedEffect(uid,token,refresh){
        failed=false
        try {
            require(token.isNotBlank())
            val rows=goldAction(token,"chat","direct_blocks").getJSONArray("peers")
            peers=List(rows.length()){rows.getLong(it)}.distinct().sorted()
            page=0
            names=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
                try { ScmPrivateDirectory(context,uid).list().associate{it.peer to it.nickname} }
                catch(e:kotlinx.coroutines.CancellationException){throw e}
                catch(_:Exception){emptyMap<Long,String>()}
            }
        } catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){failed=true}
    }
    fun label(peer:Long)=names[peer]?.takeIf{it.isNotBlank()}?.let{"$it · ID $peer"}?:"ID $peer"
    if(failed){
        Text("Не удалось обновить список блокировок",color=MaterialTheme.colorScheme.error)
        TextButton(onClick={peers=null;refresh++}){Text("Повторить")}
    } else if(peers==null || saving) LinearProgressIndicator(Modifier.fillMaxWidth())
    else {
        val rows=peers.orEmpty()
        if(rows.isEmpty())Text("Нет заблокированных участников")
        rows.drop(page*15).take(15).forEach { peer ->
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                Text(label(peer),Modifier.weight(1f))
                TextButton(onClick={confirm=peer}){Text("Разблокировать")}
            }
        }
        if(rows.size>15)Row {
            TextButton(enabled=page>0,onClick={page--}){Text("Назад")}
            TextButton(enabled=(page+1)*15<rows.size,onClick={page++}){Text("Далее")}
        }
    }
    confirm?.let { peer ->
        AlertDialog(onDismissRequest={confirm=null},title={Text("Разблокировать участника?")},
            text={Text(label(peer))},dismissButton={TextButton(onClick={confirm=null}){Text("Отмена")}},
            confirmButton={TextButton(onClick={
                confirm=null
                saving=true
                scope.launch {
                    try {
                        check(goldAction(token,"chat","direct_block",json("peer" to peer,"blocked" to false)).optBoolean("ok"))
                        val remaining=peers.orEmpty()-peer
                        peers=remaining
                        page=minOf(page,remaining.lastIndex.coerceAtLeast(0)/15)
                    } catch(e:kotlinx.coroutines.CancellationException){throw e}
                    catch(_:Exception){failed=true}
                    finally{saving=false}
                }
            }){Text("Разблокировать")}})
    }
}
