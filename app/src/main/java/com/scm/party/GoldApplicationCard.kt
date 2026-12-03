package com.scm.party

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable internal fun GoldApplicationCard(row:JSONObject,role:String,enabled:Boolean,review:()->Unit,preview:()->Unit,warn:()->Unit,token:String?=null,thumbnailCache:LruCache<String,Bitmap>?=null,decision:(Boolean)->Unit={review()}){
    val status=row.str("status")
    val pending=status=="pending"
    val actor=row.str("reviewer_name").ifBlank{row.optLong("reviewer_id").takeIf{it>0}?.let{"ID $it"}.orEmpty()}
    val actorLabel=when(row.str("reviewer_role")){"superadmin"->"администратором";"admin"->"модератором";else->"проверяющим"}
    val palette=MaterialTheme.colorScheme
    val sponsor=row.str("role")=="ruby"
    val level=row.optInt("warning_level")
    val open:()->Unit=if(pending)review else preview
    val canOpen=enabled&&(pending||row.optBoolean("has_receipt"))
    val canWarn=role=="superadmin"&&status=="approved"&&row.optBoolean("can_warn")&&row.optLong("approval_id")>0&&level==0
    val nick=row.str("nick").ifBlank{row.str("nickname").ifBlank{"ID ${row.optLong("uid")}"}}
    val profile=row.optInt("game_profile",if(row.optLong("uid")<0)2 else if(row.optLong("uid")>0)1 else 0)
    val tone=when(status){"approved"->Color(0xFF176B36);"rejected"->Color(0xFFA42B27);else->Color(0xFFD4A52B)}
    val toneText=if(pending)Color(0xFF211600)else Color.White
    ScmCard(Modifier.fillMaxWidth()){
        BoxWithConstraints(Modifier.fillMaxWidth().padding(10.dp)){
            val wide=maxWidth>=440.dp&&LocalDensity.current.fontScale<=1.2f
            val small=maxWidth<260.dp||LocalDensity.current.fontScale>1.35f
            Column(verticalArrangement=Arrangement.spacedBy(7.dp)){
                val info:@Composable ()->Unit={
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
                        Surface(shape=RoundedCornerShape(50),border=BorderStroke(1.dp,palette.secondary.copy(alpha=.65f)),color=palette.surface){
                            Text("Сбор №${row.optInt("slot")}"+if(row.optLong("topup_id")>0)" · Докупка" else "",Modifier.padding(horizontal=7.dp,vertical=4.dp),color=palette.secondary,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.labelSmall)
                        }
                        if(wide)ReceiptStatusPill(status,tone,toneText)
                    }
                    if(!wide)ReceiptStatusPill(status,tone,toneText)
                    ReceiptInfoLine(if(sponsor)R.drawable.ic_scm_diamond else R.drawable.ic_scm_gamepad,listOf(roleLabel(row.str("role")),when(row.str("role")){"donat"->"${row.optInt("tickets")} бил.";"ruby"->"${row.optInt("diamonds")} алмазов";else->""},if(!sponsor&&row.optInt("price")>0)"${row.optInt("price")} ₽" else "").filter{it.isNotBlank()}.joinToString(" · "),true)
                    HorizontalDivider(color=palette.outline.copy(alpha=.3f))
                    if(row.str("telegram_name").isNotBlank())ReceiptInfoLine(R.drawable.ic_scm_telegram,"Telegram: "+row.str("telegram_name"))
                    ReceiptInfoLine(R.drawable.ic_scm_gamepad,"Ник: "+nick)
                    if(row.str("tag").isNotBlank())ReceiptInfoLine(R.drawable.ic_scm_tag,"Тег: "+row.str("tag"))
                    if(profile in 1..2)ReceiptInfoLine(R.drawable.ic_scm_guests,"Игровой профиль: "+if(profile==2)"второй" else "основной")
                    if(sponsor)ReceiptInfoLine(R.drawable.ic_scm_diamond,"Денежный перевод не требуется")
                }
                val actions:@Composable ()->Unit={
                    if(pending){
                        if(small){
                            ReceiptAction("Открыть",R.drawable.ic_scm_eye,null,Modifier.fillMaxWidth(),canOpen,review)
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                                ReceiptAction("Принять",R.drawable.ic_scm_check,Color(0xFF176B36),Modifier.weight(1f),enabled){decision(true)}
                                ReceiptAction("Отклонить",R.drawable.ic_scm_close,Color(0xFFA42B27),Modifier.weight(1f),enabled){decision(false)}
                            }
                        }else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
                            ReceiptAction("Открыть",R.drawable.ic_scm_eye,null,Modifier.weight(1f),canOpen,review)
                            ReceiptAction("Принять",R.drawable.ic_scm_check,Color(0xFF176B36),Modifier.weight(1f),enabled){decision(true)}
                            ReceiptAction("Отклонить",R.drawable.ic_scm_close,Color(0xFFA42B27),Modifier.weight(1.15f),enabled){decision(false)}
                        }
                    }else{
                        val reviewerText=if(actor.isBlank())"Кто проверил: сведения не сохранены" else (if(status=="approved")"Подтверждена " else "Отклонена ")+actorLabel+": "+actor
                        ReceiptInfoLine(R.drawable.ic_scm_profile,reviewerText,true)
                        if(row.str("record_at").isNotBlank())Text(scmMoscowStamp(row.str("record_at"))+" МСК",style=MaterialTheme.typography.labelSmall,color=palette.onSurfaceVariant)
                        if(row.optBoolean("has_receipt"))ReceiptAction("Подробнее",R.drawable.ic_scm_eye,null,Modifier.fillMaxWidth(),canOpen,preview)
                    }
                }
                if(small){
                    GoldReceiptThumbnail(row,token,thumbnailCache,canOpen,open)
                    info()
                    actions()
                }else{
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.Top){
                        GoldReceiptThumbnail(row,token,thumbnailCache,canOpen,open)
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                            info()
                            if(wide)actions()
                        }
                    }
                    if(!wide)actions()
                }
                if(level>0)Text(when(level){1->"Вынесен выговор №1";2->"Строгий выговор №2";else->"Снятие с должности · выговор №3"},color=palette.error,style=MaterialTheme.typography.bodySmall)
                if(canWarn)ScmOutline(warn,Modifier.fillMaxWidth(),enabled){ScmGlyph(R.drawable.ic_scm_warning,Modifier.size(18.dp));Spacer(Modifier.width(6.dp));Text("Выговор",color=palette.error)}
            }
        }
    }
}

