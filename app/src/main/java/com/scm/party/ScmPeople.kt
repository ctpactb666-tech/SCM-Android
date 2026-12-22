package com.scm.party

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

internal fun ScmPrivateDialog.person()=json("uid" to peer,"nickname" to nickname,"tag" to tag,"avatar_version" to avatarVersion)

@Composable internal fun ScmPersonAvatar(token:String,p:JSONObject,size:Dp,room:String="scm"){
    if(p.str("avatar_version").isNotBlank()&&token.isNotBlank()){
        GoldAvatar(token,p.str("avatar_version"),p.optLong("uid"),room,size)
    }else Surface(Modifier.size(size),shape=CircleShape,color=MaterialTheme.colorScheme.primaryContainer){
        Box(contentAlignment=Alignment.Center){
            Text(p.str("nickname").trim().take(1).uppercase().ifEmpty{"?"},style=MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable internal fun ScmPublicPerson(token:String,initial:JSONObject,room:String="scm",close:()->Unit,
    write:((JSONObject)->Unit)?=null,options:(()->Unit)?=null){
    val peer=initial.optLong("uid")
    var person by remember(token,peer){mutableStateOf(initial)}
    var expanded by remember(peer){mutableStateOf(false)}
    var failed by remember(peer){mutableStateOf(false)}
    var attempt by remember(peer){mutableIntStateOf(0)}
    LaunchedEffect(token,peer,attempt){
        if(token.isBlank())return@LaunchedEffect
        failed=false
        try{
            val p=goldAction(token,"chat","user_profile",json("room" to room,"uid" to peer))
            check(p.optLong("uid")==peer)
            if(p.str("nickname").isBlank())p.put("nickname",initial.str("nickname"))
            if(!p.has("tag"))p.put("tag",initial.str("tag"))
            person=p
        }catch(e:CancellationException){throw e}catch(_:Exception){failed=true}
    }
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){
            Column(Modifier.fillMaxSize().safeDrawingPadding()){
                Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically){
                    TextButton(onClick=close){Text(scmTr("Назад"))}
                    Text(scmTr("Профиль участника"),style=MaterialTheme.typography.titleMedium)
                }
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(20.dp),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)){
                    Box(Modifier.clickable(enabled=person.str("avatar_version").isNotBlank()){expanded=!expanded}){
                        ScmPersonAvatar(token,person,if(expanded)220.dp else 120.dp,room)
                    }
                    val name=person.str("nickname").ifBlank{"Участник SCM"}
                    ScmProfileIdentity(name,person.str("tag"),person.str("role").ifBlank{person.str("current_role")},!failed&&person.optBoolean("online"))
                    if(write!=null)Button(onClick={write(person)},modifier=Modifier.widthIn(max=360.dp).fillMaxWidth().heightIn(min=48.dp)){ScmGlyph(R.drawable.ic_scm_new_dialog,Modifier.size(20.dp));Spacer(Modifier.width(10.dp));Text(scmTr("Написать"))}
                    if(options!=null)TextButton(onClick=options){Text(scmTr("Настройки переписки"))}
                    if(failed)TextButton(onClick={attempt++}){Text(scmTr("Не удалось обновить профиль · Повторить"))}
                }
            }
        }
    }
}

@Composable internal fun ColumnScope.ScmPeople(token:String,dialogs:List<ScmPrivateDialog>,back:()->Unit,select:(JSONObject)->Unit){
    var query by remember{mutableStateOf("")}
    var people by remember(token){mutableStateOf<List<JSONObject>>(emptyList())}
    var after by remember(token){mutableLongStateOf(0L)}
    var more by remember(token){mutableLongStateOf(0L)}
    var loading by remember(token){mutableStateOf(false)}
    var failed by remember(token){mutableStateOf(false)}
    var retry by remember{mutableIntStateOf(0)}
    LaunchedEffect(token,after,retry){
        if(token.isBlank())return@LaunchedEffect
        loading=true;failed=false
        try{
            val result=goldAction(token,"chat","participants",json("room" to "scm","after" to after))
            people=people+result.rows("users")
            more=result.optLong("next",0L)
        }catch(e:CancellationException){throw e}catch(_:Exception){failed=true}finally{loading=false}
    }
    Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
        TextButton(onClick=back,contentPadding=PaddingValues(horizontal=4.dp)){
            Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_scm_back),null,Modifier.size(21.dp))
            Text(scmTr("К чатам"))
        }
        Text(scmTr("Пользователи"),Modifier.weight(1f).padding(start=10.dp),style=MaterialTheme.typography.titleLarge)
    }
    OutlinedTextField(query,{query=it.take(100)},Modifier.fillMaxWidth().padding(horizontal=12.dp),singleLine=true,
        placeholder={Text(scmTr("Никнейм или тег"))})
    val rows=remember(people,dialogs,query){
        val tags=dialogs.associate{it.peer to it.tag}
        (people+dialogs.map{it.person()}).distinctBy{it.optLong("uid")}.filter{
            it.str("nickname").contains(query.trim(),true)||it.str("tag").contains(query.trim(),true)||tags[it.optLong("uid")].orEmpty().contains(query.trim(),true)
        }.sortedWith(compareByDescending<JSONObject>{it.optBoolean("online")}.thenBy{it.str("nickname").lowercase()})
    }
    LazyColumn(Modifier.fillMaxWidth().weight(1f).imePadding(),contentPadding=PaddingValues(vertical=8.dp)){
        items(rows,key={it.optLong("uid")}){p->
            Row(Modifier.fillMaxWidth().clickable{select(p)}.padding(horizontal=16.dp,vertical=8.dp),
                horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically){
                ScmPersonAvatar(token,p,48.dp)
                Column(Modifier.weight(1f)){
                    Text(p.str("nickname").ifBlank{"Участник SCM"},maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium)
                    Text(scmTr(when{p.optBoolean("online")->"В сети";p.has("online")->"Участник общего чата";else->"Личная переписка"}),
                        style=MaterialTheme.typography.bodyMedium,color=if(p.optBoolean("online"))MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if(loading)item{LinearProgressIndicator(Modifier.fillMaxWidth())}
        else if(failed)item{TextButton(onClick={retry++}){Text(scmTr("Каталог недоступен · Повторить"))}}
        else if(more>after)item{TextButton(onClick={after=more}){Text(scmTr("Загрузить ещё"))}}
        else if(rows.isEmpty())item{Text(scmTr("Совпадений нет"),Modifier.padding(16.dp))}
    }
}
