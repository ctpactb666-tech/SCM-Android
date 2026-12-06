package com.scm.party

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.net.URL
import javax.net.ssl.HttpsURLConnection

private const val APK_LIMIT=100L*1024*1024
private fun digest(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it.toInt() and 255)}
private fun hashFile(file:File):String {
    val hash=MessageDigest.getInstance("SHA-256")
    file.inputStream().use{input->val b=ByteArray(65536);while(true){val n=input.read(b);if(n<0)break;hash.update(b,0,n)}}
    return hash.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
}
private fun versionCode(info:PackageInfo)=if(Build.VERSION.SDK_INT>=28)info.longVersionCode else info.versionCode.toLong()
private fun verifiedApk(ctx:Context,file:File,expected:Long?=null):PackageInfo {
    val flags=if(Build.VERSION.SDK_INT>=28)PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    val pm=ctx.packageManager
    val apk=pm.getPackageArchiveInfo(file.absolutePath,flags)?:error("Неверный APK")
    val current=pm.getPackageInfo(ctx.packageName,flags)
    fun signers(p:PackageInfo)= (if(Build.VERSION.SDK_INT>=28)p.signingInfo?.apkContentsSigners else p.signatures).orEmpty().map{digest(it.toByteArray())}.toSet()
    val code=versionCode(apk)
    require(apk.packageName==ctx.packageName){"APK принадлежит другому приложению"}
    require(signers(apk).size==1&&signers(apk)==signers(current)){"Сертификат не совпадает с установленной версией"}
    require(code>versionCode(current)&&(expected==null||expected==code)){"Номер версии APK не подходит"}
    require(apk.applicationInfo?.flags?.and(android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)==0){"Тестовый APK нельзя публиковать или устанавливать через обновления"}
    return apk
}
private const val GITHUB_RELEASE_API = "https://api.github.com/repos/ctpactb666-tech/SCM-Android/releases/latest"
private const val RELEASE_ASSET = "SCM-Party-Android.apk"
private const val RELEASE_PAGE = "https://github.com/ctpactb666-tech/SCM-Android/releases/latest"

internal data class Release(val code:Long,val name:String,val sha:String,val size:Long,val notes:String,val url:String){
    companion object{
        fun fromGithub(r:JSONObject):Release {
            require(!r.optBoolean("draft")&&!r.optBoolean("prerelease")){"Выпуск ещё не опубликован"}
            val tag=r.str("tag_name")
            require(tag.matches(Regex("android-v[1-9][0-9]{0,9}"))){"Неверный тег выпуска"}
            val code=tag.removePrefix("android-v").toLong()
            val assets=r.optJSONArray("assets")?:error("Выпуск без APK")
            val candidates=(0 until assets.length()).mapNotNull{assets.optJSONObject(it)}
                .filter{it.str("name")==RELEASE_ASSET&&it.str("state")=="uploaded"}
            require(candidates.size==1){"Неверный состав выпуска"}
            val asset=candidates.single()
            val size=asset.optLong("size")
            val digest=asset.str("digest")
            require(digest.matches(Regex("sha256:[a-f0-9]{64}"))&&size in 1..APK_LIMIT){"Нет проверенной контрольной суммы"}
            val url=asset.str("browser_download_url")
            require(url=="https://github.com/ctpactb666-tech/SCM-Android/releases/download/$tag/$RELEASE_ASSET"){"Неверный адрес APK"}
            val name=r.str("name").ifBlank{tag}.take(80)
            return Release(code,name,digest.removePrefix("sha256:"),size,r.str("body").take(4000),url)
        }
    }
}

