package com.scm.party

import android.net.Uri
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject


internal fun cinemaSource(url:String):Uri{
    val uri=Uri.parse(url)
    if(uri.host=="drive.google.com"){
        val file=Regex("/file/d/([A-Za-z0-9_-]+)").find(uri.path.orEmpty())?.groupValues?.get(1)?:uri.getQueryParameter("id")
        if(file!=null)return Uri.parse("https://drive.google.com/uc?export=download").buildUpon()
            .appendQueryParameter("id",file).apply{
                uri.getQueryParameter("resourcekey")?.let{appendQueryParameter("resourcekey",it)}
            }.build()
    }
    return uri
}

internal fun validMovie(url:String):Boolean{
    val u=url.toHttpUrlOrNull()?:return false
    return url.length<=2048&&url.startsWith("https://")&&u.port==443&&u.username.isEmpty()&&u.password.isEmpty()&&
        u.fragment==null&&u.queryParameterNames.none{it.lowercase() in setOf("access_token","token","signature","x-goog-signature","x-amz-signature","auth","key","session","jwt","sig","auth_token","api_key","policy","key-pair-id","hdnea","hdnts","sessionid")}
}

private val movieHttp by lazy{OkHttpClient.Builder().followSslRedirects(false).build()}

private suspend fun playable(url:String)=withContext(Dispatchers.IO){
    val source=cinemaSource(url).toString()
    val request=Request.Builder().url(source).header("Range","bytes=0-2047").build()
    movieHttp.newCall(request).execute().use{response->
        val mime=response.header("Content-Type").orEmpty().lowercase()
        val bytes=response.peekBody(2048).bytes()
        val header=String(bytes,Charsets.ISO_8859_1)
        response.isSuccessful&&bytes.isNotEmpty()&&!mime.contains("html")&&
            (mime.startsWith("video/")||header.startsWith("#EXTM3U")||header.contains("<MPD")||
                header.startsWith("ftyp",4)||header.startsWith("\u001aE\u00df\u00a3"))
    }
}

private data class CinemaEpisode(val season:Int,val episode:Int,val title:String,val url:String)

