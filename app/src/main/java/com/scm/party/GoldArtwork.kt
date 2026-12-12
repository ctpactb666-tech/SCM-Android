package com.scm.party

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

private const val ART_MAX=16*1024*1024
private val activeArtworkLocks=Array(3){Mutex()}
private data class ArtworkBytes(val bytes:ByteArray,val mime:String)

@Composable internal fun GoldArtworkLayer(token:String,slot:Int,modifier:Modifier=Modifier,draft:Boolean=false,preview:JSONObject?=null,eventId:Long?=null){
    val ctx=LocalContext.current
    val cache=remember(ctx){GoldArtworkCache(ctx)}
    var media by remember(token,slot,draft,eventId){mutableStateOf<ArtworkBytes?>(null)}
    LaunchedEffect(token,slot,draft,preview?.str("revision"),eventId){
        var revision=""
        if(draft)media=null
        while(true){
            try{
                val request=json("slot" to slot).apply{if(eventId!=null)put("event_id",eventId)}
                val info=if(draft)preview else goldAction(token,"artwork","status",request).optJSONObject("active")
                val next=info?.str("revision").orEmpty()
                val key=if(next.isBlank())"" else "native:"+next
                if(key!=revision||(key.isBlank()&&!draft)){
                    if(next.isBlank()){media=null;revision="";if(!draft)withContext(Dispatchers.IO){cache.clear(slot);if(slot in 1..2)ScmWidgetArtwork.clear(ctx,slot)}}
                    else{
                        val expectedMime=info?.str("mime").orEmpty()
                        suspend fun fetchMedia():ArtworkBytes{
                            val cached=if(!draft&&expectedMime in listOf("image/jpeg","image/png","image/webp","video/mp4"))withContext(Dispatchers.IO){cache.read(slot,key,expectedMime)}else null
                            if(cached!=null)return ArtworkBytes(cached,expectedMime)
                            val res=goldHttp("/artwork/"+(if(draft)"draft_media" else "active_media"),token,request.put("revision",next),max=ART_MAX)
                            val hash=withContext(Dispatchers.Default){MessageDigest.getInstance("SHA-256").digest(res.bytes).joinToString(""){"%02x".format(it.toInt() and 255)}}
                            require(hash==next&&res.mime==expectedMime)
                            if(!draft)withContext(Dispatchers.IO){
                                // Display a verified response even when disk/Keystore is unavailable.
                                runCatching{if(goldVault(ctx).read()==token)cache.write(slot,key,res.mime,res.bytes)}
                            }
                            return ArtworkBytes(res.bytes,res.mime)
                        }
                        val loaded=if(draft)fetchMedia()else activeArtworkLocks[slot].withLock{fetchMedia()}
                        media=loaded;revision=key
                        if(!draft && slot in 1..2) withContext(Dispatchers.IO){ScmWidgetArtwork.save(ctx,token,slot,loaded.bytes,loaded.mime)}
                    }
                }
            }catch(e:CancellationException){throw e}catch(e:Exception){
                if(e is ApiError&&e.status in listOf(401,403)){media=null;revision="";if(!draft)withContext(Dispatchers.IO){runCatching{cache.clear(slot)}};break}
            }
            if(draft)break
            delay(15000)
        }
    }
    media?.let{value->key(value){ArtworkPreview(value,modifier)}}
}
@Composable private fun ArtworkPreview(media:ArtworkBytes,modifier:Modifier){
    val ctx=LocalContext.current
    val motion=LocalScmMotion.current
    var bitmap by remember(media){mutableStateOf<Bitmap?>(null)}
    var file by remember(media){mutableStateOf<File?>(null)}
    var videoRatio by remember(media){mutableFloatStateOf(16f/9f)}
    LaunchedEffect(media){
        withContext(Dispatchers.IO){
            if(media.mime=="video/mp4"){
                val playback=File(ctx.cacheDir,"scm_private_playback").apply{mkdirs();File(this,".nomedia").createNewFile()}
                val f=File.createTempFile("scm-artwork-",".mp4",playback)
                try{
                    f.writeBytes(media.bytes)
                    val retriever=MediaMetadataRetriever()
                    var ratio=16f/9f
                    val frame=try{
                        retriever.setDataSource(f.absolutePath)
                        val w=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()?:0
                        val h=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()?:0
                        val rotation=retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()?:0
                        val dw=if(rotation%180!=0)h else w
                        val dh=if(rotation%180!=0)w else h
                        if(dw>0&&dh>0)ratio=dw.toFloat()/dh
                        val scale=if(dw>0&&dh>0)minOf(1f,960f/maxOf(dw,dh)) else 1f
                        if(android.os.Build.VERSION.SDK_INT>=27&&dw>0&&dh>0)retriever.getScaledFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,(dw*scale).toInt().coerceAtLeast(1),(dh*scale).toInt().coerceAtLeast(1)) else retriever.getFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }catch(_:Exception){null}finally{retriever.release()}
                    withContext(Dispatchers.Main){bitmap=frame;videoRatio=ratio;file=f}
                }finally{if(file!=f)f.delete()}
            }else{
                val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                BitmapFactory.decodeByteArray(media.bytes,0,media.bytes.size,bounds)
                var sample=1
                while(maxOf(bounds.outWidth,bounds.outHeight)/sample>1600)sample*=2
                val decoded=BitmapFactory.decodeByteArray(media.bytes,0,media.bytes.size,BitmapFactory.Options().apply{inSampleSize=sample})
                withContext(Dispatchers.Main){bitmap=decoded}
            }
        }
    }
    DisposableEffect(file){val current=file;onDispose{current?.delete()}}
    BoxWithConstraints(modifier,contentAlignment=Alignment.Center){
        val video=file
        if(media.mime=="video/mp4"){
            val ratio=videoRatio.coerceIn(.1f,10f)
            // Fill the banner for landscape AND portrait media. Preserve its
            // aspect ratio and crop only the overflow, never letterbox.
            val croppedWidth=maxOf(maxWidth,maxHeight*ratio)
            val croppedHeight=croppedWidth/ratio
            var failed by remember(video){mutableStateOf(false)}
            var started by remember(video,motion){mutableStateOf(false)}
            // Player and preview use identical crop geometry. Clip both to
            // the actual banner, including for foldables and narrow phones.
            Box(Modifier.fillMaxSize().clipToBounds().background(Color(0xFF07150F)),contentAlignment=Alignment.Center){
                Box(Modifier.requiredSize(croppedWidth,croppedHeight),contentAlignment=Alignment.Center){
                    if(!started||failed||!motion)bitmap?.let{Image(it.asImageBitmap(),"Фото или видео анонса",Modifier.fillMaxSize(),contentScale=ContentScale.Crop)}
                    if(motion&&video!=null&&!failed){
                        var player by remember(video){mutableStateOf<VideoView?>(null)}
                        AndroidView(factory={context->VideoView(context).apply{
                            player=this
                            setOnPreparedListener{mp->mp.isLooping=true;mp.setVolume(0f,0f);start()}
                            setOnInfoListener{_,what,_->if(what==android.media.MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START)started=true;false}
                            setOnErrorListener{_,_,_->failed=true;true}
                            setVideoURI(Uri.fromFile(video))
                        }},modifier=Modifier.fillMaxSize())
                        DisposableEffect(video){onDispose{player?.stopPlayback()}}
                    }
                }
            }
        }else Box(Modifier.fillMaxSize().clipToBounds().background(Color(0xFF07150F)),contentAlignment=Alignment.Center){bitmap?.let{Image(it.asImageBitmap(),"Фото или видео анонса",Modifier.fillMaxSize(),contentScale=ContentScale.Crop)}}
    }
}

