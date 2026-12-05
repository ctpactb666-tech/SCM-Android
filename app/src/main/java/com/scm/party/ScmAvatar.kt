package com.scm.party

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.MessageDigest
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URL
import javax.net.ssl.HttpsURLConnection

private val avatarRefPattern = Regex("[0-9a-f]{32}")
internal fun JSONObject.avatarRef(): String? = optString("avatar_ref").takeIf { avatarRefPattern.matches(it) }

private fun java.io.InputStream.readBounded(max: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(32768)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        require(out.size() + count <= max) { "Изображение слишком большое" }
        out.write(buffer, 0, count)
    }
    return out.toByteArray()
}

private suspend fun avatarRequest(token: String, method: String, ref: String? = null, bytes: ByteArray? = null): ByteArray = withContext(Dispatchers.IO) {
    require(ref == null || avatarRefPattern.matches(ref))
    val connection = URL(SERVER + "/avatar" + (ref?.let { "/$it" } ?: "")).openConnection() as HttpsURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.connectTimeout = 12000
        connection.readTimeout = 20000
        connection.requestMethod = method
        connection.setRequestProperty("Authorization", "Bearer $token")
        if (bytes != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/octet-stream")
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.outputStream.use { it.write(bytes) }
        }
        val status = connection.responseCode
        if (status !in 200..299) {
            val detail = runCatching { connection.errorStream?.use { JSONObject(it.readBounded(8192).toString(Charsets.UTF_8)).optString("error") } }.getOrNull().orEmpty()
            throw ApiError(status, detail.take(300))
        }
        connection.inputStream.use { it.readBounded(128 * 1024) }
    } finally { connection.disconnect() }
}

private suspend fun setAvatar(context: Context, token: String, uri: Uri): JSONObject {
    val raw = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(uri)?.use { it.readBounded(10 * 1024 * 1024) } ?: error("Не удалось открыть фотографию")
    }
    return JSONObject(avatarRequest(token, "POST", bytes = raw).toString(Charsets.UTF_8))
}

/** Versioned, private avatar cache, shared by every avatar in the authenticated session.
 * The server issues a new avatar_ref on replacement; unchanged images are never re-fetched.
 * Do not persist bearer credentials, expose images outside app storage, or back them up. */
internal object ScmAvatarCache {
    private const val DISK_LIMIT=64L*1024*1024
    private val locks=Array(32){Mutex()}
    private val diskLock=Any()
    private val memory=object:android.util.LruCache<String,Bitmap>(12*1024*1024){
        override fun sizeOf(key:String,value:Bitmap)=value.allocationByteCount
    }
    private fun sessionKey(token:String)=MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it.toInt() and 255)}
    private fun root(ctx:Context)=File(ctx.noBackupFilesDir,"scm_avatars_v2")
    private fun legacyRoot(ctx:Context)=File(ctx.noBackupFilesDir,"scm_avatars_v1")
    private fun decode(raw:ByteArray):Bitmap?{
        val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
        BitmapFactory.decodeByteArray(raw,0,raw.size,bounds)
        if(bounds.outWidth<=0||bounds.outHeight<=0)return null
        var sample=1
        while(maxOf(bounds.outWidth,bounds.outHeight)/sample>512)sample*=2
        return BitmapFactory.decodeByteArray(raw,0,raw.size,BitmapFactory.Options().apply{inSampleSize=sample})
    }
    private fun trim(root:File){
        val entries=root.walkTopDown().filter{it.isFile&&it.name.endsWith(".img")}.sortedBy{it.lastModified()}.toList()
        var bytes=entries.sumOf{it.length()}
        for(file in entries){if(bytes<=DISK_LIMIT)break;val length=file.length();if(file.delete())bytes-=length}
    }
    suspend fun load(ctx:Context,token:String,ref:String):Bitmap? {
        require(avatarRefPattern.matches(ref))
        return cached(ctx,token,ref,128*1024,{TokenVault(ctx).read()==token}){avatarRequest(token,"GET",ref)}
    }
    suspend fun loadGold(ctx:Context,token:String,version:String,fetch:suspend ()->ByteArray?):Bitmap? {
        require(avatarRefPattern.matches(version))
        return cached(ctx,token,"gold_"+version,256*1024,{goldVault(ctx).read()==token},fetch)
    }
    private suspend fun cached(ctx:Context,token:String,ref:String,maxBytes:Int,sessionValid:()->Boolean,fetch:suspend ()->ByteArray?):Bitmap?=withContext(Dispatchers.IO){
        val namespace=sessionKey(token)
        val cacheKey="$namespace:$ref"
        val lock=locks[(cacheKey.hashCode() and Int.MAX_VALUE)%locks.size]
        lock.withLock{
            if(!sessionValid())return@withLock null
            memory.get(cacheKey)?.let{return@withLock it}
            val dir=File(root(ctx),namespace)
            val file=File(dir,"$ref.img")
            val local=synchronized(diskLock){
                if(legacyRoot(ctx).exists())legacyRoot(ctx).deleteRecursively()
                if(file.isFile&&file.length() in 1L..(maxBytes.toLong()*2+256)){
                    val decoded=runCatching{
                        val encoded=ScmCacheCipher.open(file.readText(),"avatar-v2:$cacheKey")
                        val raw=android.util.Base64.decode(encoded,android.util.Base64.NO_WRAP)
                        require(raw.size in 1..maxBytes)
                        decode(raw)
                    }.getOrNull()
                    if(decoded!=null)file.setLastModified(System.currentTimeMillis())else android.util.AtomicFile(file).delete()
                    decoded
                }else null
            }
            if(local!=null){
                synchronized(diskLock){if(!sessionValid())return@withLock null;memory.put(cacheKey,local)}
                return@withLock local
            }
            val raw=fetch()?:return@withLock null
            if(raw.isEmpty()||raw.size>maxBytes)return@withLock null
            val photo=decode(raw)?:return@withLock null
            synchronized(diskLock){
                // If the user logged out while the network request was running, do not restore the cache.
                if(!sessionValid())return@withLock null
                runCatching{
                    dir.mkdirs()
                    val encoded=ScmCacheCipher.seal(android.util.Base64.encodeToString(raw,android.util.Base64.NO_WRAP),"avatar-v2:$cacheKey")
                    val atomic=android.util.AtomicFile(file)
                    val stream=atomic.startWrite()
                    try{stream.write(encoded.toByteArray(Charsets.UTF_8));atomic.finishWrite(stream)}catch(e:Exception){atomic.failWrite(stream);throw e}
                    file.setLastModified(System.currentTimeMillis())
                    trim(root(ctx))
                }
                memory.put(cacheKey,photo)
            }
            photo
        }
    }
    fun clear(ctx:Context){
        synchronized(diskLock){memory.evictAll();root(ctx).deleteRecursively();legacyRoot(ctx).deleteRecursively()}
    }
}

