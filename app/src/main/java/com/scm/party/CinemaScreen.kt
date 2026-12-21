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
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.sp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
    var full by remember{mutableStateOf(wide||info.optString("state")=="playing")}
    LaunchedEffect(wide){if(wide)full=true}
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
    LaunchedEffect(latest,mini,full,chatVisible,wide){
        if(latest!=null && (seen==null||mini||!full&&(chatVisible||wide)))seen=latest
    }
    val unread=(0 until (messages?.length()?:0)).count{i->
        val m=messages!!.getJSONObject(i)
        !m.optBoolean("mine")&&m.optLong("id")>(seen?:Long.MAX_VALUE)
    }
    val keyboard=androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focus=androidx.compose.ui.platform.LocalFocusManager.current
    fun foldChat(){focus.clearFocus();keyboard?.hide();mini=false;controls=true}
    BackHandler(full){if(mini)foldChat() else full=false}
    LaunchedEffect(foreground,controls,paused,full,failed,scrub,ended){
        if(foreground&&full&&controls&&!paused&&!failed&&scrub==null&&!ended){delay(4200);controls=false}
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
    val showing=controls||failed||paused||ended||error.isNotBlank()||!full
    val density=androidx.compose.ui.platform.LocalDensity.current
    val typing=WindowInsets.ime.getBottom(density)>0&&!full
    val emerald=Color(0xFF103E32)
    val gold=Color(0xFFFFDB88)
    val shade=Color(0xF2041915)
    val header:@Composable ()->Unit={
        Column(Modifier.fillMaxWidth().background(if(full)Brush.verticalGradient(listOf(shade,Color.Transparent))
            else Brush.verticalGradient(listOf(shade,Color(0xFF081E19)))).padding(horizontal=6.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                IconButton(onClick={if(full)full=false else exit()}){
                    Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_scm_back),if(full)"Назад" else "Выйти",tint=gold)
                }
                Text(info.optString("title"),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,color=Color.White)
                if(settings!=null)TextButton(onClick=settings,contentPadding=PaddingValues(horizontal=5.dp)){
                    Text("Настройки трансляции",color=gold,fontSize=12.sp,maxLines=1)
                }
                if(info.has("starts")&&!failed&&!ended&&ctx.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)){
                    TextButton(onClick={ctx.startActivity(android.content.Intent(ctx,CinemaWindow::class.java).putExtra("starts",info.optDouble("starts")).putExtra("mute",mute))},contentPadding=PaddingValues(horizontal=4.dp)){Text("В окно",color=gold)}
                }
            }
            if(error.isNotBlank())Text(error,color=Color(0xFFFFB8AB))
        }
    }
    val chatToggle:@Composable ()->Unit={
        Button(onClick={mini=true},modifier=Modifier.testTag("cinema_mini_open"),contentPadding=PaddingValues(horizontal=12.dp),
            colors=ButtonDefaults.buttonColors(containerColor=Color(0xDB0A392E),contentColor=Color.White),border=BorderStroke(1.dp,Color(0x805B8574))){
            Text("Чат")
            if(unread>0){Spacer(Modifier.width(5.dp));Badge(containerColor=gold,contentColor=Color.Black){Text(unread.toString())}}
        }
    }
    val actions:@Composable ()->Unit={
        BoxWithConstraints(Modifier.fillMaxWidth().background(if(full)Brush.verticalGradient(listOf(Color.Transparent,shade))
            else Brush.verticalGradient(listOf(Color(0xFF061C17),shade))).padding(horizontal=10.dp)){
            val single=maxWidth>=650.dp&&density.fontScale<=1.12f
            val clock=@Composable {
                Text(cinemaClock(scrub?.toInt()?:seconds)+if(duration>0&&(single||!full))" / "+cinemaClock(duration) else "",
                    color=Color.White,style=MaterialTheme.typography.labelMedium,maxLines=1)
            }
            val playback=@Composable {
                TextButton(enabled=!busy,onClick={control("seek",(seconds-30).coerceAtLeast(0))}){Text("−30 с",color=gold)}
                Button(enabled=!busy,onClick={control(if(paused)"resume" else "pause",0)},colors=ButtonDefaults.buttonColors(containerColor=gold,contentColor=Color.Black),contentPadding=PaddingValues(horizontal=13.dp)){Text(if(paused)"Продолжить" else "Пауза")}
                TextButton(enabled=!busy,onClick={control("seek",(seconds+30).coerceAtMost(if(duration>0)duration else Int.MAX_VALUE))}){Text("+30 с",color=gold)}
            }
            Column{
                if(!failed&&!ended){
                    if(duration>0)CinemaSeek(duration,scrub?:seconds.toFloat(),host&&!busy,{scrub=it},{commit->
                        if(commit)scrub?.let{control("seek",it.toInt())}
                        scrub=null
                    })
                    if(!single&&host)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){playback()}
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                        Box(Modifier.weight(1f,fill=false)){clock()}
                        if(single&&host)playback()
                        TextButton(onClick={mute=!mute;player?.volume=if(mute)0f else 1f},contentPadding=PaddingValues(horizontal=5.dp)){Text(if(mute)"Вкл. звук" else "Без звука",color=Color.White,maxLines=1)}
                        TextButton(onClick={full=!full},contentPadding=PaddingValues(horizontal=5.dp)){Text(if(full)"Свернуть" else "Развернуть",color=gold,maxLines=1)}
                        if(full)chatToggle()
                    }
                }else if(host)TextButton(enabled=!busy,onClick=end){Text("Завершить",color=Color(0xFFFFB8AB))}
            }
        }
    }
    LaunchedEffect(failed,ended){if(failed||ended)full=false}
    Row(Modifier.fillMaxSize().then(if(full)Modifier else Modifier.safeDrawingPadding().imePadding())){
        Column(Modifier.weight(1f).fillMaxHeight()){
            if(!full&&!typing)header()
            Box(Modifier.fillMaxWidth().then(when{
                full||split->Modifier.weight(1f)
                typing->Modifier.weight(.85f)
                failed||ended->Modifier.height(156.dp)
                chatVisible->Modifier.weight(1.3f)
                else->Modifier.weight(1f)
            }).background(Color.Black)){
                AndroidView(factory={(android.view.LayoutInflater.from(it).inflate(R.layout.scm_cinema_player,null) as PlayerView).apply{useController=false;keepScreenOn=true}},update={it.player=player},modifier=Modifier.fillMaxSize().testTag(if(firstFrame)"cinema_frame" else "cinema_loading"))
                if(full)Box(Modifier.matchParentSize().clickable{if(mini)foldChat() else controls=!controls})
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
                if(full&&!mini&&showing){
                    Box(Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Top))){header()}
                    Box(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Bottom))){actions()}
                }
                if(full&&!failed&&!ended){
                    if(!mini&&!showing&&unread>0){
                        Box(Modifier.align(Alignment.BottomEnd).safeDrawingPadding().padding(10.dp)){chatToggle()}
                    }else if(mini){
                        BoxWithConstraints(Modifier.matchParentSize().safeDrawingPadding().imePadding().padding(8.dp)){
                            val panelHeight=minOf(maxHeight,if(wide)222.dp else 244.dp)
                            Surface(Modifier.align(Alignment.BottomEnd).width(minOf(maxWidth,if(wide)310.dp else 280.dp)).height(panelHeight).testTag("cinema_mini_panel"),
                                shape=androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                                color=Color(0xC2031E18),contentColor=Color.White,border=BorderStroke(1.dp,Color.White.copy(.24f))){
                                MaterialTheme(colorScheme=darkColorScheme(primary=gold,onSurface=Color.White,onSurfaceVariant=Color(0xFFE1E9E7))){
                                    CinemaChat(info,draft,edit,post,busy,Modifier.fillMaxSize(),{foldChat()},panelHeight<180.dp,error)
                                }
                            }
                        }
                    }
                }
            }
            if(!full&&!typing)actions()
            if(!full&&!wide){
                if(!chatVisible)TextButton(onClick={chatVisible=true}){Text(if(unread==0)"Показать чат" else "Показать чат · $unread",color=gold)}
                if(chatVisible)CinemaChat(info,draft,edit,post,busy,Modifier.weight(1f),if(typing)null else ({chatVisible=false}),typing,inline=true)
            }
        }
        if(split)CinemaChat(info,draft,edit,post,busy,Modifier.fillMaxWidth(.4f).fillMaxHeight(),compact=typing,inline=true)
    }
}

