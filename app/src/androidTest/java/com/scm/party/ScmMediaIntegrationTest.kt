package com.scm.party

import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Test
import java.io.File

class ScmMediaIntegrationTest {
 @Test fun liveDelivery()=runBlocking{
    val ctx=InstrumentationRegistry.getInstrumentation().targetContext
    val a=ScmDirectCrypto.load(ScmPrivateVault(ctx,1191))
    val b=ScmDirectCrypto.load(ScmPrivateVault(ctx,1192))
    val one="a".repeat(64)
    val two="b".repeat(64)
    val left=ScmLivePipe("a".repeat(43),1192,one,DirectPeer(two,b.bundle),a)
    val right=ScmLivePipe("b".repeat(43),1191,two,DirectPeer(one,a.bundle),b)
    try{
        withTimeout(45000){
            awaitAll(async{left.connect()},async{right.connect()})
            val bytes=ByteArray(262144){it.toByte()}
            repeat(8){index->
                left.send(JSONObject().put("action","block").put("id","file").put("offset",index*262144).put("data",bytes.direct64()))
                val received=checkNotNull(right.read())
                check(received.getString("data").directBytes().contentEquals(bytes))
                right.send(JSONObject().put("action","delivered").put("nonce","n$index"))
                check(left.read()?.getString("nonce")=="n$index")
            }
        }
        android.util.Log.i("Check316","Forwarded and verified 2 MiB via paired sockets")
    }finally{left.close();right.close()}
    Unit
 }
 @Test fun compression()=runBlocking{
    val inst=InstrumentationRegistry.getInstrumentation()
    val ctx=inst.targetContext
    val file=File(ctx.cacheDir,"export-test.mp4")
    inst.context.assets.open("sample.mp4").use{input->file.outputStream().use{input.copyTo(it)}}
    val result=checkNotNull(compactVideo(ctx,android.net.Uri.fromFile(file),file.length()){})
    try{
        check(result.length() in 1 until file.length())
        val retriever=android.media.MediaMetadataRetriever()
        try{
            retriever.setDataSource(result.absolutePath)
            check(retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)=="yes")
            check(retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)=="yes")
        }finally{retriever.release()}
        android.util.Log.i("Check316","H264 + audio: "+file.length()+" -> "+result.length())
    }finally{result.delete();file.delete()}
    Unit
 }
 @Test fun speech()=runBlocking{
    val inst=InstrumentationRegistry.getInstrumentation()
    val ctx=inst.targetContext
    ScmRussianSpeech.install(ctx){}
    val transcript=ScmRussianSpeech.recognize(ctx,inst.context.assets.open("test.m4a").use{it.readBytes()})
    check(transcript.isNotBlank())
    android.util.Log.i("Check316","Synthetic speech: $transcript")
    Unit
 }
}
