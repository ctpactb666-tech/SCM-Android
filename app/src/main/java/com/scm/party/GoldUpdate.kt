package com.scm.party

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.net.URL

private fun digest(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it.toInt() and 255)}
private fun verifiedApk(ctx:Context,file:File,expected:Long?=null):android.content.pm.PackageInfo {
    val flags=if(Build.VERSION.SDK_INT>=28)PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    val pm=ctx.packageManager;val apk=pm.getPackageArchiveInfo(file.absolutePath,flags)?:error("Неверный APK");val current=pm.getPackageInfo(ctx.packageName,flags)
    fun signers(p:android.content.pm.PackageInfo)= (if(Build.VERSION.SDK_INT>=28)p.signingInfo?.apkContentsSigners else p.signatures).orEmpty().map{digest(it.toByteArray())}.toSet()
    val code=if(Build.VERSION.SDK_INT>=28)apk.longVersionCode else apk.versionCode.toLong()
    require(apk.packageName==ctx.packageName&&signers(apk).size==1&&signers(apk)==signers(current)&&code>ScmUpdates.installed(ctx)&&(expected==null||expected==code)){"Пакет, версия или сертификат не совпадают"};require(apk.applicationInfo?.flags?.and(android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)==0){"Debug APK нельзя публиковать"};return apk
}
@Composable internal fun GoldUpdatePanel(token:String,role:String?){
    val ctx=LocalContext.current;val scope=rememberCoroutineScope();var release by remember{mutableStateOf<JSONObject?>(null)};var history by remember{mutableStateOf<List<JSONObject>?>(null)};var busy by remember{mutableStateOf(false)};var error by remember{mutableStateOf("")};var notes by remember{mutableStateOf("")};var uploadFile by remember{mutableStateOf<android.net.Uri?>(null)};var downloaded by remember{mutableStateOf<File?>(null)}
    suspend fun latest(){release=goldAction(token,"chat","release_latest",json("version_code" to BuildConfig.VERSION_CODE)).optJSONObject("release")}
    suspend fun task(f:suspend ()->Unit){if(busy)return;busy=true;try{f();error=""}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{busy=false}}
    LaunchedEffect(token){task{latest()}}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uploadFile=it}
    ScmSection("Обновления SCM Party","Установлена ${BuildConfig.VERSION_NAME}");if(error.isNotBlank())ScmBanner(error,true);ScmOutline({scope.launch{task{latest()}}},Modifier.fillMaxWidth(),!busy){Text("Проверить обновления")}
    release?.let{r->ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){Text("Версия ${r.str("version_name")}");Text(r.str("notes"));if(r.optLong("version_code")>ScmUpdates.installed(ctx)){ScmButton(enabled=!busy,onClick={scope.launch{task{val sha=r.str("sha256");val size=r.optLong("size");require(sha.matches(Regex("[a-f0-9]{64}"))&&size in 1L..100L*1024*1024);val url=URL(r.str("url"));val expected=URL(GOLD_SERVER);require(url.protocol=="https"&&url.host==expected.host&&url.port==expected.port&&url.path==expected.path+"/apk/$sha.apk"&&url.query==null&&url.userInfo==null&&url.ref==null);val raw=goldHttp("/apk/$sha.apk",token,max=size.toInt()).bytes;require(raw.size.toLong()==size&&digest(raw)==sha);val file=File(File(ctx.cacheDir,"updates").apply{mkdirs()},"$sha.apk");withContext(Dispatchers.IO){file.writeBytes(raw);verifiedApk(ctx,file,r.optLong("version_code"))};downloaded=file}}}){Text("Скачать и проверить APK")};if(downloaded!=null)ScmButton(enabled=!busy,onClick={scope.launch{task{val f=downloaded!!;val fresh=goldAction(token,"chat","release_latest",json("version_code" to BuildConfig.VERSION_CODE)).optJSONObject("release")?:error("Релиз недоступен");require(fresh.str("sha256")==r.str("sha256"));withContext(Dispatchers.IO){verifiedApk(ctx,f,r.optLong("version_code"));require(digest(f.readBytes())==fresh.str("sha256"))};if(!ScmUpdates.permission(ctx))ScmUpdates.openPermission(ctx)else{val uri=FileProvider.getUriForFile(ctx,"${ctx.packageName}.files",f);ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))}}}}){Text("Установить обновление")}}}}}
    if(role=="superadmin"){ScmSection("Управление релизами");OutlinedTextField(notes,{notes=it.take(4000)},label={Text("Описание изменений")},modifier=Modifier.fillMaxWidth());ScmOutline({picker.launch(arrayOf("application/vnd.android.package-archive","application/octet-stream"))},Modifier.fillMaxWidth(),!busy){Text("Выбрать подписанный APK")};ScmOutline({scope.launch{task{history=goldAction(token,"chat","release_history").rows("releases")}}},Modifier.fillMaxWidth(),!busy){Text("История релизов")};history?.forEach{r->Text("${r.str("version_name")} · ${r.str("notes")}");HorizontalDivider()}}
    uploadFile?.let{uri->ScmDialog(onDismissRequest={if(!busy)uploadFile=null},title={Text("Опубликовать APK?")},text={Text("Файл будет проверен по пакету, сертификату и версии. После публикации обновление станет доступным пользователям.")},confirmButton={ScmButton(enabled=!busy,onClick={scope.launch{task{val raw=goldFile(ctx,uri,100*1024*1024);val f=File.createTempFile("upload-",".apk",ctx.cacheDir);try{val info=withContext(Dispatchers.IO){f.writeBytes(raw);verifiedApk(ctx,f)};val code=if(Build.VERSION.SDK_INT>=28)info.longVersionCode else info.versionCode.toLong();goldHttp("/apk/upload?confirm=true&version_code=$code&version_name=${enc(info.versionName.orEmpty())}&notes=${enc(notes)}",token,raw=raw);uploadFile=null;latest()}finally{f.delete()}}}}){Text("Опубликовать")}},dismissButton={TextButton(enabled=!busy,onClick={uploadFile=null}){Text("Отмена")}})}
}
