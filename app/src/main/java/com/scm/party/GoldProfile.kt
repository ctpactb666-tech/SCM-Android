package com.scm.party

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream

internal suspend fun goldAvatarBytes(ctx:Context,uri:Uri):String=withContext(Dispatchers.IO){
    val options=BitmapFactory.Options().apply{inJustDecodeBounds=true}
    ctx.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,options)}
    require(options.outWidth>0&&options.outHeight>0){"Некорректное изображение"}
    var sample=1;while(maxOf(options.outWidth,options.outHeight)/sample>1024)sample*=2
    val src=ctx.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply{inSampleSize=sample})}?:error("Не удалось открыть изображение")
    val side=minOf(src.width,src.height);val cropped=Bitmap.createBitmap(src,(src.width-side)/2,(src.height-side)/2,side,side);val scaled=Bitmap.createScaledBitmap(cropped,256,256,true)
    val out=ByteArrayOutputStream();scaled.compress(Bitmap.CompressFormat.JPEG,85,out);val bytes=out.toByteArray();require(bytes.size<=256*1024);Base64.encodeToString(bytes,Base64.NO_WRAP)
}
private val goldAvatarCache=android.util.LruCache<String,Bitmap>(16)
@Composable internal fun GoldAvatar(token:String,version:String,uid:Long?=null,room:String?=null,size:Dp=44.dp){
    val cacheKey=remember(token,version,uid,room){java.security.MessageDigest.getInstance("SHA-256").digest("$token:$version:$uid:$room".toByteArray()).joinToString(""){"%02x".format(it.toInt() and 255)}}
    var bitmap by remember(cacheKey){mutableStateOf<Bitmap?>(if(version.isBlank())null else goldAvatarCache.get(cacheKey))}
    LaunchedEffect(cacheKey){
        if(version.isNotBlank()&&bitmap==null)repeat(3){
            if(bitmap!=null)return@LaunchedEffect
            try{
                val req=if(uid!=null&&room!=null)json("uid" to uid,"room" to room)else JSONObject()
                val res=goldAction(token,"chat","avatar_get",req)
                if(res.str("avatar_version")==version){
                    val raw=Base64.decode(res.str("avatar"),Base64.DEFAULT)
                    val decoded=withContext(Dispatchers.Default){BitmapFactory.decodeByteArray(raw,0,raw.size)}
                    bitmap=decoded
                    decoded?.let{goldAvatarCache.put(cacheKey,it)}
                }
            }catch(e:CancellationException){throw e}catch(_:Exception){}
            if(bitmap==null)kotlinx.coroutines.delay(1500)
        }
    }
    Box(Modifier.size(size).clip(CircleShape).border(2.dp,metalEdge(),CircleShape),contentAlignment=Alignment.Center){val b=bitmap;if(b!=null)Image(b.asImageBitmap(),"Аватар",Modifier.fillMaxSize().then(scmReveal(version,0f)),contentScale=ContentScale.Crop)else Image(painterResource(R.drawable.scm_avatar_default),"Аватар по умолчанию",Modifier.fillMaxSize(),contentScale=ContentScale.Crop)}
}
@Composable internal fun GoldIdentity(token:String,home:JSONObject,user:JSONObject?,editable:Boolean=false,onChanged:(JSONObject)->Unit={}){
    val ctx=LocalContext.current;val scope=rememberCoroutineScope()
    var error by remember(token){mutableStateOf("")};var status by remember(token){mutableStateOf("")}
    var busy by remember(token){mutableStateOf(false)};var confirmRemove by remember(token){mutableStateOf(false)}
    suspend fun save(value:String?){
        busy=true;error="";status=""
        try{
            val saved=goldAction(token,"chat","avatar_set",json("avatar" to value))
            val version=saved.str("avatar_version")
            // Confirm server persistence, not just the local image picker result.
            val stored=goldAction(token,"chat","avatar_get")
            check(stored.str("avatar_version")==version && (if(value==null)stored.isNull("avatar") else stored.str("avatar").isNotBlank())){"Сервер не подтвердил сохранение фотографии"}
            val updated=JSONObject((user?:JSONObject()).toString()).put("avatar_version",if(version.isBlank())JSONObject.NULL else version)
            onChanged(updated)
            status=if(value==null)"Аватар удалён" else "Аватар сохранён на сервере"
        }catch(e:CancellationException){throw e}catch(e:Exception){error=if(e is ApiError)goldError(e) else e.message?.take(160) ?: "Не удалось сохранить аватар"}finally{busy=false}
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->
        if(uri!=null)scope.launch{
            try{val bytes=goldAvatarBytes(ctx,uri);save(bytes)}catch(e:CancellationException){throw e}catch(e:Exception){error=e.message?.take(160)?:"Не удалось открыть фотографию"}
        }
    }
    val profile=home.optJSONObject("profile")?:JSONObject()
    ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            GoldAvatar(token,user?.str("avatar_version").orEmpty(),size=if(editable)76.dp else 64.dp)
            Column(Modifier.weight(1f)){
                ScmName(profile.str("nickname"),profile.str("role"))
                ScmCopyText(profile.str("tag"),"Игровой тег")
                user?.optLong("uid")?.takeIf{it>0}?.let{Text("ID: $it",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                if(user!=null)Text("● Онлайн",color=Color(0xFF71E9A1),style=MaterialTheme.typography.labelSmall)
                GoldRoleBadge(profile.str("role"))
            }
        }
        if(editable){
            ScmOutline({picker.launch("image/*")},Modifier.fillMaxWidth(),!busy){Text(if(user?.str("avatar_version").isNullOrBlank())"Выбрать аватарку" else "Заменить аватарку")}
            if(!user?.str("avatar_version").isNullOrBlank())ScmOutline({confirmRemove=true},Modifier.fillMaxWidth(),!busy){Text("Удалить аватарку")}
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(status.isNotBlank())ScmBanner(status)
        }
        if(error.isNotBlank())ScmBanner(error,true)
    }}
    if(confirmRemove)ScmDialog(onDismissRequest={confirmRemove=false},title={Text("Удалить аватарку?")},text={Text("Вместо фотографии будет показан стандартный значок SCM.")},confirmButton={TextButton(onClick={confirmRemove=false;scope.launch{save(null)}}){Text("Удалить")}},dismissButton={TextButton(onClick={confirmRemove=false}){Text("Отмена")}})
}
@Composable internal fun GoldRating(token:String){
    var result by remember(token){mutableStateOf<JSONObject?>(null)}
    var category by remember{mutableStateOf("all")}
    var error by remember{mutableStateOf("")}
    var query by remember{mutableStateOf("")}
    var reload by remember{mutableIntStateOf(0)}
    val categories=listOf("all" to "Общий","donat" to "Дилеры","ruby" to "Спонсоры","guest" to "Гости")
    LaunchedEffect(token,category,reload){result=null;error="";try{result=goldAction(token,"reports","rating",json("category" to category,"limit" to 50))}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}}
    ScmSection("Рейтинг и статистика","Успешно завершённые сборы · текущий период рейтинга")
    categories.chunked(2).forEach{items->Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){items.forEach{(key,label)->ScmOutline({category=key},Modifier.weight(1f)){Text(if(category==key)"✓ $label" else label)}}}}
    OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),label={Text("Поиск среди лидеров")},singleLine=true)
    ScmOutline({reload++},Modifier.fillMaxWidth()){Text("Обновить рейтинг")}
    if(error.isNotBlank())ScmBanner(error,true)
    if(result==null&&error.isBlank())LinearProgressIndicator(Modifier.fillMaxWidth())
    result?.optJSONObject("mine")?.let{mine->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){Text("Ваше место: "+mine.optInt("rank").takeIf{it>0}.let{it?.toString()?:"—"},color=GoldLight);Text("Дилер: ${mine.optInt("donat")} · Спонсор: ${mine.optInt("ruby")} · Гость: ${mine.optInt("guest")}")}}}
    val rows=result?.rows("rows").orEmpty().filter{it.str("name").contains(query.trim(),ignoreCase=true)}
    rows.forEach{item->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            ScmGoldMedallion(if(item.optInt("rank")<=3)R.drawable.ic_scm_crown else R.drawable.ic_scm_ranking,diameter=36)
            Text("#${item.optInt("rank")}",color=GoldLight);Column(Modifier.weight(1f)){ScmCopyText(item.str("name"),"Имя");Text("Участий: ${item.optInt("total",item.optInt("donat")+item.optInt("ruby")+item.optInt("guest"))}")}
        }
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){listOf("donat" to "Дилер","ruby" to "Спонсор","guest" to "Гость").forEach{(key,label)->Column(Modifier.weight(1f)){Text(label,style=MaterialTheme.typography.labelSmall);Text(item.optInt(key).toString(),color=GoldLight,style=MaterialTheme.typography.titleMedium)}}}
        Text("Билеты: ${item.optInt("tickets")} · Алмазы: ${item.optInt("diamonds")}",style=MaterialTheme.typography.bodySmall)
    }}}
    if(result!=null&&rows.isEmpty())Text("Нет участников в выбранном рейтинге")
}

