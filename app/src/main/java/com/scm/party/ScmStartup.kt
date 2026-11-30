package com.scm.party

import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

@Composable
internal fun ScmStartup(foreground: Boolean) {
    var failed by remember { mutableStateOf(false) }
    val active by rememberUpdatedState(foreground)
    val gold = Color(0xFFF8E08A)
    BoxWithConstraints(Modifier.fillMaxSize().background(Color(0xFF050B08))) {
        ScmAtmosphere(Modifier.matchParentSize(),city=true)
        if (!failed) {
            AndroidView(factory = { context ->
                VideoView(context).apply {
                    setOnPreparedListener { player ->
                        player.isLooping = true
                        if (active) start()
                    }
                    setOnErrorListener { _, _, _ -> failed = true; true }
                    setVideoURI(Uri.parse("android.resource://${context.packageName}/${R.raw.scm_intro}"))
                }
            }, modifier = Modifier.fillMaxSize(), onReset = null,
                onRelease = { it.stopPlayback() }, update = { video ->
                    if (foreground) { if (!video.isPlaying) video.start() }
                    else video.pause()
                })
        } else {
            Column(Modifier.align(Alignment.Center).safeDrawingPadding().padding(bottom = 66.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Image(painterResource(R.drawable.scm_logo), "SCM Party", Modifier.size(if (this@BoxWithConstraints.maxHeight < 420.dp) 100.dp else 170.dp).then(scmReveal(Unit,5f)))
                Text("SCM PARTY", color = gold, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xEE05150E))))
            .navigationBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CircularProgressIndicator(Modifier.size(29.dp), color = gold, strokeWidth = 2.dp)
            Text("Запуск SCM Party…", color = gold, fontWeight = FontWeight.SemiBold)
            LinearProgressIndicator(Modifier.widthIn(max = 320.dp).fillMaxWidth(.75f), color = Color(0xFFD4AF37), trackColor = Color(0xFF233F30))
            Text("Подготовка приложения", color = Color(0xFFC4D8CC), style = MaterialTheme.typography.labelMedium)
        }
    }
}