private suspend fun githubRelease():Release?=withContext(Dispatchers.IO){
    val conn=URL(GITHUB_RELEASE_API).openConnection() as HttpsURLConnection
    try {
        conn.instanceFollowRedirects=false
        conn.connectTimeout=10000
        conn.readTimeout=15000
        conn.setRequestProperty("Accept","application/vnd.github+json")
        conn.setRequestProperty("X-GitHub-Api-Version","2022-11-28")
        conn.setRequestProperty("User-Agent","SCM-Party-Android")
        when(conn.responseCode){
            200->Release.fromGithub(JSONObject(conn.inputStream.use{it.goldRead(128*1024)}.toString(Charsets.UTF_8)))
            404->null
            else->throw IllegalStateException("GitHub Releases: HTTP ${conn.responseCode}")
        }
    }finally{conn.disconnect()}
}

internal suspend fun latestRelease(token:String):Release? =
    githubRelease()?.takeIf{it.code>BuildConfig.VERSION_CODE}

private fun updatesDir(ctx:Context)=File(ctx.cacheDir,"updates").apply{mkdirs()}
private fun cachedApk(ctx:Context,r:Release)=File(updatesDir(ctx),r.sha+".apk")
private fun validFile(ctx:Context,file:File,r:Release):Boolean=file.isFile&&file.length()==r.size&&hashFile(file)==r.sha&&runCatching{verifiedApk(ctx,file,r.code)}.isSuccess

