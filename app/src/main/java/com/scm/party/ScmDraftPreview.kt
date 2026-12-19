package com.scm.party

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.media.MediaMetadataRetriever
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*

private fun previewBitmap(drafts:ScmDirectDraft,entry:ScmDirectDraft.Entry,side:Int):Bitmap?=
    drafts.openMedia(entry).use{source->
        if(entry.mime.startsWith("video/")){
            val reader=MediaMetadataRetriever()
            try{
                reader.setDataSource(source)
                val w=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()?:return null
                val h=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()?:return null
                val ratio=side.toFloat()/maxOf(w,h,1)
                if(android.os.Build.VERSION.SDK_INT>=27)reader.getScaledFrameAtTime(0L,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,(w*ratio).toInt().coerceAtLeast(1),(h*ratio).toInt().coerceAtLeast(1))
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
internal fun ScmDraftPreview(drafts:ScmDirectDraft,entry:ScmDirectDraft.Entry){
    val video=entry.mime.startsWith("video/")
    if(entry.id==null||(!video&&!entry.mime.startsWith("image/")))return
    key(drafts,entry.id){
        var open by remember{mutableStateOf(false)}
        var bitmap by remember{mutableStateOf<Bitmap?>(null)}
        var failed by remember{mutableStateOf(false)}
        LaunchedEffect(open&&!video){
            try{
                bitmap=withContext(Dispatchers.IO){previewBitmap(drafts,entry,if(open)2048 else 192)}
                failed=bitmap==null
            }catch(e:CancellationException){throw e}catch(_:Exception){failed=true}
        }
        Box(Modifier.size(54.dp).clickable{open=true},contentAlignment=Alignment.Center){
            bitmap?.let{Image(it.asImageBitmap(),entry.name,Modifier.fillMaxSize())}
            if(video)Text("▶")else if(failed)Text("!")
        }
        if(open)Dialog(onDismissRequest={open=false},properties=DialogProperties(usePlatformDefaultWidth=false)){
            Surface(Modifier.fillMaxSize()){
                Column(horizontalAlignment=Alignment.CenterHorizontally){
                    TextButton(onClick={open=false}){Text("Закрыть")}
                    if(video)DraftVideo(drafts,entry)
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
private fun ColumnScope.DraftVideo(drafts:ScmDirectDraft,entry:ScmDirectDraft.Entry){
    val player=remember{MediaPlayer()}
    var ready by remember{mutableStateOf(false)}
    var playing by remember{mutableStateOf(false)}
    var failed by remember{mutableStateOf(false)}
    var aspect by remember{mutableFloatStateOf(1f)}
    DisposableEffect(player){onDispose{player.release()}}
    LaunchedEffect(player){
        try{
            val source=withContext(Dispatchers.IO){drafts.openMedia(entry)}
            player.setOnPreparedListener{ready=true;aspect=it.videoWidth.coerceAtLeast(1).toFloat()/it.videoHeight.coerceAtLeast(1)}
            player.setOnCompletionListener{playing=false}
            player.setOnErrorListener{_,_,_->failed=true;ready=false;true}
            player.setDataSource(source)
            player.prepareAsync()
        }catch(e:CancellationException){throw e}catch(_:Exception){failed=true}
    }
    Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center){
        if(failed)Text("Не удалось воспроизвести видео")
        else AndroidView(factory={ctx->SurfaceView(ctx).apply{
            holder.addCallback(object:SurfaceHolder.Callback{
                override fun surfaceCreated(h:SurfaceHolder){runCatching{player.setDisplay(h)}}
                override fun surfaceChanged(h:SurfaceHolder,f:Int,w:Int,height:Int){}
                override fun surfaceDestroyed(h:SurfaceHolder){runCatching{if(playing)player.pause();playing=false;player.setDisplay(null)}}
            })
        }},modifier=Modifier.aspectRatio(aspect))
    }
    TextButton(enabled=ready,onClick={try{if(playing)player.pause()else player.start();playing=!playing}catch(_:Exception){failed=true;ready=false}}){Text(if(playing)"Пауза" else "Смотреть")}
}
