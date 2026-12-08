package com.scm.party

import android.Manifest
import androidx.core.content.ContextCompat
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

internal object ScmUpdates {
    private const val MAX = 100L * 1024 * 1024
    private const val CHANNEL = "scm_updates_v1"
    private fun flags() = if(Build.VERSION.SDK_INT>=28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    private fun code(info:PackageInfo):Long = if(Build.VERSION.SDK_INT>=28) info.longVersionCode else info.versionCode.toLong()
    fun installed(ctx:Context):Long = code(ctx.packageManager.getPackageInfo(ctx.packageName,0))
    fun version(ctx:Context):String = ctx.packageManager.getPackageInfo(ctx.packageName,0).versionName.orEmpty()
    private fun hex(bytes:ByteArray)=bytes.joinToString(""){"%02x".format(it.toInt() and 255)}
    private fun signers(info:PackageInfo):Set<String> {
        val signatures=if(Build.VERSION.SDK_INT>=28) info.signingInfo?.apkContentsSigners else info.signatures
        return signatures.orEmpty().map{hex(MessageDigest.getInstance("SHA-256").digest(it.toByteArray()))}.toSet()
    }
    suspend fun latest(ctx:Context):JSONObject? = request("/updates/latest").optJSONObject("release")?.takeIf { it.optLong("code")>installed(ctx) }
    fun permission(ctx:Context)=ctx.packageManager.canRequestPackageInstalls()
    fun openPermission(ctx:Context) { ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:${ctx.packageName}"))) }
    private fun checked(ctx:Context,file:File,release:JSONObject):Boolean {
        if(!file.isFile || file.length()!=release.optLong("size"))return false
        val hash=MessageDigest.getInstance("SHA-256")
        file.inputStream().use{input->val b=ByteArray(65536);while(true){val n=input.read(b);if(n<0)break;hash.update(b,0,n)}}
        if(hex(hash.digest())!=release.optString("sha256"))return false
        val info=ctx.packageManager.getPackageArchiveInfo(file.absolutePath,flags())?:return false
        val current=ctx.packageManager.getPackageInfo(ctx.packageName,flags())
        val signer=signers(current)
        return info.packageName==ctx.packageName && code(info)==release.optLong("code") && code(info)>code(current) &&
            signer.size==1 && signer==signers(info) && signer.single()==release.optString("signer")
    }
    suspend fun download(ctx:Context,release:JSONObject,token:String?=null,progress:(Int)->Unit):File = withContext(Dispatchers.IO) {
        val code=release.getLong("code");val size=release.getLong("size");val sha=release.getString("sha256")
        require(code>installed(ctx) && size in 1..MAX && sha.matches(Regex("[a-f0-9]{64}"))) { "Неверные данные обновления" }
        val dir=File(ctx.cacheDir,"updates").apply{mkdirs()};val dest=File(dir,"$sha.apk")
        if(checked(ctx,dest,release)){progress(100);return@withContext dest}
        val temp=File.createTempFile("incoming-",".apk",dir)
        val conn=URL("$SERVER/updates/apk/$code").openConnection() as HttpsURLConnection
        try {
            conn.instanceFollowRedirects=false;conn.connectTimeout=15000;conn.readTimeout=60000
            token?.let{conn.setRequestProperty("Authorization","Bearer $it")}
            if(conn.responseCode!=200)throw ApiError(conn.responseCode)
            var total=0L
            conn.inputStream.use{input->temp.outputStream().use{out->val buf=ByteArray(65536);while(true){val n=input.read(buf);if(n<0)break;total+=n;require(total<=size);out.write(buf,0,n);progress((100*total/size).toInt())}}}
            require(checked(ctx,temp,release)){"Подпись, версия или контрольная сумма не совпадает"}
            require(temp.renameTo(dest)){"Не удалось сохранить обновление"};dest
        } finally {conn.disconnect();temp.delete()}
    }
    suspend fun install(ctx:Context,file:File,release:JSONObject,token:String?=null) {
        // Recheck publication/revocation before handing the APK to Android.
        val actual=if(token==null) latest(ctx) else {
            val list=request("/updates/admin",token).getJSONArray("releases")
            (0 until list.length()).map{list.getJSONObject(it)}.firstOrNull{it.optLong("code")==release.optLong("code") && it.optString("state")!="revoked"}
        }
        require(actual?.optString("sha256")==release.optString("sha256")){"Выпуск отозван или заменён"}
        require(withContext(Dispatchers.IO){checked(ctx,file,release)}){"APK не прошёл проверку"}
        require(permission(ctx)){"Разрешите установку обновлений в настройках Android"}
        val uri=FileProvider.getUriForFile(ctx,"${ctx.packageName}.files",file)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }
    suspend fun upload(ctx:Context,uri:Uri,token:String,notes:String):JSONObject=withContext(Dispatchers.IO){
        val conn=URL("$SERVER/updates/upload").openConnection() as HttpsURLConnection
        try {
            conn.instanceFollowRedirects=false;conn.connectTimeout=15000;conn.readTimeout=180000;conn.requestMethod="POST";conn.doOutput=true
            conn.setChunkedStreamingMode(65536);conn.setRequestProperty("Authorization","Bearer $token");conn.setRequestProperty("Content-Type","application/octet-stream")
            val encodedNotes=android.util.Base64.encodeToString(notes.toByteArray(Charsets.UTF_8),android.util.Base64.NO_WRAP)
            require(encodedNotes.length<=7000){"Слишком длинное описание изменений"}
            conn.setRequestProperty("X-Release-Notes",encodedNotes)
            var total=0L
            ctx.contentResolver.openInputStream(uri)?.use{input->conn.outputStream.use{out->val b=ByteArray(65536);while(true){val n=input.read(b);if(n<0)break;total+=n;require(total<=MAX){"APK больше 100 МБ"};out.write(b,0,n)}}}?:error("Не удалось открыть APK")
            if(conn.responseCode !in 200..299)throw ApiError(conn.responseCode,runCatching{JSONObject(conn.errorStream.bufferedReader().use{it.readText()}).optString("error")}.getOrDefault(""))
            JSONObject(conn.inputStream.bufferedReader().use{it.readText()})
        }finally{conn.disconnect()}
    }
    fun periodic(ctx:Context){
        val work=PeriodicWorkRequestBuilder<ScmUpdateWorker>(15,TimeUnit.MINUTES).setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork("scm_update_periodic",ExistingPeriodicWorkPolicy.KEEP,work)
    }
    fun enqueue(ctx:Context){
        val work=OneTimeWorkRequestBuilder<ScmUpdateWorker>().setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork("scm_update_check",ExistingWorkPolicy.KEEP,work)
    }
    fun notify(ctx:Context,release:JSONObject){
        if(!ScmNotifications.allowed(ctx))return
        if(Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return
        val prefs=ctx.getSharedPreferences("scm_update",Context.MODE_PRIVATE);val code=release.optLong("code")
        if(prefs.getLong("notified",0)>=code)return
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL,"Обновления SCM Party",NotificationManager.IMPORTANCE_HIGH))
        val pending=PendingIntent.getActivity(ctx,702,Intent(ctx,MainActivity::class.java).putExtra("scm_open_updates",true),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try {
            NotificationManagerCompat.from(ctx).notify(702,NotificationCompat.Builder(ctx,CHANNEL).setSmallIcon(R.drawable.ic_scm_notification).setContentTitle("Вышло обновление SCM Party!").setContentText("Версия ${release.optString("version")} · Обновить приложение").setContentIntent(pending).setAutoCancel(true).build())
            prefs.edit().putLong("notified",code).apply()
        } catch (_: SecurityException) { /* Permission can be revoked while posting. Do not mark delivered. */ }
    }
}
class ScmUpdateWorker(ctx:Context,params:WorkerParameters):Worker(ctx,params){
    override fun doWork():Result=try{
        val token=goldVault(applicationContext).read()
        val release=if(token==null)null else runBlocking{latestRelease(token)}
        if(release!=null)ScmUpdates.notify(applicationContext,JSONObject().put("code",release.code).put("version",release.name))
        else NotificationManagerCompat.from(applicationContext).cancel(702)
        Result.success()
    }catch(_:Exception){Result.retry()}
}