@Composable internal fun CinemaSources(busy:Boolean,replacing:Boolean=false,canStart:Boolean=true,schedule:(JSONObject)->Unit){
    val queueContext=LocalContext.current
    val queueToken=goldVault(queueContext.applicationContext).read()
    val queueAccount=remember(queueToken){queueToken?.let{value->java.security.MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).joinToString(""){byte->"%02x".format(byte.toInt() and 255)}}}
    val queuePrefs=remember(queueAccount){queueContext.getSharedPreferences("scm_cinema_episode_queue_"+(queueAccount?:"signed_out"),android.content.Context.MODE_PRIVATE)}
    var queue by remember(queuePrefs){mutableStateOf(runCatching{
        val rows=org.json.JSONArray(queuePrefs.getString("episodes","[]")?:"[]")
        (0 until minOf(rows.length(),100)).mapNotNull{i->
            val row=rows.optJSONObject(i)?:return@mapNotNull null
            val link=row.optString("url")
            val s=row.optInt("season");val e=row.optInt("episode")
            if(s>0&&e>0&&validMovie(link))CinemaEpisode(s,e,row.optString("title").take(80),link) else null
        }.distinctBy{it.season to it.episode}
    }.getOrDefault(emptyList()))}
    fun saveQueue(items:List<CinemaEpisode>){
        queue=items
        val rows=org.json.JSONArray()
        items.forEach{entry->rows.put(JSONObject().put("season",entry.season).put("episode",entry.episode).put("title",entry.title).put("url",entry.url))}
        if(queueAccount!=null)queuePrefs.edit().putString("episodes",rows.toString()).apply()
    }
    var mode by remember{mutableStateOf("")}
    var title by remember{mutableStateOf("")}
    var url by remember{mutableStateOf("")}
    var minutes by remember{mutableStateOf("0")}
    var checking by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    val scope=rememberCoroutineScope()
    val enabled=!checking&&!busy
    Text(if(replacing&&canStart)"Сменить фильм" else "Источник видео",style=MaterialTheme.typography.titleMedium)
    if(mode.isBlank()){
        listOf("Google Диск" to "Подключить аккаунт и выбрать видео","Браузер" to "Найти фильм на сайте","Ссылка" to "Вставить прямую ссылку или ссылку Диска").forEach{(item,hint)->
            OutlinedCard(onClick={mode=item;error=""},enabled=enabled,modifier=Modifier.fillMaxWidth()){
                Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                    Column(Modifier.weight(1f)){
                        Text(item,style=MaterialTheme.typography.titleMedium,color=MaterialTheme.colorScheme.primary)
                        Text(hint,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text("›",style=MaterialTheme.typography.headlineMedium)
                }
            }
        }
    }else if(mode!="Браузер")Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
        Text(mode,Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
        TextButton(enabled=enabled,onClick={mode="";error=""}){Text("Другой источник")}
    }
    fun select(link:String,name:String){
        url=link
        title=name.take(120)
        mode="Ссылка"
        error=""
    }
    if(mode=="Браузер")MovieBrowser({mode=""},::select,canStart&&enabled,replacing){movie->
        mode=""
        schedule(movie)
    }
    if(mode=="Google Диск")DriveMovies(::select)
    if(mode=="Ссылка"){
        var serial by remember{mutableStateOf(false)}
        var season by remember{mutableStateOf("1")}
        var episode by remember{mutableStateOf("1")}
        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
            Checkbox(checked=serial,onCheckedChange={serial=it},enabled=enabled)
            Text("Серия сериала")
        }
        if(serial)Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            OutlinedTextField(season,{season=it.filter{c->c.isDigit()}.take(3)},Modifier.weight(1f),enabled=enabled,label={Text("Сезон")},singleLine=true)
            OutlinedTextField(episode,{episode=it.filter{c->c.isDigit()}.take(4)},Modifier.weight(1f),enabled=enabled,label={Text("Серия")},singleLine=true)
        }
        if(serial){
            Text("Очередь серий на этом устройстве",style=MaterialTheme.typography.titleSmall)
            TextButton(enabled=enabled&&validMovie(url)&&(season.toIntOrNull()?:0)>0&&(episode.toIntOrNull()?:0)>0&&queue.size<100,onClick={
                val entry=CinemaEpisode(season.toInt(),episode.toInt(),title.trim().take(80),url)
                saveQueue((queue.filterNot{it.season==entry.season&&it.episode==entry.episode}+entry).sortedWith(compareBy<CinemaEpisode>{it.season}.thenBy{it.episode}))
            }){Text("Добавить серию в очередь")}
            val ordered=queue.sortedWith(compareBy<CinemaEpisode>{it.season}.thenBy{it.episode})
            val current=ordered.indexOfFirst{it.season==season.toIntOrNull()&&it.episode==episode.toIntOrNull()}
            fun pick(entry:CinemaEpisode){season=entry.season.toString();episode=entry.episode.toString();title=entry.title;url=entry.url;error=""}
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                TextButton(enabled=enabled&&current>0,onClick={ordered.getOrNull(current-1)?.let{pick(it)}}){Text("Предыдущая")}
                TextButton(enabled=enabled&&current>=0&&current<ordered.lastIndex,onClick={ordered.getOrNull(current+1)?.let{pick(it)}}){Text("Следующая")}
            }
            ordered.forEach{entry->
                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                    TextButton(modifier=Modifier.weight(1f),enabled=enabled,onClick={pick(entry)}){Text("Сезон ${entry.season} · Серия ${entry.episode}")}
                    TextButton(enabled=enabled,onClick={saveQueue(queue.filterNot{it==entry})}){Text("Убрать")}
                }
            }
        }
        val episodeValid=!serial||((season.toIntOrNull()?:0)>0&&(episode.toIntOrNull()?:0)>0)
        val displayTitle=title.trim().ifBlank{"Кинотеатр SCM"}+(if(serial&&episodeValid)" · Сезон ${season.toInt()}, серия ${episode.toInt()}" else "")
        OutlinedTextField(url,{url=it.trim().take(2048);error=""},Modifier.fillMaxWidth(),enabled=enabled,label={Text("Ссылка на видео или Google Диск")},maxLines=3)
        OutlinedTextField(title,{title=it.take(120)},Modifier.fillMaxWidth(),enabled=enabled,label={Text("Название фильма")},singleLine=true)
        Text("Все зрители увидят ссылку. Выберите общедоступное видео без пароля и личных ключей.")
        OutlinedTextField(minutes,{minutes=it.filter{c->c.isDigit()}.take(5)},enabled=enabled,label={Text("Через сколько минут начать")},singleLine=true)
        if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
        if(!canStart)Text("Показ уже идёт. Выбор доступен для предварительной настройки.")
        if(url.isNotBlank()&&!validMovie(url))Text("Нужна открытая HTTPS-ссылка без пароля и токенов.",color=MaterialTheme.colorScheme.error)
        Button(modifier=Modifier.fillMaxWidth(),enabled=canStart&&enabled&&episodeValid&&validMovie(url)&&(minutes.toIntOrNull()?:-1) in 0..10080,onClick={
            checking=true
            scope.launch{
                try{
                    if(playable(url)){
                        if(serial){
                            val entry=CinemaEpisode(season.toInt(),episode.toInt(),title.trim().take(80),url)
                            val others=queue.filterNot{it.url==url||(it.season==entry.season&&it.episode==entry.episode)}
                            if(others.size>=100){
                                error="В очереди уже 100 серий. Удалите одну перед запуском."
                                return@launch
                            }
                            saveQueue((others+entry).sortedWith(compareBy<CinemaEpisode>{it.season}.thenBy{it.episode}))
                        }
                        schedule(JSONObject().put("title",displayTitle.take(120)).put("url",url).put("delay",minutes.toInt()*60))
                    }
                    else error="Нет открытого видеопотока. Проверьте доступ по ссылке или выберите другое видео."
                }catch(e:CancellationException){throw e}
                catch(_:Exception){error="Не удалось открыть ссылку. Проверьте адрес и интернет."}
                finally{checking=false}
            }
        }){Text(if(checking)"Проверяем видео…" else if(replacing)"Сменить фильм" else if(minutes.toIntOrNull()==0)"Начать показ" else "Запланировать")}
    }
}

