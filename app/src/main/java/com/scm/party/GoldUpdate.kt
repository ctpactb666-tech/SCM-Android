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
internal data class Release(val code:Long,val name:String,val sha:String,val size:Long,val notes:String,val url:String="")
internal suspend fun latestRelease(token:String):Release? = withContext(Dispatchers.IO){
    val gate=goldAction(token,"chat","update_gate",json())
    val conn=URL("https://api.github.com/repos/ctpactb666-tech/SCM-Android/releases/latest").openConnection() as HttpsURLConnection
    try {
        conn.instanceFollowRedirects=false;conn.connectTimeout=15000;conn.readTimeout=30000
        conn.setRequestProperty("Accept","application/vnd.github+json")
        if(conn.responseCode==404)return@withContext null
        if(conn.responseCode!=200)throw ApiError(conn.responseCode)
        val r=JSONObject(conn.inputStream.use{it.goldRead(1024*1024)}.toString(Charsets.UTF_8))
        if(r.optBoolean("draft")||r.optBoolean("prerelease"))return@withContext null
        val code=r.optString("tag_name").removePrefix("scm-").toLongOrNull()?:return@withContext null
        if(code<=BuildConfig.VERSION_CODE||(!gate.optBoolean("tester")&&code>gate.optLong("published")))return@withContext null
        val assets=r.getJSONArray("assets")
        val apk=(0 until assets.length()).map{assets.getJSONObject(it)}.singleOrNull{it.optString("name").endsWith("-release.apk")}?:error("APK отсутствует")
        val sha=apk.optString("digest").removePrefix("sha256:")
        val size=apk.optLong("size")
        val url=URL(apk.getString("browser_download_url"))
        require(sha.matches(Regex("[a-f0-9]{64}"))&&size in 1..APK_LIMIT)
        require(url.protocol=="https"&&url.host=="github.com"&&url.path.startsWith("/ctpactb666-tech/SCM-Android/releases/download/")&&url.userInfo==null&&url.port==-1)
        Release(code,r.optString("name"),sha,size,r.optString("body"),url.toString())
    }finally{conn.disconnect()}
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
    val conn=URL(r.url).openConnection() as HttpsURLConnection
    try{
        conn.instanceFollowRedirects=true;conn.useCaches=false;conn.connectTimeout=15000;conn.readTimeout=60000
        if(conn.responseCode!=200)throw ApiError(conn.responseCode)
        var received=0L;var last=-1
        conn.inputStream.use{input->tmp.outputStream().use{out->
            val b=ByteArray(65536)
            while(true){ensureActive();val n=input.read(b);if(n<0)break;received+=n;require(received<=r.size){"Размер APK не совпадает"};out.write(b,0,n)
                val percent=(received*100/r.size).toInt();if(percent!=last){last=percent;withContext(Dispatchers.Main){progress(percent)}}
            }
        }}
        require(received==r.size&&hashFile(tmp)==r.sha){"Контрольная сумма или размер APK не совпадает"}
        verifiedApk(ctx,tmp,r.code)
        if(dest.exists())require(dest.delete()){"Не удалось заменить временный файл"}
        require(tmp.renameTo(dest)){"Не удалось сохранить APK"}
        dest
    }finally{conn.disconnect();tmp.delete()}
}
@Composable internal fun GoldUpdatePanel(token:String,role:String?){
    val scope=rememberCoroutineScope()
    var release by remember{mutableStateOf<Release?>(null)}
    var busy by remember{mutableStateOf(false)}
    var message by remember{mutableStateOf("")}
    ScmSection("Обновления SCM Party","Установлена ${BuildConfig.VERSION_NAME}")
    ScmOutline({scope.launch{
        busy=true;message=""
        try{release=latestRelease(token);if(release==null)message="Новых обновлений нет"}
        catch(e:CancellationException){throw e}
        catch(e:Exception){message=goldError(e)}
        finally{busy=false}
    }},Modifier.fillMaxWidth(),!busy){Text("Проверить обновления")}
    if(role=="superadmin")ScmOutline({scope.launch{
        busy=true;message=""
        try{goldAction(token,"chat","update_publish",json("version_code" to BuildConfig.VERSION_CODE));message="Версия выпущена всем"}catch(e:CancellationException){throw e}catch(e:Exception){message=goldError(e)}finally{busy=false}
    }},Modifier.fillMaxWidth(),!busy){Text("Выпустить всем установленную версию")}
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(message.isNotBlank())ScmBanner(message)
    release?.let{GoldReleasePrompt(token,it,role,true){release=null}}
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
