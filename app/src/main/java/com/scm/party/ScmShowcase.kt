package com.scm.party

import androidx.compose.foundation.*
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import org.json.JSONObject
import java.util.UUID

internal fun studioNonce()=UUID.randomUUID().toString().replace("-","")
internal fun studioError(e:Exception):String=when((e as? ApiError)?.detail){
    "quote_changed" -> "Комиссия изменилась. Обновите коллекцию и проверьте сумму."
    "low_platinum" -> "Недостаточно платиновых Е"
    "balance_limit" -> "Превышен лимит баланса"
    "gift_limit" -> "Лимит подарков — 5 за 24 часа"
    "shelf_full" -> "На витрине уже 12 подарков. Сначала скройте один."
    "theme_duplicate" -> "Эта тема уже есть у получателя"
    "direct_unavailable","invalid_peer" -> "Этому участнику сейчас нельзя отправить подарок"
    "sales_closed" -> "Продажи отключены"
    "sold_out" -> "Все экземпляры серии выданы"
    "not_owned" -> "Проверьте владельца и обновите коллекцию"
    "invalid_artwork","artwork_too_large" -> "Нужны JPEG, PNG или MP4 до 600 КБ"
    "unknown_action" -> "Сервер пока не поддерживает студию"
    else -> goldError(e)
}

@Composable internal fun StudioName(mark:JSONObject?,token:String="",content:@Composable ()->Unit){
    if(mark==null || !mark.optBoolean("server_collectible",false)){content();return}
    val color=when(mark.str("rarity").lowercase(java.util.Locale.ROOT)){
        "common"->Color(0xFF49C989)
        "rare"->Color(0xFF579DFF)
        "epic"->Color(0xFFAD75F4)
        "legendary"->Color(0xFFF06464)
        else->MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(Modifier.background(Brush.horizontalGradient(listOf(color.copy(.32f),color.copy(.05f))),RoundedCornerShape(14.dp)).padding(horizontal=5.dp,vertical=1.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
        StudioArt(mark,28.dp,mark.optBoolean("motion",true),token=token)
        Box(Modifier.weight(1f,fill=false)){content()}
    }
}

@Composable internal fun StudioModal(title:String,close:()->Unit,content:@Composable ColumnScope.()->Unit){
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize()){
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding(),horizontalAlignment=Alignment.CenterHorizontally){
                Row(Modifier.widthIn(max=620.dp).fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically){
                    TextButton(onClick=close){Text("Назад")}
                    Text(title,style=MaterialTheme.typography.titleMedium,modifier=Modifier.weight(1f))
                }
                Column(Modifier.widthIn(max=620.dp).fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(14.dp),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp),content=content)
            }
        }
    }
}