// Read only the active page's public player sources. Do not copy headers,
// cookies, signed URLs, media fragments or resources from inaccessible frames.
internal val cinemaPageSources="""
(function(){
  const result={links:[],player:false,local:false,protectedMedia:false,frame:false,frames:[]};
  const videos=[];
  function collect(root,depth){
    if(depth>3)return;
    for(const video of root.querySelectorAll('video')) videos.push(video);
    for(const frame of root.querySelectorAll('iframe')){
      result.frame=true;
      if(frame.clientWidth>=200&&frame.clientHeight>=100&&result.frames.length<4){
        try{
          const u=new URL(frame.src,frame.baseURI);
          if(frame.src&&u.protocol==='https:'&&!u.username&&!u.password&&!u.search&&!u.hash&&u.href.length<=2048)
            result.frames.push(u.href);
        }catch(e){}
      }
      try{if(frame.contentDocument)collect(frame.contentDocument,depth+1);}catch(e){}
    }
  }
  collect(document,0);
  const score=v=>(v.paused?0:1e9)+(v.currentTime>0?1e8:0)+v.clientWidth*v.clientHeight;
  videos.sort((a,b)=>score(b)-score(a));
  const v=videos[0];
  if(!v)return result;
  result.player=true;
  if(v.mediaKeys){result.protectedMedia=true;return result;}
  const add=src=>{
    if(!src||result.links.length>=12)return;
    if(src.length>2048)return;
    try{
      const u=new URL(src,v.baseURI);
      if(u.protocol==='https:' && !u.username && !u.password && (!u.search||!result.local) && !u.hash &&
          u.href.length<=2048 && !result.links.includes(u.href))result.links.push(u.href);
    }catch(e){}
  };
  const src=v.currentSrc||v.src||'';
  result.local=src.startsWith('blob:')||!!v.srcObject;
  if(src&&!result.local)add(src);
  if(!result.local && result.links.length)return result;
  for(const s of v.querySelectorAll('source[src]'))add(s.src);
  if(result.local||!src){
    const w=v.ownerDocument.defaultView;
    const entries=w.performance.getEntriesByType('resource').filter(e=>
      /[.](m3u8|mpd)$/i.test(e.name)&&e.startTime>=w.performance.now()-180000);
    for(const e of entries.slice(-32).reverse())add(e.name);
  }
  return result;
})()
""".trimIndent()

