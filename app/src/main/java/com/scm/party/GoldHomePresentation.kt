package com.scm.party

import androidx.compose.foundation.rememberScrollState

import androidx.compose.foundation.verticalScroll

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale

/** Home-only presentation: the shell continues to own and play the user's video background. */
@Composable internal fun GoldHomeIdentity(token:String,home:JSONObject,user:JSONObject?) {
    val profile=home.optJSONObject("profile")?:JSONObject()
    Row(Modifier.fillMaxWidth().then(if(LocalScmStyle.current==ScmStyle.LIQUID_GLASS)Modifier.clip(RoundedCornerShape(24.dp)).then(scmGlassSurface()).border(1.dp,Color.White.copy(alpha=.28f),RoundedCornerShape(24.dp)) else Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha=.68f),RoundedCornerShape(24.dp))).padding(horizontal=12.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
        GoldAvatar(token,user?.str("avatar_version").orEmpty(),size=72.dp)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            ScmName(profile.str("nickname"),profile.str("role"))
            ScmCopyText(profile.str("tag"),"Игровой тег")
            (user?.optLong("uid")?.takeIf{it>0}?:profile.optLong("uid").takeIf{it>0})?.let { Text("ID: $it",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant) }
            if(user!=null)Text(scmTr("● Онлайн"),color=Color(0xFF71E9A1),style=MaterialTheme.typography.labelSmall)
            GoldRoleBadge(profile.str("role"))
        }
    }
}

@Composable internal fun GoldHomeBalance(data:JSONObject?,failure:String) {
    val format=NumberFormat.getIntegerInstance(Locale("ru","RU"))
    fun value(key:String):Long?=(data?.opt(key) as? Number)?.toString()?.toLongOrNull()
    val balance=value("balance")?.let{format.format(it)}?:if(data==null&&failure.isBlank())"Загрузка…" else "Недоступно"
    val tickets=value("tickets")?.let{format.format(it)}?:"—"
    val testTickets=value("test_tickets")?:0L
    val platinum=value("platinum_balance")?.let{format.format(it)}?:"—"
    var selected by remember { mutableStateOf<Int?>(null) }
    val labels=listOf("Золотые Е","Платиновые Е","Билеты")
    val values=listOf(balance,platinum,tickets)
    selected?.let { kind ->
        ScmDialog(onDismissRequest={selected=null},title={Text(labels[kind])},text={
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text(values[kind],style=MaterialTheme.typography.headlineMedium)
                Text(if(kind==2)"Подтверждённые билеты обоих игровых профилей в открытых реальных сборах" else if(kind==1&&platinum=="—")"Сервер пока не предоставил платиновый баланс." else "Последнее полученное значение баланса.")
                if(kind==2&&testTickets>0L)Text("Тестовые билеты · "+format.format(testTickets))
                if(kind==1&&data?.has("platinum_records")==true){
                    val records=data.rows("platinum_records")
                    if(records.isEmpty())Text("Операций пока нет")
                    else Column(Modifier.heightIn(max=280.dp).verticalScroll(rememberScrollState())){
                        records.forEach{row->
                            val name=when(row.str("kind")){"credit"->"Начисление";"buy"->"Сделка";"transfer"->"Передача";"send"->"Подарок";else->"Операция"}
                            val delta=row.optLong("delta")
                            val date=java.text.SimpleDateFormat("dd.MM.yyyy HH:mm",java.util.Locale.getDefault()).format(java.util.Date((row.optDouble("created")*1000).toLong()))
                            Text("$date · $name · "+(if(delta>0)"+" else "")+format.format(delta),style=MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },confirmButton={TextButton(onClick={selected=null}){Text("Закрыть")}})
    }
    @Composable fun Metric(label:String,value:String,kind:Int,modifier:Modifier=Modifier) {
        val tint=when(kind){0->Color(0xFFEAC65A);1->Color(0xFFB7D9F4);else->MaterialTheme.colorScheme.secondary}
        Column(modifier.heightIn(min=48.dp).clickable(role=Role.Button){selected=kind}.padding(horizontal=4.dp,vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)) {
            if(kind==2)ScmCityIcon(R.drawable.scm_city_ticket,Modifier.size(28.dp))
            else Box(Modifier.size(28.dp).background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(tint.copy(alpha=.35f),tint.copy(alpha=.12f))),androidx.compose.foundation.shape.CircleShape).border(1.5.dp,tint,androidx.compose.foundation.shape.CircleShape),contentAlignment=Alignment.Center){
                Text("E",color=tint,fontWeight=FontWeight.Bold)
            }
            Text(scmTr(label),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant,textAlign=TextAlign.Center)
            Text(value,style=MaterialTheme.typography.labelLarge,color=tint,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center)
        }
    }
    val shape=RoundedCornerShape(14.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().clip(shape).then(if(LocalScmStyle.current==ScmStyle.LIQUID_GLASS)Modifier.then(scmGlassSurface()).border(.75.dp,Color.White.copy(alpha=.28f),shape)else Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha=.68f))).padding(horizontal=4.dp)){
        if(maxWidth<260.dp||LocalDensity.current.fontScale>1.3f){
            Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){Metric("Золотые Е",balance,0);Metric("Платиновые Е",platinum,1);Metric("Билеты",tickets,2)}
        }else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top){
            Metric("Золотые Е",balance,0,Modifier.weight(1f))
            Metric("Платиновые Е",platinum,1,Modifier.weight(1f))
            Metric("Билеты",tickets,2,Modifier.weight(1f))
        }
    }
    if(testTickets>0L)Text("Тестовые билеты · "+format.format(testTickets),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    if(failure.isNotBlank())ScmBanner(if(data!=null)"Последние полученные данные. Обновление временно недоступно." else failure,true)
}

