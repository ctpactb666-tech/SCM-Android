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
import androidx.compose.ui.graphics.graphicsLayer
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
    draft:String,edit:(String)->Unit,post:()->Unit,control:(String,Int)->Unit,end:()->Unit,exit:()->Unit,settings:(()->Unit)?=null,onWatching:(Boolean)->Unit={},onEpisode:((JSONObject)->Unit)?=null,onAutoEpisode:((JSONObject)->Unit)?=null
){
    val wide=LocalConfiguration.current.orientation==Configuration.ORIENTATION_LANDSCAPE
    val ctx=LocalContext.current
    val activity=remember(ctx){
        generateSequence(ctx){(it as? android.content.ContextWrapper)?.baseContext}
            .filterIsInstance<android.app.Activity>().firstOrNull()
    }
    var requested by remember{mutableStateOf(false)}
    var full by remember{mutableStateOf(wide)}
    LaunchedEffect(wide,requested){if(requested&&wide)full=true}
    fun fullscreen(enable:Boolean){
        if(enable&&!wide)requested=true
        if(!enable)requested=false
        full=enable
    }
    val multiWindow=activity?.isInMultiWindowMode==true
    DisposableEffect(activity,requested,multiWindow,foreground){
        val original=activity?.requestedOrientation
        val rotate=requested && foreground && activity is MainActivity && !multiWindow
        if(rotate)activity?.requestedOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose{if(rotate&&original!=null)activity?.requestedOrientation=original}
    }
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
        val window=(view.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window ?: activity?.window
        val bars=window?.let{WindowCompat.getInsetsController(it,view)}
        if(full){
            bars?.systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars?.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose{if(full)bars?.show(WindowInsetsCompat.Type.systemBars())}
    }
    var menu by remember(full){mutableStateOf(false)}
    var episodesOpen by remember{mutableStateOf(false)}
    val sessionToken=goldVault(ctx.applicationContext).read()
        val entries=remember(sessionToken,episodesOpen,info.optString("url")){
            runCatching{
                val key=sessionToken?.let{value->java.security.MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).joinToString(""){byte->"%02x".format(byte.toInt() and 255)}}
                val rows=org.json.JSONArray(if(key==null)"[]" else ctx.getSharedPreferences("scm_cinema_episode_queue_"+key,android.content.Context.MODE_PRIVATE).getString("episodes","[]")?:"[]")
                (0 until minOf(rows.length(),100)).mapNotNull{rows.optJSONObject(it)}.filter{it.optInt("season")>0&&it.optInt("episode")>0&&validMovie(it.optString("url"))}
            }.getOrDefault(emptyList())
        }
    val orderedEpisodes=entries.distinctBy{it.optInt("season") to it.optInt("episode")}.sortedWith(compareBy<JSONObject>{it.optInt("season")}.thenBy{it.optInt("episode")})
    val currentEpisode=orderedEpisodes.indexOfFirst{it.optString("url")==info.optString("url")}
    val previousEpisode=if(currentEpisode>0)orderedEpisodes.getOrNull(currentEpisode-1) else null
    val nextEpisode=if(currentEpisode>=0)orderedEpisodes.getOrNull(currentEpisode+1) else null
    fun historyKey(value:String)=java.security.MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).joinToString(""){byte->"%02x".format(byte.toInt() and 255)}
    val historyPrefs=remember(sessionToken){sessionToken?.takeIf{it.isNotBlank()}?.let{ctx.getSharedPreferences("scm_cinema_history_"+historyKey(it),android.content.Context.MODE_PRIVATE)}}
    val historyId=remember(info.optString("url")){historyKey(info.optString("url"))}
    var historyRevision by remember{mutableIntStateOf(0)}
    val previousPosition=remember(historyPrefs,historyId){historyPrefs?.getInt("position_"+historyId,0)?:0}
    var resumePrompt by remember(historyId){mutableStateOf(false)}
    if(resumePrompt&&host&&duration>0)AlertDialog(onDismissRequest={resumePrompt=false},title={Text("Продолжить просмотр?")},text={Text("Перемотать трансляцию для всех зрителей на сохранённую позицию: "+previousPosition/60+" мин. "+previousPosition%60+" сек.?")},confirmButton={TextButton(enabled=!busy,onClick={resumePrompt=false;control("seek",previousPosition.coerceIn(0,duration))}){Text("Продолжить")}},dismissButton={TextButton(onClick={resumePrompt=false}){Text("Отмена")}})

    LaunchedEffect(historyPrefs,historyId,foreground,ended,seconds/10){
        if(foreground&&historyPrefs!=null&&duration>0&&seconds>0){
            historyPrefs.edit().putInt("position_"+historyId,seconds.coerceIn(0,duration)).apply()
            if(ended&&seconds>=duration-2){
                historyPrefs.edit().putBoolean("watched_"+historyId,true).apply()
                historyRevision++
            }
        }
    }

    val autoNextPrefs=remember(ctx,sessionToken){ctx.getSharedPreferences("scm_cinema_playback_preferences_"+historyKey(sessionToken.orEmpty()),android.content.Context.MODE_PRIVATE)}
    var autoNext by remember(autoNextPrefs){mutableStateOf(autoNextPrefs.getBoolean("auto_play_next",false))}
    var cancelledNext by remember(sessionToken,historyId){mutableStateOf(false)}
    val latestEpisodeAction by rememberUpdatedState(onAutoEpisode)
    val remaining=(duration-seconds).coerceAtLeast(0)
    val canAdvance=autoNext&&foreground&&host&&!busy&&!paused&&!failed&&!episodesOpen&&!resumePrompt&&!cancelledNext&&nextEpisode!=null&&onAutoEpisode!=null&&info.optBoolean("can_replace")
    val canCount=canAdvance&&!ended&&duration>0&&seconds>0&&remaining in 1..15
    fun advanceEpisode(){
        val entry=nextEpisode?:return
        if(!canAdvance)return
        cancelledNext=true
        latestEpisodeAction?.invoke(JSONObject().put("url",entry.optString("url")).put("title",(entry.optString("title")+" · Сезон "+entry.optInt("season")+", серия "+entry.optInt("episode")).take(120)).put("delay",0))
    }
    LaunchedEffect(sessionToken,historyId,canAdvance,ended,nextEpisode,duration,seconds>=duration-2){
        if(canAdvance&&ended&&duration>0&&seconds>=duration-2)advanceEpisode()
    }
    if(canCount)AlertDialog(onDismissRequest={cancelledNext=true},title={Text("Следующая серия")},text={Text("Показ сменится у всех, чат сеанса очистится. Через $remaining сек. — сезон "+nextEpisode?.optInt("season")+", серия "+nextEpisode?.optInt("episode"))},confirmButton={TextButton(onClick={advanceEpisode()}){Text("Смотреть сейчас")}},dismissButton={TextButton(onClick={cancelledNext=true}){Text("Отменить")}})
    if(episodesOpen&&host){
        val seasons=entries.map{it.optInt("season")}.distinct().sorted()
        var season by remember(entries){mutableIntStateOf(entries.firstOrNull{it.optString("url")==info.optString("url")}?.optInt("season")?:seasons.firstOrNull()?:1)}
        AlertDialog(onDismissRequest={episodesOpen=false},title={Text("Сезоны и серии")},text={
            Column(Modifier.heightIn(max=320.dp).verticalScroll(rememberScrollState())){
                Row(verticalAlignment=Alignment.CenterVertically){Text("Автоматически включать следующую серию для всех. Чат предыдущего сеанса очистится.",Modifier.weight(1f));Switch(checked=autoNext,onCheckedChange={autoNext=it;cancelledNext=false;autoNextPrefs.edit().putBoolean("auto_play_next",it).apply()})}
                if(autoNext&&nextEpisode==null)Text(
                    if(currentEpisode<0)"Текущая серия не найдена. В настройках источника включите «Серия сериала» и укажите сезон и номер."
                    else "Добавьте ссылку на следующую серию в очередь. За 15 секунд до конца появится обратный отсчёт.",
                    style=MaterialTheme.typography.bodySmall)
                if(host&&previousPosition>0&&duration>previousPosition&&!busy)TextButton(onClick={episodesOpen=false;resumePrompt=true}){Text("Продолжить с сохранённой позиции")}
                if(currentEpisode>=0)Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                    listOf("Предыдущая" to previousEpisode,"Следующая" to nextEpisode).forEach{(label,entry)->
                        TextButton(enabled=entry!=null&&!busy&&onEpisode!=null&&info.optBoolean("can_replace"),onClick={
                            if(entry!=null&&!busy&&host&&info.optBoolean("can_replace")){
                                episodesOpen=false
                                onEpisode?.invoke(JSONObject().put("url",entry.optString("url")).put("title",(entry.optString("title").ifBlank{"Кинотеатр SCM"}+" · Сезон "+entry.optInt("season")+", серия "+entry.optInt("episode")).take(120)).put("delay",0))
                            }
                        }){Text(label)}
                    }
                }
                if(entries.isEmpty())Text("Источник не передал список серий. Автопереход недоступен. Можно добавить серии вручную в настройках очереди.")
                Row(Modifier.horizontalScroll(rememberScrollState())){
                    seasons.forEach{s->FilterChip(selected=s==season,onClick={season=s},label={Text("Сезон $s")})}
                }
                entries.filter{it.optInt("season")==season}.sortedBy{it.optInt("episode")}.forEach{entry->
                    val current=entry.optString("url")==info.optString("url")
                    val watched=remember(historyRevision,entry,historyPrefs){historyPrefs?.getBoolean("watched_"+historyKey(entry.optString("url")),false)==true}
                    TextButton(enabled=!current&&!busy&&onEpisode!=null&&info.optBoolean("can_replace"),onClick={episodesOpen=false;onEpisode?.invoke(JSONObject().put("url",entry.optString("url")).put("title",(entry.optString("title").ifBlank{"Кинотеатр SCM"}+" · Сезон "+entry.optInt("season")+", серия "+entry.optInt("episode")).take(120)).put("delay",0))}){Text("Серия "+entry.optInt("episode")+(if(current)" · Сейчас идёт" else if(watched)" · Просмотрено" else ""),color=if(current)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)}
                }
                if(entries.isNotEmpty())Text("Выберите серию для подтверждения смены показа.")
            }
        },confirmButton={TextButton(onClick={episodesOpen=false;settings?.invoke()}){Text("Настройки очереди")}},dismissButton={TextButton(onClick={episodesOpen=false}){Text("Закрыть")}})
    }
    var mini by remember(full){mutableStateOf(false)}
    val messages=info.optJSONArray("chat")
    val latest=if(messages==null)null else messages.optJSONObject(0)?.optLong("id")?:0L
    var seen by remember{mutableStateOf<Long?>(null)}
    LaunchedEffect(latest,mini,full,chatVisible,wide){
        if(latest!=null && (seen==null||mini||!full&&chatVisible))seen=latest
    }
    val unread=(0 until (messages?.length()?:0)).count{i->
        val m=messages!!.getJSONObject(i)
        !m.optBoolean("mine")&&m.optLong("id")>(seen?:Long.MAX_VALUE)
    }
    val keyboard=androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val focus=androidx.compose.ui.platform.LocalFocusManager.current
    fun foldChat(){focus.clearFocus();keyboard?.hide();mini=false;controls=true}
    BackHandler(full){if(mini)foldChat() else fullscreen(false)}
    LaunchedEffect(foreground,controls,paused,full,failed,scrub,ended,menu,mini){
        if(foreground&&!mini&&!menu&&controls&&!paused&&!failed&&scrub==null&&!ended){delay(4200);controls=false}
    }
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
                        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS->{
                            val code=generateSequence<Throwable>(error){it.cause}.take(8)
                                .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
                            when(code){
                                401,403,451 -> "Сайт ограничил доступ (HTTP $code). Попросите ведущего выбрать другой открытый источник."
                                404,410 -> "Ссылка устарела или видео удалено (HTTP $code). Ведущий может сменить источник."
                                else -> "Сайт отклонил запрос"+(code?.let{" (HTTP $it)"}?:"")+". Попробуйте другой источник."
                            }
                        }
                        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES -> "Формат не поддерживается. Попробуйте HLS или видео без AV1."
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
    var lastSeek by remember(player){mutableLongStateOf(-10000L)}
    var appliedRevision by remember(player){mutableLongStateOf(-1L)}
    LaunchedEffect(player,info,stamp,failed){
        val p=player?:return@LaunchedEffect
        while(!failed){
            val elapsed=if(stamp>0L)(SystemClock.elapsedRealtime()-stamp).coerceAtLeast(0) else 0L
            val target=(info.optDouble("seconds",0.0)*1000).toLong()+if(paused)0L else elapsed
            duration=(p.duration.coerceAtLeast(0)/1000).coerceAtMost(43200).toInt()
            seconds=(target/1000).toInt()
            if(p.playbackState==Player.STATE_READY&&!p.isCurrentMediaItemLive&&p.duration>0&&target>=p.duration){ended=true;seconds=duration;p.pause()}
            else{
                val now=SystemClock.elapsedRealtime()
                val changed=appliedRevision!=info.optLong("revision")
                val ready=p.playbackState==Player.STATE_READY&&firstFrame&&p.isCurrentMediaItemSeekable
                val drift=kotlin.math.abs(p.currentPosition-target)
                // Never seek in a loop while a slow viewer is decoding the first frame.
                if((ready&&drift>(if(paused)350L else 1700L)&&(changed||now-lastSeek>8000))||
                    (ended&&target+500<p.duration)){
                    p.seekTo(target);lastSeek=now;ended=false
                }
                if(ready)appliedRevision=info.optLong("revision")
                if(!ended&&p.playWhenReady==paused)p.playWhenReady=!paused
            }
            delay(750)
        }
    }
    LaunchedEffect(foreground,firstFrame,failed,ended){
        onWatching(foreground&&firstFrame&&!failed&&!ended)
    }
    val split=wide&&!full&&chatVisible
    val showing=controls||menu||failed||paused||ended||error.isNotBlank()
    val cinemaMotion=LocalScmMotion.current&&foreground&&androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState().value==androidx.lifecycle.Lifecycle.State.RESUMED
    val controlsReveal=remember(sessionToken,historyId){androidx.compose.animation.core.Animatable(if(cinemaMotion&&showing&&!mini).35f else 1f)}
    LaunchedEffect(showing,mini,cinemaMotion){
        if(!cinemaMotion)controlsReveal.snapTo(1f)
        else if(showing&&!mini){controlsReveal.snapTo(.35f);controlsReveal.animateTo(1f,androidx.compose.animation.core.tween(180))}else controlsReveal.snapTo(1f)
    }
    val density=androidx.compose.ui.platform.LocalDensity.current
    val imeVisible=WindowInsets.ime.getBottom(density)>0
    val typing=imeVisible&&!full
    val emerald=Color(0xFF103E32)
    val gold=Color(0xFFFFDB88)
    val shade=Color(0xF2041915)
    val pip=info.has("starts")&&!failed&&!ended&&ctx.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)
    fun inWindow(){
        ctx.startActivity(android.content.Intent(ctx,CinemaWindow::class.java).putExtra("starts",info.optDouble("starts")).putExtra("mute",mute))
    }
    fun sound(){mute=!mute;player?.volume=if(mute)0f else 1f}
    var crop by remember{mutableStateOf(false)}
    val header:@Composable ()->Unit={
        Column(Modifier.fillMaxWidth().background(if(full)Brush.verticalGradient(listOf(shade,Color.Transparent))
            else Brush.verticalGradient(listOf(shade,Color(0xFF081E19)))).padding(horizontal=4.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                IconButton(onClick={if(full)fullscreen(false) else exit()}){
                    Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_scm_back),if(full)"Назад" else "Выйти",tint=Color.White)
                }
                CinemaMark(Modifier.size(24.dp))
                Column(Modifier.weight(1f).padding(start=8.dp)){
                    Text(if(wide)"SCM PARTY   │   Кинотеатр" else "SCM PARTY",
                        style=MaterialTheme.typography.titleMedium,maxLines=1,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,color=if(full)Color.White else gold)
                    if(info.optString("title").isNotBlank())Text(info.optString("title"),color=Color.White,style=MaterialTheme.typography.labelLarge,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    if((full||!chatVisible)&&info.has("viewers"))CinemaViewerCount(info.optInt("viewers"))
                }
                if(pip)CinemaAction("В окно","pip"){inWindow()}
                Box{
                    CinemaAction("Меню кинозала","more"){menu=true}
                    DropdownMenu(expanded=menu,onDismissRequest={menu=false},containerColor=Color(0xFF0A261F)){
                        Text(info.optString("title"),Modifier.widthIn(max=260.dp).padding(horizontal=16.dp,vertical=10.dp),color=gold,maxLines=2)
                        HorizontalDivider(color=Color.White.copy(.16f))
                        if(settings!=null)DropdownMenuItem(text={Text("Настройки трансляции",color=Color.White)},onClick={menu=false;settings()})
                        if(host&&settings!=null&&info.optBoolean("can_replace"))DropdownMenuItem(text={Text("Сменить фильм",color=Color.White)},onClick={menu=false;settings()})
                        if(host&&settings!=null&&info.optBoolean("can_replace"))DropdownMenuItem(text={Text("Сезоны и серии · очередь",color=Color.White)},onClick={menu=false;episodesOpen=true})
                        if(pip)DropdownMenuItem(leadingIcon={CinemaGlyph("pip")},text={Text("Картинка в картинке",color=Color.White)},onClick={menu=false;inWindow()})
                        if(full&&!failed&&!ended)DropdownMenuItem(text={Text(if(crop)"Показать кадр целиком" else "Заполнить экран",color=Color.White)},onClick={menu=false;crop=!crop})
                        if(!failed&&!ended){
                            DropdownMenuItem(text={Text(if(mute)"Включить звук" else "Без звука",color=Color.White)},onClick={menu=false;sound()})
                            DropdownMenuItem(text={Text(if(full)"Свернуть" else "Развернуть",color=Color.White)},onClick={menu=false;fullscreen(!full)})
                        }
                        DropdownMenuItem(modifier=Modifier.testTag("cinema_menu_chat"),text={Text(if(if(full)mini else chatVisible)"Скрыть чат" else "Показать чат",color=Color.White)},onClick={
                            menu=false
                            if(full){if(mini)foldChat() else mini=true}
                            else{focus.clearFocus();keyboard?.hide();chatVisible=!chatVisible}
                        })
                        DropdownMenuItem(text={Text("Выйти из кинозала",color=Color.White)},onClick={menu=false;exit()})
                        if(host&&!failed&&!ended)DropdownMenuItem(enabled=!busy,
                            text={Text(if(paused)"Продолжить для всех" else "Пауза для всех",color=Color.White)},
                            onClick={menu=false;control(if(paused)"resume" else "pause",0)})
                        if(host)DropdownMenuItem(enabled=!busy,text={Text("Завершить сеанс для всех",color=Color(0xFFFFB8AB))},onClick={menu=false;end()})
                    }
                }
            }
            if(error.isNotBlank())Text(error,color=Color(0xFFFFB8AB))
        }
    }
    val chatToggle:@Composable ()->Unit={
        Row(Modifier.testTag("cinema_mini_open").background(Color(0xDC0A3D33),CircleShape)
            .clickable{mini=true}.semantics{contentDescription="Мини-чат"}.widthIn(min=48.dp,max=74.dp).padding(horizontal=10.dp).height(48.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center){
            CinemaGlyph("chat")
            if(unread>0){Spacer(Modifier.width(6.dp));Badge(containerColor=gold,contentColor=Color.Black){Text(unread.toString())}}
        }
    }
    val actions:@Composable ()->Unit={
        Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent,shade))).padding(horizontal=10.dp),
            verticalAlignment=Alignment.CenterVertically){
            Text(cinemaClock(scrub?.toInt()?:seconds),color=Color.White,fontSize=11.sp,maxLines=1)
            Box(Modifier.weight(1f).padding(horizontal=8.dp)){
                if(duration>0)CinemaSeek(duration,scrub?:seconds.toFloat(),host&&!busy,{scrub=it},{commit->
                    if(commit)scrub?.let{control("seek",it.toInt())}
                    scrub=null
                })
            }
            if(duration>0&&(!full||wide))Text(cinemaClock(duration),color=Color.White,fontSize=11.sp,maxLines=1)
            CinemaAction(if(mute)"Включить звук" else "Без звука",if(mute)"muted" else "volume"){sound()}
            CinemaAction(if(full)"Свернуть" else "Развернуть",if(full)"shrink" else "expand"){fullscreen(!full)}

        }
    }
    LaunchedEffect(failed,ended){if(failed||ended)fullscreen(false)}
    Row(Modifier.fillMaxSize().background(Color(0xFF061C17)).then(if(full)Modifier else Modifier.safeDrawingPadding())){
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()){
        val shortHeight=maxHeight<355.dp
        val typingChatHeight=minOf(120.dp,(maxHeight*0.40f).coerceAtLeast(64.dp),maxHeight)
        val messageHeight=minOf(156.dp,(maxHeight-150.dp).coerceAtLeast(64.dp))
        val movieHeight=minOf(maxWidth*9f/16f,(maxHeight-(if(typing&&shortHeight)88.dp else 186.dp)).coerceAtLeast(48.dp))
        Column(Modifier.fillMaxSize()){
            if(!full&&!typing)header()
            Box(Modifier.fillMaxWidth().then(when{
                full||split->Modifier.weight(1f)
                failed||ended->Modifier.height(messageHeight)
                chatVisible&&typing->Modifier.weight(1f)
                chatVisible->Modifier.height(movieHeight)
                else->Modifier.weight(1f)
            }).background(Color.Black)){
                AndroidView(factory={(android.view.LayoutInflater.from(it).inflate(R.layout.scm_cinema_player,null) as PlayerView).apply{useController=false;keepScreenOn=true}},update={it.player=player
                    it.resizeMode=if(full&&wide&&crop)androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM else androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                },modifier=Modifier.fillMaxSize().testTag(if(firstFrame)"cinema_frame" else "cinema_loading"))
                Box(Modifier.matchParentSize().clickable{if(mini)foldChat() else controls=!controls})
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
                if(!mini&&showing&&!typing&&!failed&&!ended){
                    if(full)Box(Modifier.align(Alignment.TopCenter).graphicsLayer{alpha=if(cinemaMotion)controlsReveal.value else 1f}.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Top))){header()}
                    if(host)Row(Modifier.align(Alignment.Center).graphicsLayer{alpha=controlsReveal.value},horizontalArrangement=Arrangement.spacedBy(14.dp),verticalAlignment=Alignment.CenterVertically){
                        CinemaTransport("Назад на 30 секунд","back",!busy){control("seek",(seconds-30).coerceAtLeast(0))}
                        CinemaTransport(if(paused)"Продолжить" else "Пауза",if(paused)"play" else "pause",!busy){control(if(paused)"resume" else "pause",0)}
                        CinemaTransport("Вперёд на 30 секунд","forward",!busy){control("seek",(seconds+30).coerceAtMost(if(duration>0)duration else Int.MAX_VALUE))}
                    }
                    Box(Modifier.align(Alignment.BottomCenter).graphicsLayer{alpha=controlsReveal.value}.then(if(full)Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal+WindowInsetsSides.Bottom))else Modifier)){actions()}
                }
                if(full&&!failed&&!ended){
                    if(!mini){
                        Box(Modifier.align(Alignment.BottomEnd).safeDrawingPadding().padding(end=12.dp,bottom=72.dp)){chatToggle()}
                    }else if(mini){
                        BoxWithConstraints(Modifier.matchParentSize().safeDrawingPadding().imePadding().padding(8.dp)){
                            val panelHeight=if(wide)minOf(maxHeight, (maxHeight*.82f).coerceAtLeast(160.dp)) else minOf(maxHeight,290.dp)
                            Surface(Modifier.align(Alignment.BottomEnd).width(if(wide)minOf(maxWidth,(maxWidth*.34f).coerceIn(260.dp,380.dp)) else maxWidth).height(panelHeight).testTag("cinema_mini_panel"),
                                shape=androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                                color=MaterialTheme.colorScheme.surface,contentColor=MaterialTheme.colorScheme.onSurface,border=BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant)){
                                Box{
                                    CinemaChat(info,draft,edit,post,busy,Modifier.fillMaxSize(),{foldChat()},panelHeight<180.dp||imeVisible,error)
                                }
                            }
                        }
                    }
                }
            }
            if(host&&(failed||ended))TextButton(enabled=!busy,onClick=end){Text("Завершить",color=gold)}
            if(!full&&!wide){
                if(!chatVisible)TextButton(onClick={chatVisible=true}){Text(if(unread==0)"Показать чат" else "Показать чат · $unread",color=gold)}
                if(chatVisible)CinemaChat(info,draft,edit,post,busy,if(typing)Modifier.height(typingChatHeight) else Modifier.weight(1f),{focus.clearFocus();keyboard?.hide();chatVisible=false},shortHeight||typing,inline=true)
            }
        }
        }
        if(split)CinemaChat(info,draft,edit,post,busy,Modifier.fillMaxWidth(.4f).fillMaxHeight(),collapse={focus.clearFocus();keyboard?.hide();chatVisible=false},compact=typing,inline=true)
    }
}

