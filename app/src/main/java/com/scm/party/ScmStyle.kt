package com.scm.party

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

internal enum class ScmStyle(val label:String,val background:Color,val panel:Color,val accent:Color,val text:Color,val muted:Color,val own:Color){
    EMERALD("Gold Emerald",Color(0xFF04110B),Color(0xFF12372A),Color(0xFFFFEBA4),Color(0xFFF8F5EB),Color(0xFFCEDBD0),Color(0xFF215436)),
    WHITE("Белая",Color.White,Color(0xFFF1F3F4),Color(0xFF087F5B),Color(0xFF172321),Color(0xFF52625D),Color(0xFFDCF8C6)),
    VIOLET("Фиолетовая",Color(0xFF170E26),Color(0xFF302044),Color(0xFFD8B6FF),Color(0xFFF8F1FF),Color(0xFFD2C2E5),Color(0xFF523572)),
    GRAPHITE("Графитовая",Color(0xFF15171B),Color(0xFF282D35),Color(0xFFB7CFED),Color(0xFFF5F6F8),Color(0xFFBEC5D0),Color(0xFF36485F)),
    LIQUID_GLASS("SCM Liquid Glass",Color(0xFF102D28),Color(0xFF315D56),Color(0xFFE9F9EF),Color(0xFFF3FFF9),Color(0xFFC5DDD4),Color(0xFF426E65));
    companion object{fun from(value:String?)=entries.firstOrNull{it.name==value}?:EMERALD}
}
internal val LocalScmStyle=compositionLocalOf{ScmStyle.EMERALD}
internal val LocalScmStyleChange=compositionLocalOf<(ScmStyle)->Unit>{{}}
internal val LocalScmChatStyle=compositionLocalOf<ScmStyle?>{null}
internal val LocalScmChatStyleChange=compositionLocalOf<(ScmStyle?)->Unit>{{}}
@Composable internal fun ScmStyleChoices(selected:ScmStyle,onSelect:(ScmStyle)->Unit){
    ScmStyle.entries.forEach{style->
        Surface(onClick={onSelect(style)},modifier=Modifier.fillMaxWidth(),shape=RoundedCornerShape(12.dp),color=style.background,contentColor=style.text){
            Row(Modifier.border(if(selected==style)2.dp else 1.dp,style.accent,RoundedCornerShape(12.dp)).padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                Column(Modifier.width(72.dp).background(style.panel,RoundedCornerShape(10.dp)).padding(6.dp),
                    verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Box(Modifier.width(38.dp).height(13.dp).background(style.background,RoundedCornerShape(7.dp)).padding(5.dp)){
                        Box(Modifier.fillMaxSize().background(style.text.copy(alpha=.65f),RoundedCornerShape(2.dp)))
                    }
                    Box(Modifier.align(Alignment.End).width(46.dp).height(13.dp).background(style.own,RoundedCornerShape(7.dp)).padding(5.dp)){
                        Box(Modifier.fillMaxSize().background(style.accent,RoundedCornerShape(2.dp)))
                    }
                }
                Text(scmTr(style.label),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                RadioButton(selected=selected==style,onClick=null,
                    colors=RadioButtonDefaults.colors(selectedColor=style.accent,unselectedColor=style.muted))
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}
