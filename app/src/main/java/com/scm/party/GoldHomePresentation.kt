package com.scm.party

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
    val balance=data?.takeIf{it.has("balance")&&!it.isNull("balance")}?.let{NumberFormat.getIntegerInstance(Locale("ru","RU")).format(it.optLong("balance"))}?:if(failure.isBlank())"Загрузка…" else "Недоступно"
    val passes=data?.optJSONArray("passes")?.length()?.toString()?:if(failure.isBlank())"Загрузка…" else "Недоступно"
    @Composable fun Metric(label:String,value:String,prefix:String,modifier:Modifier=Modifier) {
        Column(modifier.padding(horizontal=8.dp,vertical=8.dp)) {
            Text(scmTr(label),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                if(prefix=="ticket") ScmCityIcon(R.drawable.scm_city_ticket,Modifier.size(24.dp))
                else Text(prefix,color=MaterialTheme.colorScheme.secondary,style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                Text(value,modifier=Modifier.weight(1f,fill=false),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.SemiBold)
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if(maxWidth<340.dp||LocalDensity.current.fontScale>1.3f) Column { Metric("Баллы",balance,"E");Metric("Пропуска",passes,"ticket") }
        else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Metric("Баллы",balance,"E",Modifier.weight(1.5f))
            Box(Modifier.width(1.dp).height(42.dp).background(MaterialTheme.colorScheme.secondary.copy(alpha=.35f)))
            Metric("Пропуска",passes,"ticket",Modifier.weight(1f))
        }
    }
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