@Composable
internal fun ScmAvatar(token: String?, ref: String?, size: Dp = 40.dp, fallback: Int = R.drawable.ic_scm_profile) {
    val context=LocalContext.current
    key(token, ref) {
        val bitmap by produceState<Bitmap?>(null) {
            if (token != null && ref != null && avatarRefPattern.matches(ref)) {
                try {
                    value = ScmAvatarCache.load(context.applicationContext,token,ref)
                } catch (e: CancellationException) { throw e } catch (_: Exception) { value = null }
            }
        }
        val c = MaterialTheme.colorScheme
        Box(Modifier.size(size).clip(CircleShape).background(c.secondaryContainer).border(1.dp,c.secondary,CircleShape), contentAlignment=Alignment.Center) {
            val photo = bitmap
            if (photo != null) Image(photo.asImageBitmap(), "Аватар пользователя", Modifier.fillMaxSize(), contentScale=ContentScale.Crop)
            else Image(painterResource(fallback), null, Modifier.size(size * .72f))
        }
    }
}

@Composable
internal fun AvatarSettings(token: String, currentRef: String?, onChanged: suspend () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null && !busy) {
            busy = true; error = ""
            scope.launch {
                try { setAvatar(context,token,uri); onChanged() }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = if (e is ApiError) e.detail.ifBlank { "Не удалось сохранить аватар" } else e.message?.take(160) ?: "Не удалось загрузить фото" }
                finally { busy = false }
            }
        }
    }
    ScmOutline(enabled=!busy,onClick={gallery.launch("image/*")}) { Text(if(currentRef == null) "Выбрать аватар из галереи" else "Заменить аватар") }
    if (currentRef != null) TextButton(enabled=!busy,onClick={confirm=true}) { Text(scmTr("Удалить аватар")) }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
    Text(scmTr("JPEG, PNG или WebP · до 10 МБ и 24 Мп. Фото обрезается до квадрата."),style=MaterialTheme.typography.bodySmall)
    if (confirm) ScmDialog(onDismissRequest={confirm=false},title={Text(scmTr("Удалить аватар?"))},text={Text(scmTr("Вместо фотографии будет показан стандартный значок SCM."))},confirmButton={TextButton(enabled=!busy,onClick={
        confirm=false; busy=true; error=""
        scope.launch {
            try { avatarRequest(token,"DELETE"); onChanged() }
            catch(e:CancellationException){throw e}
            catch(e:Exception){error="Не удалось удалить аватар. Обновите профиль и повторите."}
            finally{busy=false}
        }
    }){Text(scmTr("Удалить"))}},dismissButton={TextButton(onClick={confirm=false}){Text(scmTr("Отмена"))}})
}