internal fun studioDays(item:JSONObject)=((System.currentTimeMillis()/1000-item.optLong("since",System.currentTimeMillis()/1000))/86400L).coerceAtLeast(0)
internal fun studioRank(item:JSONObject)=when(studioDays(item)){
    in 0..29->"I · Новый"
    in 30..89->"II · Сияющий"
    in 90..364->"III · Редкий"
    else->"IV · Легендарный"
}
internal fun verifyStudioOwner(data:JSONObject,item:JSONObject,owner:Long,challenge:String):Boolean{
    val id=item.getInt("id")
    val sku=item.getString("sku")
    val edition=item.getInt("edition")
    val rev=item.getInt("revision")
    val payload="scm-owner-v1|$owner|$id|$sku|$edition|$rev|$challenge"
    val key=java.security.KeyFactory.getInstance("EC").generatePublic(java.security.spec.X509EncodedKeySpec(
        android.util.Base64.decode(data.getString("key"),android.util.Base64.DEFAULT)))
    return java.security.Signature.getInstance("SHA256withECDSA").run{
        initVerify(key)
        update(payload.toByteArray())
        verify(android.util.Base64.decode(data.getString("signature"),android.util.Base64.DEFAULT))
    }
}
private fun collectibleRarity(item:JSONObject)=when(item.str("rarity").lowercase(java.util.Locale.ROOT)){
    "common"->"Обычный" to Color(0xFF49C989)
    "rare"->"Редкий" to Color(0xFF579DFF)
    "epic"->"Эпический" to Color(0xFFAD75F4)
    "legendary"->"Легендарный" to Color(0xFFF06464)
    else->"Редкость не указана" to Color.Gray
}
@Composable internal fun StudioShelf(token:String,owner:Long,gifts:List<JSONObject>,manage:((JSONObject)->Unit)?=null){
    var selected by remember(owner){mutableStateOf<JSONObject?>(null)}
    if(manage==null)Text("Витрина подарков",Modifier.fillMaxWidth(),style=MaterialTheme.typography.titleMedium)
    if(gifts.isEmpty())Text(if(manage==null)"Пока нет выставленных подарков" else "Полученные подарки видны только вам, пока вы не разместите их на витрине.",Modifier.fillMaxWidth())
    else LazyRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
        items(gifts,key={it.optInt("id")}){gift->
            val (rarityLabel,rarityColor)=collectibleRarity(gift)
            Column(Modifier.width(140.dp).background(Brush.verticalGradient(listOf(rarityColor.copy(.16f),MaterialTheme.colorScheme.surface.copy(.85f))),RoundedCornerShape(20.dp)).border(1.dp,rarityColor.copy(alpha=.45f),RoundedCornerShape(20.dp))
                .clickable{if(manage==null)selected=gift else manage(gift)}.padding(7.dp),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)){
                Box(Modifier.background(Brush.radialGradient(listOf(rarityColor.copy(.24f),Color.Transparent)))){
                    StudioArt(gift,108.dp,token=token)
                }
                Text(gift.str("title"),style=MaterialTheme.typography.labelMedium,maxLines=2,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                Text(rarityLabel,color=rarityColor,style=MaterialTheme.typography.labelSmall)
                if(gift.optInt("edition")>0)Text("№ "+gift.optInt("edition"),style=MaterialTheme.typography.labelSmall)
                if(manage!=null)Text(if(gift.optBoolean("visible"))"На витрине" else "Скрыто",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    selected?.let{gift->StudioModal(gift.str("title"),{selected=null}){StudioProof(token,owner,gift)}}
}
@Composable internal fun StudioProof(token:String,owner:Long,gift:JSONObject){
    var status by remember(gift){mutableStateOf("Проверяем экземпляр…")}
    LaunchedEffect(token,owner,gift){
        try{
            val nonce=studioNonce()
            val proof=goldAction(token,"chat","studio_verify",json("owner" to owner,"id" to gift.getInt("id"),"challenge" to nonce))
            check(withContext(Dispatchers.Default){verifyStudioOwner(proof,gift,owner,nonce)})
            status="✓ Подпись SCM проверена"
        }catch(e:CancellationException){throw e}catch(_:Exception){status="Проверка владельца недоступна"}
    }
    val motion=LocalScmMotion.current
    val rarity=gift.str("rarity").lowercase(java.util.Locale.ROOT)
    val glow=when(rarity){
        "rare"->Color(0xFF63B8FF)
        "epic"->Color(0xFFBD82FF)
        "legendary"->Color(0xFFFF626D)
        else->Color(0xFF61C99A)
    }
    val reveal=remember(owner,gift.optInt("id")){androidx.compose.animation.core.Animatable(if(motion)0f else 1f)}
    LaunchedEffect(owner,gift.optInt("id"),motion){
        if(!motion)reveal.snapTo(1f)
        else{
            reveal.snapTo(0f)
            reveal.animateTo(1f,androidx.compose.animation.core.tween(when(rarity){"legendary"->850;"epic"->650;else->400}))
        }
    }
    Box(Modifier.size(184.dp),contentAlignment=Alignment.Center){
        Canvas(Modifier.matchParentSize()){
            val p=reveal.value
            if(motion&&p<1f){
                drawCircle(glow.copy(alpha=(1f-p)*.22f),size.minDimension*(.26f+.22f*p))
                drawCircle(glow.copy(alpha=(1f-p)*.7f),size.minDimension*(.30f+.18f*p),style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                val count=when(rarity){"legendary"->16;"epic"->10;"rare"->6;else->0}
                repeat(count){i->val angle=i*2.0*Math.PI/count;val radius=size.minDimension*(.24f+.23f*p);drawCircle(glow.copy(alpha=(1f-p)*.8f),2.dp.toPx(),androidx.compose.ui.geometry.Offset(center.x+kotlin.math.cos(angle).toFloat()*radius,center.y+kotlin.math.sin(angle).toFloat()*radius))}
            }
        }
        Box(Modifier.graphicsLayer{val p=if(motion)reveal.value else 1f;scaleX=.82f+.18f*p;scaleY=scaleX;alpha=.4f+.6f*p}){
            StudioArt(gift,154.dp,token=token)
        }
    }
    gift.optLong("sender").takeIf{it>0}?.let{sender->
        Text(if(sender==owner)"Из своей коллекции" else "Отправитель · ID $sender",style=MaterialTheme.typography.bodyMedium)
    }
    val cap=gift.optInt("cap")
    val (rarityLabel,rarityColor)=collectibleRarity(gift)
    Text(rarityLabel,color=rarityColor,style=MaterialTheme.typography.titleMedium)
    if(gift.optInt("edition")>0)Text("SCM  № "+gift.optInt("edition")+(if(cap>0)" из $cap" else ""),style=MaterialTheme.typography.titleLarge)
    if(gift.optLong("since")>0)Text(studioDays(gift).toString()+" дн. у владельца")
    Text(status)
}

@Composable internal fun ScmPublicBio(bio:String){
    if(bio.isBlank())return
    var expanded by remember(bio){mutableStateOf(false)}
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface.copy(alpha=.78f),RoundedCornerShape(20.dp))
        .border(1.dp,MaterialTheme.colorScheme.outline.copy(alpha=.24f),RoundedCornerShape(20.dp))
        .clickable{expanded=!expanded}.then(if(LocalScmMotion.current)Modifier.animateContentSize() else Modifier).padding(14.dp),
        verticalArrangement=Arrangement.spacedBy(6.dp)){
        Row(verticalAlignment=Alignment.CenterVertically){
            Text("О себе",Modifier.weight(1f),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.secondary)
            Text(if(expanded)"⌃" else "⌄",color=MaterialTheme.colorScheme.secondary)
        }
        Text(bio,maxLines=if(expanded)Int.MAX_VALUE else 1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
}

internal val LocalScmProfileViewerRole=staticCompositionLocalOf<String>{""}

@Composable internal fun ShowcaseProfile(token:String,person:JSONObject,room:String,viewer:Long,failed:Boolean,
    retry:()->Unit,write:((JSONObject)->Unit)?,options:(()->Unit)?){
    val peer=person.optLong("uid")
    val viewerRole=LocalScmProfileViewerRole.current
    val canSeeGameAccounts=(viewer>0&&viewer==peer)||viewerRole in setOf("superadmin","admin","moderator")
    val canSeeBalances=canSeeGameAccounts
    val design=remember(person){person.optJSONObject("showcase")?:JSONObject()}
    val name=person.str("nickname").ifBlank{"Участник SCM"}
    val accent=if(design.optBoolean("server_collectible",false))when(design.str("rarity").lowercase(java.util.Locale.ROOT)){
        "common"->Color(0xFF49C989)
        "rare"->Color(0xFF579DFF)
        "epic"->Color(0xFFAD75F4)
        "legendary"->Color(0xFFF06464)
        else->MaterialTheme.colorScheme.primary
    }else MaterialTheme.colorScheme.primary
    val profileMotion=LocalScmMotion.current
    val profileReveal=remember(peer){androidx.compose.animation.core.Animatable(if(profileMotion)0f else 1f)}
    LaunchedEffect(peer,profileMotion){
        if(!profileMotion)profileReveal.snapTo(1f)
        else{profileReveal.snapTo(0f);profileReveal.animateTo(1f,androidx.compose.animation.core.tween(320))}
    }
    var give by remember(peer){mutableStateOf(false)}
    if(give)StudioDialog(token,viewer,person,recipient=peer){give=false}
    Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.surface,contentColor=MaterialTheme.colorScheme.onSurface){
        Column(Modifier.verticalScroll(rememberScrollState()),horizontalAlignment=Alignment.CenterHorizontally){
            Column(Modifier.widthIn(max=640.dp).fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){
                Box(Modifier.fillMaxWidth()){
                    Box(Modifier.fillMaxWidth().graphicsLayer{
                        val p=if(profileMotion)profileReveal.value else 1f
                        scaleX=.94f+.06f*p;scaleY=scaleX;alpha=.65f+.35f*p;translationY=(1f-p)*8.dp.toPx()
                    }){StudioHero(token,person,design,room,own=viewer>0&&viewer==peer)}
                    Column(Modifier.align(Alignment.TopEnd).padding(8.dp)){
                    if(peer>0&&viewer>0&&peer!=viewer&&options!=null){
                        var menu by remember(peer){mutableStateOf(false)}
                        Box(Modifier.background(Color(0xDD10241F),RoundedCornerShape(24.dp))){
                            TextButton(onClick={menu=true}){Text("⋮",style=MaterialTheme.typography.titleLarge,color=accent)}
                            DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                                if(options!=null)DropdownMenuItem(text={Text("Настройки переписки")},onClick={menu=false;options.invoke()})
                            }
                        }
                    }else if(options!=null)TextButton(onClick=options){Text("Настройки переписки",color=accent)}
                    }
                }
                Column(Modifier.fillMaxWidth().padding(16.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
                    val role=person.str("role").ifBlank{person.str("current_role")}
                    CompositionLocalProvider(LocalContentColor provides accent){
                        ProvideTextStyle(MaterialTheme.typography.headlineSmall){ScmName(name,role)}
                    }
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                        if(!failed){
                            if(person.has("online"))Text(if(person.optBoolean("online"))"● Онлайн" else "Не в сети",color=if(person.optBoolean("online"))Color(0xFF71E9A1) else MaterialTheme.colorScheme.onSurfaceVariant)
                            val activityLabels=mapOf("game" to "В игре Sunday City","cinema" to "В кинотеатре","overlay" to "В SCM Overlay")
                            val activity=person.optJSONArray("visible_activity")
                            if(activity!=null) (0 until activity.length()).mapNotNull{activityLabels[activity.optString(it)]}.distinct().forEach{label->
                                Text(label,style=MaterialTheme.typography.labelMedium,color=accent)
                            }
                        }
                        if(role.isNotEmpty())GoldRoleBadge(role)
                    }
                    ScmAchievementShelf(scmProfileAchievements(design))
                    if(design.str("status").isNotBlank())Text(design.str("status"),color=accent)
                    if(canSeeGameAccounts&&peer>0&&!failed){
                        Column(horizontalAlignment=Alignment.CenterHorizontally){
                            Text("Telegram ID",style=MaterialTheme.typography.labelSmall)
                            ScmCopyText(peer.toString(),"Telegram ID")
                        }
                    }
                    val gameAccounts=person.rows("profiles").filter{it.optInt("slot") in 1..2&&it.str("nickname").isNotBlank()}
                    if(canSeeGameAccounts&&gameAccounts.isNotEmpty())GoldProfileAccounts(gameAccounts)
                    else if(canSeeGameAccounts&&person.str("tag").isNotBlank()){
                        Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){
                            Text("Игровой аккаунт",style=MaterialTheme.typography.labelSmall)
                            Text(name,style=MaterialTheme.typography.titleMedium)
                            ScmCopyText(person.str("tag"),"Игровой тег")
                        }
                    }
                    ScmPublicBio(design.str("bio"))
                    if(canSeeBalances&&!failed){
                        // Render only explicitly supplied profile wallet fields; never query the viewer's wallet for another user.
                        val profileWallet=person.optJSONObject("wallet")
                        if(profileWallet!=null&&listOf("balance","platinum_balance","tickets").any{profileWallet.has(it)&&!profileWallet.isNull(it)}){
                            GoldHomeBalance(profileWallet,"")
                        }
                    }
                    if(peer>0&&peer!=viewer)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                        if(write!=null)Button(onClick={write(person)},modifier=Modifier.weight(1f).heightIn(min=48.dp),
                            colors=ButtonDefaults.buttonColors(containerColor=accent,contentColor=Color(0xFF10241F))){Text("Написать")}
                        if(token.isNotBlank()&&peer>0&&peer!=viewer)OutlinedButton(onClick={give=true},
                            modifier=Modifier.weight(1f).heightIn(min=48.dp),border=BorderStroke(1.dp,accent)){Text("Отправить подарок",color=accent)}
                    }
                    if(failed)TextButton(onClick=retry){Text("Не удалось обновить профиль · Повторить",color=accent)}
                    // Only display additional personal fields explicitly released by the server.
                    val visibleDetails=person.optJSONObject("visible_details")
                    val birthday=visibleDetails?.str("birthday").orEmpty()
                    val phone=visibleDetails?.str("phone").orEmpty()
                    if(birthday.isNotBlank()||phone.isNotBlank()||(design.optBoolean("server_collectible",false)&&design.str("title").isNotBlank()))Column(Modifier.fillMaxWidth().background(Color.White.copy(.065f),RoundedCornerShape(22.dp)).padding(16.dp),
                        verticalArrangement=Arrangement.spacedBy(8.dp)){
                        if(birthday.isNotBlank()){Text("День рождения",color=accent);Text(birthday)}
                        if(phone.isNotBlank()){Text("Телефон",color=accent);ScmCopyText(phone,"Телефон")}

                        if(design.optBoolean("server_collectible",false)&&design.str("title").isNotBlank())Text("Оформление  ·  "+design.str("title"))

                    }
                    StudioShelf(token,peer,design.rows("gifts").filter{it.optBoolean("server_collectible",false)})
                    if(viewer>0 && peer>0 && viewer!=peer && token.isNotBlank())StudioShared(viewer,peer,accent)

                }
            }
        }
    }
}