@Composable internal fun CinemaChat(info:JSONObject,draft:String,edit:(String)->Unit,post:()->Unit,busy:Boolean,modifier:Modifier,collapse:(()->Unit)?=null,compact:Boolean=false,error:String="",inline:Boolean=false){
    val palette=MaterialTheme.colorScheme
    val messages=info.optJSONArray("chat")
    Column(modifier.then(if(inline)Modifier.background(palette.surface) else Modifier).padding(horizontal=10.dp,vertical=8.dp)){
        if(!compact)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text("Чат кинозала",style=MaterialTheme.typography.titleMedium,color=palette.onSurface,maxLines=1)
                if(info.has("viewers"))Text(viewerLabel(info.optInt("viewers")),color=palette.onSurfaceVariant,style=MaterialTheme.typography.labelMedium)
            }
            if(collapse!=null)TextButton(onClick=collapse,modifier=Modifier.semantics{contentDescription=if(inline)"Скрыть чат" else "Свернуть чат"}){Text("Скрыть")}
        }
        if(error.isNotBlank())Text(error,color=palette.error,maxLines=1)
        val scroll=androidx.compose.foundation.lazy.rememberLazyListState()
        LaunchedEffect(messages?.optJSONObject(0)?.optLong("id")){
            if(scroll.firstVisibleItemIndex<=1)scroll.scrollToItem(0)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=scroll,reverseLayout=true){
            if(messages==null||messages.length()==0)item{
                Text("Напишите первое сообщение",Modifier.padding(vertical=12.dp),color=palette.onSurfaceVariant)
            }
            items(messages?.length()?:0,key={messages!!.getJSONObject(it).getLong("id")}){i->
                val m=messages!!.getJSONObject(i)
                val author=if(m.optBoolean("mine"))"Вы" else m.optString("name").ifBlank{"Участник"}
                Row(Modifier.fillMaxWidth().padding(vertical=5.dp),horizontalArrangement=Arrangement.spacedBy(9.dp)){
                    Box(Modifier.size(32.dp).background(listOf(Color(0xFF436976),Color(0xFF316955),Color(0xFF775B4B),Color(0xFF475783))[author.hashCode() and 3],CircleShape),contentAlignment=Alignment.Center){
                        Text(author.take(1).uppercase(),color=Color.White)
                    }
                    Column(Modifier.weight(1f)){
                        StudioName(m.optJSONObject("mark")){Text(author,color=palette.primary,style=MaterialTheme.typography.labelMedium)}
                        Text(m.optString("body"),color=palette.onSurface,modifier=Modifier.padding(top=3.dp).background(palette.surfaceVariant,androidx.compose.foundation.shape.RoundedCornerShape(13.dp)).padding(horizontal=10.dp,vertical=6.dp))
                    }
                }
            }
        }
        Row(verticalAlignment=Alignment.CenterVertically){
            androidx.compose.foundation.text.BasicTextField(draft,edit,
                // Keep the focus rectangle as tall as the adjacent 48 dp send action.
                Modifier.weight(1f).testTag("cinema_input").background(palette.surfaceVariant,CircleShape).heightIn(min=48.dp).padding(horizontal=14.dp,vertical=10.dp),
                textStyle=MaterialTheme.typography.bodyLarge.copy(color=palette.onSurface),cursorBrush=androidx.compose.ui.graphics.SolidColor(palette.primary),
                maxLines=if(compact)1 else 2,decorationBox={field->Box(contentAlignment=Alignment.CenterStart){
                    if(draft.isBlank())Text("Сообщение",color=palette.onSurfaceVariant,maxLines=1)
                    field()
                }})
            if(compact&&collapse!=null)TextButton(onClick=collapse,modifier=Modifier.semantics{contentDescription=if(inline)"Скрыть чат" else "Свернуть чат"}){Text("Скрыть")}
            Spacer(Modifier.width(6.dp))
            FilledIconButton(enabled=!busy&&draft.isNotBlank(),onClick=post,
                colors=IconButtonDefaults.filledIconButtonColors(containerColor=palette.primary,disabledContainerColor=palette.surfaceVariant,disabledContentColor=palette.onSurfaceVariant),
                modifier=Modifier.semantics{contentDescription="Отправить"}){
                Canvas(Modifier.size(21.dp)){
                    val u=size.width/24f
                    drawPath(androidx.compose.ui.graphics.Path().apply{moveTo(1*u,2*u);lineTo(23*u,12*u);lineTo(u,22*u);lineTo(4*u,13*u);lineTo(15*u,12*u);lineTo(4*u,11*u);close()},palette.onPrimary)
                }
            }
        }
    }
}