internal fun cinemaPageLinks(result:JSONObject):List<String>{
    if(result.optBoolean("protectedMedia"))return emptyList()
    val links=result.optJSONArray("links")?:return emptyList()
    return (0 until minOf(links.length(),12)).map{links.optString(it)}
        .filter{validMovie(it)&&(!result.optBoolean("local")||it.toHttpUrlOrNull()?.query==null)}
        .distinct().sortedBy{link->
            when{
                link.endsWith("master.m3u8",true)->0
                link.endsWith(".m3u8",true)->1
                else->2
            }
        }
}

internal fun readCinemaPage(view:WebView,done:(JSONObject)->Unit){
    view.evaluateJavascript(cinemaPageSources){raw->
        done(runCatching{JSONObject(raw)}.getOrElse{JSONObject()})
    }
}

@Suppress("SetJavaScriptEnabled")
@Composable private fun MovieBrowser(close:()->Unit,select:(String,String)->Unit,canStart:Boolean,replacing:Boolean,start:(JSONObject)->Unit){
    var address by remember{mutableStateOf("")}
    var browser by remember{mutableStateOf<WebView?>(null)}
    var canForward by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")}
    var progress by remember{mutableIntStateOf(0)}
    var candidate by remember{mutableStateOf("")}
    var choices by remember{mutableStateOf<List<String>>(emptyList())}
    var frames by remember{mutableStateOf<List<String>>(emptyList())}
    var inspecting by remember{mutableStateOf(false)}
    var navigation by remember{mutableIntStateOf(0)}
    var name by remember{mutableStateOf("")}
    var checking by remember{mutableStateOf(false)}
    var problem by remember{mutableStateOf("")}
    val scope=rememberCoroutineScope()
    val keyboard=androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val bookmarks=LocalContext.current.getSharedPreferences("scm_cinema_sites",android.content.Context.MODE_PRIVATE)
    var sites by remember{mutableStateOf(bookmarks.getStringSet("sites",setOf("https://zona.mobi/")).orEmpty().toSet())}
    var menu by remember{mutableStateOf(false)}
    val allowed by rememberUpdatedState(canStart to replacing)
    val latestStart by rememberUpdatedState(start)
    fun choose(link:String){
        keyboard?.hide()
        if(!validMovie(link)){
            error=if(link.isBlank())"Откройте фильм и нажмите ▶ на сайте. Если поток закрытый, показать его в зале нельзя."
                else "Нужна открытая HTTPS-ссылка на видео без пароля и токенов."
            return
        }
        error=""
        problem=""
        name=browser?.title.orEmpty().trim().take(120).ifBlank{"Кинотеатр SCM"}
        candidate=link
    }
    fun findVideo(){
        val view=browser?:return
        val current=view.url.orEmpty()
        if(current.startsWith("https://drive.google.com/file/d/")||
            Regex("[.](mp4|webm|m3u8|mpd)([?]|$)",RegexOption.IGNORE_CASE).containsMatchIn(current)){
            choose(current)
            return
        }
        if(inspecting)return
        frames=emptyList()
        inspecting=true
        error=""
        val generation=navigation
        scope.launch{
            var result=JSONObject()
            try{
                for(attempt in 0..4){
                    if(browser!==view||view.url.orEmpty()!=current||generation!=navigation)return@launch
                    result=withTimeoutOrNull(1200L){
                        suspendCancellableCoroutine<JSONObject>{continuation->
                            readCinemaPage(view){value->
                                if(continuation.isActive)continuation.resumeWith(Result.success(value))
                            }
                        }
                    }?:JSONObject()
                    if(browser!==view||view.url.orEmpty()!=current||generation!=navigation)return@launch
                    val links=cinemaPageLinks(result)
                    if(result.optBoolean("protectedMedia")){
                        error="Защищённое видео можно смотреть только на сайте."
                        return@launch
                    }
                    if(links.size==1 && (!result.optBoolean("local")||attempt>=2)){choose(links.single());return@launch}
                    if(links.size>1){choices=links;return@launch}
                    if(attempt<4)delay(550)
                }
                if(!result.optBoolean("player")){
                    val pages=result.optJSONArray("frames")
                    frames=(0 until (pages?.length()?:0)).mapNotNull{pages?.optString(it)}
                        .filter{validMovie(it)&&it!=current&&it.toHttpUrlOrNull()?.query==null}.distinct()
                }
                error=when{
                    result.optBoolean("local")->"Плеер найден. Нет открытой ссылки на поток. Попробуйте выбрать HLS в настройках видео и повторите."
                    result.optBoolean("player")->"Плеер найден, но нет открытой ссылки для зрителей. Возобновите просмотр или выберите другой источник."
                    result.optBoolean("frame")->"Сайт показывает видео в отдельном окне. Откройте плеер, запустите видео и повторите. Если ссылки нет, смените источник."
                    else->"Не вижу плеер. Запустите видео на сайте и нажмите «В кинозал» ещё раз."
                }
            }finally{inspecting=false}
        }
    }
    fun navigate(){
        keyboard?.hide()
        val q=address.trim()
        val link=when{
            q.startsWith("https://")->q
            q.contains('.')&&!q.contains(' ')->"https://"+q
            else->"https://www.google.com/search?q="+Uri.encode(q)
        }
        if(link.toHttpUrlOrNull()?.isHttps==true)browser?.loadUrl(link)
        else error="Проверьте адрес сайта"
    }
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false,decorFitsSystemWindows=false)){
        Surface(Modifier.fillMaxSize()){
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()){
                Row(Modifier.fillMaxWidth().padding(horizontal=6.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                    TextButton(onClick=close){Text("Закрыть")}
                    OutlinedTextField(address,{address=it},Modifier.weight(1f),placeholder={Text("Поиск или адрес")},singleLine=true,
                        keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(imeAction=androidx.compose.ui.text.input.ImeAction.Search),
                        keyboardActions=androidx.compose.foundation.text.KeyboardActions(onSearch={navigate()}))
                    IconButton(onClick={navigate()},modifier=Modifier.semantics{contentDescription="Найти"}){
                        Text("Найти",style=MaterialTheme.typography.labelMedium)
                    }
                    Box{
                        IconButton(onClick={menu=true},modifier=Modifier.semantics{contentDescription="Закладки"}){Text("★",style=MaterialTheme.typography.titleLarge)}
                        DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                            val site=browser?.url?.toHttpUrlOrNull()?.takeIf{it.isHttps&&it.port==443&&it.username.isEmpty()&&it.password.isEmpty()}?.resolve("/")?.toString()
                            if(site!=null)DropdownMenuItem(text={Text(if(site in sites)"Убрать сайт из закладок" else "Добавить сайт")},onClick={
                                sites=if(site in sites)sites-site else (sites+site).toList().takeLast(20).toSet()
                                bookmarks.edit().putStringSet("sites",sites).apply()
                                menu=false
                            })
                            sites.sorted().forEach{url->
                                DropdownMenuItem(text={Text(url.toHttpUrlOrNull()?.host.orEmpty())},onClick={menu=false;browser?.loadUrl(url)})
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=4.dp),
                    horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                    IconButton(onClick={if(browser?.canGoBack()==true)browser?.goBack() else close()},modifier=Modifier.semantics{contentDescription="Назад"}){Text("←",style=MaterialTheme.typography.titleLarge)}
                    IconButton(enabled=canForward,onClick={browser?.goForward()},modifier=Modifier.semantics{contentDescription="Вперёд"}){Text("→",style=MaterialTheme.typography.titleLarge)}
                    IconButton(enabled=browser!=null,onClick={browser?.reload()},modifier=Modifier.semantics{contentDescription="Обновить"}){Text("↻",style=MaterialTheme.typography.titleLarge)}
                    Button(enabled=!inspecting,onClick={findVideo()},modifier=Modifier.weight(1f).heightIn(min=48.dp),
                        contentPadding=PaddingValues(horizontal=8.dp,vertical=6.dp)){
                        Text(if(inspecting)"Ищем видео…" else if(canStart)"▶ В кинозал" else "Выбрать видео")
                    }
                }
                if(error.isNotBlank())Text(error,Modifier.padding(horizontal=14.dp,vertical=4.dp),style=MaterialTheme.typography.bodySmall)
                if(frames.isNotEmpty())Row(Modifier.fillMaxWidth()){
                    frames.take(2).forEach{url->
                        TextButton(onClick={frames=emptyList();browser?.loadUrl(url)},modifier=Modifier.weight(1f)){
                            Text("Открыть плеер · "+url.toHttpUrlOrNull()?.host,maxLines=2)
                        }
                    }
                }
                if(progress<100)LinearProgressIndicator(progress={progress/100f},modifier=Modifier.fillMaxWidth())
                AndroidView(modifier=Modifier.weight(1f).fillMaxWidth(),factory={ctx->
                    WebView(ctx).apply{
                        browser=this
                        // Public video players need JS. No native bridge, local files or third-party cookies.
                        settings.allowFileAccess=false
                        settings.allowContentAccess=false
                        settings.mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.javaScriptEnabled=true
                        settings.useWideViewPort=true
                        settings.loadWithOverviewMode=true
                        settings.domStorageEnabled=true
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this,false)
                        webChromeClient=object:WebChromeClient(){
                            override fun onProgressChanged(view:WebView,value:Int){progress=value}
                        }
                        webViewClient=object:WebViewClient(){
                            override fun onPageStarted(view:WebView,url:String,icon:android.graphics.Bitmap?){
                                frames=emptyList()
                                navigation++
                                choices=emptyList()
                                error=""
                                progress=0
                                address=url
                            }
                            override fun onReceivedError(view:WebView,request:WebResourceRequest,failure:WebResourceError){
                                if(request.isForMainFrame)error="Не удалось загрузить страницу. Проверьте адрес и нажмите «Найти»."
                            }
                            override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest):Boolean{
                                if(request.url.scheme!="https")return true
                                if(request.isForMainFrame&&Regex("[.](mp4|webm|m3u8|mpd)$",RegexOption.IGNORE_CASE).containsMatchIn(request.url.path.orEmpty())){
                                    choose(request.url.toString())
                                    return true
                                }
                                return false
                            }
                            override fun doUpdateVisitedHistory(view:WebView,url:String,isReload:Boolean){canForward=view.canGoForward();
                                address=url
                                frames=emptyList()
                                navigation++
                                error=""
                                choices=emptyList()
                            }
                            override fun onPageFinished(view:WebView,url:String){progress=100;canForward=view.canGoForward()}
                            override fun onReceivedHttpError(view:WebView,request:WebResourceRequest,response:WebResourceResponse){
                                if(request.isForMainFrame && response.statusCode>=400)error="Сайт вернул HTTP ${response.statusCode}. Проверьте адрес или выберите другой источник."
                            }
                        }
                        setOnLongClickListener{
                            val hit=hitTestResult
                            if(hit.type==WebView.HitTestResult.SRC_ANCHOR_TYPE){choose(hit.extra.orEmpty());true}else false
                        }
                        loadUrl("https://www.google.com/")
                    }
                })
            }
        }
        if(choices.isNotEmpty()){
            AlertDialog(onDismissRequest={choices=emptyList()},title={Text("Выберите видеопоток")},
                text={Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())){
                    choices.forEach{link->
                        val kind=when{
                            link.endsWith(".mpd",true)->"DASH"
                            link.endsWith(".m3u8",true)->"HLS"
                            else->"Видео"
                        }
                        TextButton(onClick={choices=emptyList();choose(link)},modifier=Modifier.fillMaxWidth()){
                            Text("$kind · "+link.removePrefix("https://"),maxLines=3,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                }},confirmButton={TextButton(onClick={choices=emptyList()}){Text("К сайту")}})
        }
        if(candidate.isNotBlank()){
            AlertDialog(onDismissRequest={if(!checking)candidate=""},
                title={Text(if(!canStart)"Видео выбрано" else if(replacing)"Сменить фильм?" else "Начать показ?")},
                text={
                    Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        Text(name,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text(candidate,style=MaterialTheme.typography.bodySmall,maxLines=3,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text(if(canStart)"Ссылку увидят все зрители. Доступ проверяется только на этом устройстве. Для другого зрителя сайт может ограничить доступ." else "Управлять показом может только ведущий.")
                        if(problem.isNotBlank())Text(problem,color=MaterialTheme.colorScheme.error)
                        TextButton(enabled=!checking,onClick={select(candidate,name)}){Text("Название и время показа")}
                    }
                },
                confirmButton={
                    if(canStart)Button(enabled=!checking,onClick={
                        val link=candidate
                        checking=true
                        problem=""
                        scope.launch{
                            try{
                                if(!playable(link))problem="Нет открытого потока. Нажмите ▶ на сайте или выберите другое видео."
                                else if(allowed!=(true to replacing))problem="Сеанс изменился. Проверьте настройки трансляции."
                                else if(candidate==link)latestStart(JSONObject().put("url",link).put("title",name).put("delay",0))
                            }catch(e:CancellationException){throw e}
                            catch(_:Exception){problem="Не удалось проверить видео. Проверьте соединение и повторите."}
                            finally{checking=false}
                        }
                    }){Text(if(checking)"Проверяем…" else if(replacing)"Продолжить" else "Начать показ")}
                },
                dismissButton={TextButton(enabled=!checking,onClick={candidate=""}){Text("К сайту")}})
        }
        BackHandler{if(browser?.canGoBack()==true)browser?.goBack() else close()}
        DisposableEffect(Unit){onDispose{browser?.stopLoading();browser?.destroy();browser=null}}
    }
}

