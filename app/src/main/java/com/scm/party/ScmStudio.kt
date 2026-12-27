package com.scm.party

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONObject
import java.util.UUID

private val studioRoom=UUID.nameUUIDFromBytes("scm.studio.private".toByteArray())
private val studioRecord=UUID.nameUUIDFromBytes("studio.inventory.v1".toByteArray())

@Composable internal fun StudioButton(token:String,uid:Long,home:JSONObject,identity:JSONObject?,admin:Boolean=false,galleryOnly:Boolean=false){
    var open by remember(token,uid,admin){mutableStateOf(false)}
    var initialGiftSku by remember(token,uid){mutableStateOf("")}
    var shelf by remember(token,uid){mutableStateOf<List<JSONObject>>(emptyList())}
    var selectedGift by remember(token,uid){mutableStateOf<JSONObject?>(null)}
    var shelfLoaded by remember(token,uid){mutableStateOf(false)}
    var shelfCursor by remember(token,uid){mutableIntStateOf(0)}
    var shelfLoading by remember(token,uid){mutableStateOf(false)}
    var shelfError by remember(token,uid){mutableStateOf(false)}
    var shelfRequest by remember(token,uid){mutableIntStateOf(0)}
    var appendShelf by remember(token,uid){mutableStateOf(false)}
    LaunchedEffect(token,uid,open,admin,galleryOnly,shelfRequest){
        if(!admin&&galleryOnly&&!open&&uid>0){
            val before=if(appendShelf&&shelfLoaded)shelfCursor else 0
            shelfLoading=true
            shelfError=false
            try{
                val body=if(before>0)json("before" to before) else JSONObject()
                val fresh=goldAction(token,"chat","studio_get",body)
                check(fresh.optLong("uid")==uid)
                val profile=fresh.getJSONObject("profile")
                val cursor=profile.optInt("before")
                check(cursor>=0&&(before==0||cursor<before))
                val visible=linkedMapOf<Int,JSONObject>()
                if(before>0)shelf.forEach{visible[it.optInt("id")]=it}
                profile.rows("gifts").filter{it.optBoolean("server_collectible",false)}.forEach{
                    val id=it.optInt("id")
                    if(id>0)visible[id]=it
                }
                shelf=visible.values.toList()
                shelfCursor=cursor
                shelfLoaded=true
            }catch(e:CancellationException){throw e}
            catch(_:Exception){shelfError=true}
            finally{shelfLoading=false;appendShelf=false}
        }
    }
    if(!admin&&galleryOnly&&shelfLoaded){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Text("Подарки · "+shelf.size+(if(shelfCursor>0)"+" else ""),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            TextButton(onClick={open=true}){Text("Мои питомцы и подарки")}
        }
        if(shelf.isEmpty()&&shelfCursor==0)Text("У вас пока нет коллекционных подарков",style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
        else if(shelf.isNotEmpty())StudioShelf(token,uid,shelf){selectedGift=it}
        if(shelfCursor>0)ScmOutline({appendShelf=true;shelfRequest++},Modifier.fillMaxWidth(),!shelfLoading){Text("Ещё подарки")}
    }
    if(!admin&&galleryOnly&&shelfError){
        Text("Не удалось обновить коллекцию",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick={appendShelf=false;shelfRequest++},enabled=!shelfLoading){Text("Повторить обновление")}
    }
    selectedGift?.let{gift->
        StudioModal(gift.str("title"),{selectedGift=null}){
            StudioProof(token,uid,gift)
            Button(onClick={selectedGift=null;initialGiftSku=gift.str("sku");open=true},modifier=Modifier.fillMaxWidth()){
                Text("Открыть оформление подарка")
            }
        }
    }
    if(!admin&&galleryOnly&&!shelfLoaded)ScmActionTile("Мои питомцы и подарки","Открыть коллекцию",R.drawable.ic_scm_palette){open=true}
    if(!galleryOnly)ScmActionTile(if(admin)"Управление коллекциями" else "Управление коллекцией",
        if(admin)"Каталог, обложки, выдача и история" else "Питомцы, подарки и публичный профиль",R.drawable.ic_scm_palette){open=true}
    if(open){
        val person=remember(uid,identity){JSONObject(home.optJSONObject("profile")?.toString()?:"{}")
            .put("uid",uid).put("avatar_version",identity?.str("avatar_version").orEmpty())}
        StudioDialog(token,uid,person,admin=admin,initialGiftSku=initialGiftSku){open=false;initialGiftSku=""}
    }
}

@Composable private fun StudioRail(items:List<JSONObject>,selected:String,token:String="",choose:(JSONObject)->Unit){
    LazyRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        items(items,key={it.str("sku")}){item->
            val sku=item.str("sku")
            Column(Modifier.width(116.dp).clip(RoundedCornerShape(18.dp))
                .background(if(sku==selected)MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant)
                .clickable{choose(item)}.padding(9.dp),horizontalAlignment=Alignment.CenterHorizontally){
                StudioArt(item,92.dp,token=token)
                Text(item.str("title"),style=MaterialTheme.typography.labelLarge,maxLines=2)
                if(item.optInt("cap")>0)Text("Серия · "+item.optInt("cap"),style=MaterialTheme.typography.labelSmall)
                if(item.optInt("price")>0)Text("Продажи закрыты",style=MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable private fun StudioChoices(values:Map<String,String>,value:String,choose:(String)->Unit){
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
        values.forEach{(key,title)->FilterChip(selected=value==key,onClick={choose(key)},label={Text(title)})}
    }
}

@Composable internal fun StudioDialog(token:String,uid:Long,person:JSONObject,recipient:Long=0,admin:Boolean=false,initialGiftSku:String="",close:()->Unit){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    val giving=recipient>0
    var data by remember{mutableStateOf<JSONObject?>(null)}
    var busy by remember{mutableStateOf(true)}
    var online by remember{mutableStateOf(false)}
    var note by remember{mutableStateOf("")}
    var transferEvent by remember(token,uid,recipient){mutableIntStateOf(0)}
    val transferMotion=LocalScmMotion.current
    val transferPulse=remember(token,uid,recipient){androidx.compose.animation.core.Animatable(1f)}
    val transferForeground=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState().value==androidx.lifecycle.Lifecycle.State.RESUMED
    var consumedTransfer by remember(token,uid,recipient){mutableIntStateOf(0)}
    LaunchedEffect(transferEvent,transferMotion,transferForeground){
        if(transferEvent>consumedTransfer){
            consumedTransfer=transferEvent
            if(transferMotion&&transferForeground){
                transferPulse.snapTo(0f)
                transferPulse.animateTo(1f,androidx.compose.animation.core.tween(650))
            }else transferPulse.snapTo(1f)
        }else transferPulse.snapTo(1f)
    }
    var failed by remember{mutableStateOf(false)}
    var chosen by remember(initialGiftSku){mutableStateOf(initialGiftSku)}
    var detail by remember{mutableStateOf<JSONObject?>(null)}
    var confirmation by remember{mutableStateOf<JSONObject?>(null)}
    var nonce by remember(chosen,detail){mutableStateOf(studioNonce())}
    var request by remember{mutableIntStateOf(0)}
    var section by remember(initialGiftSku){mutableStateOf(if(initialGiftSku.isBlank())"owned" else "catalog")}
    val self=!admin&&!giving
    suspend fun refresh(){
        val fresh=goldAction(token,"chat",if(admin)"studio_admin" else "studio_get")
        if(!admin)check(uid>0&&fresh.optLong("uid")==uid)
        if(self){
            val profile=fresh.getJSONObject("profile")
            val rows=profile.getJSONArray("gifts")
            var cursor=profile.optInt("before")
            while(cursor>0&&rows.length()<4000){
                val next=goldAction(token,"chat","studio_get",json("before" to cursor))
                check(next.optLong("uid")==uid)
                val page=next.getJSONObject("profile")
                page.rows("gifts").forEach{rows.put(it)}
                val last=page.optInt("before")
                check(last<cursor)
                cursor=last
            }
            withContext(Dispatchers.IO){
                runCatching{ScmPrivateVault(ctx,uid).put(studioRoom,studioRecord,fresh.toString().toByteArray())}
                    .onFailure{note="Не удалось сохранить копию на телефоне"}
            }
        }
        online=true
        data=fresh
    }
    LaunchedEffect(request){
        busy=true
        failed=false
        note=""
        if(self&&uid>0&&data==null){
            data=withContext(Dispatchers.IO){runCatching{
                ScmPrivateVault(ctx,uid).get(studioRoom,studioRecord)?.let{JSONObject(String(it,Charsets.UTF_8))}?.takeIf{it.optLong("uid")==uid}
            }.getOrNull()}
        }
        try{refresh()}catch(e:CancellationException){throw e}catch(e:Exception){
            online=false;failed=true;note=studioError(e)
        }finally{busy=false}
    }
    fun submit(action:String,body:JSONObject,success:String){
        if(busy||!online)return
        busy=true;failed=false;note=""
        scope.launch{
            try{
                val result=goldAction(token,"chat","studio_"+action,body)
                if(action in listOf("credit","send","transfer","buy"))scmWalletChanges.tryEmit(token)
                if(!admin&&action in listOf("send","transfer"))transferEvent++
                nonce=studioNonce()
                note=success+(if(result.has("edition"))" № "+result.optInt("edition") else "")
                detail=null
                if(self)withContext(Dispatchers.IO){runCatching{ScmPrivateVault(ctx,uid).remove(studioRoom,studioRecord)}}
                try{refresh()}catch(e:CancellationException){throw e}catch(_:Exception){online=false;note+=" · обновите коллекцию"}
            }catch(e:CancellationException){throw e}catch(e:Exception){failed=true;note=studioError(e)}
            finally{busy=false}
        }
    }
    val title=when{admin->"Управление коллекциями";giving->"Подарок · "+person.str("nickname");else->"Моя коллекция"}
    val profile=data?.optJSONObject("profile")?:JSONObject()
    val catalog=data?.rows("items").orEmpty().filter{admin||(it.str("kind")=="pet"&&it.optBoolean("server_collectible",false)&&(it.optBoolean("enabled")||it.optBoolean("owned")))}
    val gifts=profile.rows("gifts").filter{admin||it.optBoolean("server_collectible",false)}
        val fallback=if(giving)"" else profile.str("sku")
        val item=catalog.find{it.str("sku")==chosen}?:catalog.find{it.str("sku")==fallback}?:catalog.firstOrNull()
        val sku=item?.str("sku").orEmpty()
        var frame by remember(uid,sku,profile.str("frame")){mutableStateOf(profile.str("frame").ifBlank{"orbit"})}
        val accent=when(sku){
            "robot","snow","owl"->"ice";"dragon","ship"->"mint";"time","sakura"->"rose";else->"gold"
        }
        var motion by remember(uid,profile.optBoolean("motion",true),sku){mutableStateOf(profile.optBoolean("motion",true))}
        val design=JSONObject(item?.toString()?:"{}").put("accent",accent).put("motion",motion).put("frame",frame)
    StudioFixedModal(title,close,footer={
        if(self&&section=="catalog"&&item!=null){
            val owned=item.optBoolean("owned")&&item.str("kind")=="pet"&&item.optBoolean("server_collectible",false)
            if(!owned)Text("Для применения сначала получите подарок",style=MaterialTheme.typography.bodySmall)
            Button(modifier=Modifier.fillMaxWidth(),enabled=owned&&online&&!busy,onClick={
                submit("save",json("sku" to sku,"accent" to accent,"motion" to motion,"frame" to frame,
                    "preserve_bio" to true,"status" to profile.str("status"),"bio" to profile.str("bio")),"Профиль обновлён")
            }){Text(if(sku==profile.str("sku"))"Сохранить оформление" else "Активировать питомца")}
        }
    }){
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(note.isNotEmpty()){
            ScmBanner(note,failed)
            if(!failed&&transferMotion&&transferForeground&&transferEvent>0&&transferPulse.value<1f){
                val energy=MaterialTheme.colorScheme.primary
                Canvas(Modifier.fillMaxWidth().height(8.dp)){
                    val p=transferPulse.value
                    drawLine(energy.copy(alpha=1f-p),androidx.compose.ui.geometry.Offset(0f,size.height/2),androidx.compose.ui.geometry.Offset(size.width*p,size.height/2),strokeWidth=4.dp.toPx(),cap=androidx.compose.ui.graphics.StrokeCap.Round)
                }
            }
        }
        if(!busy)TextButton(onClick={request++}){Text(if(online)"Обновить" else "Повторить подключение")}
        val result=data?:return@StudioFixedModal
        if(!admin&&result.has("balance"))Text("Платиновые Е · "+result.optLong("balance"),style=MaterialTheme.typography.titleMedium)
        if(!online)Text("Копия на телефоне · изменения доступны после синхронизации")
        if(admin){
            StudioAdmin(token,result,busy||!online,::submit)
            return@StudioFixedModal
        }
        if(item!=null)Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(22.dp),color=MaterialTheme.colorScheme.surface){
            Column(horizontalAlignment=Alignment.CenterHorizontally){
                StudioHero(token,person,design,own=self)
                Text(person.str("nickname").ifBlank{"SCM Party"},color=studioColors[accent]?:studioGold,style=MaterialTheme.typography.titleLarge)
                Text(item.str("title"),Modifier.padding(10.dp),color=studioGold)
            }
        }
        if(self){
            val active=catalog.firstOrNull{it.str("kind")=="pet"&&it.str("sku")==profile.str("sku")&&it.optBoolean("owned")}
            Text(if(active==null)"Активный питомец не выбран" else "Активный питомец · "+active.str("title"),style=MaterialTheme.typography.titleMedium)
            StudioChoices(mapOf("owned" to "Мои подарки","catalog" to "Магазин коллекций"),section){section=it}
            if(section=="owned"){
                Text("Мои подарки · "+gifts.size,style=MaterialTheme.typography.titleMedium)
                if(gifts.isEmpty())Text("В коллекции пока нет подарков.")
                else StudioShelf(token,uid,gifts){detail=it}
                val legacyBadge=profile.str("badge")
                if(legacyBadge.isNotBlank()){
                    val level=when(legacyBadge){"Первый сбор"->1;"Завсегдатай"->2;"Ветеран SCM"->3;"Легенда сезона"->4;else->0}
                    ScmAchievementShelf(listOf(ScmAchievement(ScmAchievementKind.SCM,legacyBadge,null,level,"Текущее звание по действующей статистике сервера. Накопительные достижения пока недоступны.")))
                }
                return@StudioFixedModal
            }
        }
        if(item==null){Text("Новые коллекции появятся после обновления серверного каталога.");return@StudioFixedModal}
        Text("Каталог · примерка оформления",style=MaterialTheme.typography.titleMedium)
        Text("Персонажи и артефакты",Modifier.fillMaxWidth(),style=MaterialTheme.typography.titleMedium)
        StudioRail(catalog.filter{it.str("kind")=="pet"},sku,token){chosen=it.str("sku")}
        if(giving){
            val root=result.optBoolean("root")
            val free=item.optBoolean("free")
            Text(if(item.optInt("cap")>0)"Лимитированная серия · выдаёт суперадмин" else if(free)"До 5 подарков за 24 часа" else "Продажи пока отключены")
            if(free||root)Button(enabled=online&&!busy,onClick={
                confirmation=json("owner" to recipient,"sku" to sku,"nonce" to nonce,"grant" to (root&&!free),"fee" to if(root&&!free)0 else item.optInt("fee"))
            }){Text("Подарить · "+item.str("title"))}
            if(gifts.isNotEmpty()){
                Text("Передать свой экземпляр",style=MaterialTheme.typography.titleMedium)
                StudioShelf(token,uid,gifts){detail=it}
            }
        }else if(item.optBoolean("owned")){
            Text("Фирменное оформление питомца",Modifier.fillMaxWidth())
            ScmSettingSwitch("Анимация оформления","Воспроизводить анимацию оформления активного питомца",motion){motion=it}
            StudioChoices(mapOf("orbit" to "Орбита","simple" to "Кольцо","none" to "Без рамки"),frame){frame=it}
        }else Text("Примерка · для применения получите этот подарок")
    }
    detail?.let{gift->
        StudioModal(gift.str("title"),{detail=null}){
            StudioProof(token,uid,gift)
            if(giving){
                Text("После передачи этот экземпляр перейдёт к "+person.str("nickname")+" и исчезнет из вашей коллекции.")
                Button(enabled=online&&!busy,onClick={
                    confirmation=json("id" to gift.getInt("id"),"owner" to recipient,"revision" to gift.getInt("revision"),"nonce" to nonce,"fee" to (catalog.firstOrNull{it.str("sku")==gift.str("sku")}?.optInt("fee")?:0))
                }){Text("Передать свой экземпляр")}
            }else{
                if(catalog.any{it.str("sku")==gift.str("sku")})Button(onClick={chosen=gift.str("sku");section="catalog";detail=null},modifier=Modifier.fillMaxWidth()){Text("Выбрать для профиля")}
                TextButton(enabled=online&&!busy,onClick={val visible=!gift.optBoolean("visible");detail=null
                    submit("display",json("id" to gift.getInt("id"),"visible" to visible),if(visible)"На витрине" else "Скрыто")
                }){Text(if(gift.optBoolean("visible"))"Скрыть с витрины" else "На витрину")}
                Text("Для передачи откройте профиль получателя и нажмите «Подарить».")
                var ask by remember(gift){mutableStateOf(gift.optInt("ask").toString())}
                OutlinedTextField(ask,{ask=it.filter{c->c.isDigit()}.take(7)},label={Text("Моя цена, ₽ · личный черновик")})
                Text("Продажи отключены. Уровень растёт со сроком владения и не определяет цену.",style=MaterialTheme.typography.bodySmall)
                TextButton(enabled=online&&!busy&&(ask.toIntOrNull()?:-1) in 0..1000000,onClick={detail=null;submit("ask",json("id" to gift.getInt("id"),"ask" to ask.toInt()),"Черновик сохранён")}){Text("Сохранить цену")}
            }
        }
    }
    confirmation?.let{body->
        val moving=body.has("id")
        AlertDialog(onDismissRequest={confirmation=null},title={Text(if(moving)"Передать свой подарок?" else "Отправить подарок?")},
            text={Text(person.str("nickname")+" · "+person.str("tag")+"\nКомиссия · "+body.optInt("fee")+" платиновых Е"+(if(body.optLong("fee")>(data?.optLong("balance")?:0L))"\nНедостаточно платиновых Е" else "")+(if(moving)"\nВернуть предмет самостоятельно будет нельзя." else ""))},
            confirmButton={TextButton(enabled=!busy&&online&&body.optLong("fee")<=(data?.optLong("balance")?:0L),onClick={confirmation=null;detail=null;submit(if(moving)"transfer" else "send",body,"Подарок отправлен")}){Text("Подтвердить")}},
            dismissButton={TextButton(onClick={confirmation=null}){Text("Отмена")}})
    }
}

@Composable private fun StudioAdmin(token:String,data:JSONObject,busy:Boolean,submit:(String,JSONObject,String)->Unit){
    val items=data.rows("items").filter{it.optBoolean("server_collectible")}
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var selected by remember(items.map{it.str("sku")}){mutableStateOf(items.firstOrNull()?.str("sku").orEmpty())}
    val item=items.find{it.str("sku")==selected}
    var owner by remember{mutableStateOf("")}
    var confirm by remember{mutableStateOf(false)}
    var uploadError by remember{mutableStateOf("")}
    var pending by remember{mutableStateOf("")}
    var pet by remember{mutableStateOf("")}
    var background by remember{mutableStateOf("")}
    var reading by remember{mutableStateOf(false)}
    var newTitle by remember{mutableStateOf("")}
    var cap by remember{mutableStateOf("")}
    var rarity by remember{mutableStateOf("common")}
    var publish by remember{mutableStateOf(false)}
    var newSku by remember{mutableStateOf("pet_"+studioNonce().take(12))}
    LaunchedEffect(data){
        if(items.any{it.str("sku")==newSku}){
            selected=newSku
            newSku="pet_"+studioNonce().take(12)
            pet="";background="";cap="";newTitle=""
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        val target=pending
        if(uri!=null)scope.launch{
            reading=true
            try{
                val encoded=withContext(Dispatchers.IO){
                    val bytes=checkNotNull(ctx.contentResolver.openInputStream(uri)).use{it.goldRead(614400)}
                    android.util.Base64.encodeToString(bytes,android.util.Base64.NO_WRAP)
                }
                if(target=="pet")pet=encoded else background=encoded
            }catch(e:CancellationException){throw e}catch(_:Exception){uploadError="Не удалось прочитать файл. Лимит 600 КБ."}finally{reading=false}
        }
    }
    Text("СБП, TON и Stars отключены. Цены хранятся как черновики.")
    var creditAmount by remember { mutableStateOf("") }
    var creditTarget by remember { mutableStateOf("") }
    var creditPrompt by remember { mutableStateOf(false) }
    val creditNonce=remember(creditAmount,creditTarget,data){studioNonce()}
    Text("Начисление платиновых Е",style=MaterialTheme.typography.titleMedium)
    OutlinedTextField(creditTarget,{creditTarget=it.filter(Char::isDigit).take(19)},label={Text("Telegram ID получателя")},singleLine=true)
    OutlinedTextField(creditAmount,{creditAmount=it.filter(Char::isDigit).take(7)},label={Text("Платиновые Е")},singleLine=true)
    ScmOutline({creditPrompt=true},Modifier.fillMaxWidth(),!busy&&(creditTarget.toLongOrNull()?:0L)>0L&&(creditAmount.toIntOrNull()?:0) in 1..1000000){Text("Проверить начисление")}
    if(creditPrompt)AlertDialog(onDismissRequest={creditPrompt=false},title={Text("Начислить $creditAmount платиновых Е?")},
        text={Text("Получатель · ID $creditTarget")},confirmButton={TextButton(enabled=!busy,onClick={
            creditPrompt=false
            submit("credit",json("owner" to creditTarget.toLong(),"amount" to creditAmount.toInt(),"nonce" to creditNonce),"Начисление подтверждено")
        }){Text("Начислить")}},dismissButton={TextButton(onClick={creditPrompt=false}){Text("Отмена")}})

    Text("Новая серия питомцев",style=MaterialTheme.typography.titleMedium)
    OutlinedTextField(newTitle,{newTitle=it.take(40)},label={Text("Название")},singleLine=true)
    OutlinedTextField(cap,{cap=it.filter(Char::isDigit).take(7)},label={Text("Тираж от 1 до 1 000 000")},singleLine=true)
    Row(Modifier.horizontalScroll(rememberScrollState())){
        listOf("common" to "Обычный","rare" to "Редкий","epic" to "Эпический","legendary" to "Легендарный").forEach{(key,label)->
            FilterChip(selected=rarity==key,onClick={rarity=key},label={Text(label)})
        }
    }
    Text("Два разных файла, вместе до 600 КБ. После публикации тираж и файлы закрепляются за серией.")
    TextButton(enabled=!busy&&!reading,onClick={pending="pet";uploadError="";picker.launch(arrayOf("image/jpeg","image/png","video/mp4"))}){
        Text(if(pet.isBlank())"Выбрать питомца · PNG, JPEG, MP4" else "Питомец выбран · заменить")
    }
    TextButton(enabled=!busy&&!reading,onClick={pending="background";uploadError="";picker.launch(arrayOf("image/jpeg","image/png"))}){
        Text(if(background.isBlank())"Выбрать фон · PNG, JPEG" else "Фон выбран · заменить")
    }
    if(uploadError.isNotEmpty())Text(uploadError)
    fun bytesOf(encoded:String)=encoded.length/4*3-when{encoded.endsWith("==")->2;encoded.endsWith("=")->1;else->0}
    val fits=bytesOf(pet)+bytesOf(background)<=614400
    if(!fits)Text("Общий размер файлов превышает 600 КБ")
    if(pet.isNotEmpty()&&pet==background)Text("Выберите отдельный фон")
    Button(enabled=!busy&&!reading&&newTitle.isNotBlank()&&(cap.toIntOrNull()?:0) in 1..1000000&&
        pet.isNotEmpty()&&background.isNotEmpty()&&pet!=background&&fits,onClick={publish=true}){Text("Опубликовать серию")}
    if(publish)AlertDialog(onDismissRequest={publish=false},title={Text("Опубликовать «$newTitle»?")},
        text={Text("Тираж · $cap. Серия появится в каталоге без автоматической выдачи.")},
        confirmButton={TextButton(enabled=!busy,onClick={
            publish=false
            submit("upload",json("sku" to newSku,"content" to pet,"background" to background,"cap" to cap.toInt(),
                "title" to newTitle.trim(),"rarity" to rarity),"Серия опубликована")
        }){Text("Опубликовать")}},dismissButton={TextButton(onClick={publish=false}){Text("Отмена")}})
    StudioRail(items,selected,token){selected=it.str("sku")}
    if(item!=null){
        Text(item.str("title")+" · выдано "+item.optInt("issued")+" из "+item.optInt("cap"))
        if(item.optBoolean("server_collectible")&&item.has("percent")){
            var base by remember(item){mutableStateOf(item.optInt("base").toString())}
            var percent by remember(item){mutableStateOf(item.optInt("percent").toString())}
            val amount=base.toIntOrNull()?:-1
            val rate=percent.toIntOrNull()?:-1
            Text("Комиссия за передачу · "+item.str("title"))
            OutlinedTextField(base,{base=it.filter(Char::isDigit).take(7)},label={Text("База в платиновых Е")})
            OutlinedTextField(percent,{percent=it.filter(Char::isDigit).take(3)},label={Text("Процент комиссии")})
            if(amount in 0..1000000&&rate in 0..100){
                val fee=(amount*rate+99)/100
                Text("Получатель комиссии — ваш аккаунт. За передачу · $fee платиновых Е.")
                TextButton(enabled=!busy,onClick={submit("rate",json("sku" to selected,"base" to amount,"percent" to rate),"Комиссия сохранена")}){Text("Сохранить комиссию")}
            }
        }
        OutlinedTextField(owner,{owner=it.filter{c->c.isDigit()}.take(19)},label={Text("ID участника")})
        OutlinedButton(enabled=!busy&&(owner.toLongOrNull()?:0L)>0L,onClick={confirm=true}){Text("Выдать бесплатно")}
        val nonce=remember(owner,selected,data){studioNonce()}
        if(confirm)AlertDialog(onDismissRequest={confirm=false},title={Text("Выдать "+item.str("title")+"?")},text={Text("Получатель · $owner")},
            confirmButton={TextButton(onClick={confirm=false;submit("send",json("owner" to owner.toLong(),"nonce" to nonce,"grant" to true,"sku" to selected),"Выдано")}){Text("Выдать")}},
            dismissButton={TextButton(onClick={confirm=false}){Text("Отмена")}})
    }
    Text("Последние выдачи и передачи",style=MaterialTheme.typography.titleMedium)
    (data.rows("history")+data.rows("moves")).sortedByDescending{it.optDouble("created")}.take(50).forEach{row->
        val label=if(row.has("sku"))row.str("sku")+" № "+row.optInt("edition") else "Передача #"+row.optInt("id")
        Text(label+"  ·  "+row.optLong("sender")+" → "+row.optLong("owner"),Modifier.fillMaxWidth(),style=MaterialTheme.typography.bodySmall)
    }
}

@Composable private fun StudioFixedModal(title:String,close:()->Unit,footer:@Composable ()->Unit,content:@Composable ()->Unit){
    androidx.compose.ui.window.Dialog(onDismissRequest=close,properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal=16.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    TextButton(onClick=close){Text("Назад")}
                    Text(title,style=MaterialTheme.typography.titleLarge)
                }
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){content()}
                Column(Modifier.fillMaxWidth().padding(vertical=8.dp)){footer()}
            }
        }
    }
}
