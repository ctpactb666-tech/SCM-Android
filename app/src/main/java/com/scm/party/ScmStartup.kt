package com.scm.party

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** Static branded startup. No media playback, sound or network dependency. */
@Composable
internal fun ScmStartup(foreground: Boolean) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < 440.dp
        ScmAtmosphere(Modifier.matchParentSize(),city=true)
        Column(Modifier.align(Alignment.Center).safeDrawingPadding().padding(20.dp).then(scmReveal(Unit,4f)),
            horizontalAlignment=Alignment.CenterHorizontally, verticalArrangement=Arrangement.spacedBy(if(compact) 6.dp else 14.dp)) {
            Image(painterResource(R.drawable.scm_logo),"SCM Party",Modifier.size(if(compact) 92.dp else 188.dp).clip(CircleShape))
            Text("SCM Party",color=GoldLight,fontFamily=FontFamily.Serif,fontWeight=FontWeight.Bold,
                style=if(compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium)
            Text("Официальное приложение сообщества\nSunday City Mafia",color=Color(0xFFF1F5EF),
                textAlign=TextAlign.Center,style=MaterialTheme.typography.bodyMedium)
            if(foreground&&LocalScmMotion.current) CircularProgressIndicator(Modifier.size(30.dp),color=GoldMid,strokeWidth=2.dp)
            Text("Загрузка приложения…",color=GoldLight,style=MaterialTheme.typography.labelMedium)
        }
    }
}
