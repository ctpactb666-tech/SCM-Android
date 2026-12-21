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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import org.json.JSONObject

private fun cinemaClock(seconds:Int)="%d:%02d:%02d".format(seconds/3600,seconds/60%60,seconds%60)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable internal fun CinemaScreen(
    info:JSONObject,stamp:Long,foreground:Boolean,busy:Boolean,canEnd:Boolean,error:String,
    draft:String,edit:(String)->Unit,post:()->Unit,control:(String,Int)->Unit,end:()->Unit,exit:()->Unit,settings:(()->Unit)?=null
){
    val wide=LocalConfiguration.current.orientation==Configuration.ORIENTATION_LANDSCAPE
    var full by remember{mutableStateOf(wide)}
    var chatVisible by remember{mutableStateOf(true)}
    var controls by remember(full){mutableStateOf(true)}
    var mute by remember{mutableStateOf(false)}
    var retry by remember{mutableIntStateOf(0)}
    var reason by remember(retry){mutableStateOf("")}
    var failed by remember(retry){mutableStateOf(false)}
    var firstFrame by remember(foreground,retry){mutableStateOf(false)}
    var loading by remember(retry){mutableStateOf(true)}
    var ended by remember{mutableStateOf(false)}
    var seconds by remember{mutableIntStateOf(0)}
    var duration by remember{mutableIntStateOf(0)}
    var scrub by remember{mutableStateOf<Float?>(null)}
    val paused=info.optString("state")=="paused"
    val host=canEnd&&info.optBoolean("host")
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
    var mini by remember(full){mutableStateOf(false)}
    val messages=info.optJSONArray("chat")
    val latest=if(messages==null)null else messages.optJSONObject(0)?.optLong("id")?:0L
    var seen by remember{mutableStateOf<Long?>(null)}
    LaunchedEffect(latest,mini,full){
        if(latest!=null && (seen==null||mini||!full))seen=latest
    }
    val unread=(0 until (messages?.length()?:0)).count{i->
        val m=messages!!.getJSONObject(i)
        !m.optBoolean("mine")&&m.optLong("id")>(seen?:Long.MAX_VALUE)
    }
    val keyboard=androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    fun foldChat(){keyboard?.hide();mini=false;controls=true}
    BackHandler(full){if(mini)foldChat() else full=false}
    LaunchedEffect(foreground,controls,paused,full,failed,scrub,ended){
        if(foreground&&controls&&!paused&&!failed&&scrub==null&&!ended){delay(4200);controls=false}
    }
    val ctx=LocalContext.current
    val source=info.getString("url")
    val player=remember(foreground,retry,source){
        if(foreground)ExoPlayer.Builder(ctx.applicationContext,DefaultRenderersFactory(ctx.applicationContext).setEnableDecoderFallback(true)).build() else null
    }
    DisposableEffect(player){
        if(player!=null){
            firstFrame=false
            loading=true
            ended=false
            failed=false
            player.addListener(object:Player.Listener{
                override fun onRenderedFirstFrame(){firstFrame=true}
                override fun onPlayerError(error:PlaybackException){failed=true;loading=false;controls=true
                    reason=when(error.errorCode){
                        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS->"Сайт отклонил запрос. Проверьте доступ по ссылке."
                        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT->"Нет связи с источником. Проверьте интернет."
                        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,PlaybackException.ERROR_CODE_DECODING_FAILED->"Не удалось декодировать видео. Попробуйте другой формат или источник."
                        else->"Проверьте прямую ссылку и формат видео."
                    }}
                override fun onPlaybackStateChanged(state:Int){
                    loading=state==Player.STATE_BUFFERING
                    if(state==Player.STATE_ENDED){ended=true;controls=true}
                }
            })
            player.setAudioAttributes(AudioAttributes.DEFAULT,true)
            player.volume=if(mute)0f else 1f
            val initialPosition=(info.optDouble("seconds",0.0)*1000).toLong().coerceAtLeast(0L)
            player.setMediaItem(MediaItem.fromUri(cinemaSource(source)),initialPosition)
            player.playWhenReady=!paused
            player.prepare()
        }
        onDispose{player?.release()}
    }
    LaunchedEffect(player,firstFrame,failed,ended){
        val p=player?:return@LaunchedEffect
        if(firstFrame||failed||ended)return@LaunchedEffect
        // Some decoders drop the first paused frame when the output surface changes.
        delay(5500)
        if(!firstFrame && p.playbackState==Player.STATE_READY)p.seekTo(p.currentPosition)
        delay(10000)
        if(!firstFrame&&!ended&&p.playbackState==Player.STATE_READY){
            failed=true;loading=false;reason="Первый кадр не появился. Повторите запуск."
        }
    }
    LaunchedEffect(player,info,stamp,failed){
        val p=player?:return@LaunchedEffect
        while(!failed){
            val elapsed=if(stamp>0L)(SystemClock.elapsedRealtime()-stamp).coerceAtLeast(0) else 0L
            val target=(info.optDouble("seconds",0.0)*1000).toLong()+if(paused)0L else elapsed
            duration=(p.duration.coerceAtLeast(0)/1000).coerceAtMost(43200).toInt()
            seconds=(target/1000).toInt()
            if(p.duration>0&&target>=p.duration){ended=true;seconds=duration;p.pause()}
            else{
                if(p.playbackState==Player.STATE_READY&&p.isCurrentMediaItemSeekable&&kotlin.math.abs(p.currentPosition-target)>(if(paused)350L else 1700L)){
                    p.seekTo(target)
                    ended=false
                }
                if(ended&&target+500<p.duration){ended=false;p.seekTo(target)}
                if(!ended&&p.playWhenReady==paused)p.playWhenReady=!paused
            }
            delay(750)
        }
    }
    val split=wide&&!full
    val showing=controls||failed||paused||ended||error.isNotBlank()
    val density=androidx.compose.ui.platform.LocalDensity.current
    val typing=WindowInsets.ime.getBottom(density)>0&&!full
    val bottom=with(density){
        val sys=androidx.core.view.ViewCompat.getRootWindowInsets(view)?.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.navigationBars())?.bottom?:0
        sys.toDp()
    }
    val emerald=Color(0xFF103E32)
    val gold=Color(0xFFFFDA85)
    val header:@Composable ()->Unit={
        Column(Modifier.fillMaxWidth().background(Color(0xED09211B)).padding(horizontal=12.dp)){
            Row(verticalAlignment=Alignment.CenterVertically){
                Text(info.optString("title"),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,color=Color.White)
                if(settings!=null&&full&&wide)TextButton(onClick=settings){Text("Настройки трансляции",color=gold)}
                if(info.has("starts")&&!failed&&!ended&&ctx.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)){
                    TextButton(onClick={ctx.startActivity(android.content.Intent(ctx,CinemaWindow::class.java).putExtra("starts",info.optDouble("starts")).putExtra("mute",mute))}){Text("В окно",color=gold)}
                }
                if(full)TextButton(onClick={full=false}){Text("‹ Назад",color=gold)}
                else TextButton(onClick=exit){Text("Выйти",color=gold)}
            }
            if(settings!=null&&(!full||!wide))FilledTonalButton(onClick=settings,modifier=Modifier.fillMaxWidth().padding(bottom=6.dp),
                colors=ButtonDefaults.filledTonalButtonColors(containerColor=emerald,contentColor=gold)){
                Text("Настройки трансляции")
            }
            if(error.isNotBlank())Text(error,color=Color(0xFFFFB8AB))
        }
    }
    val actions:@Composable ()->Unit={
        Column(Modifier.fillMaxWidth().background(Color(0x99041915)).padding(horizontal=10.dp)){
            if(!failed&&!ended&&duration>0&&host)Slider(scrub?:seconds.coerceAtMost(duration).toFloat(),{scrub=it},
                Modifier.fillMaxWidth().height(32.dp),enabled=!busy,valueRange=0f..duration.toFloat(),
                colors=SliderDefaults.colors(thumbColor=gold,activeTrackColor=gold,inactiveTrackColor=Color.White.copy(alpha=.35f)),onValueChangeFinished={scrub?.let{control("seek",it.toInt())};scrub=null})
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                if(!failed&&!ended){
                    Text(cinemaClock(scrub?.toInt()?:seconds)+if(duration>0)" / "+cinemaClock(duration) else "",Modifier.weight(1f),maxLines=1,color=Color.White,style=MaterialTheme.typography.labelMedium)
                    TextButton(onClick={mute=!mute;player?.volume=if(mute)0f else 1f}){Text(if(mute)"Вкл. звук" else "Без звука",color=Color.White)}
                }else if(host)TextButton(enabled=!busy,onClick=end){Text("Завершить",color=Color(0xFFFFB8AB))}
                if(!failed&&!ended)TextButton(onClick={full=!full}){Text(if(full)"Свернуть" else "Развернуть",color=gold)}
            }
        }
    }
    LaunchedEffect(failed,ended){if(failed||ended)full=false}
    Row(Modifier.fillMaxSize().then(if(full)Modifier else Modifier.imePadding().padding(bottom=if(typing)0.dp else bottom).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Top)))){
        Column(Modifier.weight(1f).fillMaxHeight()){
            if(!full&&!typing)header()
            Box(Modifier.fillMaxWidth().then(when{
                full||split->Modifier.weight(1f)
                typing->Modifier.aspectRatio(16f/9f)
                failed||ended->Modifier.height(156.dp)
                else->if(chatVisible)Modifier.aspectRatio(16f/9f) else Modifier.weight(1f)
            }).background(Color.Black)){
                AndroidView(factory={(android.view.LayoutInflater.from(it).inflate(R.layout.scm_cinema_player,null) as PlayerView).apply{useController=false;keepScreenOn=true}},update={it.player=player},modifier=Modifier.fillMaxSize().testTag(if(firstFrame)"cinema_frame" else "cinema_loading"))
                if(!failed&&!ended)Box(Modifier.matchParentSize().clickable{if(mini)foldChat() else controls=!controls})
                if(loading&&!failed&&!ended)CircularProgressIndicator(Modifier.align(Alignment.Center),color=gold)
                if(failed||ended){
                    Column(Modifier.fillMaxSize().background(emerald).verticalScroll(rememberScrollState()).padding(12.dp),
                        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                        Text(if(ended)"Показ окончен" else "Видео недоступно",style=MaterialTheme.typography.titleMedium,color=gold)
                        if(!typing){
                            Text(if(ended)if(host)"Запустите фильм заново или выберите другой в настройках." else "Ожидаем следующего показа." else reason,
                                color=Color.White,style=MaterialTheme.typography.bodyMedium,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                            if(!ended)TextButton(onClick={retry++}){Text("Повторить",color=gold)}
                            else if(host)TextButton(enabled=!busy,onClick={control("seek",0)}){Text("С начала",color=gold)}
                        }
                    }
                }
                if(!mini&&showing&&!typing){
                    if(host&&!failed&&!ended)Row(Modifier.align(Alignment.Center),horizontalArrangement=Arrangement.spacedBy(20.dp),verticalAlignment=Alignment.CenterVertically){
                        FilledTonalButton(enabled=!busy,onClick={control("seek",(seconds-30).coerceAtLeast(0))},modifier=Modifier.size(52.dp),contentPadding=PaddingValues(0.dp),colors=ButtonDefaults.filledTonalButtonColors(containerColor=Color(0x993B403D),contentColor=Color.White)){Text("−30")}
                        Button(enabled=!busy,onClick={control(if(paused)"resume" else "pause",0)},modifier=Modifier.size(64.dp).semantics { contentDescription=if(paused)"Продолжить" else "Пауза" },contentPadding=PaddingValues(0.dp),colors=ButtonDefaults.buttonColors(containerColor=gold,contentColor=Color(0xFF09211B))){Text(if(paused)"▶" else "Ⅱ",style=MaterialTheme.typography.headlineMedium)}
                        FilledTonalButton(enabled=!busy,onClick={control("seek",(seconds+30).coerceAtMost(if(duration>0)duration else Int.MAX_VALUE))},modifier=Modifier.size(52.dp),contentPadding=PaddingValues(0.dp),colors=ButtonDefaults.filledTonalButtonColors(containerColor=Color(0x993B403D),contentColor=Color.White)){Text("+30")}
                    }
                    if(full)Box(Modifier.align(Alignment.TopCenter).statusBarsPadding()){header()}
                    Box(Modifier.align(Alignment.BottomCenter).then(if(full)Modifier.navigationBarsPadding() else Modifier)){actions()}
                }
                if(full&&!failed&&!ended){
                    if(!mini){
                        Box(Modifier.align(if(showing)Alignment.CenterEnd else Alignment.BottomEnd).safeDrawingPadding().padding(10.dp)){
                            Button(onClick={mini=true},colors=ButtonDefaults.buttonColors(containerColor=Color(0x99051D19),contentColor=Color.White)){
                                Text(if(unread==0)"Мини-чат" else "Мини-чат · $unread")
                            }
                        }
                    }else{
                        BoxWithConstraints(Modifier.matchParentSize().safeDrawingPadding().imePadding().padding(8.dp)){
                            val panelHeight=if(wide)maxHeight else minOf(maxHeight,300.dp)
                            Surface(Modifier.align(Alignment.BottomEnd).widthIn(max=if(wide)340.dp else 338.dp).fillMaxWidth().height(panelHeight),
                                shape=androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                                color=Color(0xBB041915),contentColor=Color.White,border=BorderStroke(1.dp,Color.White.copy(.24f))){
                                MaterialTheme(colorScheme=darkColorScheme(primary=gold,onSurface=Color.White,onSurfaceVariant=Color(0xFFE1E9E7))){
                                    CinemaChat(info,draft,edit,post,busy,Modifier.fillMaxSize(),{foldChat()},panelHeight<180.dp,error)
                                }
                            }
                        }
                    }
                }
            }
            
            if(!full&&!wide){
                if(!typing)TextButton(onClick={chatVisible=!chatVisible}){Text(if(chatVisible)"Скрыть чат" else "Показать чат",color=gold)}
                if(chatVisible)CinemaChat(info,draft,edit,post,busy,Modifier.weight(1f))
            }
        }
        if(split)CinemaChat(info,draft,edit,post,busy,Modifier.fillMaxWidth(.42f))
    }
}

