package com.scm.party

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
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
private data class CityConfig(val pack:String,val enabled:Boolean,val phase:String,val strength:Int)
private fun cityPrefs(ctx:Context)=ctx.getSharedPreferences("scm_city_background",Context.MODE_PRIVATE)
private fun cityRoot(ctx:Context)=File(ctx.noBackupFilesDir,"scm_city")
private fun config(p:SharedPreferences)=CityConfig(p.getString("pack","").orEmpty(),p.getBoolean("enabled",true),p.getString("phase","auto").orEmpty(),p.getInt("strength",28).coerceIn(15,80))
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
            if(android.os.Build.VERSION.SDK_INT>=27)r.getScaledFrameAtTime(0L,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,540,960)
            else r.getFrameAtTime(0L,MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }finally{r.release()}
    }
}
private fun cityClip(ctx:Context,pack:String,phase:ScmCityPhase):CityClip?{
    if(Regex("[a-f0-9-]{36}").matches(pack)){
        val f=File(File(cityRoot(ctx),pack),phase.file)
        if(f.isFile)return CityClip(f.path,false)
    }
    val path="scm_city/"+phase.file
    return if(runCatching{ctx.assets.openFd(path).use{true}}.getOrDefault(false))CityClip(path,true)else null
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
            root.listFiles()?.filter{it.isDirectory&&it.name!=id}?.forEach{it.deleteRecursively()}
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
    var automatic by remember{mutableStateOf(currentCityPhase())}
    LaunchedEffect(Unit){while(true){automatic=currentCityPhase();delay(60000L-System.currentTimeMillis()%60000L)}}
    val phase=ScmCityPhase.entries.firstOrNull{it.name==cfg.phase}?:automatic
    val clip=remember(ctx,cfg.pack,phase,cfg.enabled,city){if(cfg.enabled&&city)cityClip(ctx,cfg.pack,phase)else null}
    if(clip==null){ScmAtmosphere(modifier,city=false,animate=animate);return}
    var still by remember(clip){mutableStateOf<Bitmap?>(cityPosters.get(clip.path))}
    LaunchedEffect(clip){
        val poster=cityPosters.get(clip.path)?:withContext(Dispatchers.IO){runCatching{clip.poster(ctx)}.getOrNull()}
        if(poster!=null)cityPosters.put(clip.path,poster)
        still=poster
    }
    val playback=LocalScmMotion.current&&animate
    Box(modifier.background(style.background)){
        still?.let{Image(it.asImageBitmap(),null,Modifier.matchParentSize(),alignment=Alignment.Center,contentScale=ContentScale.Crop)}
        if(playback)key(clip){AndroidView(factory={CityTexture(it,clip)},modifier=Modifier.matchParentSize(),onReset=null,onRelease={it.releasePlayer()})}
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
    ScmSection("Видеообои SCM","Рассвет, день, закат и ночь по времени Москвы")
    ScmSettingSwitch("Видеофон",if(available)"Четыре оригинальных видео доступны офлайн" else "Импортируйте оригинальный ZIP-пакет SCM",cfg.enabled){p.edit().putBoolean("enabled",it).apply()}
    if(cfg.enabled){
        ScmButton({picker.launch(arrayOf("application/zip","application/x-zip-compressed","application/octet-stream"))},Modifier.fillMaxWidth(),!busy){Text(scmTr(if(available)"Заменить пакет видео" else "Импортировать пакет видео"))}
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
        if(message.isNotBlank())ScmBanner(message,failed)
        Text("Текущий фон: "+(ScmCityPhase.entries.firstOrNull{it.name==cfg.phase}?:currentCityPhase()).label,style=MaterialTheme.typography.titleSmall,color=MaterialTheme.colorScheme.secondary)
        val modes=listOf("auto" to "Автоматически")+ScmCityPhase.entries.map{it.name to it.label}
        modes.forEach{(value,label)->
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                RadioButton(selected=cfg.phase==value,onClick={p.edit().putString("phase",value).apply()})
                Text(scmTr(label),Modifier.weight(1f))
            }
        }
        Text(scmTr("Затемнение фона")+": "+cfg.strength+"%",style=MaterialTheme.typography.bodySmall)
        Slider(value=cfg.strength.toFloat(),onValueChange={p.edit().putInt("strength",it.toInt()).apply()},valueRange=15f..80f)
        Text(scmTr("Без звука. При отключении анимаций используется неподвижный кадр."),style=MaterialTheme.typography.bodySmall)
    }
}
