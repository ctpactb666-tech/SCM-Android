package com.scm.party

import android.content.res.Configuration
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import org.json.JSONObject

private fun cinemaClock(seconds:Int)="%d:%02d:%02d".format(seconds/3600,seconds/60%60,seconds%60)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable internal fun CinemaScreen(
    info:JSONObject,stamp:Long,foreground:Boolean,busy:Boolean,canEnd:Boolean,error:String,
    draft:String,edit:(String)->Unit,post:()->Unit,control:(String,Int)->Unit,end:()->Unit,exit:()->Unit
){
    val wide=LocalConfiguration.current.orientation==Configuration.ORIENTATION_LANDSCAPE
    var full by remember(wide){mutableStateOf(wide)}
    var controls by remember(full){mutableStateOf(true)}
    var mute by remember{mutableStateOf(false)}
    var retry by remember{mutableIntStateOf(0)}
    var failed by remember(retry){mutableStateOf(false)}
    var firstFrame by remember(foreground,retry){mutableStateOf(false)}
    var loading by remember(retry){mutableStateOf(true)}
    var ended by remember{mutableStateOf(false)}
    var seconds by remember{mutableIntStateOf(0)}
    var duration by remember{mutableIntStateOf(0)}
    var scrub by remember{mutableStateOf<Float?>(null)}
    val paused=info.optString("state")=="paused"
    val host=info.optBoolean("host")
    val view=LocalView.current
    DisposableEffect(full,view){
        val window=(view.parent as? DialogWindowProvider)?.window
        val bars=window?.let{WindowCompat.getInsetsController(it,view)}
        if(full){
            bars?.systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars?.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose{if(full)bars?.show(WindowInsetsCompat.Type.systemBars())}
    }
    BackHandler(full){full=false}
    LaunchedEffect(controls,paused,full,failed,scrub,ended){
        if(full&&controls&&!paused&&!failed&&scrub==null&&!ended){delay(4200);controls=false}
    }
    val ctx=LocalContext.current
    val player=remember(foreground,retry){
        if(foreground)ExoPlayer.Builder(ctx.applicationContext).build() else null
    }
    DisposableEffect(player){
        if(player!=null){
            loading=true
            failed=false
            player.addListener(object:Player.Listener{
                override fun onRenderedFirstFrame(){firstFrame=true}
                override fun onPlayerError(error:PlaybackException){failed=true;loading=false;controls=true}
                override fun onPlaybackStateChanged(state:Int){
                    loading=state==Player.STATE_BUFFERING
                    if(state==Player.STATE_ENDED){ended=true;controls=true}
                }
            })
            player.setAudioAttributes(AudioAttributes.DEFAULT,true)
            player.volume=if(mute)0f else 1f
            player.setMediaItem(MediaItem.fromUri(cinemaSource(info.getString("url"))))
            player.prepare()
        }
        onDispose{player?.release()}
    }
    LaunchedEffect(player,info,stamp,failed){
        val p=player?:return@LaunchedEffect
        while(!failed){
            val elapsed=(SystemClock.elapsedRealtime()-stamp).coerceAtLeast(0)
            val target=(info.optDouble("seconds",0.0)*1000).toLong()+if(paused)0L else elapsed
            duration=(p.duration.coerceAtLeast(0)/1000).coerceAtMost(43200).toInt()
            seconds=(target/1000).toInt()
            if(p.duration>0&&target>=p.duration){ended=true;seconds=duration;p.pause()}
            else{
                if(p.isCurrentMediaItemSeekable&&kotlin.math.abs(p.currentPosition-target)>(if(paused)350L else 1700L)){
                    p.seekTo(target)
                    ended=false
                }
                if(!ended&&p.playWhenReady==paused)p.playWhenReady=!paused
            }
            delay(750)
        }
    }
    val split=wide&&!full
    Row(Modifier.fillMaxSize().then(if(full)Modifier else Modifier.safeDrawingPadding().imePadding())){
        Column(Modifier.weight(1f).fillMaxHeight()){
            Box(Modifier.fillMaxWidth().then(if(full||split)Modifier.weight(1f) else Modifier.fillMaxHeight(0.35f)).background(Color.Black)){
                AndroidView(factory={PlayerView(it).apply{useController=false}},update={it.player=player},modifier=Modifier.fillMaxSize().testTag(if(firstFrame)"cinema_frame" else "cinema_loading"))
                Box(Modifier.matchParentSize().clickable{controls=!controls})
                if(loading)CircularProgressIndicator(Modifier.align(Alignment.Center))
                if(controls||failed||paused||ended||error.isNotBlank())CompositionLocalProvider(LocalContentColor provides Color.White){
                    Column(Modifier.fillMaxWidth().align(Alignment.TopCenter).background(Color.Black.copy(alpha=.65f)).then(if(full)Modifier.statusBarsPadding() else Modifier)){
                        Row(verticalAlignment=Alignment.CenterVertically){
                            TextButton(onClick=exit){Text("Выйти",color=Color.White)}
                            Text(info.optString("title"),Modifier.weight(1f),maxLines=1)
                            TextButton(onClick={mute=!mute;player?.volume=if(mute)0f else 1f}){Text(if(mute)"Вкл. звук" else "Без звука",color=Color.White)}
                            TextButton(onClick={full=!full}){Text(if(full)"Чат" else "Развернуть",color=Color.White)}
                        }
                        if(error.isNotBlank())Text(error)
                    }
                    Column(Modifier.fillMaxWidth().align(Alignment.BottomCenter).background(Color.Black.copy(alpha=.68f)).then(if(full)Modifier.navigationBarsPadding() else Modifier)){
                        if(failed)TextButton(onClick={retry++}){Text("Видео недоступно · Повторить",color=Color.White)}
                        if(host&&duration>0&&!failed)Slider(scrub?:seconds.coerceAtMost(duration).toFloat(),{scrub=it},
                            Modifier.fillMaxWidth().padding(horizontal=12.dp),enabled=!busy,valueRange=0f..duration.toFloat(),
                            onValueChangeFinished={scrub?.let{control("seek",it.toInt())};scrub=null})
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically){
                            Text((if(ended)"Конец · " else if(paused)"Пауза · " else "")+cinemaClock(scrub?.toInt()?:seconds))
                            if(host){
                                TextButton(enabled=!busy,onClick={control("seek",(seconds-30).coerceAtLeast(0))}){Text("−30",color=Color.White)}
                                TextButton(enabled=!busy,onClick={control(if(paused)"resume" else "pause",0)}){Text(if(paused)"Продолжить" else "Пауза",color=Color.White)}
                                TextButton(enabled=!busy,onClick={control("seek",seconds+30)}){Text("+30",color=Color.White)}
                            }
                            if(canEnd)TextButton(enabled=!busy,onClick=end){Text("Завершить",color=Color.White)}
                        }
                    }
                }
            }
            if(!full&&!wide)CinemaChat(info,draft,edit,post,busy,Modifier.weight(1f))
        }
        if(split)CinemaChat(info,draft,edit,post,busy,Modifier.fillMaxWidth(.42f))
    }
}

