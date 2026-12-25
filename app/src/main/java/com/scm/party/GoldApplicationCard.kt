package com.scm.party

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable internal fun GoldApplicationCard(row:JSONObject,role:String,enabled:Boolean,review:()->Unit,preview:()->Unit,warn:()->Unit,token:String?=null,thumbnailCache:LruCache<String,Bitmap>?=null,decision:(Boolean)->Unit={review()},mediaCache:ReceiptMediaCache?=null){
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
    val tone=when(status){"approved"->Color(0xFF176B36);"rejected"->Color(0xFFA42B27);else->Color(0xFFFFC52C)}
    val toneText=if(pending)Color(0xFF211600)else Color.White
    ScmCard(Modifier.fillMaxWidth()){
        BoxWithConstraints(Modifier.fillMaxWidth().padding(10.dp)){
            val fontScale=LocalDensity.current.fontScale
            val cardWidth=maxWidth
            val wide=cardWidth>=520.dp&&fontScale<=1.15f
            val small=cardWidth<280.dp||fontScale>1.35f
            val thumbWidth=when{small->120.dp;wide->(cardWidth*.25f).coerceIn(112.dp,164.dp);else->(cardWidth*.29f).coerceIn(82.dp,110.dp)}
            val infoWidth=if(small)cardWidth else cardWidth-thumbWidth-9.dp
            val paired=infoWidth>=360.dp&&fontScale<=1.15f
            val inlineActions=wide&&infoWidth>=340.dp
            val statusInline=infoWidth>=235.dp&&fontScale<=1.2f&&row.optLong("topup_id")==0L
            val stackActions=(if(inlineActions)infoWidth else cardWidth)<330.dp||fontScale>1.15f
            Column(verticalArrangement=Arrangement.spacedBy(7.dp)){
                val info:@Composable ()->Unit={
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
                        Surface(shape=RoundedCornerShape(50),border=BorderStroke(1.dp,palette.secondary.copy(alpha=.65f)),color=palette.surface){
                            Text("Сбор №${row.optInt("slot")}"+if(row.optLong("topup_id")>0)" · Докупка" else "",Modifier.padding(horizontal=7.dp,vertical=4.dp),color=palette.secondary,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.labelSmall)
                        }
                        if(statusInline)ReceiptStatusPill(status,tone,toneText)
                    }
                    if(!statusInline)ReceiptStatusPill(status,tone,toneText)
                    ReceiptInfoLine(if(sponsor)R.drawable.ic_scm_diamond else R.drawable.ic_scm_gamepad,listOf(roleLabel(row.str("role")),when(row.str("role")){"donat"->"${row.optInt("tickets")} ${receiptTicketLabel(row.optInt("tickets"))}";"ruby"->"${row.optInt("diamonds")} алмазов";else->""},if(!sponsor&&row.optInt("price")>0)"${row.optInt("price")} ₽" else "").filter{it.isNotBlank()}.joinToString(" · "),true)
                    HorizontalDivider(color=palette.outline.copy(alpha=.3f))
                    val telegram=row.str("telegram_name")
                    val tag=row.str("tag")
                    val profileText=if(profile in 1..2)"Игровой профиль: "+(if(profile==2)"второй" else "основной") else ""
                    if(paired){
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            Box(Modifier.weight(1f)){if(telegram.isNotBlank())ReceiptInfoLine(R.drawable.ic_scm_telegram,"Telegram: "+telegram)}
                            Box(Modifier.weight(1f)){ReceiptInfoLine(R.drawable.ic_scm_gamepad,"Ник: "+nick)}
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            Box(Modifier.weight(1f)){if(tag.isNotBlank())ReceiptInfoLine(R.drawable.ic_scm_tag,"Тег: "+tag)}
                            Box(Modifier.weight(1f)){if(profileText.isNotBlank())ReceiptInfoLine(R.drawable.ic_scm_guests,profileText)}
                        }
                    }else{
                        if(telegram.isNotBlank())ReceiptInfoLine(R.drawable.ic_scm_telegram,"Telegram: "+telegram)
                        ReceiptInfoLine(R.drawable.ic_scm_gamepad,"Ник: "+nick)
                        if(tag.isNotBlank())ReceiptInfoLine(R.drawable.ic_scm_tag,"Тег: "+tag)
                        if(profileText.isNotBlank())ReceiptInfoLine(R.drawable.ic_scm_guests,profileText)
                    }
                    if(sponsor){
                        HorizontalDivider(color=palette.outline.copy(alpha=.28f))
                        ReceiptInfoLine(R.drawable.ic_scm_diamond,"Денежный перевод не требуется",note=true)
                    }
                }
                val actions:@Composable ()->Unit={
                    if(pending){
                        if(stackActions){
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
                        val reviewer:@Composable ()->Unit={
                            Surface(color=if(status=="approved")Color(0xFF176B36).copy(alpha=.20f) else palette.errorContainer.copy(alpha=.35f),shape=RoundedCornerShape(10.dp)){
                                Column(Modifier.padding(6.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                                    ReceiptInfoLine(R.drawable.ic_scm_profile,reviewerText,true,approved=status=="approved")
                                    if(row.str("record_at").isNotBlank())Text(scmMoscowStamp(row.str("record_at"))+" МСК",style=MaterialTheme.typography.labelSmall,color=palette.onSurfaceVariant)
                                }
                            }
                        }
                        if(!stackActions&&row.optBoolean("has_receipt")){
                            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
                                Box(Modifier.weight(1f)){reviewer()}
                                ReceiptAction("Подробнее",R.drawable.ic_scm_arrow,null,Modifier.widthIn(min=114.dp),canOpen,preview)
                            }
                        }else{
                            reviewer()
                            if(row.optBoolean("has_receipt"))ReceiptAction("Подробнее",R.drawable.ic_scm_arrow,null,Modifier.fillMaxWidth(),canOpen,preview)
                        }
                    }
                }
                if(pending){
                    var documentReady by remember(token,receiptCardKey(row)){mutableStateOf(false)}
                    val requiresPreview=token!=null&&row.optBoolean("has_receipt")&&!row.optBoolean("legacy")&&row.str("view_token").matches(Regex("[a-f0-9]{64}"))
                    val controls:@Composable ()->Unit={
                        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                            if(cardWidth<300.dp||fontScale>1.3f){
                                ReceiptAction("Принять",R.drawable.ic_scm_check,Color(0xFF176B36),Modifier.fillMaxWidth().heightIn(min=56.dp),enabled&&(!requiresPreview||documentReady)){decision(true)}
                                ReceiptAction("Отклонить",R.drawable.ic_scm_close,Color(0xFFA42B27),Modifier.fillMaxWidth().heightIn(min=56.dp),enabled){decision(false)}
                            }else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                ReceiptAction("Принять",R.drawable.ic_scm_check,Color(0xFF176B36),Modifier.weight(1f).heightIn(min=56.dp),enabled&&(!requiresPreview||documentReady)){decision(true)}
                                ReceiptAction("Отклонить",R.drawable.ic_scm_close,Color(0xFFA42B27),Modifier.weight(1f).heightIn(min=56.dp),enabled){decision(false)}
                            }
                        }
                    }
                    val document:@Composable (androidx.compose.ui.unit.Dp)->Unit={width->
                        Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
                            GoldReceiptThumbnail(row,token,thumbnailCache,canOpen,open,width,mediaCache,large=true,onReady={documentReady=it})
                            Text("Нажмите на чек для увеличения",style=MaterialTheme.typography.labelSmall,color=palette.secondary)
                        }
                    }
                    if(cardWidth>=640.dp&&fontScale<=1.15f){
                        val documentWidth=(cardWidth*.56f).coerceAtMost(560.dp)
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.Top){
                            document(documentWidth)
                            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)){info()}
                        }
                        controls()
                    }else{
                        info()
                        document(cardWidth)
                        controls()
                    }
                }else if(small){
                    GoldReceiptThumbnail(row,token,thumbnailCache,canOpen,open,thumbWidth,mediaCache)
                    info()
                    actions()
                }else{
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.Top){
                        GoldReceiptThumbnail(row,token,thumbnailCache,canOpen,open,thumbWidth,mediaCache)
                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                            info()
                            if(inlineActions)actions()
                        }
                    }
                    if(!inlineActions)actions()
                }
                if(level>0)Text(when(level){1->"Вынесен выговор №1";2->"Строгий выговор №2";else->"Снятие с должности · выговор №3"},color=palette.error,style=MaterialTheme.typography.bodySmall)
                if(canWarn)ScmOutline(warn,Modifier.fillMaxWidth(),enabled){ScmGlyph(R.drawable.ic_scm_warning,Modifier.size(18.dp));Spacer(Modifier.width(6.dp));Text("Выговор",color=palette.error)}
            }
        }
    }
}

