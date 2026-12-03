package com.scm.party

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable internal fun GoldApplicationCard(row:JSONObject,role:String,enabled:Boolean,review:()->Unit,preview:()->Unit,warn:()->Unit){
    val status=row.str("status")
    val actor=row.str("reviewer_name").ifBlank{row.optLong("reviewer_id").takeIf{it>0}?.let{"ID $it"}.orEmpty()}
    val actorLabel=when(row.str("reviewer_role")){"superadmin"->"администратором";"admin"->"модератором";else->"проверяющим"}
    val palette=MaterialTheme.colorScheme
    val tone=when(status){"approved"->Color(0xFF79DDA0);"rejected"->palette.error;else->palette.secondary}
    val sponsor=row.str("role")=="ruby"
    val level=row.optInt("warning_level")
    ScmCard(Modifier.fillMaxWidth()){
        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                Text("Сбор №${row.optInt("slot")}"+if(row.optLong("topup_id")>0)" · Докупка" else "",Modifier.weight(1f),color=palette.secondary,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.labelLarge)
                Text(when(status){"approved"->"Подтверждена";"rejected"->"Отклонена";else->"Новая"},color=tone,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.labelMedium)
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                ScmGoldMedallion(if(sponsor)R.drawable.ic_scm_diamond else R.drawable.ic_scm_receipt,diameter=46)
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                    Text(row.str("nick").ifBlank{row.str("nickname").ifBlank{"ID ${row.optLong("uid")}"}},fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.titleSmall)
                    if(row.str("tag").isNotBlank())Text("Тег: "+row.str("tag"),style=MaterialTheme.typography.bodySmall)
                    if(row.str("telegram_name").isNotBlank())Text("Telegram: "+row.str("telegram_name"),style=MaterialTheme.typography.labelSmall,color=palette.onSurfaceVariant)
                    val profile=row.optInt("game_profile",if(row.optLong("uid")<0)2 else if(row.optLong("uid")>0)1 else 0)
                    if(profile in 1..2)Text("Игровой профиль: "+if(profile==2)"второй" else "основной",style=MaterialTheme.typography.labelSmall,color=palette.onSurfaceVariant)
                    Text(listOf(roleLabel(row.str("role")),when(row.str("role")){"donat"->"${row.optInt("tickets")} бил.";"ruby"->"${row.optInt("diamonds")} алмазов";else->""},if(!sponsor&&row.optInt("price")>0)"${row.optInt("price")} ₽" else "").filter{it.isNotBlank()}.joinToString(" · "),style=MaterialTheme.typography.bodySmall,color=palette.onSurface)
                    if(sponsor)Text("Денежный перевод не требуется",style=MaterialTheme.typography.labelSmall,color=palette.onSurfaceVariant)
                }
            }
            if(status!="pending"){
                HorizontalDivider(color=palette.outline.copy(alpha=.35f))
                Text(if(actor.isBlank())"Кто проверил: сведения не сохранены" else (if(status=="approved")"Подтверждена " else "Отклонена ")+actorLabel+": "+actor,style=MaterialTheme.typography.bodySmall,color=tone)
                if(row.str("record_at").isNotBlank())Text(scmMoscowStamp(row.str("record_at"))+" МСК",style=MaterialTheme.typography.labelSmall,color=palette.onSurfaceVariant)
            }
            if(status=="pending")ScmButton(review,Modifier.fillMaxWidth(),enabled){ScmGlyph(R.drawable.ic_scm_receipt,Modifier.size(18.dp));Spacer(Modifier.width(6.dp));Text("Открыть и проверить чек")}
            else if(row.optBoolean("has_receipt"))ScmOutline(preview,Modifier.fillMaxWidth(),enabled){Text("Открыть чек")}
            if(level>0)Text(when(level){1->"Вынесен выговор №1";2->"Строгий выговор №2";else->"Снятие с должности · выговор №3"},color=palette.error,style=MaterialTheme.typography.bodySmall)
            if(role=="superadmin"&&status=="approved"&&row.optBoolean("can_warn")&&row.optLong("approval_id")>0&&level==0){
                ScmOutline(warn,Modifier.fillMaxWidth(),enabled){ScmGlyph(R.drawable.ic_scm_warning,Modifier.size(18.dp));Spacer(Modifier.width(6.dp));Text("Выговор",color=palette.error)}
            }
        }
    }
}

internal fun scmMoscowStamp(raw:String):String=runCatching{
    val stamp=runCatching{java.time.OffsetDateTime.parse(raw).toInstant()}.getOrElse{java.time.LocalDateTime.parse(raw).toInstant(java.time.ZoneOffset.UTC)}
    java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(java.time.ZoneId.of("Europe/Moscow")).format(stamp)
}.getOrDefault(raw.replace("T"," ").take(16))
