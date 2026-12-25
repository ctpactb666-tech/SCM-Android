package com.scm.party

import android.graphics.BitmapFactory
import android.net.Uri
import android.view.TextureView
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File

internal val studioGold=Color(0xFFFFD780)
internal val studioColors=mapOf("gold" to studioGold,"mint" to Color(0xFF80F5CB),"ice" to Color(0xFFA8DCFF),"rose" to Color(0xFFFFBADA))
internal val stylesSCM=mapOf("aurora" to "Сияние","sakura" to "Сакура","noir" to "Нуар")
internal val worldsSCM=mapOf(
    "dragon" to Triple(R.drawable.scm_world_dragon,R.drawable.scm_sheet_dragon,"Храм дракона"),
    "fox" to Triple(R.drawable.scm_world_fox,R.drawable.scm_sheet_fox,"Янтарный лес"),
    "owl" to Triple(R.drawable.scm_world_owl,R.drawable.scm_sheet_owl,"Лунная чаща"),
    "snow" to Triple(R.drawable.scm_world_snow,R.drawable.scm_sheet_snow,"Ледяное озеро"),
    "robot" to Triple(R.drawable.scm_world_robot,R.drawable.scm_sheet_robot,"Неоновая мастерская"),
    "castle" to Triple(R.drawable.scm_world_castle,R.drawable.scm_sheet_castle,"Острова над облаками"),
    "time" to Triple(R.drawable.scm_world_time,R.drawable.scm_sheet_time,"Обсерватория"),
    "ship" to Triple(R.drawable.scm_world_ship,R.drawable.scm_sheet_ship,"Бухта маяка"))
internal fun studioCover(style:String)=worldsSCM[style]?.first?:when(style){
    "sakura"->R.drawable.scm_cover_sakura
    "noir"->R.drawable.scm_cover_noir
    else->R.drawable.scm_cover_aurora
}
internal fun studioBase(style:String)=when(style){
    "sakura","time","robot"->Color(0xFF261524)
    "noir","snow","castle","owl","ship"->Color(0xFF101826)
    "fox"->Color(0xFF321F16)
    else->Color(0xFF07241F)
}
@Composable private fun runningStudio():Boolean{
    val state by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    return state.isAtLeast(Lifecycle.State.RESUMED)&&LocalScmMotion.current
}

