package com.scm.party

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID
import java.util.zip.ZipInputStream
import java.time.ZonedDateTime
import java.time.ZoneId

internal enum class ScmCityPhase(val file:String,val label:String){
    DAWN("dawn.mp4","Рассвет"), DAY("day.mp4","День"), SUNSET("sunset.mp4","Закат"), NIGHT("night.mp4","Ночь")
}
internal fun scmCityPhase(minute:Int):ScmCityPhase=when(minute.coerceIn(0,1439)){
    in 360..479->ScmCityPhase.DAWN
    in 480..959->ScmCityPhase.DAY
    in 960..1079->ScmCityPhase.SUNSET
    else->ScmCityPhase.NIGHT
}
private fun currentCityPhase():ScmCityPhase{
    val m=ZonedDateTime.now(ZoneId.of("Europe/Moscow"))
    return scmCityPhase(m.hour*60+m.minute)
}
private data class CityConfig(val pack:String,val enabled:Boolean,val phase:String,val strength:Int,val custom:String)
private fun cityPrefs(ctx:Context)=ctx.getSharedPreferences("scm_city_background",Context.MODE_PRIVATE)
private fun cityRoot(ctx:Context)=File(ctx.noBackupFilesDir,"scm_city")
private fun config(p:SharedPreferences)=CityConfig(p.getString("pack","").orEmpty(),p.getBoolean("enabled",true),p.getString("phase","auto").orEmpty(),p.getInt("strength",28).coerceIn(15,80),p.getString("custom_video","").orEmpty())
@Composable private fun cityConfig(ctx:Context):CityConfig{
    val p=remember(ctx){cityPrefs(ctx)}
    var state by remember(p){mutableStateOf(config(p))}
    DisposableEffect(p){
        val listener=SharedPreferences.OnSharedPreferenceChangeListener{_,_->state=config(p)}
        p.registerOnSharedPreferenceChangeListener(listener)
        state=config(p)
        onDispose{p.unregisterOnSharedPreferenceChangeListener(listener)}
    }
    return state
}
private data class CityClip(val path:String,val asset:Boolean){
    fun bind(ctx:Context,player:MediaPlayer){
        if(asset)ctx.assets.openFd(path).use{player.setDataSource(it.fileDescriptor,it.startOffset,it.length)}
        else player.setDataSource(path)
    }
    fun poster(ctx:Context):Bitmap?{
        val r=MediaMetadataRetriever()
        return try{
            if(asset)ctx.assets.openFd(path).use{r.setDataSource(it.fileDescriptor,it.startOffset,it.length)}
            else r.setDataSource(path)
            if(android.os.Build.VERSION.SDK_INT>=27){
                val w=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()?.coerceAtLeast(1)?:540
                val h=r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()?.coerceAtLeast(1)?:960
                val scale=minOf(1f,960f/maxOf(w,h))
                r.getScaledFrameAtTime(0L,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,(w*scale).toInt().coerceAtLeast(1),(h*scale).toInt().coerceAtLeast(1))
            }
            else r.getFrameAtTime(0L,MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }finally{r.release()}
    }
}
// Preserve the approved standard pack across APK updates; no server or network involved.
private val standardVideoDigests=mapOf(
    "dawn.mp4" to "2fcf3be53018472c48ce7d49a48c52a2a075a00c415bb9011ce824c5690042ea",
    "day.mp4" to "bbe3ad2b1727c2a808b5ab4d1afccf175659517dce4b329d698f4ab2f62360da",
    "sunset.mp4" to "70d7f3460dea19c90266ca640d92315a837a8dfad47b8fc4661f445caec00bd6",
    "night.mp4" to "2115a6042bd791989415be8b15396a17702c56055cae5ebec9f674644004750c"
)
private fun standardRoot(ctx:Context)=File(cityRoot(ctx),"standard-v1")
private val standardLock=Mutex()
private suspend fun preserveStandardVideos(ctx:Context)=withContext(Dispatchers.IO){
    standardLock.withLock{
        val root=standardRoot(ctx)
        if(!root.exists()&&!root.mkdirs())return@withLock
        for((name,digest) in standardVideoDigests){
            ensureActive()
            val target=File(root,name)
            if(target.isFile&&target.length()>0)continue
            val pending=File(root,name+".tmp")
            try{
                val sha=java.security.MessageDigest.getInstance("SHA-256")
                ctx.assets.open("scm_city/"+name).use{input->
                    pending.outputStream().use{output->
                        val buffer=ByteArray(65536)
                        while(true){
                            ensureActive()
                            val n=input.read(buffer);if(n<0)break
                            sha.update(buffer,0,n);output.write(buffer,0,n)
                        }
                        output.fd.sync()
                    }
                }
                check(sha.digest().joinToString(""){ "%02x".format(it.toInt() and 255) }==digest)
                check(pending.renameTo(target))
            }catch(e:CancellationException){throw e}
            catch(e:Exception){android.util.Log.w("SCMCity","Standard video not cached: "+name,e)}
            finally{pending.delete()}
        }
    }
}
private fun cityClip(ctx:Context,pack:String,phase:ScmCityPhase):CityClip?{
    if(Regex("[a-f0-9-]{36}").matches(pack)){
        val f=File(File(cityRoot(ctx),pack),phase.file)
        if(f.isFile)return CityClip(f.path,false)
    }
    val local=File(standardRoot(ctx),phase.file)
    if(local.isFile&&local.length()>0)return CityClip(local.path,false)
    val path="scm_city/"+phase.file
    return if(runCatching{ctx.assets.openFd(path).use{true}}.getOrDefault(false))CityClip(path,true)else null
}
private fun personalVideo(ctx:Context,name:String):CityClip?{
    if(!Regex("[a-f0-9-]{36}\\.mp4").matches(name))return null
    val f=File(File(cityRoot(ctx),"personal"),name)
    return if(f.isFile)CityClip(f.path,false) else null
}
private val personalVideoLock=Mutex()
private suspend fun importPersonalVideo(ctx:Context,uri:Uri)=withContext(Dispatchers.IO){
    personalVideoLock.withLock{
        val dir=File(cityRoot(ctx),"personal");check(dir.exists()||dir.mkdirs())
        val f=File(dir,UUID.randomUUID().toString()+".mp4")
        var saved=false
        try{
            val input=ctx.contentResolver.openInputStream(uri)?:error("Не удалось открыть видео")
            var bytes=0L
            input.use{src->f.outputStream().buffered().use{out->
                val buf=ByteArray(65536)
                while(true){
                    ensureActive()
                    val n=src.read(buf);if(n<0)break
                    bytes+=n;require(bytes<=100L*1024*1024){"Видео больше 100 МБ"};out.write(buf,0,n)
                }
            }}
            val ex=MediaExtractor()
            try{
                ex.setDataSource(f.path)
                val video=(0 until ex.trackCount).map{ex.getTrackFormat(it)}.firstOrNull{it.getString(MediaFormat.KEY_MIME)=="video/avc"}?:error("Выберите MP4 с видео H.264")
                require(video.getInteger(MediaFormat.KEY_WIDTH) in 240..3840&&video.getInteger(MediaFormat.KEY_HEIGHT) in 240..3840){"Разрешение видео вне диапазона 240–3840 пикселей"}
                require(video.getLong(MediaFormat.KEY_DURATION) in 1000000L..120000000L){"Длительность видео должна быть от 1 до 120 секунд"}
            }finally{ex.release()}
            ensureActive()
            check(cityPrefs(ctx).edit().putString("custom_video",f.name).putBoolean("enabled",true).commit())
            saved=true
            dir.listFiles()?.filter{it!=f}?.forEach{it.delete()}
        }finally{if(!saved)f.delete()}
    }
}
private suspend fun removePersonalVideo(ctx:Context)=withContext(Dispatchers.IO){
    personalVideoLock.withLock{
        check(cityPrefs(ctx).edit().remove("custom_video").commit())
        File(cityRoot(ctx),"personal").deleteRecursively()
        withContext(Dispatchers.Main){cityPosters.evictAll()}
    }
}
private val cityImportLock=Mutex()
private suspend fun importCityPack(ctx:Context,uri:Uri)=withContext(Dispatchers.IO){
    cityImportLock.withLock{
        val root=cityRoot(ctx);check(root.exists()||root.mkdirs())
        val id=UUID.randomUUID().toString()
        val staging=File(root,id);check(staging.mkdir())
        var committed=false
        try{
            val expected=ScmCityPhase.entries.map{it.file}.toSet()
            val found=mutableSetOf<String>()
            val input=ctx.contentResolver.openInputStream(uri)?:error("Не удалось открыть пакет")
            ZipInputStream(input.buffered()).use{zip->
                while(true){
                    ensureActive()
                    val entry=zip.nextEntry?:break
                    require(!entry.isDirectory&&entry.name in expected&&found.add(entry.name)){"Неверный состав пакета"}
                    val f=File(staging,entry.name)
                    var size=0L
                    f.outputStream().buffered().use{out->
                        val buf=ByteArray(32768)
                        while(true){
                            ensureActive()
                            val n=zip.read(buf);if(n<0)break
                            size+=n;require(size<=12L*1024*1024){"Видео слишком большое"};out.write(buf,0,n)
                        }
                    }
                    zip.closeEntry()
                    val ex=MediaExtractor()
                    try{
                        ex.setDataSource(f.path)
                        require(ex.trackCount==1){"Видео должно быть без звука"}
                        val track=ex.getTrackFormat(0)
                        require(track.getString(MediaFormat.KEY_MIME)=="video/avc"){"Требуется MP4 H.264"}
                        require(track.getInteger(MediaFormat.KEY_WIDTH) in 240..1920&&track.getInteger(MediaFormat.KEY_HEIGHT) in 240..1920)
                        require(track.getLong(MediaFormat.KEY_DURATION) in 3000000L..30000000L){"Неверная длительность видео"}
                    }finally{ex.release()}
                }
            }
            require(found==expected){"В пакете должны быть четыре видео"}
            ensureActive()
            check(cityPrefs(ctx).edit().putString("pack",id).putBoolean("enabled",true).commit())
            committed=true
            root.listFiles()?.filter{it.isDirectory&&it.name!=id&&Regex("[a-f0-9-]{36}").matches(it.name)}?.forEach{it.deleteRecursively()}
        }finally{if(!committed)staging.deleteRecursively()}
    }
}

/** A single muted local decoder. TextureView stays behind Compose UI, unlike a separate SurfaceView window. */
private class CityTexture(ctx:Context,private val clip:CityClip):TextureView(ctx),TextureView.SurfaceTextureListener{
    private var player:MediaPlayer?=null
    private var surface:Surface?=null
    private var vw=720
    private var vh=1280
    private var prepared=false
    init{isOpaque=false;alpha=0f;surfaceTextureListener=this;isClickable=false;isFocusable=false;importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO}
    private fun crop(w:Int=width,h:Int=height){
        if(w<=0||h<=0||vw<=0||vh<=0)return
        val scale=maxOf(w.toFloat()/vw,h.toFloat()/vh)
        val matrix=Matrix()
        matrix.setScale(vw*scale/w,vh*scale/h,w/2f,h/2f)
        setTransform(matrix)
    }
    override fun onSurfaceTextureAvailable(texture:SurfaceTexture,w:Int,h:Int){
        releasePlayer()
        val output=Surface(texture);surface=output
        val p=MediaPlayer();player=p
        try{
            clip.bind(context,p)
            p.setSurface(output)
            p.setVolume(0f,0f)
            p.isLooping=true
            p.setOnVideoSizeChangedListener{_,x,y->vw=x;vh=y;crop()}
            p.setOnPreparedListener{ready->if(player===ready){prepared=true;vw=ready.videoWidth;vh=ready.videoHeight;crop();updatePlayback()}}
            p.setOnInfoListener{mp,what,_->if(player===mp&&what==MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START){animate().alpha(1f).setDuration(450L).start();true}else false}
            p.setOnErrorListener{mp,_,_->if(player===mp){alpha=0f;releasePlayer()};true}
            p.prepareAsync()
        }catch(_:Exception){alpha=0f;releasePlayer()}
    }
    private fun updatePlayback(){
        val p=player?:return
        if(!prepared)return
        try{
            if(windowVisibility==VISIBLE){if(!p.isPlaying)p.start()}
            else if(p.isPlaying)p.pause()
        }catch(_:IllegalStateException){releasePlayer()}
    }
    override fun onWindowVisibilityChanged(visibility:Int){
        super.onWindowVisibilityChanged(visibility)
        updatePlayback()
    }
    override fun onSurfaceTextureSizeChanged(texture:SurfaceTexture,w:Int,h:Int){crop(w,h)}
    override fun onSurfaceTextureUpdated(texture:SurfaceTexture){}
    override fun onSurfaceTextureDestroyed(texture:SurfaceTexture):Boolean{releasePlayer();return true}
    override fun onDetachedFromWindow(){releasePlayer();super.onDetachedFromWindow()}
    fun releasePlayer(){
        animate().cancel()
        alpha=0f
        prepared=false
        val old=player;player=null
        runCatching{old?.release()}
        surface?.release();surface=null
    }
}
private val cityPosters=android.util.LruCache<String,Bitmap>(4)
@Composable internal fun ScmCityBackground(modifier:Modifier=Modifier,animate:Boolean=true,city:Boolean=true){
    val ctx=LocalContext.current
    val style=LocalScmStyle.current
    val cfg=cityConfig(ctx)
    LaunchedEffect(ctx){preserveStandardVideos(ctx.applicationContext)}
    var automatic by remember{mutableStateOf(currentCityPhase())}
    LaunchedEffect(Unit){while(true){automatic=currentCityPhase();delay(60000L-System.currentTimeMillis()%60000L)}}
    val phase=ScmCityPhase.entries.firstOrNull{it.name==cfg.phase}?:automatic
    if(!city){Box(modifier.background(style.background));return}
    val clip=remember(ctx,cfg.pack,cfg.custom,phase,cfg.enabled){
        if(cfg.enabled)personalVideo(ctx,cfg.custom)?:cityClip(ctx,cfg.pack,phase) else null
    }
    val posterPath="scm_city_photos/"+phase.file.replace(".mp4",".jpg")
    val posterKey=clip?.path?:posterPath
    var still by remember(posterKey){mutableStateOf<Bitmap?>(cityPosters.get(posterKey))}
    LaunchedEffect(posterKey,cfg.pack){
        val poster=cityPosters.get(posterKey)?:withContext(Dispatchers.IO){
            runCatching{
                if(clip!=null)clip.poster(ctx)
                else ctx.assets.open(posterPath).use{BitmapFactory.decodeStream(it)}
            }.getOrNull()?:runCatching{cityClip(ctx,cfg.pack,phase)?.poster(ctx)}.getOrNull()
        }
        if(poster!=null)cityPosters.put(posterKey,poster)
        still=poster
    }
    val playback=cfg.enabled&&LocalScmMotion.current&&animate
    Box(modifier.background(style.background)){
        still?.let{Image(it.asImageBitmap(),null,Modifier.matchParentSize(),alignment=Alignment.Center,contentScale=ContentScale.Crop)}
        if(playback&&clip!=null)key(clip){AndroidView(factory={CityTexture(it,clip)},modifier=Modifier.matchParentSize(),onReset=null,onRelease={it.releasePlayer()})}
        val strength=cfg.strength/100f
        val tint=style.background
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to tint.copy(alpha=if(style==ScmStyle.WHITE).84f else strength),.60f to tint.copy(alpha=if(style==ScmStyle.WHITE).80f else strength),1f to tint.copy(alpha=if(style==ScmStyle.WHITE).67f else strength*.45f))))
    }
}
@Composable internal fun ScmCitySettings(){
    val ctx=LocalContext.current;val scope=rememberCoroutineScope();val cfg=cityConfig(ctx);val p=remember(ctx){cityPrefs(ctx)}
    var busy by remember{mutableStateOf(false)}
    var message by remember{mutableStateOf("")}
    var failed by remember{mutableStateOf(false)}
    val available=remember(cfg.pack){ScmCityPhase.entries.all{cityClip(ctx,cfg.pack,it)!=null}}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null&&!busy)scope.launch{
            busy=true;message="";failed=false
            try{importCityPack(ctx.applicationContext,uri);message="Четыре видео сохранены на устройстве"}
            catch(e:CancellationException){throw e}
            catch(e:Exception){message=e.message?.take(100)?:"Не удалось импортировать видео";failed=true}
            finally{busy=false}
        }
    }
    ScmSection("Фон приложения SCM","Рассвет, день, закат и ночь по времени Москвы. Чат сохраняет отдельную тему.")
    ScmSettingSwitch("Видеофон",if(cfg.enabled)"Видео SCM или личное видео" else "Четыре статичных городских фото",cfg.enabled){p.edit().putBoolean("enabled",it).apply()}
    if(cfg.enabled){
        ScmButton({picker.launch(arrayOf("application/zip","application/x-zip-compressed","application/octet-stream"))},Modifier.fillMaxWidth(),!busy){Text(scmTr(if(available)"Заменить пакет видео" else "Импортировать пакет видео"))}
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(message.isNotBlank())ScmBanner(message,failed)
    }
    Text("Текущий фон: "+(if(cfg.enabled&&personalVideo(ctx,cfg.custom)!=null)"Личное видео" else (ScmCityPhase.entries.firstOrNull{it.name==cfg.phase}?:currentCityPhase()).label),style=MaterialTheme.typography.titleSmall,color=MaterialTheme.colorScheme.secondary)
        val modes=listOf("auto" to "Автоматически")+ScmCityPhase.entries.map{it.name to it.label}
        modes.forEach{(value,label)->
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                RadioButton(selected=cfg.phase==value,onClick={p.edit().putString("phase",value).apply()})
                Text(scmTr(label),Modifier.weight(1f))
            }
        }
        Text(scmTr("Затемнение фона")+": "+cfg.strength+"%",style=MaterialTheme.typography.bodySmall)
        Slider(value=cfg.strength.toFloat(),onValueChange={p.edit().putInt("strength",it.toInt()).apply()},valueRange=15f..80f)
        Text(scmTr("Без звука. В чате нет фоновых фото и видео."),style=MaterialTheme.typography.bodySmall)
}