@Composable private fun DriveMovies(select:(String,String)->Unit){
    val ctx=LocalContext.current
    val client=remember{runCatching{Identity.getAuthorizationClient(ctx)}.getOrNull()}
    var token by remember{mutableStateOf<String?>(null)}
    var next by remember{mutableStateOf("")}
    var page by remember{mutableStateOf("")}
    var videos by remember{mutableStateOf(emptyList<JSONObject>())}
    var note by remember{mutableStateOf("")}
    val unavailable="Не удалось подключить Диск. Можно вставить открытую ссылку в разделе «Ссылка»."
    val consent=rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()){result->
        token=runCatching{client?.getAuthorizationResultFromIntent(result.data)?.accessToken}.getOrNull()
        if(token==null)note=unavailable
    }
    Text("Выберите аккаунт Google и разрешите просмотр списка видео. Фильм должен открываться у всех по ссылке.")
    if(token==null)Button(modifier=Modifier.fillMaxWidth(),onClick={
        runCatching{
            val request=AuthorizationRequest.builder().setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/drive.metadata.readonly"))).build()
            requireNotNull(client).authorize(request).addOnSuccessListener{result->
                if(result.hasResolution()){
                    runCatching{consent.launch(IntentSenderRequest.Builder(requireNotNull(result.pendingIntent).intentSender).build())}
                        .onFailure{note=unavailable}
                }else{token=result.accessToken;if(token==null)note=unavailable}
            }.addOnFailureListener{note=unavailable}
        }.onFailure{note=unavailable}
    }){Text("Подключить Google Диск")}
    LaunchedEffect(token,page){
        val access=token?:return@LaunchedEffect
        note="Загружаем видео…"
        next=""
        try{
            val data=withContext(Dispatchers.IO){
                val url=Uri.parse("https://www.googleapis.com/drive/v3/files").buildUpon()
                    .appendQueryParameter("q","trashed = false and mimeType contains 'video/'")
                    .appendQueryParameter("fields","nextPageToken,files(id,name,resourceKey)")
                    .appendQueryParameter("orderBy","modifiedTime desc")
                    .apply{if(page.isNotBlank())appendQueryParameter("pageToken",page)}.build()
                val request=Request.Builder().url(url.toString()).header("Authorization","Bearer "+access).build()
                movieHttp.newCall(request).execute().use{response->
                    check(response.isSuccessful)
                    JSONObject(requireNotNull(response.body).string())
                }
            }
            val files=data.getJSONArray("files")
            videos=List(files.length()){files.getJSONObject(it)}
            next=data.optString("nextPageToken")
            note=if(videos.isEmpty())"Видео не найдены" else ""
        }catch(e:CancellationException){throw e}
        catch(_:Exception){note=unavailable}
    }
    if(note.isNotEmpty())Text(note)
    if(token==null){
        OutlinedButton(modifier=Modifier.fillMaxWidth(),onClick={
            runCatching{ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,Uri.parse("https://drive.google.com/drive/my-drive")))}.onFailure{note="Не удалось открыть Диск"}
        }){Text("Открыть Диск отдельно")}
        Text("Можно скопировать ссылку в Google Диске и вставить её здесь.")
        TextButton(onClick={select("","")}){Text("Вставить ссылку с Диска")}
    }else Text("Google Диск подключён",color=MaterialTheme.colorScheme.primary)
    if(videos.isNotEmpty())LazyColumn(Modifier.heightIn(max=340.dp)){
        items(videos){file->
            TextButton(onClick={
                val key=file.optString("resourceKey")
                select("https://drive.google.com/file/d/"+file.getString("id")+"/view"+if(key.isBlank())"" else "?resourcekey="+Uri.encode(key),file.getString("name"))
            }){Text(file.getString("name"))}
        }
    }
    if(next.isNotEmpty())TextButton(onClick={page=next}){Text("Следующие видео")}
}