@Composable internal fun CinemaChat(info:JSONObject,draft:String,edit:(String)->Unit,post:()->Unit,busy:Boolean,modifier:Modifier,collapse:(()->Unit)?=null,compact:Boolean=false,error:String="",inline:Boolean=false){
    val messages=info.optJSONArray("chat")
    Column(modifier.then(if(inline)Modifier.background(Color(0xFF071E19)) else Modifier).padding(horizontal=10.dp,vertical=6.dp)){
        if(!compact)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Text("Чат кинозала",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,color=Color.White,maxLines=1)
            if(collapse!=null)TextButton(onClick=collapse){Text(if(inline)"Скрыть чат" else "Свернуть",color=Color(0xFFFFDB88))}
        }
        if(error.isNotBlank())Text(error,color=Color(0xFFFFB8AB),maxLines=1)
        val scroll=androidx.compose.foundation.lazy.rememberLazyListState()
        LaunchedEffect(messages?.optJSONObject(0)?.optLong("id")){
            if(scroll.firstVisibleItemIndex<=1)scroll.scrollToItem(0)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=scroll,reverseLayout=true){
            if(messages==null||messages.length()==0)item{
                Text("Напишите первое сообщение",Modifier.padding(vertical=12.dp),color=Color(0xFFBACFC9))
            }
            items(messages?.length()?:0,key={messages!!.getJSONObject(it).getLong("id")}){i->
                val m=messages!!.getJSONObject(i)
                Column(Modifier.fillMaxWidth().padding(vertical=4.dp)){
                    Text(if(m.optBoolean("mine"))"Вы" else m.optString("name"),color=if(m.optBoolean("mine"))Color(0xFFFFDB88) else Color(0xFF8BE4C4),style=MaterialTheme.typography.labelMedium)
                    Text(m.optString("body"),color=Color.White)
                }
            }
        }
        Row(verticalAlignment=Alignment.CenterVertically){
            androidx.compose.foundation.text.BasicTextField(draft,edit,
                Modifier.weight(1f).testTag("cinema_input").background(Color(0xCB25423C),CircleShape).heightIn(min=44.dp).padding(horizontal=14.dp,vertical=10.dp),
                textStyle=MaterialTheme.typography.bodyLarge.copy(color=Color.White),cursorBrush=androidx.compose.ui.graphics.SolidColor(Color(0xFFFFDB88)),
                maxLines=if(compact)1 else 2,decorationBox={field->Box(contentAlignment=Alignment.CenterStart){
                    if(draft.isBlank())Text("Сообщение",color=Color(0xFFCFDDD7),maxLines=1)
                    field()
                }})
            if(compact&&collapse!=null)TextButton(onClick=collapse){Text("Скрыть")}
            Spacer(Modifier.width(6.dp))
            FilledIconButton(enabled=!busy&&draft.isNotBlank(),onClick=post,
                colors=IconButtonDefaults.filledIconButtonColors(containerColor=Color(0xFFFFDB88),disabledContainerColor=Color(0xFF456C60)),
                modifier=Modifier.semantics{contentDescription="Отправить"}){
                Canvas(Modifier.size(21.dp)){
                    val u=size.width/24f
                    drawPath(androidx.compose.ui.graphics.Path().apply{moveTo(1*u,2*u);lineTo(23*u,12*u);lineTo(u,22*u);lineTo(4*u,13*u);lineTo(15*u,12*u);lineTo(4*u,11*u);close()},Color(0xFF05251D))
                }
            }
        }
    }
}

