package com.scm.party

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONObject
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import android.Manifest
import android.media.MediaPlayer
import kotlinx.coroutines.delay

@Composable internal fun GoldMessageGesture(enabled:Boolean,onMenu:()->Unit,onReply:()->Unit,modifier:Modifier=Modifier,content:@Composable ()->Unit){
    val density=LocalDensity.current
    val threshold=with(density){56.dp.toPx()}
    val maxDrag=with(density){78.dp.toPx()}
    val haptic=LocalHapticFeedback.current
    val menu by rememberUpdatedState(onMenu)
    val respond by rememberUpdatedState(onReply)
    var drag by remember{mutableFloatStateOf(0f)}
    var dragging by remember{mutableStateOf(false)}
    var crossed by remember{mutableStateOf(false)}
    val shift by animateFloatAsState(drag,tween(if(dragging)0 else 140),label="chatReplySwipe")
    val menuLabel=scmTr("Действия с сообщением")
    val replyLabel=scmTr("Ответить")
    val gestures=if(enabled)Modifier.semantics {
        onLongClick(label=menuLabel){menu();true}
        customActions=listOf(CustomAccessibilityAction(replyLabel){respond();true})
    }.pointerInput(threshold,maxDrag){
        detectHorizontalDragGestures(
            onDragStart={dragging=true;drag=0f;crossed=false},
            onDragCancel={drag=0f;dragging=false;crossed=false},
            onDragEnd={val fire=crossed;drag=0f;dragging=false;crossed=false;if(fire)respond()},
            onHorizontalDrag={change,amount->
                change.consume()
                drag=(drag+amount).coerceIn(0f,maxDrag)
                val ready=drag>=threshold
                if(ready&&!crossed)haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                crossed=ready
            })
    }.pointerInput(Unit){detectTapGestures(onLongPress={haptic.performHapticFeedback(HapticFeedbackType.LongPress);menu()})} else Modifier
    LaunchedEffect(enabled){if(!enabled){drag=0f;dragging=false;crossed=false}}
    Box(modifier.then(gestures).testTag("scm_message_gesture")){
        if(shift>0f)Box(Modifier.align(Alignment.CenterStart).padding(start=4.dp).size(34.dp).graphicsLayer{alpha=(shift/threshold).coerceIn(0f,1f)},contentAlignment=Alignment.Center){
            ScmGoldMedallion(R.drawable.ic_scm_reply,diameter=30)
        }
        Box(Modifier.graphicsLayer{translationX=shift}){content()}
    }
}

