package com.scm.party

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.media.MediaMetadataRetriever
import android.view.Surface
import android.view.TextureView
import android.graphics.SurfaceTexture
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*

private fun previewBitmap(drafts:ScmDirectDraft,entry:ScmDirectDraft.Entry,side:Int,onDuration:(Long)->Unit):Bitmap?=
    drafts.openMedia(entry).use{source->
        if(entry.mime.startsWith("video/")){
            val reader=MediaMetadataRetriever()
            try{
                reader.setDataSource(source)
                reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let(onDuration)
                val w=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()?:return null
                val h=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()?:return null
                val ratio=side.toFloat()/maxOf(w,h,1)
                if(android.os.Build.VERSION.SDK_INT>=27)reader.getScaledFrameAtTime(300000L,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,(w*ratio).toInt().coerceAtLeast(1),(h*ratio).toInt().coerceAtLeast(1))
                else if(w.toLong()*h<=4096000)reader.getFrameAtTime(0L) else null
            }finally{reader.release()}
        }else{
            fun stream()=object:java.io.InputStream(){
                var cursor=0L
                override fun read(bytes:ByteArray,off:Int,len:Int):Int{
                    val n=source.readAt(cursor,bytes,off,len)
                    if(n>0)cursor+=n
                    return n
                }
                override fun read():Int{
                    val b=ByteArray(1)
                    return if(read(b,0,1)<0)-1 else b[0].toInt() and 255
                }
            }
            val opts=BitmapFactory.Options().apply{inJustDecodeBounds=true}
            BitmapFactory.decodeStream(stream(),null,opts)
            if(opts.outWidth<=0||opts.outHeight<=0)return null
            opts.inSampleSize=1
            while(maxOf(opts.outWidth,opts.outHeight)/opts.inSampleSize>side)opts.inSampleSize*=2
            opts.inJustDecodeBounds=false
            BitmapFactory.decodeStream(stream(),null,opts)
        }
    }

@Composable
internal fun ScmVideoTray(drafts:ScmDirectDraft,entries:List<ScmDirectDraft.Entry>,remove:(ScmDirectDraft.Entry)->Unit){
    if(entries.none{it.mime.startsWith("video/") && it.id!=null}){
        ScmAttachmentTray(drafts,entries,remove)
        return
    }
    val config=androidx.compose.ui.platform.LocalConfiguration.current
    val keyboard=WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current)>0
    val height=(config.screenHeightDp*(if(keyboard).17f else .34f)).coerceIn(88f,300f).dp
    val width=(config.screenWidthDp*.76f).coerceIn(140f,370f).dp
    androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth().padding(vertical=4.dp),
        horizontalArrangement=Arrangement.spacedBy(8.dp,Alignment.End),reverseLayout=true){
        items(entries.size){index->
            val entry=entries[entries.lastIndex-index]
            if(entry.id!=null && entry.mime.startsWith("video/")){
                Box(Modifier.width(width).heightIn(max=height).testTag("draft_video_card")){
                    ScmDraftPreview(drafts,entry,large=true,author="Вы · Предпросмотр",draft=true)
                    TextButton(onClick={remove(entry)},modifier=Modifier.align(Alignment.TopEnd).size(48.dp),contentPadding=PaddingValues(0.dp)){
                        Text("×",Modifier.background(Color.Black.copy(.7f),androidx.compose.foundation.shape.CircleShape).padding(horizontal=10.dp,vertical=2.dp)
                            .then(Modifier.semantics{contentDescription="Убрать видео"}),color=Color.White,style=MaterialTheme.typography.titleLarge)
                    }
                }
            }else Box(Modifier.width(180.dp)){ScmAttachmentTray(drafts,listOf(entry),remove)}
        }
    }
}