@Composable private fun CinemaSeek(duration:Int,current:Float,enabled:Boolean,move:(Float)->Unit,finish:(Boolean)->Unit){
    val position=current.coerceIn(0f,duration.toFloat())
    val commit by rememberUpdatedState(finish)
    val update by rememberUpdatedState(move)
    Canvas(Modifier.fillMaxWidth().height(if(enabled)32.dp else 14.dp).semantics{
        progressBarRangeInfo=ProgressBarRangeInfo(position,0f..duration.toFloat())
        if(enabled)setProgress{update(it.coerceIn(0f,duration.toFloat()));commit(true);true}
    }.then(if(!enabled)Modifier else Modifier.pointerInput(duration){
        detectTapGestures{update((it.x/size.width).coerceIn(0f,1f)*duration);commit(true)}
    }.pointerInput(duration){
        detectHorizontalDragGestures(onDragEnd={commit(true)},onDragCancel={commit(false)}){change,_->
            change.consume();update((change.position.x/size.width).coerceIn(0f,1f)*duration)
        }
    })){
        val gold=Color(0xFFFFDB88)
        val point=Offset(position/duration*size.width,center.y)
        drawLine(Color.White.copy(.4f),Offset(0f,center.y),Offset(size.width,center.y),3.dp.toPx())
        drawLine(gold,Offset(0f,center.y),point,3.dp.toPx())
        if(enabled)drawCircle(gold,5.dp.toPx(),point)
    }
}