@Composable private fun StudioShared(uid:Long,peer:Long,accent:Color){
    val ctx=LocalContext.current
    var dialog by remember(uid,peer){mutableStateOf<ScmPrivateDialog?>(null)}
    LaunchedEffect(uid,peer){dialog=withContext(Dispatchers.IO){runCatching{ScmPrivateDirectory(ctx,uid).list().find{it.peer==peer}}.getOrNull()}}
    val d=dialog?:return
    val drafts=remember(d){ScmDirectDraft(ctx,uid,d.room)}
    var messages by remember(d){mutableStateOf<List<ScmPrivateMessage>>(emptyList())}
    var before by remember(d){mutableStateOf<UUID?>(null)}
    var more by remember(d){mutableStateOf(false)}
    var failed by remember(d){mutableStateOf(false)}
    var selected by remember(d){mutableIntStateOf(0)}
    LaunchedEffect(d,before){
        more=false
        try{
            val rows=withContext(Dispatchers.IO){ScmPrivateHistory(ctx,uid).page(d.room,before,40)}
            messages=messages+rows
            more=rows.size==40
        }catch(e:CancellationException){throw e}catch(_:Exception){failed=true}
    }
    HorizontalDivider(color=Color.White.copy(.15f))
    Text("В переписке на этом устройстве",Modifier.fillMaxWidth(),style=MaterialTheme.typography.labelLarge)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly){
        listOf("Медиа","Файлы","Ссылки").forEachIndexed{i,title->TextButton(onClick={selected=i}){Text(title,color=if(selected==i)accent else Color.White)}}
    }
    val files=remember(messages,selected){messages.filter{m->
        val file=m.attachment
        file!=null && m.downloaded && (file.mime.startsWith("image/")||file.mime.startsWith("video/"))==(selected==0)
    }}
    val links=remember(messages){messages.flatMap{m->Regex("""https?://[^\s<>]+""").findAll(m.text.orEmpty()).take(10).map{it.value}.toList()}.distinct()}
    if(failed)Text("Не удалось прочитать локальную историю")
    else if(selected==2){
        if(links.isEmpty())Text("Ссылок пока нет")
        LazyRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){items(links){link->ScmCopyText(link,"Ссылка",Modifier.width(240.dp))}}
    }else if(files.isEmpty())Text("Загруженных вложений пока нет")
    else LazyRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
        items(files,key={it.id}){m->
            val file=checkNotNull(m.attachment)
            Column(Modifier.width(168.dp)){
                if(selected==0)ScmDraftPreview(drafts,file,author=if(m.sender==uid)"Вы" else d.nickname,sentAt=m.createdMillis)
                else{Text(file.name,maxLines=2);ScmFileExport(drafts,file)}
            }
        }
    }
    if(more)TextButton(onClick={before=messages.last().id}){Text("Показать более ранние",color=accent)}
}