@Composable private fun ReceiptStatusPill(status:String,tone:Color,ink:Color){
    Surface(color=tone,contentColor=ink,shape=RoundedCornerShape(50)){
        Row(Modifier.padding(horizontal=7.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
            Icon(painterResource(when(status){"approved"->R.drawable.ic_scm_check;"rejected"->R.drawable.ic_scm_close;else->R.drawable.ic_scm_clock}),null,Modifier.size(13.dp),tint=ink)
            Text(when(status){"approved"->"Подтверждено";"rejected"->"Отклонена";else->"На проверке"},fontWeight=FontWeight.Bold,style=MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable private fun ReceiptInfoLine(icon:Int,value:String,emphasis:Boolean=false){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(5.dp)){
        Icon(painterResource(icon),null,Modifier.size(15.dp),tint=MaterialTheme.colorScheme.secondary)
        Text(value,Modifier.weight(1f),style=if(emphasis)MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,fontWeight=if(emphasis)FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable private fun ReceiptAction(label:String,icon:Int,tone:Color?,modifier:Modifier,enabled:Boolean,click:()->Unit){
    val c=MaterialTheme.colorScheme
    val content:@Composable RowScope.()->Unit={
        Icon(painterResource(icon),null,Modifier.size(15.dp))
        Spacer(Modifier.width(3.dp))
        Text(label,style=MaterialTheme.typography.labelSmall,fontWeight=FontWeight.SemiBold)
    }
    if(tone==null)OutlinedButton(click,modifier.heightIn(min=44.dp),enabled=enabled,shape=RoundedCornerShape(9.dp),border=BorderStroke(1.dp,c.secondary),contentPadding=PaddingValues(horizontal=4.dp,vertical=5.dp),colors=ButtonDefaults.outlinedButtonColors(contentColor=c.secondary),content=content)
    else Button(click,modifier.heightIn(min=44.dp),enabled=enabled,shape=RoundedCornerShape(9.dp),contentPadding=PaddingValues(horizontal=4.dp,vertical=5.dp),colors=ButtonDefaults.buttonColors(containerColor=tone,contentColor=Color.White),content=content)
}

internal fun applicationReviewDetails(row:JSONObject):String{
    val uid=row.optLong("uid")
    val profile=row.optInt("game_profile",if(uid<0)2 else if(uid>0)1 else 0)
    return listOf(
        row.str("telegram_name").takeIf{it.isNotBlank()}?.let{"Telegram: $it"}.orEmpty(),
        row.str("nick").ifBlank{row.str("nickname")}.takeIf{it.isNotBlank()}?.let{"Ник: $it"}.orEmpty(),
        row.str("tag").takeIf{it.isNotBlank()}?.let{"Тег: $it"}.orEmpty(),
        if(profile in 1..2)"Игровой профиль: "+(if(profile==2)"второй" else "основной") else "",
        roleLabel(row.str("role")),
        when(row.str("role")){"donat"->"Билеты: ${row.optInt("tickets")} · ${row.optInt("price")} ₽";"ruby"->"Алмазы: ${row.optInt("diamonds")} · Денежный перевод не требуется";else->""}
    ).filter{it.isNotBlank()}.joinToString("\n")
}

internal fun scmMoscowStamp(raw:String):String=runCatching{
    val stamp=runCatching{java.time.OffsetDateTime.parse(raw).toInstant()}.getOrElse{java.time.LocalDateTime.parse(raw).toInstant(java.time.ZoneOffset.UTC)}
    java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(java.time.ZoneId.of("Europe/Moscow")).format(stamp)
}.getOrDefault(raw.replace("T"," ").take(16))
