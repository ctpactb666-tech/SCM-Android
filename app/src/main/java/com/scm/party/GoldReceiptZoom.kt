package com.scm.party

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

internal fun receiptZoomScale(value:Float)=value.coerceIn(1f,6f)

@Composable private fun ReceiptZoomSurface(bitmap:Bitmap,description:String,modifier:Modifier){
    var scale by remember(bitmap){mutableFloatStateOf(1f)}
    var offset by remember(bitmap){mutableStateOf(Offset.Zero)}
    val image=remember(bitmap){bitmap.asImageBitmap()}
    val motion=LocalScmMotion.current&&androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState().value==androidx.lifecycle.Lifecycle.State.RESUMED
    val reveal=remember(bitmap){androidx.compose.animation.core.Animatable(if(motion).65f else 1f)}
    var revealed by remember(bitmap){mutableStateOf(false)}
    LaunchedEffect(bitmap,motion){
        if(!motion||revealed){revealed=true;reveal.snapTo(1f)}
        else{revealed=true;reveal.animateTo(1f,androidx.compose.animation.core.tween(180))}
    }
    Column(modifier){
        Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF060C08)).clipToBounds()
            .pointerInput(bitmap){detectTransformGestures { centroid,pan,zoom,_ ->
                val next=receiptZoomScale(scale*zoom)
                val center=Offset(size.width/2f,size.height/2f)
                val moved=(offset+center-centroid)*(next/scale)+centroid-center+pan
                val fit=minOf(size.width.toFloat()/bitmap.width,size.height.toFloat()/bitmap.height)
                val x=((bitmap.width*fit*next-size.width)/2f).coerceAtLeast(0f)
                val y=((bitmap.height*fit*next-size.height)/2f).coerceAtLeast(0f)
                offset=Offset(moved.x.coerceIn(-x,x),moved.y.coerceIn(-y,y));scale=next
            }}
            .pointerInput(bitmap){detectTapGestures(onDoubleTap={scale=if(scale>1f)1f else 2.5f;offset=Offset.Zero})},
            contentAlignment=Alignment.Center){
            Image(image,description,Modifier.fillMaxSize().graphicsLayer{alpha=if(motion)reveal.value else 1f;scaleX=scale;scaleY=scale;translationX=offset.x;translationY=offset.y},contentScale=ContentScale.Fit)
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
            TextButton(onClick={scale=receiptZoomScale(scale/1.5f);offset=Offset.Zero},enabled=scale>1f){Text("−")}
            TextButton(onClick={scale=1f;offset=Offset.Zero}){Text("${(scale*100).toInt()}%")}
            TextButton(onClick={scale=receiptZoomScale(scale*1.5f);offset=Offset.Zero},enabled=scale<6f){Text("+")}
        }
    }
}

@Composable internal fun GoldReceiptZoom(bitmap:Bitmap,description:String){
    var full by remember(bitmap){mutableStateOf(false)}
    val height=(LocalConfiguration.current.screenHeightDp*.42f).coerceIn(140f,460f).dp
    ReceiptZoomSurface(bitmap,description,Modifier.fillMaxWidth().height(height))
    ScmOutline({full=true},Modifier.fillMaxWidth()){Text(scmTr("На весь экран"))}
    if(full)Dialog(onDismissRequest={full=false},properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){
            Column(Modifier.fillMaxSize().padding(8.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Text(description,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                    TextButton(onClick={full=false}){Text(scmTr("Закрыть"))}
                }
                ReceiptZoomSurface(bitmap,description,Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}
internal fun receiptType(r:org.json.JSONObject):String=when(r.str("role")){
    "donat"->"Дилер · билеты"
    "ruby"->"Спонсор · алмазы"
    "guest"->when(r.str("payment_method")){"ticket","pass"->"Гость за пропуск";"points","eballs","ebaly"->"Гость за е-баллы";else->"Гость · способ не сохранён"}
    else->"Тип участия не указан"
}
internal fun receiptDate(raw:String):String{
    if(raw.isBlank())return "Дата не сохранена"
    return runCatching{java.time.LocalDateTime.parse(raw).format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))}.getOrElse{raw.take(19).replace('T',' ')}
}
@Composable internal fun GoldReceiptSummary(r:org.json.JSONObject,slot:Int,archive:Boolean=false){
    val type=r.str("role")
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        ScmGoldMedallion(when(type){"ruby"->R.drawable.ic_scm_diamond;"donat"->R.drawable.ic_scm_ticket;"guest"->R.drawable.ic_scm_guests;else->R.drawable.ic_scm_receipt},diameter=36)
        Column(Modifier.weight(1f)){
            Text(r.str("nick").ifBlank{"Участник"},color=GoldLight,style=MaterialTheme.typography.titleSmall)
            Text(scmTr("Сбор №")+"$slot · "+if(slot==1)"Дневной" else "Вечерний",style=MaterialTheme.typography.bodySmall)
            if(r.str("tag").isNotBlank())Text(r.str("tag"),style=MaterialTheme.typography.bodySmall)
        }
        ScmReceiptStatus(r.str("status").ifBlank{"pending"})
    }
    Text(receiptType(r),style=MaterialTheme.typography.bodyMedium,color=GoldLight)
    when(type){
        "ruby"->Text(scmTr("Алмазы: ")+r.optInt("diamonds")+" · не денежный чек",style=MaterialTheme.typography.bodySmall)
        "donat"->Text(scmTr("Билеты: ")+r.optInt("tickets")+" · "+r.optLong("price")+" ₽",style=MaterialTheme.typography.bodySmall)
    }
    Text((if(archive)"Архивирован: " else r.str("record_at_label").ifBlank{"Дата записи"}+": ")+receiptDate(r.str(if(archive)"archived_at" else "record_at")),style=MaterialTheme.typography.bodySmall)
}

/** Full-screen, read-only media viewer: no repeated review form and no decision buttons. */
@Composable internal fun GoldCardReceiptViewer(context:android.content.Context,proof:ReceiptBytes,onClose:()->Unit){
    var index by remember(proof){mutableIntStateOf(0)}
    var rendered by remember(proof){mutableStateOf<ReceiptPage?>(null)}
    var failed by remember(proof){mutableStateOf(false)}
    var retry by remember(proof){mutableIntStateOf(0)}
    LaunchedEffect(proof,index,retry){
        rendered=null;failed=false
        try{rendered=renderReceipt(context,proof,index)}
        catch(e:kotlinx.coroutines.CancellationException){throw e}
        catch(_:Exception){failed=true}
    }
    Dialog(onDismissRequest=onClose,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize(),color=Color(0xFF060C08)){
            Column(Modifier.fillMaxSize().padding(8.dp)){
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    Text("Чек",Modifier.weight(1f),color=Color.White,style=MaterialTheme.typography.titleMedium)
                    IconButton(onClick=onClose){
                        Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_scm_close),"Закрыть чек",tint=Color.White)
                    }
                }
                val page=rendered
                if(page!=null){
                    ReceiptZoomSurface(page.image,"Чек",Modifier.weight(1f).fillMaxWidth())
                    if(page.pages>1)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
                        TextButton(onClick={index--},enabled=index>0){Text("Назад")}
                        Text("${index+1}/${page.pages}",color=Color.White)
                        TextButton(onClick={index++},enabled=index+1<page.pages){Text("Далее")}
                    }
                }else Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center){
                    if(failed)Column(horizontalAlignment=Alignment.CenterHorizontally){Text(scmTr("Не удалось открыть чек"),color=Color.White);TextButton(onClick={retry++}){Text(scmTr("Повторить"))}}else CircularProgressIndicator()
                }
            }
        }
    }
}
