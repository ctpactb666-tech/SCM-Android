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
import org.json.JSONTokener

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
        u.fragment==null&&u.queryParameterNames.none{it.lowercase() in setOf("access_token","token","signature","x-goog-signature","x-amz-signature","auth","key","session","jwt")}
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

@Composable internal fun CinemaSources(busy:Boolean,replacing:Boolean=false,canStart:Boolean=true,schedule:(JSONObject)->Unit){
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
        OutlinedTextField(url,{url=it.trim().take(2048);error=""},Modifier.fillMaxWidth(),enabled=enabled,label={Text("Ссылка на видео или Google Диск")},maxLines=3)
        OutlinedTextField(title,{title=it.take(120)},Modifier.fillMaxWidth(),enabled=enabled,label={Text("Название фильма")},singleLine=true)
        Text("Все зрители увидят ссылку. Выберите общедоступное видео без пароля и личных ключей.")
        OutlinedTextField(minutes,{minutes=it.filter{c->c.isDigit()}.take(5)},enabled=enabled,label={Text("Через сколько минут начать")},singleLine=true)
        if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
        if(!canStart)Text("Показ уже идёт. Выбор доступен для предварительной настройки.")
        if(url.isNotBlank()&&!validMovie(url))Text("Нужна открытая HTTPS-ссылка без пароля и токенов.",color=MaterialTheme.colorScheme.error)
        Button(modifier=Modifier.fillMaxWidth(),enabled=canStart&&enabled&&validMovie(url)&&(minutes.toIntOrNull()?:-1) in 0..10080,onClick={
            checking=true
            scope.launch{
                try{
                    if(playable(url))schedule(JSONObject().put("title",title.trim().ifBlank{"Кинотеатр SCM"}).put("url",url).put("delay",minutes.toInt()*60))
                    else error="Нет открытого видеопотока. Проверьте доступ по ссылке или выберите другое видео."
                }catch(e:CancellationException){throw e}
                catch(_:Exception){error="Не удалось открыть ссылку. Проверьте адрес и интернет."}
                finally{checking=false}
            }
        }){Text(if(checking)"Проверяем видео…" else if(replacing)"Сменить фильм" else if(minutes.toIntOrNull()==0)"Начать показ" else "Запланировать")}
    }
}

@Suppress("SetJavaScriptEnabled")
@Composable private fun MovieBrowser(close:()->Unit,select:(String,String)->Unit,canStart:Boolean,replacing:Boolean,start:(JSONObject)->Unit){
    var address by remember{mutableStateOf("")}
    var browser by remember{mutableStateOf<WebView?>(null)}
    var error by remember{mutableStateOf("")}
    var progress by remember{mutableIntStateOf(0)}
    var candidate by remember{mutableStateOf("")}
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
        view.evaluateJavascript("Array.from(document.querySelectorAll('video')).sort((a,b)=>a.paused-b.paused).map(v=>v.currentSrc||v.src).find(s=>s.startsWith('https://'))||''"){raw->
            if(browser===view && view.url.orEmpty()==current){
                choose(runCatching{JSONTokener(raw).nextValue() as String}.getOrDefault(""))
            }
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
                    IconButton(onClick={browser?.goForward()},modifier=Modifier.semantics{contentDescription="Вперёд"}){Text("→",style=MaterialTheme.typography.titleLarge)}
                    IconButton(onClick={browser?.reload()},modifier=Modifier.semantics{contentDescription="Обновить"}){Text("↻",style=MaterialTheme.typography.titleLarge)}
                    Button(onClick={findVideo()},modifier=Modifier.weight(1f).heightIn(min=48.dp),
                        contentPadding=PaddingValues(horizontal=8.dp,vertical=6.dp)){
                        Text(if(canStart)"▶ В кинозал" else "Выбрать видео")
                    }
                }
                if(error.isNotBlank())Text(error,Modifier.padding(horizontal=14.dp,vertical=4.dp),style=MaterialTheme.typography.bodySmall)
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
                            override fun onPageFinished(view:WebView,url:String){progress=100}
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
        if(candidate.isNotBlank()){
            AlertDialog(onDismissRequest={if(!checking)candidate=""},
                title={Text(if(!canStart)"Видео выбрано" else if(replacing)"Сменить фильм?" else "Начать показ?")},
                text={
                    Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                        Text(name,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text(candidate,style=MaterialTheme.typography.bodySmall,maxLines=3,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text(if(canStart)"Ссылку увидят все зрители." else "Управлять показом может только ведущий.")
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
