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
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.animation.core.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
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
private const val GITHUB_RELEASE_API = "https://api.github.com/repos/ctpactb666-tech/SCM-Android/releases?per_page=30"
private const val RELEASE_ASSET = "SCM-Party-Android.apk"
private const val RELEASE_PAGE = "https://github.com/ctpactb666-tech/SCM-Android/releases"

internal data class Release(val code:Long,val name:String,val sha:String,val size:Long,val notes:String,val url:String){
    companion object{
        fun fromGithub(r:JSONObject):Release {
            require(!r.optBoolean("draft")){"Выпуск ещё не опубликован"}
            val tag=r.str("tag_name")
            require(tag.matches(Regex("(android-v|scm-)[1-9][0-9]{0,9}"))){"Неверный тег выпуска"}
            val code=tag.removePrefix("android-v").removePrefix("scm-").toLong()
            val assets=r.optJSONArray("assets")?:error("Выпуск без APK")
            val candidates=(0 until assets.length()).mapNotNull{assets.optJSONObject(it)}
                .filter{(it.str("name")==RELEASE_ASSET||it.str("name").endsWith("-release.apk"))&&it.str("state")=="uploaded"}
            require(candidates.size==1){"Неверный состав выпуска"}
            val asset=candidates.single()
            val size=asset.optLong("size")
            val digest=asset.str("digest")
            require(digest.matches(Regex("sha256:[a-f0-9]{64}"))){"Нет проверенной контрольной суммы"}
            require(size>0){"GitHub не указал размер APK"}
            require(size<=APK_LIMIT){"Размер APK превышает 100 МиБ"}
            val url=asset.str("browser_download_url")
            require(url=="https://github.com/ctpactb666-tech/SCM-Android/releases/download/$tag/${asset.str("name")}"){"Неверный адрес APK"}
            val name=r.str("name").ifBlank{tag}.take(80)
            return Release(code,name,digest.removePrefix("sha256:"),size,r.str("body").take(4000),url)
        }
    }
}

private suspend fun githubRelease(tester:Boolean,published:Long,exactCode:Long?=null):Release?=withContext(Dispatchers.IO){
    val conn=URL(GITHUB_RELEASE_API).openConnection() as HttpsURLConnection
    try {
        conn.instanceFollowRedirects=false
        conn.connectTimeout=10000
        conn.readTimeout=15000
        conn.setRequestProperty("Accept","application/vnd.github+json")
        conn.setRequestProperty("X-GitHub-Api-Version","2022-11-28")
        conn.setRequestProperty("User-Agent","SCM-Party-Android")
        when(conn.responseCode){
            200->{
                val rows=org.json.JSONArray(conn.inputStream.use{it.goldRead(512*1024)}.toString(Charsets.UTF_8))
                // Only validate the newest authorized asset. Never silently downgrade on validation failure.
                val newest=(0 until rows.length()).mapNotNull{ i->
                    val row=rows.getJSONObject(i)
                    val tag=row.str("tag_name")
                    val code=tag.takeIf{it.matches(Regex("(android-v|scm-)[1-9][0-9]{0,9}"))}
                        ?.removePrefix("android-v")?.removePrefix("scm-")?.toLongOrNull()?:return@mapNotNull null
                    if(row.optBoolean("draft")||(!tester&&code>published))return@mapNotNull null
                    if(if(exactCode==null)code<=BuildConfig.VERSION_CODE else code!=exactCode)return@mapNotNull null
                    code to row
                }.maxByOrNull{it.first}
                newest?.let{Release.fromGithub(it.second)}
            }
            404->null
            else->throw IllegalStateException("GitHub Releases: HTTP ${conn.responseCode}")
        }
    }finally{conn.disconnect()}
}

