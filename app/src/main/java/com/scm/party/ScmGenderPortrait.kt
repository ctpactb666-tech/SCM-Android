package com.scm.party

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable internal fun ScmGenderPortrait(gender:String,modifier:Modifier=Modifier){
    Canvas(modifier){
        val d=minOf(size.width,size.height)
        val x=(size.width-d)/2
        val y=(size.height-d)/2
        val gold=Color(0xFFD8B76A)
        fun p(a:Float,b:Float)=Offset(x+a*d,y+b*d)
        drawCircle(Color(0xFF123629),d*.5f,p(.5f,.5f))
        if(gender=="female")drawOval(gold.copy(alpha=.85f),p(.26f,.12f),Size(d*.48f,d*.62f))
        drawCircle(gold,d*.17f,p(.5f,.35f))
        drawPath(Path().apply{
            moveTo(x+d*.12f,y+d*.88f)
            quadraticBezierTo(x+d*.15f,y+d*.58f,x+d*.42f,y+d*.56f)
            lineTo(x+d*.58f,y+d*.56f)
            quadraticBezierTo(x+d*.85f,y+d*.58f,x+d*.88f,y+d*.88f)
            close()
        },gold)
        if(gender=="male")drawPath(Path().apply{
            moveTo(x+d*.39f,y+d*.57f);lineTo(x+d*.5f,y+d*.83f);lineTo(x+d*.61f,y+d*.57f);close()
        },Color(0xFF123629))
    }
}

@Composable internal fun ScmGenderChoice(selected:String,enabled:Boolean=true,onSelect:(String)->Unit){
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(4.dp)){
        Text(scmTr("Пол"),style=MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth().selectableGroup(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            listOf("male" to "Мужской","female" to "Женский").forEach{(value,label)->
                Column(Modifier.weight(1f).selectable(selected==value,enabled=enabled,role=Role.RadioButton,onClick={onSelect(value)}).padding(6.dp),horizontalAlignment=Alignment.CenterHorizontally){
                    ScmGenderPortrait(value,Modifier.size(64.dp))
                    Text(scmTr(label))
                    RadioButton(selected==value,onClick=null,enabled=enabled)
                }
            }
        }
    }
}