@Composable
internal fun ScmDraftPreview(drafts:ScmDirectDraft,entry:ScmDirectDraft.Entry,large:Boolean=false,author:String="Вы",sentAt:Long=0,draft:Boolean=false,autoplay:Boolean=false){
    val video=entry.mime.startsWith("video/")
    if(entry.id==null||(!video&&!entry.mime.startsWith("image/")))return
    key(drafts,entry.id){
        var open by remember{mutableStateOf(false)}
        var bitmap by remember{mutableStateOf<Bitmap?>(null)}
        var failed by remember{mutableStateOf(false)}
        var seconds by remember{mutableLongStateOf(0L)}
        LaunchedEffect(open&&!video){
            try{
                val preview=withContext(Dispatchers.IO){
                    var length=0L
                    val image=previewBitmap(drafts,entry,if(open)2048 else if(large)768 else 192){length=(it+999L)/1000L}
                    image to length
                }
                bitmap=preview.first
                seconds=preview.second
                failed=bitmap==null
            }catch(e:CancellationException){throw e}catch(_:Exception){failed=true}
        }
        val ratio=bitmap?.let{it.width.toFloat()/it.height.coerceAtLeast(1)}?:1.45f
        Box((if(draft)Modifier.fillMaxWidth().aspectRatio(ratio.coerceIn(.75f,2f)) else if(large)Modifier.widthIn(max=380.dp).fillMaxWidth(.96f).aspectRatio(ratio.coerceIn(.75f,2f)) else Modifier.size(82.dp)).clip(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).background(androidx.compose.ui.graphics.Color.Black).clickable{open=true},contentAlignment=Alignment.Center){
            bitmap?.let{Image(it.asImageBitmap(),entry.name,Modifier.fillMaxSize(),contentScale=if(draft)androidx.compose.ui.layout.ContentScale.Fit else androidx.compose.ui.layout.ContentScale.Crop)}
            val automatic=video&&large&&autoplay&&!draft&&!open
            if(automatic)DraftVideo(drafts,entry,bitmap,embedded=true)
            if(video&&seconds>0)Text("%d:%02d".format(seconds/60,seconds%60),modifier=Modifier.align(Alignment.TopStart).padding(5.dp).background(androidx.compose.ui.graphics.Color.Black.copy(.6f),androidx.compose.foundation.shape.CircleShape).padding(horizontal=6.dp,vertical=2.dp),color=androidx.compose.ui.graphics.Color.White,style=MaterialTheme.typography.labelSmall)
            if(video&&!automatic)Box(Modifier.testTag("direct_video_preview").size(if(large)60.dp else 42.dp).background(androidx.compose.ui.graphics.Color.Black.copy(.55f),androidx.compose.foundation.shape.CircleShape),contentAlignment=Alignment.Center){Text("▶",color=androidx.compose.ui.graphics.Color.White)}else if(failed)Text("!")
        }
        if(open)Dialog(onDismissRequest={open=false},properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)){
            Surface(Modifier.fillMaxSize(),color=Color.Black,contentColor=Color.White){
                Column(Modifier.fillMaxSize().safeDrawingPadding(),horizontalAlignment=Alignment.CenterHorizontally){
                    if(!video)TextButton(onClick={open=false}){Text("Закрыть",color=Color.White)}
                    if(video){
                        Row(Modifier.fillMaxWidth().padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically){
                            TextButton(onClick={open=false}){Text("Закрыть",color=Color.White)}
                            Column(Modifier.weight(1f).padding(start=8.dp)){
                                Text(author,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,color=Color.White)
                                if(sentAt>0)Text(java.text.SimpleDateFormat("dd.MM.yyyy · HH:mm",java.util.Locale.getDefault()).format(java.util.Date(sentAt)),color=Color.LightGray,style=MaterialTheme.typography.labelSmall)
                            }
                        }
                        DraftVideo(drafts,entry,bitmap)
                    }
                    else if(failed)Text("Не удалось открыть фото")
                    else bitmap?.let{
                        var zoom by remember{mutableFloatStateOf(1f)}
                        var shift by remember{mutableStateOf(androidx.compose.ui.geometry.Offset.Zero)}
                        val transform=rememberTransformableState{factor,pan,_->
                            zoom=(zoom*factor).coerceIn(1f,5f)
                            shift=if(zoom==1f)androidx.compose.ui.geometry.Offset.Zero else shift+pan
                        }
                        Image(it.asImageBitmap(),entry.name,Modifier.fillMaxSize().graphicsLayer{
                            scaleX=zoom;scaleY=zoom;translationX=shift.x;translationY=shift.y
                        }.transformable(transform))
                    }
                }
            }
        }
    }
}