internal suspend fun latestRelease(token:String):Release? {
    val gate=goldAction(token,"chat","update_gate",json())
    return githubRelease(gate.optBoolean("tester"),gate.optLong("published",0))?.takeIf{it.code>BuildConfig.VERSION_CODE && (gate.optBoolean("tester") || it.code<=gate.optLong("published",0))}
}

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
                        if(percent!=last){last=percent;withContext(Dispatchers.Main){progress(percent)}}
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
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var release by remember{mutableStateOf<Release?>(null)}
    var downloaded by remember{mutableStateOf<File?>(null)}
    var checked by remember{mutableStateOf(false)}
    var busy by remember{mutableStateOf(false)}
    var progress by remember{mutableIntStateOf(-1)}
    var error by remember{mutableStateOf("")}
    var success by remember{mutableStateOf("")}
    suspend fun refresh(){
        release=null;downloaded=null;checked=false
        val gate=goldAction(token,"chat","update_gate",json())
        if(role=="superadmin"&&!gate.optBoolean("tester"))error("Сервер не подтвердил доступ суперадминистратора к тестовым обновлениям")
        release=githubRelease(gate.optBoolean("tester"),gate.optLong("published",0))
        downloaded=release?.let{r->withContext(Dispatchers.IO){cachedApk(ctx,r).takeIf{validFile(ctx,it,r)}}}
        checked=true
    }
    suspend fun task(block:suspend ()->Unit){
        if(busy)return
        busy=true;error="";success=""
        try{block()}catch(e:CancellationException){throw e}
        catch(e:Exception){error=e.message.orEmpty().ifBlank{"Не удалось проверить обновление"}}
        finally{busy=false;progress=-1}
    }
    LaunchedEffect(Unit){task{refresh()}}
    ScmSection("Обновления SCM Party","Установлена ${BuildConfig.VERSION_NAME}")
    if(BuildConfig.DEBUG)ScmBanner("Для установки поверх нужен APK с постоянным сертификатом.")
    if(error.isNotBlank())ScmBanner(error,true)
    if(success.isNotBlank())ScmBanner(success)
    ScmOutline({scope.launch{task{refresh()}}},Modifier.fillMaxWidth(),!busy){
        ScmGlyph(R.drawable.ic_scm_refresh)
        Spacer(Modifier.width(6.dp))
        Text("Проверить обновления")
    }
    if(busy&&progress<0)LinearProgressIndicator(Modifier.fillMaxWidth(),color=GoldMid)
    if(checked&&release==null&&error.isBlank())ScmBanner("Новых опубликованных обновлений на GitHub нет.")
    release?.let{r->
        ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
            Text("Доступна версия ${r.name}",color=GoldLight,style=MaterialTheme.typography.titleMedium)
            Text("${"%.1f".format(java.util.Locale.US,r.size/1048576.0)} МБ",style=MaterialTheme.typography.bodySmall)
            if(r.notes.isNotBlank())GoldReleaseNotes(r.notes,role)
            if(progress>=0){
                LinearProgressIndicator(progress={progress/100f},modifier=Modifier.fillMaxWidth())
                Text("Загрузка: $progress%")
            }
            if(downloaded==null)ScmButton(
                enabled=!busy&&!BuildConfig.DEBUG,
                onClick={scope.launch{task{progress=0;val file=downloadRelease(ctx,token,r){progress=it};downloaded=file;require(latestRelease(token)==r){"Выпуск изменился"};require(withContext(Dispatchers.IO){validFile(ctx,file,r)}){"Проверка APK не пройдена"};if(!ScmUpdates.permission(ctx)){ScmUpdates.openPermission(ctx);success="Разрешите установку и нажмите «Установить обновление»."}else{require(goldVault(ctx).read()==token){"Сессия завершена. Войдите заново."};val uri=FileProvider.getUriForFile(ctx,"${ctx.packageName}.files",file);ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))}}}},
                modifier=Modifier.fillMaxWidth()
            ){Text("Обновить")}
            else {
                ScmPill("APK проверен",true)
                ScmButton(enabled=!busy,onClick={scope.launch{task{
                    require(latestRelease(token)==r){"Релиз изменился. Проверьте обновления заново."}
                    val file=requireNotNull(downloaded)
                    require(withContext(Dispatchers.IO){validFile(ctx,file,r)}){"Проверка APK не пройдена"}
                    if(!ScmUpdates.permission(ctx)){
                        ScmUpdates.openPermission(ctx)
                        success="Разрешите установку из SCM Party и нажмите ещё раз."
                    }else{
                        require(goldVault(ctx).read()==token){"Сессия завершена. Войдите заново."};val uri=FileProvider.getUriForFile(ctx,"${ctx.packageName}.files",file)
                        ctx.startActivity(Intent(Intent.ACTION_VIEW)
                            .setDataAndType(uri,"application/vnd.android.package-archive")
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    }
                }}},modifier=Modifier.fillMaxWidth()){Text("Установить обновление")}
            }
        }}
    }
    if(role=="superadmin"){
        ScmSection("Выпуск обновлений","Только владелец подтверждает публикацию")
        Text("Тестовые обновления доступны по разрешению сервера. APK скачивается напрямую с GitHub.")
        var confirmPublish by remember(token){mutableStateOf(false)}
        ScmOutline({confirmPublish=true},Modifier.fillMaxWidth(),!busy&&!BuildConfig.DEBUG){Text("В массы")}
        if(confirmPublish)AlertDialog(onDismissRequest={confirmPublish=false},title={Text("Публикация обновления")},text={Text("Открыть доступ всем пользователям к версии ${BuildConfig.VERSION_CODE}?")},confirmButton={TextButton(onClick={confirmPublish=false;scope.launch{task{require(githubRelease(true,0,BuildConfig.VERSION_CODE.toLong())!=null){"На GitHub нет проверяемого APK этой версии"};val response=goldAction(token,"chat","update_publish",json("version_code" to BuildConfig.VERSION_CODE));require(response.optLong("published")==BuildConfig.VERSION_CODE.toLong()){"Сервер не подтвердил публикацию"};success="Версия выпущена всем"}}}){Text("Опубликовать")}},dismissButton={TextButton(onClick={confirmPublish=false}){Text("Отмена")}})
        ScmOutline({
            ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(RELEASE_PAGE)))
        },Modifier.fillMaxWidth()){Text("Открыть выпуски GitHub")}
        Text("Автоматической публикации для всех нет. Перед выпуском проверьте подпись, версию и работу приложения.",style=MaterialTheme.typography.bodySmall)
    }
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
                    require(goldVault(ctx).read()==token){"Сессия завершена. Войдите заново."};val uri=FileProvider.getUriForFile(ctx,"${ctx.packageName}.files",file)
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
        Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){
            Image(painterResource(R.drawable.scm_logo),contentDescription="SCM Party",modifier=Modifier.size(100.dp))
            Text("Официальное обновление",color=GoldMid,style=MaterialTheme.typography.titleLarge,textAlign=TextAlign.Center)
            Text("Версия ${release.code}",style=MaterialTheme.typography.headlineSmall)
        }
    },text={
        Column(Modifier.fillMaxWidth().heightIn(max=340.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                HorizontalDivider(Modifier.weight(1f),color=GoldMid.copy(alpha=.55f))
                Text("◆",color=GoldMid)
                HorizontalDivider(Modifier.weight(1f),color=GoldMid.copy(alpha=.55f))
            }
            Text("Что нового",color=GoldMid,style=MaterialTheme.typography.titleMedium)
            if(release.notes.startsWith("Verified candidate."))Text("Проверенная тестовая сборка SCM Party.") else GoldReleaseNotes(release.notes,role)
            if(progress>=0){Text(if(progress==100)"Проверка обновления" else "Загрузка обновления: $progress%",color=GoldMid,style=MaterialTheme.typography.titleMedium);LinearProgressIndicator(progress={progress/100f},modifier=Modifier.fillMaxWidth().height(8.dp),color=GoldMid);Text("%.1f / %.1f МБ".format(java.util.Locale.US,release.size/1048576.0*progress/100,release.size/1048576.0),style=MaterialTheme.typography.bodySmall)}
            if(message.isNotBlank())Text(message,color=if(failed)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            Text("Безопасное обновление",color=GoldMid,style=MaterialTheme.typography.titleSmall)
            Text("Ваши данные и авторизация сохраняются. Android может попросить подтвердить установку.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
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