private val releaseDownloadLock=Mutex()
private suspend fun downloadRelease(ctx:Context,token:String,r:Release,progress:(Int)->Unit):File=releaseDownloadLock.withLock{downloadReleaseFile(ctx,token,r,progress)}
private suspend fun downloadReleaseFile(ctx:Context,token:String,r:Release,progress:(Int)->Unit):File=withContext(Dispatchers.IO){
    val dest=cachedApk(ctx,r)
    if(validFile(ctx,dest,r)){withContext(Dispatchers.Main){progress(100)};return@withContext dest}
    val tmp=File.createTempFile("download-",".apk",updatesDir(ctx))
    var target=r.url
    try {
        var redirects=0
        while(true){
            val parsed=URL(target)
            require(parsed.protocol=="https"&&parsed.userInfo==null&&parsed.ref==null){"Небезопасный адрес загрузки"}
            require(parsed.host=="github.com"||parsed.host=="release-assets.githubusercontent.com" ||
                parsed.host=="objects.githubusercontent.com"){"Неподдерживаемый сервер APK"}
            val conn=parsed.openConnection() as HttpsURLConnection
            try {
                conn.instanceFollowRedirects=false
                conn.useCaches=false
                conn.connectTimeout=15000
                conn.readTimeout=60000
                conn.setRequestProperty("User-Agent","SCM-Party-Android")
                val status=conn.responseCode
                if(status in listOf(301,302,303,307,308)){
                    require(++redirects<=5){"Слишком много перенаправлений"}
                    val location=conn.getHeaderField("Location")?:error("Отсутствует адрес загрузки")
                    target=URL(parsed,location).toString()
                    continue
                }
                require(status==200){"GitHub APK: HTTP $status"}
                var received=0L
                var last=-1
                conn.inputStream.use{input->tmp.outputStream().use{out->
                    val b=ByteArray(65536)
                    while(true){
                        ensureActive()
                        val n=input.read(b)
                        if(n<0)break
                        received+=n
                        require(received<=r.size){"Размер APK не совпадает"}
                        out.write(b,0,n)
                        val percent=(received*100/r.size).toInt()
                        if(percent!=last){last=percent;withContext(Dispatchers.Main){progress(percent}}}
                    }
                }}
                require(received==r.size&&hashFile(tmp)==r.sha){"Контрольная сумма или размер APK не совпадает"}
                verifiedApk(ctx,tmp,r.code)
                if(dest.exists())require(dest.delete()){"Не удалось заменить временный файл"}
                require(tmp.renameTo(dest)){"Не удалось сохранить APK"}
                return@withContext dest
            }finally{conn.disconnect()}
        }
        error("APK unavailable")
    }finally{tmp.delete()}
}
@Composable internal fun GoldUpdatePanel(token:String,role:String?){
    val ctx=LocalContext.current;val scope=rememberCoroutineScope()
    var release by remember(token){mutableStateOf<Release?>(null)}
    var candidate by remember(token){mutableStateOf<Release?>(null)}
    var promote by remember(token){mutableStateOf(false)}
    var installedCandidate by remember(token){mutableStateOf(false)}
    var candidateError by remember(token){mutableStateOf("")}
    var history by remember(token){mutableStateOf<List<JSONObject>?>(null)}
    var busy by remember{mutableStateOf(false)};var checked by remember{mutableStateOf(false)}
    var error by remember{mutableStateOf("")};var success by remember{mutableStateOf("")}
    var notes by remember{mutableStateOf("")};var userNotes by remember{mutableStateOf("")};var staffNotes by remember{mutableStateOf("")};var uploadFile by remember{mutableStateOf<Uri?>(null)}
    var downloaded by remember{mutableStateOf<File?>(null)};var progress by remember{mutableIntStateOf(-1)}
    var releaseReady by remember(token){mutableStateOf<Boolean?>(null)}
    var activation by remember(token){mutableStateOf<JSONObject?>(null)}
    var activationCode by remember(token){mutableStateOf("")}
    var activationError by remember(token){mutableStateOf("")}
    var ownerDenied by remember(token){mutableStateOf(false)}
    suspend fun activationStatus(){try{activation=goldAction(token,"chat","release_activation_status");ownerDenied=false;activationError=""}catch(e:CancellationException){throw e}catch(e:Exception){activation=null;activationCode="";history=null;uploadFile=null;ownerDenied=e is ApiError&&e.status==403;activationError=if(ownerDenied)"" else goldError(e)}}
    suspend fun latest(){if(role=="superadmin"){activationStatus();releaseReady=try{gold("/health").takeIf{it.has("release_ready")}?.optBoolean("release_ready")}catch(e:CancellationException){throw e}catch(_:Exception){null}};val public=latestRelease(token);candidate=null;candidateError="";installedCandidate=false;if(activation?.optBoolean("activated")==true){try{candidate=candidateRelease(token);val staged=candidate;if(staged!=null&&staged.code==BuildConfig.VERSION_CODE.toLong()){installedCandidate=withContext(Dispatchers.IO){runCatching{hashFile(File(ctx.applicationInfo.sourceDir))==staged.sha}.getOrDefault(false)}}}catch(e:CancellationException){throw e}catch(e:Exception){candidateError=goldError(e)}};val r=candidate?.takeIf{it.code>BuildConfig.VERSION_CODE}?:public;release=r;downloaded=if(r!=null)withContext(Dispatchers.IO){cachedApk(ctx,r).takeIf{validFile(ctx,it,r)}}else null;checked=true}
    suspend fun task(f:suspend ()->Unit){if(busy)return;busy=true;error="";success="";try{f()}catch(e:CancellationException){throw e}catch(e:Exception){error=if(e is IllegalArgumentException||e is IllegalStateException)e.message.orEmpty().ifBlank{goldError(e)}else goldError(e)}finally{busy=false;progress=-1}}
    LaunchedEffect(token,role){if(role!="superadmin"){activation=null;activationCode="";history=null;uploadFile=null;ownerDenied=false};task{latest()}}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uploadFile=it}
    ScmSection("Обновления SCM Party","Установлена ${BuildConfig.VERSION_NAME}")
    if(BuildConfig.DEBUG)ScmBanner("Тестовая сборка. Для обновления без переустановки необходима первая релизная версия с постоянным сертификатом.")
    if(error.isNotBlank())ScmBanner(error,true)
    if(success.isNotBlank())ScmBanner(success)
    ScmOutline({scope.launch{task{latest()}}},Modifier.fillMaxWidth(),!busy){ScmGlyph(R.drawable.ic_scm_refresh);Spacer(Modifier.width(6.dp));Text(scmTr("Проверить обновления"))}
    if(busy&&progress<0)LinearProgressIndicator(Modifier.fillMaxWidth(),color=GoldMid)
    if(checked&&release==null&&error.isBlank()&&candidate==null)ScmBanner("Новых опубликованных обновлений нет. Установлена ${BuildConfig.VERSION_NAME}. Сборка GitHub появится после передачи в каталог SCM.")
    release?.let{r->ScmCard(Modifier.fillMaxWidth()){
        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){ScmGoldMedallion(R.drawable.ic_scm_download,diameter=44);Column(Modifier.weight(1f)){Text(if(candidate==r)"Закрытая сборка ${r.name}" else "Доступна версия ${r.name}",color=GoldLight,style=MaterialTheme.typography.titleMedium);Text("${"%.1f".format(java.util.Locale.US,r.size/1048576.0)} МБ",style=MaterialTheme.typography.bodySmall)}}
            if(r.notes.isNotBlank())GoldReleaseNotes(r.notes,role)
            if(progress>=0){LinearProgressIndicator(progress={progress/100f},modifier=Modifier.fillMaxWidth(),color=GoldMid);Text("Загрузка: $progress%")}
            if(downloaded==null)ScmButton(enabled=!busy&&!BuildConfig.DEBUG,onClick={scope.launch{task{progress=0;downloaded=downloadRelease(ctx,token,r){progress=it}}}},modifier=Modifier.fillMaxWidth()){Text(scmTr("Скачать и проверить APK"))}
            else {ScmPill("APK проверен",true);ScmButton(enabled=!busy,onClick={scope.launch{task{
                val f=requireNotNull(downloaded);val fresh=if(candidate==r)candidateRelease(token) else latestRelease(token)
                require(fresh==r){"Выпуск изменён. Проверьте обновления заново."}
                require(withContext(Dispatchers.IO){validFile(ctx,f,r)}){"APK не прошёл повторную проверку"}
                if(!ScmUpdates.permission(ctx)){ScmUpdates.openPermission(ctx);success="Разрешите установку из SCM Party и снова нажмите «Установить»."}
                else {val uri=FileProvider.getUriForFile(ctx,"${ctx.packageName}.files",f);ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))}
            }}},modifier=Modifier.fillMaxWidth()){Text(scmTr("Установить обновление"))}}
        }
    }}
    if(role=="superadmin"&&!ownerDenied){
        ScmSection("Управление релизами","Сначала личный тест, затем выпуск для всех")
        if(activationError.isNotBlank())ScmBanner(activationError,true)
        val grant=activation
        if(grant?.optBoolean("activated")==true){ScmCard(Modifier.fillMaxWidth()){Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){ScmReadyMark();Text(scmTr("Управление обновлениями активировано"),Modifier.weight(1f),color=GoldLight)}}}
        else if(grant?.optBoolean("configured")==true){
            ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){ScmGoldMedallion(R.drawable.ic_scm_lock,diameter=42);Text(scmTr("Секрет"),color=GoldLight,style=MaterialTheme.typography.titleLarge)}
                Text("Одноразовая активация владельца SCM. После проверки поле исчезнет.",style=MaterialTheme.typography.bodySmall)
                OutlinedTextField(activationCode,{activationCode=it.trim().take(43)},modifier=Modifier.fillMaxWidth(),singleLine=true,label={Text(scmTr("Код активации"))},visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation(),keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Password),enabled=!busy)
                ScmButton(enabled=!busy&&activationCode.matches(Regex("[A-Za-z0-9_-]{43}")),modifier=Modifier.fillMaxWidth(),onClick={scope.launch{task{val result=goldAction(token,"chat","release_activate",json("code" to activationCode));require(result.optBoolean("activated")){"Активация не подтверждена"};activation=result;activationCode="";success="Управление обновлениями подключено"}}}){Text(scmTr("Активировать"))}
            }}
        }else if(grant!=null)ScmBanner("Активация не настроена на сервере.",true)
        if(grant?.optBoolean("activated")==true){
        if(candidateError.isNotBlank())ScmBanner("Закрытый каталог: $candidateError",true)
        candidate?.let{r->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){Text("Закрытый выпуск ${r.name}",color=GoldLight);ScmPill("Только владелец",true);Text(if(installedCandidate)"Установлен именно этот APK. Проверьте приложение перед выпуском." else "Сначала скачайте и установите эту сборку на своём телефоне.");ScmButton({promote=true},Modifier.fillMaxWidth(),!busy&&installedCandidate){Text(scmTr("Выпустить в массы"))}}}}
        ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){Text(scmTr("Серверная проверка подписи"),color=GoldLight);ScmPill(when(releaseReady){true->"Настроена";false->"Не настроена";null->"Статус недоступен"},releaseReady==true);if(releaseReady!=true)Text("Администратору сервера необходимо настроить публичный отпечаток сертификата и инструменты проверки.",style=MaterialTheme.typography.bodySmall)}}
        ScmSection("Описание выпуска","Кратко: Исправлено, Добавлено, Удалено")
        OutlinedTextField(notes,{notes=it.take(1000)},label={Text("Общие изменения для всех")},modifier=Modifier.fillMaxWidth(),minLines=2)
        OutlinedTextField(userNotes,{userNotes=it.take(1000)},label={Text("Для пользователей")},modifier=Modifier.fillMaxWidth(),minLines=2)
        OutlinedTextField(staffNotes,{staffNotes=it.take(1000)},label={Text("Для администрации и модераторов")},modifier=Modifier.fillMaxWidth(),minLines=2)
        val combinedNotes=scmComposeReleaseNotes(notes,userNotes,staffNotes)
        Text("Описание: ${combinedNotes.length}/1000 символов",style=MaterialTheme.typography.bodySmall,color=if(combinedNotes.length>1000)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        if(combinedNotes.length>1000)ScmBanner("Сократите описание выпуска до 1000 символов.",true)
        ScmOutline({picker.launch(arrayOf("application/vnd.android.package-archive","application/octet-stream"))},Modifier.fillMaxWidth(),!busy&&!BuildConfig.DEBUG&&releaseReady==true&&combinedNotes.length<=1000){Text(scmTr("Загрузить APK для личного теста"))}
        ScmOutline({scope.launch{task{history=goldAction(token,"chat","release_history").rows("releases")}}},Modifier.fillMaxWidth(),!busy){Text(scmTr("История релизов"))}
        history?.forEach{r->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp)){Text(r.str("version_name"),color=GoldLight);Text(r.str("notes"),style=MaterialTheme.typography.bodySmall)}}}
        }
    }
    if(promote&&installedCandidate)candidate?.let{r->ScmDialog(onDismissRequest={if(!busy)promote=false},title={Text("Выпустить версию ${r.name} в массы?")},text={Text("Подтвердите, что лично проверили эту сборку. После публикации обновление станет доступно всем пользователям SCM Party.")},confirmButton={ScmButton(enabled=!busy,onClick={scope.launch{task{require(withContext(Dispatchers.IO){hashFile(File(ctx.applicationInfo.sourceDir))==r.sha}){"Установите именно тестируемый APK"};goldAction(token,"chat","release_promote",json("version_code" to r.code,"sha256" to r.sha,"tested" to true,"confirm" to true));promote=false;latest();success="Выпуск опубликован для всех пользователей"}}}){Text(scmTr("Проверил · выпустить"))}},dismissButton={TextButton(onClick={promote=false}){Text(scmTr("Отмена"))}})}
    uploadFile?.takeIf{role=="superadmin"&&activation?.optBoolean("activated")==true}?.let{uri->ScmDialog(onDismissRequest={if(!busy)uploadFile=null},title={Text(scmTr("Загрузить закрытую сборку?"))},text={Text("APK проверяется по пакету, сертификату и версии. Он будет доступен только владельцу до отдельного подтверждения выпуска.")},confirmButton={ScmButton(enabled=!busy,onClick={scope.launch{task{val combined=scmComposeReleaseNotes(notes,userNotes,staffNotes);require(combined.length<=1000){"Описание длиннее 1000 символов"};publishRelease(ctx,token,uri,combined);uploadFile=null;latest();success="Закрытая сборка загружена"}}}){Text(scmTr("Загрузить для теста"))}},dismissButton={TextButton(enabled=!busy,onClick={uploadFile=null}){Text(scmTr("Отмена"))}})}
}