@Composable internal fun StudioArt(item:JSONObject,side:Dp=72.dp,animate:Boolean=true,token:String=""){
    if(item.optBoolean("server_collectible",false)){
        val tint=when(item.str("rarity").lowercase(java.util.Locale.ROOT)){
            "common"->Color(0xFF49C989)
            "rare"->Color(0xFF579DFF)
            "epic"->Color(0xFFAD75F4)
            "legendary"->Color(0xFFF06464)
            else->MaterialTheme.colorScheme.onSurfaceVariant
        }
        val motion=animate&&runningStudio()
        var interaction by remember(item.str("sku"),item.str("revision")){mutableIntStateOf(0)}
        var interactive by remember(item.str("sku"),item.str("revision")){mutableStateOf(false)}
        val interactiveRevision=item.str("interactive_revision").takeIf{it.matches(Regex("[0-9a-f]{64}"))}
        LaunchedEffect(interaction,motion,interactiveRevision){
            interactive=false
            if(interaction>0&&motion&&interactiveRevision!=null){
                interactive=true
                try{delay(item.optLong("interactive_duration_ms",3000L).coerceIn(500L,10000L))}finally{interactive=false}
            }
        }
        var soundEnabled by remember(item.str("sku")){mutableStateOf(false)}
        val audioRevision=item.str("audio_revision").takeIf{it.matches(Regex("[0-9a-f]{64}"))}
        if(side>=120.dp&&token.isNotBlank()&&audioRevision!=null){
            Row(verticalAlignment=Alignment.CenterVertically){
                Checkbox(checked=soundEnabled,onCheckedChange={soundEnabled=it})
                Text("Звук подарка",style=MaterialTheme.typography.labelSmall)
            }
            val context=LocalContext.current
            LaunchedEffect(interaction,soundEnabled,motion,audioRevision,token){
                if(interaction<=0||!soundEnabled||!motion)return@LaunchedEffect
                var player:android.media.MediaPlayer?=null
                var file:File?=null
                try{
                    val data=withContext(Dispatchers.IO){
                        val encoded=goldAction(token,"chat","studio_media",json("sku" to item.str("sku"),"revision" to audioRevision)).str("content")
                        check(encoded.length<=820000)
                        android.util.Base64.decode(encoded,android.util.Base64.DEFAULT).also{
                            check(it.size<=614400&&java.security.MessageDigest.getInstance("SHA-256").digest(it).joinToString(""){b->"%02x".format(b)}==audioRevision)
                        }
                    }
                    val audio=File.createTempFile("gift-audio",".tmp",context.cacheDir)
                    file=audio
                    withContext(Dispatchers.IO){audio.writeBytes(data)}
                    val p=android.media.MediaPlayer()
                    player=p
                    p.setDataSource(audio.path)
                    p.setOnPreparedListener{it.start()}
                    p.prepareAsync()
                    delay(10000L)
                }catch(e:CancellationException){throw e}catch(_:Exception){}finally{player?.release();file?.delete()}
            }
        }
        val pulse=remember{androidx.compose.animation.core.Animatable(1f)}
        LaunchedEffect(interaction,motion){
            pulse.snapTo(1f)
            if(interaction>0&&motion){
                pulse.animateTo(1.12f,androidx.compose.animation.core.tween(150))
                pulse.animateTo(1f,androidx.compose.animation.core.spring())
            }
        }
        Box(Modifier.size(side).then(if(side>=120.dp&&motion)Modifier.clickable(onClickLabel="Анимация подарка"){interaction++} else Modifier).graphicsLayer{scaleX=pulse.value;scaleY=pulse.value}){
        Canvas(Modifier.fillMaxSize()){
            val radius=size.minDimension*.38f
            drawCircle(tint.copy(alpha=.12f),radius)
            drawCircle(tint,radius,style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            val gem=androidx.compose.ui.graphics.Path().apply{
                moveTo(center.x,center.y-radius*.72f)
                lineTo(center.x+radius*.62f,center.y)
                lineTo(center.x,center.y+radius*.72f)
                lineTo(center.x-radius*.62f,center.y)
                close()
            }
            drawPath(gem,tint.copy(alpha=.65f))
        }
        val media=if(interactive&&interactiveRevision!=null)JSONObject(item.toString()).put("revision",interactiveRevision).put("mime",item.str("interactive_mime")) else item
        if(token.isNotBlank()&&media.str("revision").matches(Regex("[0-9a-f]{64}")))key(media.str("revision")){StudioRemote(token,media,motion,ContentScale.Fit)}
        }
        return
    }
    val key=item.str("sku").takeIf{it in worldsSCM}?:item.str("style")
    val sheet=worldsSCM[key]?.second
    if(sheet==null){
        Image(painterResource(studioCover(item.str("style"))),item.str("title"),Modifier.size(side),contentScale=ContentScale.Crop)
        return
    }
    val image=ImageBitmap.imageResource(sheet)
    val running=runningStudio()
    val motion=animate&&running
    var frame by remember(key){mutableIntStateOf(0)}
    LaunchedEffect(key,motion){
        frame=0
        if(motion)while(isActive){
            delay(1100L)
            for(i in 1..3){frame=i;delay(if(i==2)180L else 150L)}
            frame=0
        }
    }
    Canvas(Modifier.size(side)){
        val w=image.width/4
        drawImage(image,IntOffset(frame*w,0),IntSize(w,image.height),IntOffset.Zero,IntSize(size.width.toInt(),size.height.toInt()))
    }
}

@Composable private fun StudioLoop(uri:Uri){
    val ctx=LocalContext.current
    key(uri){
        val view=remember{TextureView(ctx).apply{alpha=0f}}
        AndroidView(factory={view},modifier=Modifier.fillMaxSize())
        DisposableEffect(uri){
            val player=ExoPlayer.Builder(ctx.applicationContext).build()
            player.volume=0f
            player.repeatMode=Player.REPEAT_MODE_ONE
            player.addListener(object:Player.Listener{
                override fun onRenderedFirstFrame(){view.alpha=1f}
                override fun onPlayerError(error:androidx.media3.common.PlaybackException){view.alpha=0f}
            })
            player.setVideoTextureView(view)
            player.setMediaItem(MediaItem.fromUri(uri))
            player.prepare()
            player.playWhenReady=true
            onDispose{player.clearVideoTextureView(view);player.release()}
        }
    }
}

@Composable private fun StudioRemote(token:String,item:JSONObject,motion:Boolean,scale:ContentScale=ContentScale.Crop){
    val ctx=LocalContext.current
    val revision=item.str("revision")
    val movie=item.str("mime")=="video/mp4"
    if(!revision.matches(Regex("[0-9a-f]{64}"))||movie&&!motion)return
    var animated by remember(revision){mutableStateOf<android.graphics.drawable.Drawable?>(null)}
    var video by remember(revision){mutableStateOf<Uri?>(null)}
    var photo by remember(revision){mutableStateOf<ImageBitmap?>(null)}
    LaunchedEffect(token,revision){
        try{
            withContext(Dispatchers.IO){
                val file=File(ctx.cacheDir,"studio-$revision.bin")
                if(!file.exists()){
                    val content=goldAction(token,"chat","studio_media",json("sku" to item.str("sku"),"revision" to revision)).str("content")
                    val data=android.util.Base64.decode(content,android.util.Base64.DEFAULT)
                    check(data.size<=614400 && java.security.MessageDigest.getInstance("SHA-256").digest(data).joinToString(""){"%02x".format(it)}==revision)
                    val temp=File.createTempFile("studio",".tmp",ctx.cacheDir)
                    try{temp.writeBytes(data);check(temp.renameTo(file)||file.exists())}finally{temp.delete()}
                    ctx.cacheDir.listFiles()?.filter{it.name.startsWith("studio-")&&it.name.endsWith(".bin")}
                        ?.sortedByDescending{it.lastModified()}?.drop(16)?.forEach{it.delete()}
                }
                if(movie)video=Uri.fromFile(file)
                else if(android.os.Build.VERSION.SDK_INT>=28 && item.str("mime") in listOf("image/webp","image/gif")){
                    animated=android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(file)){decoder,info,_->
                        val w=info.size.width;val h=info.size.height
                        val factor=maxOf(1f,maxOf(w,h)/768f)
                        decoder.setTargetSize(maxOf(1,(w/factor).toInt()),maxOf(1,(h/factor).toInt()))
                    }
                }else{
                    val opt=BitmapFactory.Options().apply{inJustDecodeBounds=true;inSampleSize=1}
                    BitmapFactory.decodeFile(file.path,opt)
                    opt.inJustDecodeBounds=false
                    while(maxOf(opt.outWidth,opt.outHeight)/opt.inSampleSize>1500)opt.inSampleSize*=2
                    photo=BitmapFactory.decodeFile(file.path,opt)?.asImageBitmap()
                }
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){ /* keep bundled art */ }
    }
    photo?.let{Image(it,null,Modifier.fillMaxSize(),contentScale=scale)}
    animated?.let{drawable->
        AndroidView(factory={android.widget.ImageView(it)},modifier=Modifier.fillMaxSize(),update={view->
            view.scaleType=if(scale==ContentScale.Fit)android.widget.ImageView.ScaleType.FIT_CENTER else android.widget.ImageView.ScaleType.CENTER_CROP
            if(view.drawable!==drawable)view.setImageDrawable(drawable)
        })
        DisposableEffect(drawable,motion){
            val animation=drawable as? android.graphics.drawable.Animatable
            if(motion)animation?.start() else animation?.stop()
            onDispose{animation?.stop()}
        }
    }
    if(motion)video?.let{StudioLoop(it)}
}

@Composable internal fun StudioHero(token:String,person:JSONObject,design:JSONObject,room:String="scm",own:Boolean=false){
    val style=design.str("sku").takeIf{it in worldsSCM}?:design.str("style")
    val accent=studioColors[if(style in worldsSCM)when(style){
        "robot","snow","owl"->"ice";"dragon","ship"->"mint";"time"->"rose";else->"gold"
    }else design.str("accent")]?:studioGold
    var expanded by remember{mutableStateOf(false)}
    Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.BottomCenter){
        Box(Modifier.fillMaxWidth().padding(bottom=55.dp).aspectRatio(2.4f)){
            Image(painterResource(studioCover(style)),null,Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
            val motion=token.isNotBlank()&&design.optBoolean("motion",true)&&runningStudio()
            if(design.str("revision").length==64)key(design.str("revision")){StudioRemote(token,design,motion)}
            else if(motion && style in stylesSCM){
                val res=when(style){
                    "sakura"->R.raw.scm_loop_sakura
                    "noir"->R.raw.scm_loop_noir
                    else->R.raw.scm_loop_aurora
                }
                StudioLoop(Uri.parse("android.resource://"+LocalContext.current.packageName+"/"+res))
            }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent,Color.Transparent,studioBase(style)))))
        }
        val border=when(design.str("frame")){
            "none"->Modifier
            "simple"->Modifier.border(2.dp,accent,CircleShape)
            else->Modifier.border(3.dp,Brush.sweepGradient(listOf(accent,Color.White,accent.copy(.4f),accent,Color.White,accent)),CircleShape)
                .padding(5.dp).border(1.dp,accent.copy(.75f),CircleShape)
        }
        BoxWithConstraints(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center){
            val gift=style in worldsSCM && !expanded
            val avatarSize=if(expanded)minOf(210.dp,(maxWidth-16.dp).coerceAtLeast(48.dp)) else if(gift)minOf(104.dp,(maxWidth-32.dp).coerceAtLeast(48.dp)/2) else minOf(104.dp,(maxWidth-16.dp).coerceAtLeast(48.dp))
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically){
                Box(Modifier.clickable(enabled=person.str("avatar_version").isNotEmpty()){expanded=!expanded}
                    .then(border).padding(3.dp).background(studioBase(style),CircleShape)){
                    if(own)GoldAvatar(token,person.str("avatar_version"),size=avatarSize)
                    else ScmPersonAvatar(token,person,avatarSize,room)
                }
                if(gift)StudioArt(design, minOf(78.dp,avatarSize),design.optBoolean("motion",true),token=token)
            }
        }
    }
}
