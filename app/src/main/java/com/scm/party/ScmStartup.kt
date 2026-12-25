package com.scm.party

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** Branded loading view. Never invents a download percentage. */
@Composable
internal fun ScmStartup(foreground: Boolean, connecting:Boolean=false) {
    val ctx=LocalContext.current
    val prefs=remember(ctx){ctx.getSharedPreferences("scm_reality_shift",android.content.Context.MODE_PRIVATE)}
    val first=remember{!prefs.getBoolean("seen",false)}
    val motion=LocalScmMotion.current
    val progress=remember{androidx.compose.animation.core.Animatable(1f)}
    var played by remember{mutableStateOf(false)}
    LaunchedEffect(foreground,motion){
        if(!foreground||!motion){progress.snapTo(1f);if(foreground){played=true;prefs.edit().putBoolean("seen",true).apply()}}
        else if(!played){
            played=true
            prefs.edit().putBoolean("seen",true).apply()
            progress.snapTo(0f)
            progress.animateTo(1f,androidx.compose.animation.core.tween(if(first)900 else 420))
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < 440.dp
        // Lightweight entrance only while loading; never delay the real startup.
        Box(Modifier.matchParentSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xFF102B1D),Color(0xFF07130D)))))
        if(motion)Canvas(Modifier.matchParentSize()){
            val p=progress.value
            if(p<1f){val y=size.height*p;drawRect(Brush.verticalGradient(listOf(Color.Transparent,GoldLight.copy(alpha=.32f*(1f-p)),Color.Transparent),startY=y-24.dp.toPx(),endY=y+24.dp.toPx()),topLeft=Offset(0f,(y-24.dp.toPx()).coerceAtLeast(0f)),size=androidx.compose.ui.geometry.Size(size.width,48.dp.toPx()))}
        }
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            Column(Modifier.align(Alignment.Center).graphicsLayer{val p=progress.value;alpha=.35f+.65f*p;scaleX=.94f+.06f*p;scaleY=scaleX}.widthIn(max=420.dp).fillMaxWidth().padding(horizontal=24.dp,vertical=if(compact)8.dp else 24.dp),
                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(if(compact)4.dp else 12.dp)) {
                Image(painterResource(R.drawable.scm_logo),"SCM Party",Modifier.size(if(compact)80.dp else 148.dp).clip(CircleShape))
                Text("SCM Party",color=GoldLight,fontFamily=FontFamily.Serif,fontWeight=FontWeight.Bold,
                    style=if(compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineLarge)
                Text(scmTr("Официальное приложение сообщества")+"\nSunday City Mafia",color=Color(0xFFF1F5EF),
                    textAlign=TextAlign.Center,style=MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(if(compact)2.dp else 18.dp))
                Text(scmTr(if(connecting)"Подключение к серверу…" else "Загрузка…"),color=GoldLight,style=MaterialTheme.typography.labelLarge)
                val track=Modifier.fillMaxWidth(.7f).height(9.dp).border(1.dp,metalEdge(),RoundedCornerShape(20.dp)).padding(2.dp)
                if(foreground&&LocalScmMotion.current)LinearProgressIndicator(modifier=track,color=GoldMid,trackColor=Color(0xFF173224))
                else Box(track.background(Color(0xFF173224),RoundedCornerShape(20.dp)))
                if(connecting)Text(scmTr("Проверяем сессию и загружаем профиль"),color=Color(0xFFB7CFBE),style=MaterialTheme.typography.bodySmall,textAlign=TextAlign.Center)
            }
        }
    }
}