/** Public releases only. Keep the authenticated download, package and signature checks. */
@Composable internal fun GoldReleasePrompt(token:String,release:Release,role:String?,foreground:Boolean,onLater:()->Unit){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var progress by remember(release.sha){mutableIntStateOf(-1)}
    var running by remember(release.sha){mutableStateOf(false)}
    var waitingPermission by rememberSaveable(release.sha){mutableStateOf(false)}
    var message by remember(release.sha){mutableStateOf("")}
    var failed by remember(release.sha){mutableStateOf(false)}
    fun start(){
        if(running||BuildConfig.DEBUG)return
        running=true;failed=false;message="";progress=0
        scope.launch{
            try{
                require(latestRelease(token)==release){"Выпуск изменился. Откройте актуальное уведомление."}
                val file=downloadRelease(ctx,token,release){progress=it}
                require(latestRelease(token)==release){"Выпуск изменён или отозван."}
                require(withContext(Dispatchers.IO){validFile(ctx,file,release)}){"APK не прошёл проверку."}
                if(!ScmUpdates.permission(ctx)){
                    waitingPermission=true
                    message="Разрешите установку из SCM Party в системном окне."
                    ScmUpdates.openPermission(ctx)
                }else{
                    waitingPermission=false
                    val uri=FileProvider.getUriForFile(ctx,"${ctx.packageName}.files",file)
                    ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    message="Подтвердите установку в системном окне Android."
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){waitingPermission=false;failed=true;message=if(e is IllegalArgumentException||e is IllegalStateException)e.message.orEmpty().ifBlank{goldError(e)}else goldError(e)}
            finally{running=false;progress=-1}
        }
    }
    LaunchedEffect(foreground,waitingPermission){
        if(foreground&&waitingPermission&&ScmUpdates.permission(ctx)){waitingPermission=false;start()}
    }
    ScmDialog(onDismissRequest={if(!running)onLater()},title={
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            ScmGoldMedallion(R.drawable.ic_scm_crown,diameter=44)
            Column(Modifier.weight(1f)){Text("SCM Party",color=MaterialTheme.colorScheme.secondary,style=MaterialTheme.typography.titleLarge);Text("Новое обновление",style=MaterialTheme.typography.titleSmall)}
        }
    },text={
        Column(Modifier.fillMaxWidth().heightIn(max=340.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Пожалуйста, обновите приложение",style=MaterialTheme.typography.titleMedium)
            Text("Версия ${release.name} · ${"%.1f".format(java.util.Locale.US,release.size/1048576.0)} МБ",style=MaterialTheme.typography.bodySmall)
            HorizontalDivider()
            GoldReleaseNotes(release.notes,role)
            if(progress>=0){LinearProgressIndicator(progress={progress/100f},modifier=Modifier.fillMaxWidth());Text("Загрузка и проверка: $progress%")}
            if(message.isNotBlank())Text(message,color=if(failed)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Авторизация и данные сохраняются. Android может попросить подтвердить установку.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    },confirmButton={ScmButton(onClick={start()},enabled=!running&&!BuildConfig.DEBUG){Text(if(failed)"Повторить" else "Обновить")}},
    dismissButton={TextButton(enabled=!running,onClick=onLater){Text("Позже")}})
}

@Composable private fun GoldReleaseNotes(notes:String,role:String?){
    val visible=scmVisibleReleaseNotes(notes,role)
    if(visible.isEmpty())Text("Улучшения стабильности SCM Party.")
    visible.forEach{(title,body)->
        if(title.isNotBlank())Text(title,color=MaterialTheme.colorScheme.secondary,style=MaterialTheme.typography.titleSmall)
        Text(body,style=MaterialTheme.typography.bodyMedium)
    }
}