@Composable
private fun DraftVideo(drafts:ScmDirectDraft,entry:ScmDirectDraft.Entry,cover:Bitmap?,embedded:Boolean=false){
    var attempt by remember{mutableIntStateOf(0)}
    key(attempt){
        val player=remember{MediaPlayer()}
        var surface by remember{mutableStateOf<Surface?>(null)}
        var sound by remember{mutableStateOf(!embedded)}
        var prepared by remember{mutableStateOf(false)}
        var rendered by remember{mutableStateOf(false)}
        var failed by remember{mutableStateOf(false)}
        var playing by remember{mutableStateOf(false)}
        var position by remember{mutableIntStateOf(0)}
        var duration by remember{mutableIntStateOf(1)}
        var aspect by remember{mutableFloatStateOf(cover?.let{it.width.toFloat()/it.height.coerceAtLeast(1)}?:1f)}
        var source by remember{mutableStateOf<android.media.MediaDataSource?>(null)}
        var alive by remember{mutableStateOf(true)}
        DisposableEffect(player){
            onDispose{
                alive=false
                player.release()
                surface?.release()
                source?.close()
            }
        }
        LaunchedEffect(player){
            try{
                source=withContext(Dispatchers.IO){drafts.openMedia(entry)}
                player.setOnErrorListener{_,_,_->failed=true;playing=false;true}
                player.setOnInfoListener{_,info,_->
                    if(info==MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START)rendered=true
                    false
                }
                player.setOnVideoSizeChangedListener{_,w,h->if(w>0&&h>0)aspect=w.toFloat()/h}
                player.setOnPreparedListener{p->
                    duration=p.duration.coerceAtLeast(1)
                    if(p.videoWidth>0&&p.videoHeight>0)aspect=p.videoWidth.toFloat()/p.videoHeight
                    prepared=true
                }
                player.setOnCompletionListener{playing=false;position=duration}
                player.setDataSource(checkNotNull(source))
                player.prepareAsync()
            }catch(e:CancellationException){throw e}catch(_:Exception){failed=true}
        }
        LaunchedEffect(prepared,surface){
            val target=surface?:return@LaunchedEffect
            if(!prepared||failed)return@LaunchedEffect
            try{
                player.setSurface(target)
                if(embedded){
                    player.isLooping=true
                    val volume=if(sound)1f else 0f
                    player.setVolume(volume,volume)
                }
                player.start()
                playing=true
            }catch(_:Exception){failed=true}
        }
        LaunchedEffect(playing){
            while(!embedded&&playing&&!failed){position=player.currentPosition;delay(200)}
        }
        LaunchedEffect(rendered,playing){
            if(!rendered){delay(15000);if(!rendered&&!failed){failed=true;runCatching{player.pause()}}}
        }
        fun time(ms:Int)="%d:%02d".format(ms/60000,ms/1000%60)
        Box(Modifier.fillMaxSize().background(Color.Black),contentAlignment=Alignment.Center){
            if(!failed){
                AndroidView(factory={ctx->TextureView(ctx).apply{
                    surfaceTextureListener=object:TextureView.SurfaceTextureListener{
                        override fun onSurfaceTextureAvailable(t:SurfaceTexture,w:Int,h:Int){if(alive)surface=Surface(t)}
                        override fun onSurfaceTextureSizeChanged(t:SurfaceTexture,w:Int,h:Int){}
                        override fun onSurfaceTextureUpdated(t:SurfaceTexture){if(alive&&playing&&!rendered)rendered=true}
                        override fun onSurfaceTextureDestroyed(t:SurfaceTexture):Boolean{
                            if(alive){
                                runCatching{if(playing)player.pause();player.setSurface(null)}
                                playing=false;surface?.release();surface=null
                            }
                            return true
                        }
                    }
                }},modifier=Modifier.aspectRatio(aspect).then(if(rendered)Modifier.testTag(if(embedded)"direct_inline_frame" else "direct_video_frame")else Modifier))
                if(!rendered){
                    cover?.let{Image(it.asImageBitmap(),null,Modifier.fillMaxSize())}
                    CircularProgressIndicator(color=Color.White)
                }
                if(prepared&&rendered&&embedded){
                    val label=if(sound)"Выключить звук" else "Включить звук"
                    IconButton(onClick={
                        val volume=if(sound)0f else 1f
                        runCatching{player.setVolume(volume,volume)}.onSuccess{sound=!sound}
                    },modifier=Modifier.align(Alignment.BottomEnd).padding(5.dp).size(48.dp)
                        .semantics{contentDescription=label}){
                        Canvas(Modifier.size(36.dp).background(Color.Black.copy(.62f),androidx.compose.foundation.shape.CircleShape)){
                            val u=size.width/36f
                            val horn=androidx.compose.ui.graphics.Path().apply{
                                moveTo(8*u,15*u);lineTo(12*u,15*u);lineTo(17*u,11*u)
                                lineTo(17*u,25*u);lineTo(12*u,21*u);lineTo(8*u,21*u);close()
                            }
                            drawPath(horn,Color.White)
                            fun point(x:Int,y:Int)=androidx.compose.ui.geometry.Offset(x*u,y*u)
                            if(sound)for(r in listOf(5,9)){
                                drawArc(Color.White,-48f,96f,false,topLeft=point(17-r,18-r),
                                    size=androidx.compose.ui.geometry.Size(2*r*u,2*r*u),
                                    style=androidx.compose.ui.graphics.drawscope.Stroke(2*u))
                            }else{
                                drawLine(Color.White,point(21,15),point(27,21),2*u)
                                drawLine(Color.White,point(21,21),point(27,15),2*u)
                            }
                        }
                    }
                }
                if(prepared&&rendered&&!embedded)Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(.65f)).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically){
                    TextButton(onClick={try{
                        if(playing)player.pause()else{if(position>=duration)player.seekTo(0);player.start()}
                        playing=!playing
                    }catch(_:Exception){failed=true}}){Text(if(playing)"Пауза" else "Смотреть",color=Color.White)}
                    Text(time(position),color=Color.White)
                    Slider(value=position.toFloat().coerceIn(0f,duration.toFloat()),onValueChange={position=it.toInt();player.seekTo(position)},valueRange=0f..duration.toFloat(),modifier=Modifier.weight(1f).padding(horizontal=6.dp))
                    Text(time(duration),color=Color.White)
                }
            }else if(embedded){
                cover?.let{Image(it.asImageBitmap(),null,Modifier.fillMaxSize())}
                Text("▶",color=Color.White)
            }else Column(horizontalAlignment=Alignment.CenterHorizontally){
                Text("Не удалось открыть видео на этом устройстве",color=Color.White)
                TextButton(onClick={attempt++}){Text("Повторить")}
                ScmFileExport(drafts,entry)
            }

        }
    }
}

