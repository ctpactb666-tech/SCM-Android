package com.scm.party

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.res.Configuration
import android.os.Bundle
import android.util.Rational
import android.widget.Toast
import androidx.media3.common.*
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.*

/** A separate window keeps the app, private chats and host controls out of PiP. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class CinemaWindow:Activity(){
    private var video:ExoPlayer?=null
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var rendered=false
    private var entered=false
    private var joining=false
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        val frame=layoutInflater.inflate(R.layout.scm_cinema_player,null) as PlayerView
        frame.useController=false
        frame.keepScreenOn=true
        setContentView(frame)
        val token=goldVault(applicationContext).read()
        if(token==null){finish();return}
        val session=intent.getDoubleExtra("starts",Double.NaN)
        scope.launch{
            var failures=0
            var url=""
            var lastSeek=0L
            var appliedRevision=Long.MIN_VALUE
            while(isActive&&!isFinishing){
                try{
                    if(token!=goldVault(applicationContext).read()){finish();break}
                    val room=goldHttp("/chat/cinema_state",token,json("chat" to false).apply{if(rendered)put("watching",session)},connectMs=6000,readMs=8000).json()
                    if(room.optDouble("starts")!=session||room.optString("state") !in listOf("playing","paused")){
                        finish();break
                    }
                    val link=room.getString("url")
                    if(!validMovie(link)||url.isNotEmpty()&&url!=link){finish();break}
                    val target=(room.optDouble("seconds",0.0)*1000).toLong().coerceAtLeast(0)
                    val p=video?:ExoPlayer.Builder(applicationContext,DefaultRenderersFactory(applicationContext).setEnableDecoderFallback(true)).build().also{player->
                        video=player
                        frame.player=player
                        url=link
                        player.volume=if(intent.getBooleanExtra("mute",false))0f else 1f
                        player.setAudioAttributes(AudioAttributes.DEFAULT,true)
                        player.addListener(object:Player.Listener{
                            override fun onRenderedFirstFrame(){rendered=true}
                            override fun onPlaybackStateChanged(state:Int){if(state==Player.STATE_ENDED)finish()}
                            override fun onPlayerError(error:PlaybackException){finish()}
                        })
                        player.setMediaItem(MediaItem.fromUri(cinemaSource(link)),target)
                        player.prepare()
                    }
                    val play=room.optString("state")=="playing"
                    val now=android.os.SystemClock.elapsedRealtime()
                    val revision=room.optLong("revision")
                    if(rendered&&p.playbackState==Player.STATE_READY&&p.isCurrentMediaItemSeekable){
                        if(kotlin.math.abs(p.currentPosition-target)>(if(play)1700L else 350L)&&(revision!=appliedRevision||now-lastSeek>8000L)){
                            p.seekTo(target);lastSeek=now
                        }
                        appliedRevision=revision
                    }
                    p.playWhenReady=play
                    failures=0
                }catch(e:CancellationException){throw e}
                catch(e:Exception){if(++failures>=3 || e is ApiError && e.status in listOf(401,403)){finish();break}}
                delay(2500)
            }
        }
    }
    override fun onResume(){
        super.onResume()
        if(joining||isFinishing)return
        joining=true
        window.decorView.post{
            if(!isFinishing&&!isDestroyed){
                val params=PictureInPictureParams.Builder().setAspectRatio(Rational(16,9)).build()
                if(!runCatching{enterPictureInPictureMode(params)}.getOrDefault(false)){
                    Toast.makeText(this,"Разрешите «Картинку в картинке» для SCM Party",Toast.LENGTH_LONG).show()
                    finish()
                }
            }
        }
    }
    override fun onPictureInPictureModeChanged(active:Boolean,newConfig:Configuration){
        super.onPictureInPictureModeChanged(active,newConfig)
        if(active)entered=true else if(entered)finish()
    }
    override fun onStop(){
        super.onStop()
        scope.cancel()
        video?.release()
        video=null
        if(!isFinishing)finish()
    }
    override fun onDestroy(){
        scope.cancel()
        video?.release()
        video=null
        super.onDestroy()
    }
}