@Composable internal fun GoldMyReceipts(token:String,slot:Int?=null){var rows by remember{mutableStateOf<List<JSONObject>?>(null)};var error by remember{mutableStateOf("")};LaunchedEffect(token){try{rows=goldAction(token,"receipts","mine").rows("receipts").filter{slot==null||it.optInt("slot")==slot}}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}};ScmSection("Мои чеки");if(error.isNotBlank())ScmBanner(error,true);if(rows?.isEmpty()==true)Text("Нет чеков в текущих сборах");rows.orEmpty().forEach{r->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){Text("Сбор №${r.optInt("slot")} · ${roleLabel(r.str("role"))}");ScmReceiptStatus(r.str("status"));Text("Билеты: ${r.optInt("tickets")} · Алмазы: ${r.optInt("diamonds")}")}}}}
@Composable internal fun GoldNoticeSettings(token:String,staff:Boolean=false,openTask:(StaffNoticeTarget)->Unit={}){var data by remember{mutableStateOf<JSONObject?>(null)};var error by remember{mutableStateOf("")};var busy by remember{mutableStateOf(false)};val scope=rememberCoroutineScope();val ctx=LocalContext.current;suspend fun load(){data=goldAction(token,"chat","notifications")};LaunchedEffect(token){while(true){try{if(!busy)load()}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)};kotlinx.coroutines.delay(8000)}};ScmSection("Уведомления");GoldPermissionRows();ScmBanner(GoldPush.deliveryStatus(ctx));val settings=data?.optJSONObject("settings");ScmSection("Звуки уведомлений","Выберите мелодию и вибрацию для каждого типа");GoldPush.soundCategories().filterKeys{staff||it!="staff_receipt"}.forEach{(kind,label)->ScmActionTile(label,"Мелодия, вибрация и показ",R.drawable.ic_scm_sound){GoldPush.channels(ctx);ctx.startActivity(GoldPush.channelSettings(ctx,kind))};ScmOutline({GoldPush.test(ctx,kind,settings?.optBoolean("sound",true)?:true,settings?.optBoolean("lockscreen_preview",false)?:false)},Modifier.fillMaxWidth()){Text("Прослушать: $label")}};listOf("chat" to "Новые сообщения","support" to "Поддержка","receipts" to "Статусы чеков","collection_opened" to "Открытие сборов","reminder_30" to "За 30 минут","reminder_15" to "За 15 минут","reminder_10" to "За 10 и 5 минут","updates" to "Новые версии","sound" to "Звук","lockscreen_preview" to "Текст на заблокированном экране").forEach{(k,label)->if(settings!=null)ScmSettingSwitch(label,"",settings.optBoolean(k)){v->if(!busy)scope.launch{busy=true;try{goldAction(token,"chat","notification_settings_set",json(k to v));load()}catch(e:Exception){error=goldError(e)}finally{busy=false}}}};ScmOutline({GoldPush.test(ctx,sound=settings?.optBoolean("sound",true)?:true,preview=settings?.optBoolean("lockscreen_preview",false)?:false)},Modifier.fillMaxWidth()){Text("Проверить уведомление")};if(error.isNotBlank())ScmBanner(error,true);ScmSection("Входящие");data?.rows("notifications")?.forEach{n->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp)){Text(n.str("title"),color=MaterialTheme.colorScheme.secondary);Text(n.str("body"));if(n.str("kind")=="staff_receipt"&&staff)ScmButton({openTask(StaffNoticeTarget(n.optInt("slot"),n.optLong("target_uid"),n.optLong("topup_id")))},Modifier.fillMaxWidth()){Text("Перейти к проверке")}else if(!n.optBoolean("read"))TextButton(onClick={scope.launch{try{goldAction(token,"chat","notification_ack",json("id" to n.str("id")));load()}catch(e:Exception){error=goldError(e)}}}){Text("Прочитано")}}}}}

