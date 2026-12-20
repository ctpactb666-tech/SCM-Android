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
    ScmSpeechPanel(false,audio,onText)
}

@Composable private fun ScmSpeechPanel(autoStart:Boolean,audio:suspend ()->ByteArray,onText:((String)->Unit)?=null){
    val context=androidx.compose.ui.platform.LocalContext.current
    var pending by remember{mutableStateOf(false)}
    var transcript by remember{mutableStateOf("")}
    var note by remember{mutableStateOf("")}
    var download by remember{mutableStateOf(false)}
    var progress by remember{mutableIntStateOf(-1)}
    val scope=rememberCoroutineScope()
    var job by remember{mutableStateOf<Job?>(null)}
    fun runSpeech(install:Boolean,source:android.net.Uri?=null){
        if(pending)return
        pending=true;note="";progress=-1;download=false
        job=scope.launch{
            try{
                if(install){
                    progress=0
                    try{ScmRussianSpeech.install(context,source){progress=it}}
                    catch(e:CancellationException){throw e}
                    catch(e:Exception){
                        note=if(e is IllegalArgumentException&&e.message?.contains("180 МБ")==true)"Освободите 180 МБ для установки модели." else if(source!=null)"Не удалось проверить ZIP. Нужен оригинальный vosk-model-small-ru-0.22.zip." else "Серверы модели недоступны или файл не прошёл проверку. Повторите или выберите скачанный ZIP."
                        download=true;return@launch
                    }finally{progress=-1}
                }
                val installed=withContext(Dispatchers.IO){ScmRussianSpeech.ready(context)}
                if(!installed&&android.os.Build.VERSION.SDK_INT<33){download=true;return@launch}
                val bytes=withContext(Dispatchers.IO){audio()}
                if(installed){
                    transcript=ScmRussianSpeech.recognize(context,bytes)
                    if(transcript.isBlank())note="Речь не разобрана. Возможно, запись слишком тихая."
                }else{
                    val text=try{
                        if(android.os.Build.VERSION.SDK_INT>=33&&SpeechRecognizer.isOnDeviceRecognitionAvailable(context))
                            withTimeoutOrNull(120000L){recognizeRecording(context,bytes)} else null
                    }catch(e:CancellationException){throw e}catch(_:Exception){null}
                    if(text.isNullOrBlank())download=true else transcript=text.trim()
                }
            }catch(e:CancellationException){throw e}
            catch(_:LinkageError){note="Распознавание недоступно для этого процессора."}
            catch(_:Exception){note="Не удалось прочитать запись или запустить распознавание."}
            finally{pending=false}
        }
    }
    val picker=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)runSpeech(true,uri)
    }
    LaunchedEffect(Unit){if(autoStart)runSpeech(false)}
    if(!download&&!pending)TextButton(onClick={if(transcript.isNotEmpty())transcript="" else runSpeech(false)}){
        Text(if(transcript.isEmpty())"В текст" else "Скрыть текст")
    }
    if(download){
        Text("Для распознавания на телефоне один раз скачайте русскую модель Vosk. Голосовые остаются на устройстве.",style=MaterialTheme.typography.bodyMedium)
        Button(onClick={runSpeech(true)}){Text("Скачать модель · 46 МБ")}
        TextButton(onClick={picker.launch(arrayOf("application/zip","application/x-zip-compressed","application/octet-stream"))}){Text("Установить из ZIP")}
    }
    if(pending){
        Text(when(progress){-2->"Подключаем резервный источник…";-1->"Распознавание…";100->"Установка модели…";else->"Загрузка модели · $progress%"})
        if(progress>=0)LinearProgressIndicator(progress={progress/100f})
        TextButton(onClick={job?.cancel()}){Text("Отмена")}
    }
    if(note.isNotEmpty())Text(note,style=MaterialTheme.typography.bodySmall)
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
        androidx.compose.foundation.layout.Column{ScmSpeechPanel(audio=audio,autoStart=true)}
    },confirmButton={TextButton(onClick={open=false}){Text("Закрыть")}})
}
