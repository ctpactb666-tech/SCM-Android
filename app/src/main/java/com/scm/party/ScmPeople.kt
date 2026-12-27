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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject

internal fun ScmPrivateDialog.person()=json("uid" to peer,"nickname" to nickname,"tag" to tag,"avatar_version" to avatarVersion)

@Composable internal fun ScmPersonAvatar(token:String,p:JSONObject,size:Dp,room:String="scm",showBorder:Boolean=true){
    if(p.optLong("uid")>0&&p.str("avatar_version").matches(Regex("[0-9a-f]{32}"))&&token.isNotBlank()){
        GoldAvatar(token,p.str("avatar_version"),p.optLong("uid"),room,size,showBorder)
    }else Surface(Modifier.size(size),shape=CircleShape,color=MaterialTheme.colorScheme.primaryContainer){
        Box(contentAlignment=Alignment.Center){
            Text(p.str("nickname").trim().take(1).uppercase().ifEmpty{"?"},style=MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable internal fun ScmPublicPerson(token:String,initial:JSONObject,room:String="scm",viewer:Long=0,close:()->Unit,
    write:((JSONObject)->Unit)?=null,options:(()->Unit)?=null){
    val peer=initial.optLong("uid")
    val preview=initial.optBoolean("public_preview")&&viewer==0L
    var person by remember(token,peer,room){mutableStateOf(initial)}
    var failed by remember(token,peer,room){mutableStateOf(false)}
    var attempt by remember(token,peer,room){mutableIntStateOf(0)}
    LaunchedEffect(token,peer,room,attempt){
        if(token.isBlank())return@LaunchedEffect
        failed=false
        try{
            val p=goldAction(token,"chat","user_profile",json("room" to room,"uid" to peer,"preview" to preview))
            if(preview)check(!p.has("wallet")&&!p.has("profiles"))
            check(p.optLong("uid")==peer)
            if(p.str("nickname").isBlank())p.put("nickname",initial.str("nickname"))
            if(!preview&&!p.has("tag"))p.put("tag",initial.str("tag"))
            person=p
        }catch(e:CancellationException){throw e}catch(_:Exception){failed=true}
    }
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){
            Column(Modifier.fillMaxSize().safeDrawingPadding()){
                Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically){
                    TextButton(onClick=close){Text(scmTr("Назад"))}
                    Text(if(preview)"Как видят участники" else scmTr("Профиль участника"),style=MaterialTheme.typography.titleMedium)
                }
                ShowcaseProfile(token,person,room,viewer,failed,{attempt++},write,options)
            }
        }
    }
}

@Composable internal fun ColumnScope.ScmPeople(token:String,dialogs:List<ScmPrivateDialog>,back:()->Unit,select:(JSONObject)->Unit,viewer:Long=0,openProfile:(JSONObject)->Unit=select,heading:String="Новое сообщение"){
    var query by remember(token){mutableStateOf("")}
    val term=query.trim()
    var alphabetical by remember{mutableStateOf(false)}
    var people by remember(token,term){mutableStateOf<List<JSONObject>>(emptyList())}
    var after by remember(token,term){mutableLongStateOf(0L)}
    var more by remember(token,term){mutableLongStateOf(0L)}
    var serverFiltered by remember(token,term){mutableStateOf(false)}
    var loading by remember(token,term){mutableStateOf(token.isNotBlank())}
    var failed by remember(token,term){mutableStateOf(false)}
    var retry by remember(token,term){mutableIntStateOf(0)}
    LaunchedEffect(token,term,after,retry){
        if(token.isBlank())return@LaunchedEffect
        loading=true;failed=false
        try{
            if(after==0L&&term.isNotBlank())delay(250)
            val body=json("room" to "scm","after" to after,"directory" to true,"limit" to 80)
            if(term.isNotBlank())body.put("search",term)
            val result=goldAction(token,"chat","participants",body)
            people=((if(after==0L)emptyList() else people)+result.rows("users")).distinctBy{it.optLong("uid")}
            more=result.optLong("next",0L).takeIf{it>after}?:0L
            serverFiltered=result.optBoolean("search_applied")
        }catch(e:CancellationException){throw e}
        catch(_:Exception){failed=true}
        finally{loading=false}
    }
    Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
        TextButton(onClick=back,contentPadding=PaddingValues(horizontal=4.dp)){
            Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_scm_back),null,Modifier.size(21.dp))
            Text(scmTr("К чатам"))
        }
        Text(heading,Modifier.weight(1f).padding(start=10.dp),style=MaterialTheme.typography.titleMedium)
        TextButton(onClick={alphabetical=!alphabetical}){Text(if(alphabetical)"А–Я" else "Онлайн")}
    }
    OutlinedTextField(query,{query=it.take(100)},Modifier.fillMaxWidth().padding(horizontal=12.dp),singleLine=true,
        placeholder={Text(scmTr("Имя или ID"))})
    val rows=remember(people,dialogs,query,alphabetical,viewer,failed,token,serverFiltered){
        val fallback=people.isEmpty()&&(failed||token.isBlank())
        val source=if(fallback)dialogs.map{it.person()} else people
        source.distinctBy{it.optLong("uid")}.filter{it.optLong("uid")>0&&it.optLong("uid")!=viewer}.filter{
            (serverFiltered&&!fallback)||it.str("nickname").contains(term,true)||it.str("display_name").contains(term,true)||it.str("tag").contains(term,true)||it.optLong("uid").toString()==term
        }.sortedWith(if(alphabetical)compareBy<JSONObject>{it.str("nickname").lowercase()} else compareByDescending<JSONObject>{it.optBoolean("online")}.thenBy{it.str("nickname").lowercase()})
    }
    LazyColumn(Modifier.fillMaxWidth().weight(1f).imePadding(),contentPadding=PaddingValues(vertical=8.dp)){
        if(failed||token.isBlank())item{Text("Каталог сервера недоступен. Показаны сохранённые данные.",Modifier.padding(12.dp),color=MaterialTheme.colorScheme.onSurfaceVariant)}
        items(rows,key={it.optLong("uid")}){p->
            Row(Modifier.fillMaxWidth().clickable{select(p)}.padding(horizontal=16.dp,vertical=8.dp),
                horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically){
                Box(Modifier.testTag("directory_avatar_${p.optLong("uid")}").clickable{openProfile(p)}){ScmPersonAvatar(token,p,48.dp)}
                Column(Modifier.weight(1f)){
                    Text(p.str("nickname").ifBlank{"Участник SCM"},maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium)
                    val display=p.str("display_name")
                    if(display.isNotBlank()&&display!=p.str("nickname"))Text(display,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodySmall)
                    val gameTag=p.str("tag")
                    if(gameTag.isNotBlank())Text(gameTag,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(scmTr(when{p.optBoolean("online")->"В сети";p.has("online")->"Не в сети";else->"Статус неизвестен"}),
                        style=MaterialTheme.typography.bodyMedium,color=if(p.optBoolean("online"))MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if(loading)item{LinearProgressIndicator(Modifier.fillMaxWidth())}
        else if(failed)item{TextButton(onClick={retry++}){Text(scmTr("Каталог недоступен · Повторить"))}}
        else if(more>after)item{TextButton(onClick={after=more}){Text(scmTr("Загрузить ещё"))}}
        else if(rows.isEmpty())item{Text(scmTr(if(query.isBlank())"Нет доступных пользователей" else "Совпадений нет"),Modifier.padding(16.dp))}
    }
}
