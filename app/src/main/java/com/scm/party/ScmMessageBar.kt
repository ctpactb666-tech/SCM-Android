package com.scm.party

import androidx.compose.foundation.*
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.*

@Composable internal fun RowScope.ScmMessageBar(text:String,change:(String)->Unit,enabled:Boolean,attach:(()->Unit)?,caption:Boolean,emoji:Boolean,setEmoji:(Boolean)->Unit){
    var field by remember{mutableStateOf(TextFieldValue(text,TextRange(text.length)))}
    val value=if(field.text==text)field else TextFieldValue(text,TextRange(text.length))
    val keyboard=LocalSoftwareKeyboardController.current
    val accent=MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.weight(1f)){
        if(emoji){
            val scope=rememberCoroutineScope()
            val groups=listOf(
                "😀 😃 😄 😁 😆 😅 😂 🤣 😊 😇 🙂 🙃 😉 😌 😍 🥰 😘 😋 😛 😜 🤪 🤨 🧐 🤓 😎 🥳 🤩 🥹 😏 😒 😞 😔 😢 😭 😤 😠 😡 🤯 🥶 😱 🤗 🤔 🤫 😴 🤤 🤮 🤧 🤑 🤠 😈 👻 💀 🤖",
                "👍 👎 👏 🙌 🤝 🙏 ✌️ 🤞 🤟 🤘 🤙 👌 🤌 💪 👋 🫶 👊 ✊ ☝️ 👀 👑 🫡 👨 👩 👶 🧑‍💻 👮 🕵️ 🧙 🧛",
                "❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 💕 💞 💘 💖 💝 💋 🔥 🎉 ✨ 💯 ✅ ❌ ⚠️ 💬 📣 📌 🎵 💤",
                "🐶 🐱 🐭 🐰 🦊 🐻 🐼 🐨 🐯 🦁 🐸 🐵 🦄 🐝 🦋 🌹 🌻 🌲 🍀 ☀️ 🌙 ⭐ 🌈 ❄️ ⚡",
                "🎬 🎥 🎧 🎤 🎮 🎲 🎯 🏆 ⚽ 🏀 🎱 🃏 ♠️ ♥️ ♦️ ♣️ 🚗 ✈️ 🏙️ 🏠 🥇 🥈 🥉 🍎 🍕 ☕ 🍰"
            )
            val pager=androidx.compose.foundation.pager.rememberPagerState(pageCount={groups.size})
            Surface(shape=RoundedCornerShape(18.dp),color=MaterialTheme.colorScheme.surfaceVariant){
                Column{
                    Row(Modifier.fillMaxWidth()){
                        groups.forEachIndexed{i,g->TextButton(onClick={scope.launch{pager.animateScrollToPage(i)}},modifier=Modifier.weight(1f).background(if(i==pager.currentPage)MaterialTheme.colorScheme.primary.copy(alpha=.16f) else Color.Transparent,CircleShape),contentPadding=PaddingValues(0.dp)){Text(g.substringBefore(' '),fontSize=19.sp)}}
                        TextButton(onClick={
                            val end=value.selection.max
                            val start=if(value.selection.collapsed&&end>0)Character.offsetByCodePoints(text,end,-1)else value.selection.min
                            val next=text.removeRange(start,end)
                            field=TextFieldValue(next,TextRange(start));change(next)
                        },modifier=Modifier.weight(1f),contentPadding=PaddingValues(0.dp)){Text("⌫")}
                    }
                    androidx.compose.foundation.pager.HorizontalPager(state=pager,modifier=Modifier.fillMaxWidth().height(170.dp)){group->
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())){
                        groups[group].split(" ").chunked(7).forEach{line->
                            Row(Modifier.fillMaxWidth()){
                                repeat(7){i->
                                    val item=line.getOrNull(i)
                                    if(item==null)Spacer(Modifier.weight(1f))
                                    else Box(Modifier.weight(1f).height(42.dp).clickable(enabled){
                                        val next=text.replaceRange(value.selection.min,value.selection.max,item)
                                        if(next.length<=16000){field=TextFieldValue(next,TextRange(value.selection.min+item.length));change(next)}
                                    },contentAlignment=Alignment.Center){Text(item,fontSize=23.sp)}
                                }
                            }
                        }
                    }}
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface,RoundedCornerShape(24.dp)).heightIn(min=44.dp),verticalAlignment=Alignment.CenterVertically){
            IconButton(onClick={if(!emoji)keyboard?.hide();setEmoji(!emoji)},modifier=Modifier.size(42.dp)){
                Canvas(Modifier.size(23.dp).semantics{contentDescription="Эмодзи"}){
                    drawCircle(accent,style=Stroke(1.7.dp.toPx()))
                    for(x in listOf(.34f,.66f))drawCircle(accent,1.3.dp.toPx(),Offset(size.width*x,size.height*.37f))
                    drawArc(accent,15f,150f,false,Offset(size.width*.24f,size.height*.34f),Size(size.width*.52f,size.height*.42f),style=Stroke(1.6.dp.toPx(),cap=StrokeCap.Round))
                }
            }
            BasicTextField(value,{v->if(v.text.length<=16000){field=v;change(v.text)}},Modifier.weight(1f).padding(vertical=9.dp),
                enabled=enabled,textStyle=MaterialTheme.typography.bodyLarge.copy(color=MaterialTheme.colorScheme.onSurface),cursorBrush=SolidColor(MaterialTheme.colorScheme.primary),maxLines=5,
                decorationBox={inner->Box{if(text.isEmpty())Text(if(caption)"Подпись" else "Сообщение",color=accent,maxLines=1);inner()}})
            if(attach!=null)IconButton(enabled=enabled,onClick=attach,modifier=Modifier.size(43.dp)){
                Canvas(Modifier.size(24.dp).semantics{contentDescription="Прикрепить"}){
                    val k=size.width/24f
                    val path=Path().apply{
                        moveTo(20*k,11*k);lineTo(11*k,20*k)
                        cubicTo(4*k,27*k,-3*k,17*k,3*k,12*k);lineTo(13*k,2.5f*k)
                        cubicTo(18*k,-2*k,24*k,4*k,19*k,9*k);lineTo(9*k,18*k)
                        cubicTo(6*k,21*k,3*k,17*k,6*k,14*k);lineTo(15*k,5.5f*k)
                    }
                    drawPath(path,accent,style=Stroke(1.75.dp.toPx(),cap=StrokeCap.Round))
                }
            }
        }
    }
}

@Composable internal fun ScmAttachmentTray(drafts:ScmDirectDraft,entries:List<ScmDirectDraft.Entry>,remove:(ScmDirectDraft.Entry)->Unit){
    LazyRow(Modifier.fillMaxWidth().padding(6.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){
        items(entries){file->
            Box(Modifier.size(88.dp).background(MaterialTheme.colorScheme.surfaceVariant,RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center){
                if(file.mime.startsWith("image/")||file.mime.startsWith("video/"))ScmDraftPreview(drafts,file)
                else Text(file.name,Modifier.padding(6.dp),maxLines=2,style=MaterialTheme.typography.labelSmall)
                IconButton(onClick={remove(file)},modifier=Modifier.align(Alignment.TopEnd).size(28.dp).background(Color.Black.copy(.65f),CircleShape)){Text("×",color=Color.White)}
            }
        }
    }
}