@Composable private fun CinemaViewerCount(count:Int){
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
        Box(Modifier.size(7.dp).background(Color(0xFF85ECC5),CircleShape).clearAndSetSemantics{})
        Text(viewerLabel(count),color=Color(0xFF85ECC5),style=MaterialTheme.typography.labelMedium,maxLines=1,
            overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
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

@Composable private fun CinemaGlyph(kind:String){
    Canvas(Modifier.size(24.dp)){
        val u=size.width/24f
        val ink=Color.White
        fun p(x:Int,y:Int)=Offset(x*u,y*u)
        fun line(x:Int,y:Int,a:Int,b:Int)=drawLine(ink,p(x,y),p(a,b),1.85f*u,androidx.compose.ui.graphics.StrokeCap.Round)
        fun rect(x:Int,y:Int,w:Int,h:Int,r:Int)=drawRoundRect(ink,p(x,y),androidx.compose.ui.geometry.Size(w*u,h*u),androidx.compose.ui.geometry.CornerRadius(r*u),androidx.compose.ui.graphics.drawscope.Stroke(1.7f*u))
        when(kind){
            "close"->{line(5,5,19,19);line(5,19,19,5)}
            "down"->{line(5,9,12,16);line(19,9,12,16)}
            "more"->for(y in listOf(5,12,19))drawCircle(ink,1.8f*u,p(12,y))
            "pip"->{line(7,18,2,18);line(2,18,2,4);line(2,4,21,4);line(21,4,21,7);rect(10,10,12,10,1)}
            "chat"->{rect(2,3,20,15,4);line(7,18,7,22);line(7,22,12,18);for(x in listOf(7,12,17))drawCircle(ink,u,p(x,11))}
            "expand","shrink"->for(x in listOf(-1,1))for(y in listOf(-1,1)){
                val d=if(kind=="expand")9 else 4
                line(12+x*d,12+y*4,12+x*d,12+y*9)
                line(12+x*4,12+y*d,12+x*9,12+y*d)
            }
            else->{
                line(2,9,2,15);line(2,9,6,9);line(2,15,6,15);line(6,9,11,4);line(6,15,11,20);line(11,4,11,20)
                if(kind=="muted"){line(16,9,22,15);line(16,15,22,9)}
                else for(r in listOf(6,10))drawArc(ink,-46f,92f,false,p(11-r,12-r),androidx.compose.ui.geometry.Size(2*r*u,2*r*u),style=androidx.compose.ui.graphics.drawscope.Stroke(1.8f*u))
            }
        }
    }
}

@Composable private fun CinemaAction(label:String,kind:String,click:()->Unit){
    IconButton(onClick=click,modifier=Modifier.semantics{contentDescription=label}){CinemaGlyph(kind)}
}

@Composable private fun CinemaTransport(label:String,kind:String,enabled:Boolean,click:()->Unit){
    val side=kind=="back"||kind=="forward"
    val gold=Color(0xFFFFDF90)
    Box(Modifier.size(if(side)52.dp else 62.dp).background(
        Brush.verticalGradient(if(side)listOf(Color(0x77081B19),Color(0xBC041310)) else listOf(Color(0xD4C79B4D),Color(0xC6523816))),CircleShape)
        .border(1.dp,if(side)Color.White.copy(.46f) else gold,CircleShape)
        .clickable(enabled=enabled,role=Role.Button,onClick=click).semantics{contentDescription=label},contentAlignment=Alignment.Center){
        Canvas(Modifier.size(if(side)36.dp else 28.dp)){
            val u=size.width/32f
            if(side){
                val back=kind=="back"
                drawArc(Color.White,if(back)-96f else -84f,if(back)-305f else 305f,false,
                    Offset(3*u,4*u),androidx.compose.ui.geometry.Size(26*u,26*u),style=androidx.compose.ui.graphics.drawscope.Stroke(1.8f*u))
                val x=16
                val dx=if(back)4 else -4
                for(y in listOf(0,8))drawLine(Color.White,Offset(x*u,4*u),Offset((x+dx)*u,y*u),1.8f*u)
            }else if(kind=="play")drawPath(androidx.compose.ui.graphics.Path().apply{moveTo(8*u,3*u);lineTo(28*u,16*u);lineTo(8*u,29*u);close()},Color.White)
            else for(x in listOf(10,22))drawLine(Color.White,Offset(x*u,6*u),Offset(x*u,26*u),6*u,androidx.compose.ui.graphics.StrokeCap.Round)
        }
        if(side)Text("30",color=Color.White,fontSize=12.sp,lineHeight=14.sp,modifier=Modifier.padding(top=4.dp))
    }
}
