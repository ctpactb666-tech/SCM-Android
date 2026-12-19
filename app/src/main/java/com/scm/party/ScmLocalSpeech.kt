package com.scm.party

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import kotlinx.coroutines.*

@Composable
internal fun ScmLocalSpeech(audio:suspend ()->ByteArray,onText:((String)->Unit)?=null){
    val context=androidx.compose.ui.platform.LocalContext.current
    var pending by remember{mutableStateOf(false)}
    var transcript by remember{mutableStateOf("")}
    var failure by remember{mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    var job by remember{mutableStateOf<Job?>(null)}
    TextButton(enabled=!pending,onClick={
        if(transcript.isNotEmpty()){transcript="";return@TextButton}
        pending=true;failure=false
        job=scope.launch{
            try{
                check(android.os.Build.VERSION.SDK_INT>=33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context))
                val bytes=withContext(Dispatchers.IO){audio()}
                val result=withTimeoutOrNull(120000L){recognizeRecording(context,bytes)}
                transcript=checkNotNull(result).trim()
                check(transcript.isNotEmpty())
            }catch(e:CancellationException){throw e}catch(_:Exception){failure=true}finally{pending=false}
        }
    }){Text(if(pending)"Распознавание…" else if(transcript.isEmpty())"В текст" else "Скрыть текст")}
    if(pending)TextButton(onClick={job?.cancel()}){Text("Отмена")}
    if(failure)Text("Не удалось распознать речь. Нужны Android 13 или новее и локальная русская модель с поддержкой аудиофайлов.",style=MaterialTheme.typography.bodySmall)
    if(transcript.isNotEmpty()){
        androidx.compose.foundation.text.selection.SelectionContainer{Text(transcript,Modifier.heightIn(max=140.dp).verticalScroll(rememberScrollState()))}
        if(onText!=null)TextButton(onClick={onText(transcript)}){Text("Вставить в сообщение")}
    }
}

@android.annotation.TargetApi(33)
private suspend fun recognizeRecording(context:Context,bytes:ByteArray):String=coroutineScope{
    val recognizer=SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
    val result=CompletableDeferred<String>()
    try{
        val pipe=ParcelFileDescriptor.createPipe()
        val input=pipe[0]
        val output=ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])
        try{
            recognizer.setRecognitionListener(object:RecognitionListener{
                override fun onReadyForSpeech(params:Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB:Float) {}
                override fun onBufferReceived(buffer:ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults:Bundle?) {}
                override fun onEvent(eventType:Int,params:Bundle?) {}
                override fun onError(error:Int){result.complete("")}
                override fun onResults(results:Bundle?){
                    result.complete(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty())
                }
            })
            recognizer.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply{
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE,"ru-RU")
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE,input)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT,1)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE,16000)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING,android.media.AudioFormat.ENCODING_PCM_16BIT)
            })
            launch(Dispatchers.IO){
                try{output.use{if(scmVoicePeaks(bytes,pcm=it).isEmpty())result.complete("")}}
                catch(_:Exception){result.complete("")}
            }
            result.await()
        }finally{
            input.close()
            runCatching{output.close()}
        }
    }finally{recognizer.cancel();recognizer.destroy()}
}

@Composable internal fun ScmTranscriptButton(audio:suspend ()->ByteArray){
    var open by remember{mutableStateOf(false)}
    TextButton(onClick={open=true},modifier=Modifier.then(androidx.compose.ui.Modifier.width(38.dp)),contentPadding=androidx.compose.foundation.layout.PaddingValues(0.dp)){Text("→A")}
    if(open)AlertDialog(onDismissRequest={open=false},title={Text("Голосовое сообщение")},text={
        androidx.compose.foundation.layout.Column{ScmLocalSpeech(audio=audio)}
    },confirmButton={TextButton(onClick={open=false}){Text("Закрыть")}})
}