@Composable internal fun ScmPersonalVideoSettings(){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    val cfg=cityConfig(ctx)
    var busy by remember{mutableStateOf(false)}
    var message by remember{mutableStateOf("")}
    var failed by remember{mutableStateOf(false)}
    val selected=remember(ctx,cfg.custom){personalVideo(ctx,cfg.custom)!=null}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null&&!busy)scope.launch{
            busy=true;message="";failed=false
            try{importPersonalVideo(ctx.applicationContext,uri);message="Личный видеофон установлен"}
            catch(e:CancellationException){throw e}
            catch(e:Exception){failed=true;message=e.message?.take(140)?:"Не удалось сохранить видео"}
            finally{busy=false}
        }
    }
    ScmCard(Modifier.fillMaxWidth()){
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            ScmSection("Личный видеофон","Можно выбрать своё видео из памяти телефона. Оно не загружается на сервер и не отображается в чате.")
            Text(if(selected)"Личное видео сохранено"+(if(cfg.enabled)" и включено" else " (видеофон выключен)") else "Используется стандартный фон SCM",color=MaterialTheme.colorScheme.onSurfaceVariant)
            ScmButton({picker.launch(arrayOf("video/mp4"))},Modifier.fillMaxWidth(),!busy){Text(if(selected)"Заменить своё видео" else "Выбрать своё видео")}
            if(selected)ScmOutline({scope.launch{
                busy=true;failed=false
                try{removePersonalVideo(ctx.applicationContext);message="Стандартный фон SCM восстановлен"}
                catch(e:CancellationException){throw e}
                catch(e:Exception){failed=true;message="Не удалось удалить видео"}
                finally{busy=false}
            }},Modifier.fillMaxWidth(),!busy){Text("Удалить личное видео")}
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(message.isNotBlank())ScmBanner(message,failed)
            Text("MP4 H.264 · 1–120 секунд · до 100 МБ · без воспроизведения звука",style=MaterialTheme.typography.bodySmall)
        }
    }
}