@Composable internal fun GoldOwnStats(token:String){
    var data by remember(token){mutableStateOf<JSONObject?>(null)}
    var error by remember(token){mutableStateOf("")}
    LaunchedEffect(token){try{data=goldAction(token,"reports","rating",json("category" to "all","limit" to 1)).optJSONObject("mine")}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}}
    ScmSection("Статистика участия")
    if(error.isNotBlank())ScmBanner(error,true)
    val mine=data
    if(mine!=null)ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        for((key,label,icon) in listOf(Triple("donat","Дилер",R.drawable.ic_scm_crown),Triple("ruby","Спонсор",R.drawable.ic_scm_diamond),Triple("guest","Гость",R.drawable.ic_scm_guests))){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){ScmGlyph(icon);Text(label,Modifier.weight(1f));Text(mine.optInt(key).toString(),color=GoldLight)}
        }
    }}else if(error.isBlank())Text("Статистика пока недоступна",color=MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable private fun GoldRoleBadge(role:String){
    val shape=androidx.compose.foundation.shape.RoundedCornerShape(50)
    Surface(shape=shape,color=GoldMid,contentColor=Color(0xFF211600)){
        Row(Modifier.padding(horizontal=8.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
            Icon(painterResource(if(role=="superadmin")R.drawable.ic_scm_crown else if(role=="admin")R.drawable.ic_scm_staff else R.drawable.ic_scm_gold_profile),null,Modifier.size(15.dp))
            Text(staffRoleLabel(role),style=MaterialTheme.typography.labelMedium)
        }
    }
}
