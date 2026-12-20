package com.scm.party

import android.content.Context
import java.io.File
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import okhttp3.OkHttpClient
import okhttp3.Request

/** A single shared installation in private, non-backed-up storage. No audio in HTTP requests. */
internal object ScmRussianSpeech {
    private const val NAME="vosk-model-small-ru-0.22"
    private const val SHA="961d5ff98a17f4aa6de69864d0aa71fa5bac682301d2b5d17a3f24c5c99a46d4"
    private val lock=Mutex()
    private val http by lazy{OkHttpClient.Builder().followSslRedirects(false).readTimeout(45,java.util.concurrent.TimeUnit.SECONDS).build()}
    private fun root(ctx:Context)=File(ctx.noBackupFilesDir,NAME)
    fun ready(ctx:Context)=File(root(ctx),"installed").isFile

    private val sources=listOf(
        "https://alphacephei.com/vosk/models/$NAME.zip",
        "https://github.com/BartekReterski/VoskModels/releases/download/v1/$NAME.zip",
        "https://huggingface.co/rhasspy/vosk-models/resolve/e7ac2109d134b5f2404ba95389b2fb51916d4cab/ru/$NAME.zip"
    )
    private suspend fun copyVerified(input:java.io.InputStream,archive:File,progress:(Int)->Unit){
        val sha=MessageDigest.getInstance("SHA-256")
        var size=0L
        archive.outputStream().use{output->
            val buf=ByteArray(65536)
            while(true){
                currentCoroutineContext().ensureActive()
                val count=input.read(buf)
                if(count<0)break
                size+=count
                require(size<=50000000)
                sha.update(buf,0,count)
                output.write(buf,0,count)
                progress((size*100/46236750L).toInt().coerceIn(0,99))
            }
        }
        require(sha.digest().joinToString(""){"%02x".format(it.toInt() and 255)}==SHA){"Не совпала контрольная сумма модели"}
    }
    suspend fun install(ctx:Context,source:android.net.Uri?=null,progress:(Int)->Unit)=withContext(Dispatchers.IO){
        lock.withLock{
            if(ready(ctx))return@withLock
            val base=ctx.noBackupFilesDir
            val archive=File(base,"speech.zip.part")
            val temp=File(base,"speech-stage")
            temp.deleteRecursively()
            archive.delete()
            require(base.usableSpace>180L*1024*1024){"Освободите 180 МБ для установки модели."}
            try{
                if(source!=null){
                    require(source.scheme=="content")
                    requireNotNull(ctx.contentResolver.openInputStream(source)).use{copyVerified(it,archive,progress)}
                }else{
                    for((index,url) in sources.withIndex()){
                        ensureActive()
                        progress(if(index==0)0 else -2)
                        try{
                            val request=Request.Builder().url(url).build()
                            http.newCall(request).execute().use{response->
                                check(response.isSuccessful){"HTTP "+response.code}
                                requireNotNull(response.body).byteStream().use{copyVerified(it,archive,progress)}
                            }
                            break
                        }catch(e:CancellationException){throw e}
                        catch(e:Exception){if(index==sources.lastIndex)throw e}
                    }
                }
                progress(100)
                temp.mkdirs()
                var expanded=0L
                ZipInputStream(archive.inputStream().buffered()).use{zip->
                    val buf=ByteArray(65536)
                    while(true){
                        val entry=zip.nextEntry?:break
                        if(entry.isDirectory)continue
                        check(entry.name.startsWith("$NAME/"))
                        val file=File(temp,entry.name.removePrefix("$NAME/")).canonicalFile
                        check(file.path.startsWith(temp.canonicalPath+File.separator))
                        file.parentFile?.mkdirs()
                        file.outputStream().use{out->
                            while(true){
                                ensureActive()
                                val count=zip.read(buf)
                                if(count<0)break
                                expanded+=count
                                check(expanded<=130000000)
                                out.write(buf,0,count)
                            }
                        }
                    }
                }
                check(File(temp,"am/final.mdl").isFile&&File(temp,"graph/Gr.fst").isFile)
                File(temp,"installed").writeText(SHA)
                root(ctx).deleteRecursively()
                check(temp.renameTo(root(ctx)))
            }finally{archive.delete();temp.deleteRecursively()}
        }
    }

    suspend fun recognize(ctx:Context,bytes:ByteArray):String=withContext(Dispatchers.Default){
        lock.withLock{
            val job=currentCoroutineContext()
            val words=mutableListOf<String>()
            fun append(json:String){JSONObject(json).optString("text").trim().takeIf{it.isNotBlank()}?.let{words.add(it)}}
            Model(root(ctx).absolutePath).use{model->
                Recognizer(model,16000f).use{rec->
                    val sink=object:OutputStream(){
                        override fun write(b:Int){error("Expected PCM blocks")}
                        override fun write(b:ByteArray,off:Int,len:Int){
                            job.ensureActive()
                            val data=if(off==0)b else b.copyOfRange(off,off+len)
                            if(rec.acceptWaveForm(data,len))append(rec.result)
                        }
                    }
                    val decoded=scmVoicePeaks(bytes,pcm=sink)
                    job.ensureActive()
                    check(decoded.isNotEmpty())
                    append(rec.finalResult)
                }
            }
            words.joinToString(" ")
        }
    }
}