@Composable internal fun CinemaChat(info:JSONObject,draft:String,edit:(String)->Unit,post:()->Unit,busy:Boolean,modifier:Modifier,collapse:(()->Unit)?=null,compact:Boolean=false,error:String=""){
    val messages=info.optJSONArray("chat")
    Column(modifier.background(Color(0xFF041D19)).padding(horizontal=12.dp,vertical=8.dp)){
        if(!compact)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Text("Чат кинозала",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            if(collapse!=null)TextButton(onClick=collapse){Text("Свернуть")}
        }
        if(error.isNotBlank())Text(error,color=Color(0xFFFFB8AB),maxLines=1)
        val scroll=androidx.compose.foundation.lazy.rememberLazyListState()
        LaunchedEffect(messages?.optJSONObject(0)?.optLong("id")){
            if(scroll.firstVisibleItemIndex<=1)scroll.scrollToItem(0)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=scroll,reverseLayout=true){
            if(messages==null||messages.length()==0)item{
                Text("Напишите первое сообщение",Modifier.padding(vertical=12.dp),color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            items(messages?.length()?:0,key={messages!!.getJSONObject(it).getLong("id")}){i->
                val m=messages!!.getJSONObject(i)
                Column(Modifier.fillMaxWidth().padding(vertical=4.dp)){
                    Text(if(m.optBoolean("mine"))"Вы" else m.optString("name"),color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.labelMedium)
                    Text(m.optString("body"),Modifier.background(Color(0xFF203D36),androidx.compose.foundation.shape.RoundedCornerShape(14.dp)).padding(horizontal=12.dp,vertical=8.dp),color=Color.White)
                }
            }
        }
        Row(verticalAlignment=Alignment.CenterVertically){
            OutlinedTextField(draft,edit,Modifier.weight(1f),placeholder={Text("Сообщение")},maxLines=if(compact)1 else 3)
            if(compact&&collapse!=null)TextButton(onClick=collapse){Text("Скрыть")}
            Button(enabled=!busy&&draft.isNotBlank(),onClick=post,colors=ButtonDefaults.buttonColors(containerColor=Color(0xFFFFDA85),contentColor=Color(0xFF041D19)),contentPadding=PaddingValues(0.dp),modifier=Modifier.padding(start=6.dp).size(48.dp).semantics { contentDescription="Отправить" }){Text("➤")}
        }
    }
}