@Composable internal fun GoldHomeActions(onEvents:()->Unit,onRating:()->Unit,onProfile:()->Unit) {
    val actions=listOf(Triple("Мероприятия",R.drawable.scm_city_calendar,onEvents),Triple("Рейтинг",R.drawable.scm_city_ranking,onRating),Triple("Мой профиль",R.drawable.scm_city_profile,onProfile))
    val shape=RoundedCornerShape(topStart=48.dp,topEnd=28.dp,bottomEnd=48.dp,bottomStart=28.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical=10.dp).then(if(LocalScmStyle.current==ScmStyle.LIQUID_GLASS)Modifier.clip(shape).then(scmGlassSurface()).border(1.dp,Color.White.copy(alpha=.28f),shape) else Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha=.88f),shape)).padding(horizontal=4.dp,vertical=10.dp)) {
        if(maxWidth<340.dp||LocalDensity.current.fontScale>1.3f) {
            Column { actions.forEach { (label,icon,click) ->
                Row(Modifier.fillMaxWidth().heightIn(min=52.dp).clickable(role=Role.Button,onClick=click).padding(horizontal=16.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    ScmCityIcon(icon,Modifier.size(30.dp));Text(scmTr(label),style=MaterialTheme.typography.labelLarge)
                }
            } }
        } else {
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                actions.forEachIndexed { index,(label,icon,click) ->
                    if(index>0)Box(Modifier.width(1.dp).height(42.dp).background(MaterialTheme.colorScheme.secondary.copy(alpha=.25f)))
                    Column(Modifier.weight(1f).heightIn(min=72.dp).clickable(role=Role.Button,onClick=click).padding(horizontal=2.dp,vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                        ScmCityIcon(icon,Modifier.size(32.dp));Spacer(Modifier.height(5.dp));Text(scmTr(label),style=MaterialTheme.typography.labelMedium,textAlign=TextAlign.Center,maxLines=2)
                    }
                }
            }
        }
    }
}