@Composable internal fun GoldArtworkAdmin(token:String,selection:Pair<Int,Uri>?,onConsumed:()->Unit,pick:(Int)->Unit){
    val ctx=LocalContext.current;val scope=rememberCoroutineScope()
    var slot by remember{mutableIntStateOf(selection?.first?:1)}
    var data by remember(slot){mutableStateOf<JSONObject?>(null)}
    var eventId by remember(token){mutableLongStateOf(0)}
    fun request()=json("slot" to slot).apply{if(slot==0)put("event_id",eventId)}
    var busy by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    var status by remember{mutableStateOf("")}
    var confirm by remember{mutableStateOf<String?>(null)}
    suspend fun load(){if(slot==0){eventId=gold("/home",token).optJSONObject("events")?.optJSONObject("giveaway")?.optLong("id")?:0;if(eventId<=0){data=null;return}};data=goldAction(token,"artwork","status",request())}
    suspend fun task(f:suspend ()->Unit){if(busy)return;busy=true;error="";try{f()}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{busy=false}}
    LaunchedEffect(token,slot,selection){
        if(selection!=null){
            if(slot!=selection.first){slot=selection.first;return@LaunchedEffect}
            task{
                val raw=goldFile(ctx,selection.second,ART_MAX)
                if(slot==0){load();require(eventId>0){"Нет активного мероприятия"}}
                data=goldHttp("/artwork/upload?slot=$slot"+(if(slot==0)"&event_id=$eventId" else ""),token,raw=raw).json()
                status="Черновик загружен. Пока его видите только вы."
            }
            onConsumed()
        }else task{load()}
    }
    ScmSection("Оформление сборов и мероприятий","Медиа только в Android · без пересылки в Telegram")
    val slots=listOf(1,2,0)
    ScmTabStrip(listOf("Сбор №1","Сбор №2","Мероприятие"),slots.indexOf(slot),!busy){slot=slots[it];status=""}
    if(slot==0&&eventId<=0){Text(scmTr("Сначала опубликуйте мероприятие."));if(error.isNotBlank())ScmBanner(error,true);return}
    Text(scmTr("Активное оформление"),color=GoldLight)
    key(data?.optJSONObject("active")?.str("revision")){if(slot==0)Box(Modifier.fillMaxWidth().height(124.dp)){GoldArtworkLayer(token,0,Modifier.matchParentSize(),eventId=eventId)}else ScmRoundArtwork(slot,Modifier.fillMaxWidth().height(124.dp),token=token)}
    ScmOutline({pick(slot)},Modifier.fillMaxWidth(),!busy){Text(scmTr("Загрузить фото или MP4"))}
    Text(scmTr("Фото до 6 МБ, видео до 16 МБ. Видео без звука, в цикле; при отключённой анимации — статичный кадр."),style=MaterialTheme.typography.bodySmall)
    data?.optJSONObject("draft")?.let{draft->
        Text(scmTr("Предпросмотр · только суперадмин"),color=GoldLight)
        Box(Modifier.fillMaxWidth().height(124.dp)){if(slot!=0)ScmRoundArtwork(slot,Modifier.matchParentSize(),showLabel=false);GoldArtworkLayer(token,slot,Modifier.matchParentSize(),true,draft,eventId=if(slot==0)eventId else null)}
        ScmButton({confirm="activate"},Modifier.fillMaxWidth(),!busy){Text(scmTr("Активировать для всех"))}
        ScmOutline({confirm="discard"},Modifier.fillMaxWidth(),!busy){Text(scmTr("Удалить черновик"))}
    }
    if(data?.optJSONObject("active")!=null)ScmOutline({confirm="reset"},Modifier.fillMaxWidth(),!busy){Text(scmTr("Вернуть стандартный фон"))}
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(error.isNotBlank())ScmBanner(error,true)
    if(status.isNotBlank())ScmBanner(status)
    confirm?.let{action->ScmDialog(onDismissRequest={confirm=null},title={Text(if(action=="activate")"Применить для всех?" else "Удалить медиа?")},text={Text(if(action=="activate")"Старое активное медиа будет удалено. Новый фон появится у участников." else "Выбранный файл будет удалён с сервера.")},confirmButton={ScmButton({scope.launch{task{
        val kind=if(action=="reset")"active" else "draft"
        val revision=data?.optJSONObject(kind)?.str("revision").orEmpty()
        data=goldAction(token,"artwork",action,request().put("revision",revision).put("confirm",true))
        status=if(action=="activate")"Фон активирован для всех" else "Медиа удалено"
        confirm=null
    }}},enabled=!busy){Text(scmTr("Подтвердить"))}},dismissButton={TextButton(onClick={confirm=null}){Text(scmTr("Отмена"))}})}
}
@Composable internal fun GoldArchivedProof(context:android.content.Context,proof:ReceiptBytes){
    var index by remember(proof){mutableIntStateOf(0)}
    var page by remember(proof){mutableStateOf<ReceiptPage?>(null)}
    var error by remember(proof){mutableStateOf(false)}
    LaunchedEffect(proof,index){page=null;error=false;try{page=renderReceipt(context,proof,index)}catch(e:CancellationException){throw e}catch(_:Exception){error=true}}
    if(error)ScmBanner("Не удалось открыть страницу. Можно сохранить исходный документ.",true)
    else if(page==null)LinearProgressIndicator(Modifier.fillMaxWidth())
    page?.let{p->GoldReceiptZoom(p.image,"Архивный чек");if(p.pages>1)Row{TextButton(enabled=index>0,onClick={index--}){Text(scmTr("Назад"))};Text("${index+1}/${p.pages}");TextButton(enabled=index+1<p.pages,onClick={index++}){Text(scmTr("Далее"))}}}
}
