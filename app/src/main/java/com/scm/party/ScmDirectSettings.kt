package com.scm.party

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** Device-local transfer preferences. Transport must enforce these before automatic receiving. */
internal class ScmDirectPreferences(context:Context){
    private val prefs=context.getSharedPreferences("scm_direct_transfer_v1",Context.MODE_PRIVATE)
    enum class Kind{PHOTO,VIDEO,AUDIO,FILE}
    fun autoDownload(kind:Kind,unmetered:Boolean):Boolean=prefs.getBoolean("auto_${unmetered}_${kind.name}",unmetered||kind==Kind.PHOTO||kind==Kind.AUDIO)
    fun setAutoDownload(kind:Kind,unmetered:Boolean,value:Boolean){prefs.edit().putBoolean("auto_${unmetered}_${kind.name}",value).apply()}
    fun gallery(kind:Kind):Boolean=kind in listOf(Kind.PHOTO,Kind.VIDEO)&&prefs.getBoolean("gallery_${kind.name}",false)
    fun setGallery(kind:Kind,value:Boolean){require(kind==Kind.PHOTO||kind==Kind.VIDEO);prefs.edit().putBoolean("gallery_${kind.name}",value).apply()}
    fun background():Boolean=prefs.getBoolean("background",true)
    fun setBackground(value:Boolean){prefs.edit().putBoolean("background",value).apply()}
}
@Composable internal fun ScmDirectSettings(onBack:()->Unit){
    val ctx=LocalContext.current
    val prefs=remember(ctx){ScmDirectPreferences(ctx)}
    val kinds=listOf(ScmDirectPreferences.Kind.PHOTO to "Фотографии",ScmDirectPreferences.Kind.VIDEO to "Видео",ScmDirectPreferences.Kind.AUDIO to "Аудио и голосовые",ScmDirectPreferences.Kind.FILE to "Документы и файлы")
    Dialog(onDismissRequest=onBack,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background){
            Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp)){
                Row(verticalAlignment=Alignment.CenterVertically){
                    TextButton(onClick=onBack){Text("Назад")}
                    Text("Данные и память",style=MaterialTheme.typography.titleLarge)
                }
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    Text("SCM Direct · Личные переписки",style=MaterialTheme.typography.titleMedium)
                    Text("Выбор сохраняется на устройстве. Автоматическая передача и экспорт заработают после подключения SCM Direct.",style=MaterialTheme.typography.bodySmall)
                    listOf(true to "Wi-Fi без тарификации",false to "Мобильная и тарифицируемая сеть").forEach{(unmetered,label)->
                        ScmCard(Modifier.fillMaxWidth()){
                            Column(Modifier.padding(12.dp)){
                                Text(label,style=MaterialTheme.typography.titleMedium)
                                kinds.forEach{(kind,name)->
                                    var enabled by remember(kind,unmetered){mutableStateOf(prefs.autoDownload(kind,unmetered))}
                                    ScmDirectToggle(name,enabled){enabled=it;prefs.setAutoDownload(kind,unmetered,it)}
                                }
                            }
                        }
                    }
                    ScmCard(Modifier.fillMaxWidth()){
                        Column(Modifier.padding(12.dp)){
                            Text("Сохранение в галерею",style=MaterialTheme.typography.titleMedium)
                            kinds.take(2).forEach{(kind,name)->
                                var enabled by remember(kind){mutableStateOf(prefs.gallery(kind))}
                                ScmDirectToggle(name,enabled){enabled=it;prefs.setGallery(kind,it)}
                            }
                            Text("Копии в галерее находятся вне защищённого хранилища SCM.",style=MaterialTheme.typography.bodySmall)
                        }
                    }
                    ScmCard(Modifier.fillMaxWidth()){
                        Column(Modifier.padding(12.dp)){
                            var enabled by remember{mutableStateOf(prefs.background())}
                            ScmDirectToggle("Фоновая передача",enabled){enabled=it;prefs.setBackground(it)}
                            Text("Без квот SCM. Доступность зависит от памяти, сети и ограничений Android.",style=MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}
@Composable private fun ScmDirectToggle(label:String,enabled:Boolean,onChange:(Boolean)->Unit){
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically){
        Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
        Switch(checked=enabled,onCheckedChange=onChange)
    }
}