@Composable internal fun GoldChatQuote(name:String,body:String,modifier:Modifier=Modifier){
    Row(modifier.background(Color(0x331A5E35),RoundedCornerShape(6.dp)).padding(horizontal=6.dp,vertical=4.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){
        Box(Modifier.width(3.dp).height(32.dp).background(GoldMid,RoundedCornerShape(2.dp)))
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(1.dp)){
            Text(name,color=MaterialTheme.colorScheme.secondary,style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
            Text(body,style=MaterialTheme.typography.bodySmall,maxLines=1,overflow=TextOverflow.Ellipsis,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable internal fun GoldMessageMenu(message:JSONObject,own:Boolean,staff:Boolean,pinned:Boolean,busy:Boolean,dismiss:()->Unit,react:(String)->Unit,choose:(String)->Unit,serverNow:Double=System.currentTimeMillis()/1000.0){
    val c=MaterialTheme.colorScheme
    val shape=RoundedCornerShape(19.dp)
    val actions=buildList{
        add(Triple("reply","Ответить",R.drawable.ic_scm_reply))
        add(Triple("select","Выделить",R.drawable.ic_scm_check))
        val age=(serverNow-message.optDouble("created",serverNow)).coerceAtLeast(0.0)
        if(own&&age<=300)add(Triple("edit","Редактировать",R.drawable.ic_scm_edit))
        if(staff)add(Triple("pin",if(pinned)"Открепить" else "Закрепить",R.drawable.ic_scm_pin))
        if(staff||(own&&age<=172800))add(Triple("delete","Удалить сообщение",R.drawable.ic_scm_delete))
        if(staff&&!own){add(Triple("mute","Мут на 30 минут",R.drawable.ic_scm_mute));add(Triple("unmute","Снять мут",R.drawable.ic_scm_staff))}
    }
    Dialog(onDismissRequest=dismiss,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.padding(horizontal=16.dp).widthIn(max=340.dp).fillMaxWidth().heightIn(max=(LocalConfiguration.current.screenHeightDp*.84f).dp)
            .border(1.dp,metalEdge(),shape),shape=shape,color=c.surface,contentColor=c.onSurface){
            Column(Modifier.verticalScroll(rememberScrollState()).padding(10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                Text(message.str("nickname").ifBlank{"Сообщение"},color=MaterialTheme.colorScheme.secondary,style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis,modifier=Modifier.padding(horizontal=6.dp,vertical=2.dp))
                Text(message.str("body"),style=MaterialTheme.typography.bodySmall,maxLines=2,overflow=TextOverflow.Ellipsis,modifier=Modifier.padding(horizontal=6.dp,vertical=2.dp))
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
                    listOf("👍","❤️","😂","🔥","👑","👎").forEach{emoji->
                        TextButton(onClick={react(emoji)},enabled=!busy,modifier=Modifier.weight(1f).heightIn(min=44.dp),contentPadding=PaddingValues(0.dp)){Text(emoji,fontSize=23.sp,maxLines=1)}
                    }
                }
                HorizontalDivider(color=GoldMid.copy(alpha=.35f))
                actions.forEach{(key,label,icon)->
                    val destructive=key=="delete"
                    TextButton(onClick={choose(key)},enabled=!busy,modifier=Modifier.fillMaxWidth().heightIn(min=44.dp),
                        colors=ButtonDefaults.textButtonColors(contentColor=if(destructive)c.error else c.onSurface),contentPadding=PaddingValues(horizontal=8.dp,vertical=4.dp)){
                        if(destructive)Icon(androidx.compose.ui.res.painterResource(icon),null,Modifier.size(21.dp),tint=c.error)else ScmGlyph(icon,Modifier.size(21.dp))
                        Spacer(Modifier.width(12.dp))
                        Text(scmTr(label),Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

@Composable internal fun chatBubbleFill(own:Boolean):Brush {
    val style=LocalScmStyle.current
    return Brush.verticalGradient(if(style!=ScmStyle.EMERALD)listOf(if(own)style.own else style.panel,if(own)style.own else style.panel) else if(own)listOf(Color(0xFF184B36),Color(0xFF174735)) else listOf(Color(0xFF1C2D25),Color(0xFF192923)))
}

@Composable internal fun GoldMessageHeader(own:Boolean,name:String,role:String,online:Boolean,textSize:Float){
    Row(Modifier.fillMaxWidth().testTag("scm_message_header"),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
        Column(Modifier.weight(1f,fill=false)){
            if(own)Text(scmTr("Вы"),color=MaterialTheme.colorScheme.secondary,fontSize=(textSize*.82f).coerceIn(11f,19f).sp,fontWeight=FontWeight.SemiBold)
            else ScmName(name,role)
            if(online&&!own)Text(scmTr("онлайн"),color=Color(0xFF71E9A1),style=MaterialTheme.typography.labelSmall,fontSize=(textSize*.75f).coerceIn(10f,16f).sp)
        }
    }
}

@Composable internal fun GoldChatComposer(input:String,onInput:(String)->Unit,textSize:Float,compactHeight:Boolean,canSend:Boolean,focus:FocusRequester,onSend:()->Unit){
    val ctx=LocalContext.current
    val recorder=remember(ctx){ScmVoiceRecorder(ctx)}
    var recording by remember{mutableStateOf(false)}
    var elapsed by remember{mutableIntStateOf(0)}
    var preview by remember{mutableStateOf<java.io.File?>(null)}
    var voiceError by remember{mutableStateOf(false)}
    var player by remember{mutableStateOf<MediaPlayer?>(null)}
    fun finish(){
        preview=recorder.finish()
        recording=false
        voiceError=preview==null
    }
    fun start(){
        try{elapsed=0;voiceError=false;recorder.start{finish()};recording=true}
        catch(_:Exception){voiceError=true;recording=false}
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->if(granted)start()else voiceError=true}
    DisposableEffect(recorder){onDispose{player?.release();recorder.close()}}
    LaunchedEffect(recording){
        if(recording){
            val began=android.os.SystemClock.elapsedRealtime()
            while(recording){elapsed=((android.os.SystemClock.elapsedRealtime()-began)/1000).toInt();if(elapsed>=180){finish();break};delay(200)}
        }
    }
    if(recording||preview!=null){
        Column(Modifier.fillMaxWidth().padding(8.dp)){
            Text(if(recording)scmTr("Запись голосового сообщения")+" · "+String.format(java.util.Locale.ROOT,"%d:%02d",elapsed/60,elapsed%60) else scmTr("Предварительное прослушивание"))
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                TextButton(onClick={player?.release();player=null;recorder.discard();preview=null;recording=false}){Text(scmTr("Отмена"))}
                if(recording)TextButton(onClick={finish()}){Text(scmTr("Остановить"))}
                else TextButton(onClick={
                    player?.release();player=null
                    try{val p=MediaPlayer();player=p;p.setDataSource(requireNotNull(preview).absolutePath);p.prepare();p.start()}catch(_:Exception){player?.release();player=null;voiceError=true}
                }){Text(scmTr("Прослушать"))}
            }
            if(!recording)Text(scmTr("Отправка голосовых сообщений пока недоступна"),style=MaterialTheme.typography.labelSmall)
        }
        return
    }
    if(voiceError)Text(scmTr("Не удалось записать голосовое сообщение"),color=MaterialTheme.colorScheme.error)
    val shape=RoundedCornerShape(24.dp)
    val color=MaterialTheme.colorScheme.onSurface
    Surface(Modifier.fillMaxWidth().testTag("scm_chat_composer").border(1.dp,GoldMid.copy(alpha=.52f),shape),shape=shape,color=Color.Transparent){
        Row(Modifier.background(if(LocalScmStyle.current==ScmStyle.EMERALD)Brush.verticalGradient(listOf(Color(0xBD143524),Color(0xB507180F))) else Brush.verticalGradient(listOf(MaterialTheme.colorScheme.surface,MaterialTheme.colorScheme.surface))).padding(start=10.dp,end=3.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)){
            BasicTextField(value=input,onValueChange=onInput,modifier=Modifier.weight(1f).heightIn(min=40.dp).focusRequester(focus).testTag("scm_chat_input"),
                textStyle=MaterialTheme.typography.bodyMedium.copy(color=color,fontSize=textSize.sp,lineHeight=(textSize*1.28f).sp),
                cursorBrush=SolidColor(MaterialTheme.colorScheme.secondary),maxLines=if(compactHeight)2 else 4,
                decorationBox={inner->Box(Modifier.fillMaxWidth().padding(horizontal=3.dp,vertical=6.dp),contentAlignment=Alignment.CenterStart){
                    if(input.isEmpty())Text(scmTr("Сообщение…"),fontSize=textSize.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    inner()
                }})
            IconButton(modifier=Modifier.size(48.dp),enabled=canSend,onClick={if(input.isNotBlank())onSend()else permission.launch(Manifest.permission.RECORD_AUDIO)},
                colors=IconButtonDefaults.iconButtonColors(contentColor=MaterialTheme.colorScheme.secondary,disabledContentColor=MaterialTheme.colorScheme.secondary.copy(alpha=.35f))){
                Box(Modifier.size(34.dp).background(if(canSend&&input.isNotBlank())GoldMid else GoldMid.copy(alpha=.22f),RoundedCornerShape(50)),contentAlignment=Alignment.Center){
                    Icon(painterResource(if(input.isNotBlank())R.drawable.ic_scm_send else android.R.drawable.ic_btn_speak_now),scmTr(if(input.isNotBlank())"Отправить" else "Записать голосовое сообщение"),Modifier.size(20.dp),tint=if(canSend&&input.isNotBlank())Color(0xFF10251A) else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
