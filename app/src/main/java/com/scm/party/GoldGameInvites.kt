package com.scm.party

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject

internal data class GoldInviteFeed(val token:String,val rows:List<JSONObject>)
internal object GoldGameInvites {
    val feed=MutableStateFlow<GoldInviteFeed?>(null)
    fun publish(token:String,source:JSONObject){
        feed.value=GoldInviteFeed(token,source.rows("notifications").filter{it.str("kind")=="invite"&&goldInviteActive(it)})
    }
    fun clear(){feed.value=null}
}
internal fun goldInviteActive(row:JSONObject,now:Long=System.currentTimeMillis()/1000)=row.str("kind")=="invite"&&row.optInt("slot") in 1..2&&row.optDouble("expires")>now&&row.str("collector_nick").isNotBlank()&&row.str("collector_tag").isNotBlank()
internal fun goldGameUri(value:String):Uri? {
    val u=runCatching{Uri.parse(value)}.getOrNull()?:return null
    return u.takeIf{it.scheme=="https"&&!it.host.isNullOrBlank()&&it.userInfo==null&&it.port==-1}
}
@Composable internal fun GoldInviteDetails(row:JSONObject){
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
        Text(scmTr("Собиратель"),style=MaterialTheme.typography.labelMedium)
        Text(row.str("collector_nick"),style=MaterialTheme.typography.titleLarge,color=MaterialTheme.colorScheme.secondary)
        Text(scmTr("Тег собирателя"),style=MaterialTheme.typography.labelMedium)
        Row(verticalAlignment=Alignment.CenterVertically){
            ScmCopyText(row.str("collector_tag"),"Тег собирателя",Modifier.weight(1f))
            val ctx=LocalContext.current
            ScmOutline({
                ctx.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("SCM",row.str("collector_tag")))
            }){Text(scmTr("Копировать"))}
        }
        Text(scmTr("Добавьте собирателя в друзья или дождитесь, пока он добавит вас."),style=MaterialTheme.typography.bodySmall)
    }
}
@Composable internal fun GoldInviteCard(row:JSONObject,open:()->Unit){
    ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
        ScmSection("Приглашение в игру","Сбор №"+row.optInt("slot"))
        GoldInviteDetails(row)
        ScmButton(open,Modifier.fillMaxWidth()){Text(scmTr("Войти в игру"))}
    }}
}
@Composable internal fun GoldInviteDialog(row:JSONObject,close:()->Unit){
    val ctx=LocalContext.current
    var error by remember(row.str("id")){mutableStateOf("")}
    ScmDialog(onDismissRequest=close,title={Text(scmTr("Приглашение в игру")+" · №"+row.optInt("slot"))},
        text={Column(verticalArrangement=Arrangement.spacedBy(6.dp)){GoldInviteDetails(row);if(error.isNotBlank())ScmBanner(error,true)}},
        confirmButton={ScmButton({
            if(!goldInviteActive(row)){error="Приглашение истекло";return@ScmButton}
            val uri=goldGameUri(row.str("game_link"))
            if(uri==null){error="Игровая ссылка недоступна";return@ScmButton}
            try{ctx.startActivity(Intent(Intent.ACTION_VIEW,uri));close()}catch(_:Exception){error="Не удалось открыть игру"}
        },enabled=goldGameUri(row.str("game_link"))!=null){Text(scmTr("Войти в игру"))}},
        dismissButton={TextButton(onClick=close){Text(scmTr("Закрыть"))}})
}
@Composable internal fun GoldInviteControls(token:String){
    val changes=LocalScmCollectionChanges.current
    val scope=rememberCoroutineScope()
    var rows by remember(token){mutableStateOf<List<JSONObject>>(emptyList())}
    var error by remember(token){mutableStateOf("")}
    var busy by remember(token){mutableStateOf(false)}
    var confirm by remember(token){mutableStateOf<JSONObject?>(null)}
    val sent=remember(token){mutableStateListOf<String>()}
    suspend fun load(){
        rows=goldAction(token,"collections","invite_status").rows("rounds")
        error=""
    }
    LaunchedEffect(token,changes){
        while(true){
            val seen=changes.value
            if(!busy)try{load()}catch(e:CancellationException){throw e}catch(e:Exception){if(rows.isEmpty())error=goldError(e)}
            scmAwaitCollectionChange(changes,seen,15000)
        }
    }
    if(error.isNotBlank())ScmBanner(error,true)
    rows.forEach{row->
        val slot=row.optInt("slot")
        val key="$slot:"+row.str("round")
        if(row.optBoolean("sent")||key in sent)ScmBanner("Сбор №$slot · Приглашение уже запущено")
        else if(row.optBoolean("available"))ScmButton({confirm=row},Modifier.fillMaxWidth(),!busy){Text(scmTr("Пригласить в игру")+" · №$slot")}
    }
    confirm?.let{row->ScmDialog(onDismissRequest={confirm=null},title={Text(scmTr("Пригласить в игру")+" · №"+row.optInt("slot"))},
        text={Text(scmTr("Подтверждённые участники получат приглашение в Telegram и Android. Повторная рассылка заблокирована.")+" · "+row.optInt("participants"))},
        confirmButton={ScmButton({confirm=null;scope.launch{
            busy=true;error=""
            try{
                goldAction(token,"collections","invite_game",json("slot" to row.optInt("slot"),"round" to row.str("round"),"confirm" to true))
                sent.add(row.optInt("slot").toString()+":"+row.str("round"))
                load()
            }catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e);try{load()}catch(x:CancellationException){throw x}catch(_:Exception){}}
            finally{busy=false}
        }},enabled=!busy){Text(scmTr("Пригласить в игру"))}},
        dismissButton={TextButton(onClick={confirm=null}){Text(scmTr("Отмена"))}})}
}