@Composable private fun ReceiptStatusPill(status:String,tone:Color,ink:Color){
    val motion=LocalScmMotion.current
    var previousStatus by remember{mutableStateOf(status)}
    val reveal=remember{androidx.compose.animation.core.Animatable(1f)}
    LaunchedEffect(status,motion){
        val changed=previousStatus!=status
        previousStatus=status
        if(motion&&changed&&(status=="approved"||status=="rejected")){
            reveal.snapTo(.86f);reveal.animateTo(1f,androidx.compose.animation.core.tween(260))
        }else reveal.snapTo(1f)
    }
    Surface(modifier=Modifier.graphicsLayer{val p=if(motion)reveal.value else 1f;scaleX=p;scaleY=p;alpha=.65f+.35f*p},color=tone,contentColor=ink,shape=RoundedCornerShape(50),border=BorderStroke(1.dp,when(status){"approved"->Color(0xFF6DDE78);"rejected"->Color(0xFFFF8B80);else->Color(0xFFFFD24D)})){
        Row(Modifier.padding(horizontal=7.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
            Icon(painterResource(when(status){"approved"->R.drawable.ic_scm_check;"rejected"->R.drawable.ic_scm_close;else->R.drawable.ic_scm_clock}),null,Modifier.size(13.dp),tint=ink)
            Text(when(status){"approved"->"Подтверждено";"rejected"->"Отклонена";else->"На проверке"},fontWeight=FontWeight.Bold,style=MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable private fun ReceiptInfoLine(icon:Int,value:String,emphasis:Boolean=false,note:Boolean=false,approved:Boolean=false){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(5.dp)){
        Icon(painterResource(icon),null,Modifier.size(15.dp),tint=when{approved->Color(0xFF75D88D);icon==R.drawable.ic_scm_telegram->Color(0xFF38AEE8);icon==R.drawable.ic_scm_diamond&&!note->Color(0xFF58C9FF);else->MaterialTheme.colorScheme.secondary})
        Text(value,Modifier.weight(1f),style=if(emphasis)MaterialTheme.typography.bodyMedium else MaterialTheme.typography.bodySmall,fontWeight=if(emphasis)FontWeight.SemiBold else FontWeight.Normal,fontStyle=if(note)FontStyle.Italic else FontStyle.Normal,color=if(note)MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable private fun ReceiptAction(label:String,icon:Int,tone:Color?,modifier:Modifier,enabled:Boolean,click:()->Unit){
    val c=MaterialTheme.colorScheme
    val shape=RoundedCornerShape(12.dp)
    val positive=tone==Color(0xFF176B36)
    val border=if(!enabled)c.outline.copy(alpha=.35f) else if(tone==null)c.secondary else if(positive)Color(0xFF7BE85A) else Color(0xFFFF7971)
    val colors=when{
        !enabled->listOf(c.surfaceVariant,c.surfaceVariant)
        tone==null->listOf(c.surface,c.surface.copy(alpha=.92f))
        positive->listOf(Color(0xFF198E31),Color(0xFF08491F))
        else->listOf(Color(0xFFBD392D),Color(0xFF651C18))
    }
    val foreground=if(!enabled)c.onSurfaceVariant else if(tone==null)c.secondary else Color.White
    Row(modifier.heightIn(min=48.dp).clip(shape).background(Brush.verticalGradient(colors)).border(1.dp,border,shape)
        .clickable(enabled=enabled,role=Role.Button,onClick=click).padding(horizontal=5.dp,vertical=7.dp),
        horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
        Icon(painterResource(icon),null,Modifier.size(18.dp),tint=foreground)
        Spacer(Modifier.width(4.dp))
        Text(label,style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.SemiBold,color=foreground,textAlign=TextAlign.Center)
    }
}

internal fun receiptTicketLabel(count:Int):String=when{
    count%100 in 11..14->"билетов"
    count%10==1->"билет"
    count%10 in 2..4->"билета"
    else->"билетов"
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

/** Only the two approved receipt queues; counts come from the authenticated feed. */
@Composable internal fun ReceiptReviewFilters(fresh:Int,approved:Int,selected:Int,enabled:Boolean,onSelect:(Int)->Unit){
    val palette=MaterialTheme.colorScheme
    val shape=RoundedCornerShape(50)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)){
        listOf("Новые ($fresh)","Подтверждено ($approved)").forEachIndexed{index,label->
            val active=selected==index
            val ink=if(active)palette.onSecondary else palette.onSurface
            val fill=if(active)Brush.verticalGradient(listOf(palette.secondary,palette.secondary.copy(alpha=.83f))) else Brush.verticalGradient(listOf(palette.surfaceVariant,palette.surface))
            Row(Modifier.weight(1f).heightIn(min=48.dp).clip(shape).background(fill)
                .border(1.dp,palette.secondary.copy(alpha=if(enabled)1f else .4f),shape)
                .clickable(enabled=enabled,role=Role.Tab){onSelect(index)}
                .padding(horizontal=8.dp,vertical=7.dp),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){
                if(index==1){
                    Icon(painterResource(R.drawable.ic_scm_check),null,Modifier.size(16.dp),tint=if(active)ink else Color(0xFF75D88D))
                    Spacer(Modifier.width(4.dp))
                }
                Text(label,Modifier.weight(1f,fill=false),style=MaterialTheme.typography.labelMedium,color=ink,textAlign=TextAlign.Center,fontWeight=if(active)FontWeight.Bold else FontWeight.Medium)
                if(index==0&&fresh>0){
                    Spacer(Modifier.width(5.dp))
                    Box(Modifier.size(7.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xFF00D06A)))
                }
            }
        }
    }
}