@Composable internal fun ScmAudioTrack(drafts:ScmDirectDraft,entry:ScmDirectDraft.Entry){
    val player=remember(entry.id){MediaPlayer()}
    var playing by remember(entry.id){mutableStateOf(false)}
    var ready by remember(entry.id){mutableStateOf(false)}
    var failed by remember(entry.id){mutableStateOf(false)}
    var position by remember(entry.id){mutableFloatStateOf(0f)}
    var duration by remember(entry.id){mutableFloatStateOf(1f)}
    DisposableEffect(player){onDispose{player.release()}}
    LaunchedEffect(playing){while(playing){position=player.currentPosition.toFloat();delay(180)}}
    val scope=rememberCoroutineScope()
    var loading by remember(entry.id){mutableStateOf(false)}
    Row(Modifier.width(246.dp),verticalAlignment=Alignment.CenterVertically){
        FilledIconButton(enabled=!loading,onClick={
            if(ready)runCatching{if(playing)player.pause()else player.start();playing=!playing}.onFailure{failed=true}
            else scope.launch{
                try{
                    loading=true;failed=false
                    val source=withContext(Dispatchers.IO){drafts.openMedia(entry)}
                    player.reset()
                    player.setOnPreparedListener{duration=it.duration.coerceAtLeast(1).toFloat();loading=false;ready=true;it.start();playing=true}
                    player.setOnCompletionListener{playing=false;position=0f}
                    player.setOnErrorListener{_,_,_->loading=false;playing=false;ready=false;failed=true;true}
                    player.setDataSource(source);player.prepareAsync()
                }catch(e:CancellationException){throw e}catch(_:Exception){failed=true;loading=false}
            }
        }){Text(if(playing)"Ⅱ" else "▶")}
        Column(Modifier.weight(1f)){
            Text(entry.name,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if(ready)Slider(value=position.coerceIn(0f,duration),onValueChange={position=it;player.seekTo(it.toInt())},valueRange=0f..duration,modifier=Modifier.height(24.dp))
            Text(if(failed)"Ошибка воспроизведения" else if(ready)"%d:%02d / %d:%02d".format(position.toInt()/60000,position.toInt()/1000%60,duration.toInt()/60000,duration.toInt()/1000%60)else "Аудио",style=MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable internal fun ScmFileExport(drafts:ScmDirectDraft,entry:ScmDirectDraft.Entry){
    val context=androidx.compose.ui.platform.LocalContext.current
    val scope=rememberCoroutineScope()
    var status by remember(entry.id){mutableStateOf("")}
    val save=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")){uri->
        if(uri!=null)scope.launch{
            status="Сохранение…"
            try{
                withContext(Dispatchers.IO){
                    drafts.openMedia(entry).use{source->
                        checkNotNull(context.contentResolver.openOutputStream(uri)).use{out->
                            val data=ByteArray(65536)
                            var at=0L
                            while(at<entry.size){
                                currentCoroutineContext().ensureActive()
                                val count=source.readAt(at,data,0,data.size)
                                check(count>0);out.write(data,0,count);at+=count
                            }
                        }
                    }
                }
                status="Сохранено"
            }catch(e:CancellationException){throw e}catch(_:Exception){status="Ошибка сохранения"}
        }
    }
    TextButton(onClick={save.launch(entry.name.substringAfterLast('/'))}){Text(status.ifEmpty{"Сохранить файл"})}
}
