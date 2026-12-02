package com.scm.party

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable internal fun GoldEvents(home:JSONObject, refresh:()->Unit){
    val ctx=LocalContext.current
    val events=home.optJSONObject("events")
    val giveaway=events?.optJSONObject("giveaway")
    ScmSection("Мероприятия","Специальные события SCM Party")
    ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            ScmGoldMedallion(R.drawable.ic_scm_gold_calendar,diameter=46)
            Column(Modifier.weight(1f)){
                Text("Розыгрыши",style=MaterialTheme.typography.titleLarge,color=GoldLight,fontWeight=FontWeight.Bold)
                Text(if(giveaway!=null)"Опубликованный розыгрыш" else if(events==null)"Данные сервера недоступны" else "Нет активного розыгрыша",style=MaterialTheme.typography.bodySmall)
            }
            if(giveaway!=null)ScmPill("Активен",true)
        }
        if(giveaway!=null){
            Text(giveaway.str("description"))
            val day=giveaway.optInt("day");val month=giveaway.optInt("month");val year=giveaway.optInt("year")
            if(day>0&&month>0&&year>0)Text("Дата: %02d.%02d.%04d %s".format(day,month,year,giveaway.str("time")).trim(),color=GoldLight)
            Text("Минимум для покупки: ${giveaway.optInt("min_tickets")} вечеринок")
            Text("Участие в розыгрыше от ${giveaway.optInt("raffle_threshold")} вечеринок")
            val total=giveaway.optInt("total_tickets")
            val paid=giveaway.optInt("confirmed_tickets")
            if(total>0)ScmCapacity("Подтверждено билетов",paid,total)
            else Text("Подтверждено билетов: $paid")
            Text("Участников: ${giveaway.optInt("participants")} · Достигли порога: ${giveaway.optInt("eligible")}",style=MaterialTheme.typography.bodySmall)
            val username=giveaway.str("bot_username")
            if(username.matches(Regex("[A-Za-z0-9_]{5,32}")))ScmButton({
                try{ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://t.me/$username")))}
                catch(_:Exception){Toast.makeText(ctx,"Не удалось открыть Telegram",Toast.LENGTH_SHORT).show()}
            },Modifier.fillMaxWidth()){Text("Открыть розыгрыш в SCM Bot")}
            Text("Для участия откройте бота и выберите «Розыгрыши».",style=MaterialTheme.typography.bodySmall)
        }else if(events==null)Text("Требуется совместимое обновление сервера SCM Bot.",style=MaterialTheme.typography.bodySmall)
        else Text("Новый розыгрыш появится здесь после публикации в боте.",style=MaterialTheme.typography.bodySmall)
    }}
    ScmCard(Modifier.fillMaxWidth()){Row(Modifier.padding(14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        ScmGoldMedallion(R.drawable.ic_scm_gathering,diameter=46)
        Column(Modifier.weight(1f)){
            Text("Mega Party",color=GoldLight,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
            Text("Отдельные данные Mega Party пока не подключены к приложению.",style=MaterialTheme.typography.bodySmall)
        }
    }}
    ScmOutline(refresh,Modifier.fillMaxWidth()){Text("Обновить мероприятия")}
}
