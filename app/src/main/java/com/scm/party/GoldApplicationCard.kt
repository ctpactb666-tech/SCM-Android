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
    val actorLabel=scmTr(if(row.str("reviewer_role")=="superadmin")"администратором" else "модератором")
    val tone=when(status){"approved"->Color(0xFF79DDA0);"rejected"->MaterialTheme.colorScheme.error;else->GoldLight}
    ScmCard(Modifier.fillMaxWidth()){
        Column(Modifier.padding(9.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
                ScmGoldMedallion(R.drawable.ic_scm_receipt,diameter=32)
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                    Text(scmTr("Сбор №")+"${row.optInt("slot")} · "+scmTr(if(row.optLong("topup_id")>0)"Докупка" else "Заявка"),color=GoldLight,fontWeight=FontWeight.Bold)
                    Text(row.str("nick").ifBlank{row.str("nickname").ifBlank{"ID ${row.optLong("uid")}"}},style=MaterialTheme.typography.titleSmall)
                    if(row.str("tag").isNotBlank())Text(row.str("tag"),style=MaterialTheme.typography.bodySmall)
                }
                ScmGlyph(when(status){"approved"->R.drawable.ic_scm_check;"rejected"->R.drawable.ic_scm_warning;else->R.drawable.ic_scm_receipt},Modifier.size(21.dp))
            }
            Text(listOf(scmTr(roleLabel(row.str("role"))),when(row.str("role")){"donat"->scmTr("Билеты: ")+row.optInt("tickets");"ruby"->scmTr("Алмазы: ")+row.optInt("diamonds");else->""},if(row.optInt("price")>0)scmTr("Сумма: ")+"${row.optInt("price")} ₽" else "").filter{it.isNotBlank()}.joinToString(" · "),style=MaterialTheme.typography.bodySmall)
            HorizontalDivider(color=GoldMid.copy(alpha=.28f))
            Text(scmTr(when(status){"approved"->"Подтверждена";"rejected"->"Отклонена";else->"Ожидает проверки"}),color=tone,fontWeight=FontWeight.Bold)
            if(status!="pending"){
                Text(if(actor.isBlank())scmTr("Кто проверил: сведения не сохранены") else scmFormat(if(status=="approved")"Принята %1\$s: %2\$s" else "Отклонена %1\$s: %2\$s",actorLabel,actor),style=MaterialTheme.typography.bodySmall)
                if(row.str("record_at").isNotBlank())Text(scmTr(row.str("record_at_label").replace(" (UTC)",""))+": "+scmMoscowStamp(row.str("record_at"))+" МСК",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if(status=="pending")ScmButton(review,Modifier.fillMaxWidth(),enabled){Text(scmTr("Открыть и проверить чек"))}
            else if(row.optBoolean("has_receipt"))ScmOutline(preview,Modifier.fillMaxWidth(),enabled){Text(scmTr("Открыть чек"))}
            val level=row.optInt("warning_level")
            if(level>0)Text(scmTr(when(level){1->"Вынесен выговор №1";2->"Строгий выговор №2";else->"Снятие с должности · выговор №3"}),color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
            if(role=="superadmin"&&status=="approved"&&row.optBoolean("can_warn")&&row.optLong("approval_id")>0&&level==0){
                ScmOutline(warn,Modifier.fillMaxWidth(),enabled){ScmGlyph(R.drawable.ic_scm_warning,Modifier.size(18.dp));Spacer(Modifier.width(6.dp));Text(scmTr("Выговор"),color=MaterialTheme.colorScheme.error)}
            }
        }
    }
}

internal fun scmMoscowStamp(raw:String):String=runCatching{
    val stamp=runCatching{java.time.OffsetDateTime.parse(raw).toInstant()}.getOrElse{java.time.LocalDateTime.parse(raw).toInstant(java.time.ZoneOffset.UTC)}
    java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(java.time.ZoneId.of("Europe/Moscow")).format(stamp)
}.getOrDefault(raw.replace("T"," ").take(16))
