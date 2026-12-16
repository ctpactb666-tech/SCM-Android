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
    fun permission(ctx:Context)=ctx.packageManager.canRequestPackageInstalls()
    fun openPermission(ctx:Context) { ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:${ctx.packageName}"))) }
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
        ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL,"Обновления SCM Party",NotificationManager.IMPORTANCE_HIGH).apply{setShowBadge(false)})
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
