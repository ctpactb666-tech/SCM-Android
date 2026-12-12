package com.scm.party

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import java.io.File
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

internal object ScmWidgetArtwork {
    private fun key(token:String)=MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString(""){"%02x".format(it)}
    private fun prefs(ctx:Context)=ctx.getSharedPreferences("scm_widget_artwork",Context.MODE_PRIVATE)
    fun save(ctx:Context,token:String,slot:Int,bytes:ByteArray,mime:String) {
        if(!ScmRoundWidget.hasWidgets(ctx))return
        runCatching {
            val bitmap=if(mime=="video/mp4"){
                val f=File.createTempFile("widget-art-",".mp4",ctx.cacheDir)
                try { f.writeBytes(bytes); val retriever=MediaMetadataRetriever()
                    try { retriever.setDataSource(f.absolutePath);if(android.os.Build.VERSION.SDK_INT>=27) retriever.getScaledFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,480,270) else retriever.getFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let{frame -> val scale=minOf(1f,480f/maxOf(frame.width,frame.height)); val resized=Bitmap.createScaledBitmap(frame,(frame.width*scale).toInt().coerceAtLeast(1),(frame.height*scale).toInt().coerceAtLeast(1),true); if(resized!==frame)frame.recycle();resized} } finally {retriever.release()}
                } finally {f.delete()}
            } else {
                val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
                BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
                var sample=1
                while(maxOf(bounds.outWidth,bounds.outHeight)/sample>640)sample*=2
                BitmapFactory.decodeByteArray(bytes,0,bytes.size,BitmapFactory.Options().apply{inSampleSize=sample})
            } ?: return
            val out=ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG,75,out)
            bitmap.recycle()
            if(goldVault(ctx).read()!=token)return
            val encoded=android.util.Base64.encodeToString(out.toByteArray(),android.util.Base64.NO_WRAP)
            prefs(ctx).edit().putString("slot_"+slot,ScmCacheCipher.seal(encoded,key(token))).apply()
            ScmRoundWidget.refresh(ctx)
        }
    }
    fun load(ctx:Context,token:String,slot:Int):Bitmap?=runCatching {
        val value=prefs(ctx).getString("slot_"+slot,null)?:return null
        val bytes=android.util.Base64.decode(ScmCacheCipher.open(value,key(token)),android.util.Base64.NO_WRAP)
        BitmapFactory.decodeByteArray(bytes,0,bytes.size)
    }.getOrNull()
    fun clear(ctx:Context,slot:Int){prefs(ctx).edit().remove("slot_"+slot).apply();ScmRoundWidget.refresh(ctx)}
}