@Composable internal fun CinemaChat(info:JSONObject,draft:String,edit:(String)->Unit,post:()->Unit,busy:Boolean,modifier:Modifier){
    val messages=info.optJSONArray("chat")
    Column(modifier.padding(8.dp)){
        Text("Чат кинозала",style=MaterialTheme.typography.titleMedium)
        val scroll=androidx.compose.foundation.lazy.rememberLazyListState()
        LaunchedEffect(messages?.optJSONObject(0)?.optLong("id")){
            if(scroll.firstVisibleItemIndex<=1)scroll.scrollToItem(0)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=scroll,reverseLayout=true){
            items(messages?.length()?:0,key={messages!!.getJSONObject(it).getLong("id")}){i->
                val m=messages!!.getJSONObject(i)
                Column(Modifier.fillMaxWidth().padding(vertical=4.dp)){
                    Text(if(m.optBoolean("mine"))"Вы" else m.optString("name"),color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.labelMedium)
                    Text(m.optString("body"))
                }
            }
        }
        Row(verticalAlignment=Alignment.CenterVertically){
            OutlinedTextField(draft,edit,Modifier.weight(1f),placeholder={Text("Сообщение")},maxLines=3)
            TextButton(enabled=!busy&&draft.isNotBlank(),onClick=post){Text("Отправить")}
        }
    }
}
