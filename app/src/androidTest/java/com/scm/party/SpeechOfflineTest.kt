package com.scm.party
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import kotlinx.coroutines.runBlocking
class SpeechOfflineTest {
    @Test fun voice()=runBlocking {
        val inst=InstrumentationRegistry.getInstrumentation()
        val ctx=inst.targetContext
        ScmRussianSpeech.install(ctx){}
        check(ScmRussianSpeech.ready(ctx))
        val bytes=inst.context.assets.open("test.m4a").use{it.readBytes()}
        val words=ScmRussianSpeech.recognize(ctx,bytes)
        android.util.Log.i("SpeechCheck","Recognized synthetic audio: "+words)
        check(words.isNotBlank())
    }
}
