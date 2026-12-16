package com.scm.party

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject

internal fun applicationMediaArgs(row:JSONObject)=json(
    "slot" to row.optInt("slot"),"round" to row.str("round"),"uid" to row.optLong("uid"),
    "decision_id" to row.optLong("decision_id"),"topup_id" to row.optLong("topup_id"),
    "view_token" to row.str("view_token"))

// Keep receipt media concurrency bounded while allowing a second visible card to load.
private val thumbnailPermit=Semaphore(2)

internal class ReceiptMediaCache: LruCache<String,ReceiptBytes>(24*1024*1024){
    override fun sizeOf(key:String,value:ReceiptBytes)=value.bytes.size
}

/** Stable composition identity, including the exact document and the signed game profile. */
internal fun receiptCardKey(row:JSONObject):String=json(
    "slot" to row.optInt("slot"),"round" to row.str("round"),"uid" to row.optLong("uid"),
    "topup_id" to row.optLong("topup_id"),"decision_id" to row.optLong("decision_id"),
    "id" to row.str("id"),"proof" to row.str("view_token").ifBlank{row.str("receipt_token")},
    "status" to row.str("status")).toString()

@Composable internal fun GoldReceiptThumbnail(row:JSONObject,token:String?,cache:LruCache<String,Bitmap>?,enabled:Boolean,onOpen:()->Unit,width:androidx.compose.ui.unit.Dp=90.dp,mediaCache:ReceiptMediaCache?=null,large:Boolean=false,onReady:(Boolean)->Unit={}){
    val ctx=LocalContext.current
    val args=applicationMediaArgs(row)
    val mediaKey=args.toString()
    val key=mediaKey+if(large)":large" else ":thumb"
    val eligible=token!=null&&cache!=null&&row.optBoolean("has_receipt")&&!row.optBoolean("legacy")&&row.str("view_token").matches(Regex("[a-f0-9]{64}"))
    var visible by remember{mutableStateOf(false)}
    var preview by remember(token,key,cache,eligible){mutableStateOf(if(eligible)cache?.get(key) else null)}
    var loading by remember(token,key,cache){mutableStateOf(false)}
    var failed by remember(token,key){mutableStateOf(false)}
    var retry by remember(token,key){mutableIntStateOf(0)}
    LaunchedEffect(preview,eligible){onReady(preview!=null&&eligible)}
    LaunchedEffect(token,key,cache,visible,eligible,retry){
        if(!eligible){preview=null;loading=false;return@LaunchedEffect}
        // Temporary disabling of action buttons must not cancel an in-flight thumbnail.
        if(!visible){preview=null;loading=false;return@LaunchedEffect}
        val stored=cache?.get(key)
        if(stored!=null){preview=stored;return@LaunchedEffect}
        if(preview!=null)return@LaunchedEffect
        loading=true;failed=false
        try{
            thumbnailPermit.withPermit{
                val existing=cache?.get(key)
                if(existing!=null){preview=existing;return@withPermit}
                val proof=mediaCache?.get(mediaKey)?:goldHttp("/receipts/application_media",token,args,max=20*1024*1024,connectMs=6000,readMs=30000).let{ReceiptBytes(it.bytes,it.mime).also{bytes->mediaCache?.put(mediaKey,bytes)}}
                val page=renderReceipt(ctx,proof,0,thumbnail=!large,inlinePreview=large)
                cache?.put(key,page.image)
                preview=page.image
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){failed=true}
        finally{loading=false}
    }
    val shape=RoundedCornerShape(12.dp)
    Box(Modifier.width(width).height(if(large)(width*1.18f).coerceIn(220.dp,460.dp) else width*1.16f).onGloballyPositioned{coordinates->
        val bounds=coordinates.boundsInWindow()
        visible=bounds.width>1f&&bounds.height>1f
    }.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant).border(1.dp,MaterialTheme.colorScheme.secondary.copy(alpha=.9f),shape).clickable(enabled=enabled,onClick=onOpen),
        contentAlignment=Alignment.Center){
        val bitmap=preview
        if(bitmap!=null)Image(bitmap.asImageBitmap(),if(large)"Чек оплаты" else "Миниатюра чека",Modifier.fillMaxSize().padding(3.dp),contentScale=ContentScale.Fit)
        else if(loading)Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){CircularProgressIndicator(Modifier.size(24.dp),strokeWidth=2.dp);if(large)Text("Загрузка чека…",style=MaterialTheme.typography.bodySmall)}
        else if(failed&&large)Column(horizontalAlignment=Alignment.CenterHorizontally){Text("Не удалось загрузить чек");TextButton(onClick={retry++}){Text("Повторить")}}
        else ScmGoldMedallion(if(row.str("role")=="ruby")R.drawable.ic_scm_diamond else R.drawable.ic_scm_receipt,diameter=40)
        Surface(Modifier.align(Alignment.BottomEnd).padding(3.dp),shape=RoundedCornerShape(7.dp),color=MaterialTheme.colorScheme.surface.copy(alpha=.94f)){
            Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_scm_receipt_zoom),"Открыть чек",Modifier.padding(5.dp).size(18.dp),tint=MaterialTheme.colorScheme.secondary)
        }
    }
}

internal class StaleReceiptCard:IllegalStateException("Заявка уже обработана или изменена. Список обновлён.")

/** Resolve an exact pending snapshot before a direct decision; never download media to decide. */
internal suspend fun staffCardReviewRequest(row:JSONObject,action:suspend (String,JSONObject)->JSONObject):JSONObject{
    val slot=row.optInt("slot")
    val uid=row.optLong("uid")
    val top=row.optLong("topup_id")
    val round=row.str("round")
    if(slot !in 1..2||uid==0L||round.isBlank()||row.str("status")!="pending")throw StaleReceiptCard()
    val prefix=if(top>0)"topup_" else ""
    val pending=action(prefix+"pending",json("slot" to slot))
    if(pending.str("round")!=round)throw StaleReceiptCard()
    val exact=(pending.rows("receipts")+pending.rows("topups")).firstOrNull{
        if(top>0)it.optLong("topup_id")==top&&it.optLong("uid")==uid else it.optLong("uid")==uid
    }?:throw StaleReceiptCard()
    val receiptToken=exact.str("receipt_token")
    if(receiptToken.isBlank())throw StaleReceiptCard()
    if(row.optBoolean("legacy")){
        if(row.str("receipt_token").isBlank()||row.str("receipt_token")!=receiptToken)throw StaleReceiptCard()
    }else{
        val view=row.str("view_token")
        if(view.isBlank()||row.str("id").isBlank())throw StaleReceiptCard()
        val current=action("applications",json()).rows("tasks").firstOrNull{
            it.str("id")==row.str("id")&&it.str("view_token")==view&&it.str("round")==round&&it.optInt("slot")==slot&&it.optLong("uid")==uid&&it.optLong("topup_id")==top&&it.str("status")=="pending"
        }?:throw StaleReceiptCard()
        if(current.str("role")!=row.str("role")||listOf("tickets","diamonds","price").any{current.optLong(it)!=row.optLong(it)})throw StaleReceiptCard()
    }
    return json("slot" to slot,"round" to round,"receipt_token" to receiptToken).apply{
        if(top>0)put("topup_id",top)else put("uid",uid)
    }
}
