package com.scm.party

import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.AudioFormat

/** Decode actual PCM peaks in time buckets; never synthesize a waveform. */
internal fun scmVoicePeaks(audio:ByteArray,buckets:Int=40,onDuration:(Long)->Unit={},pcm:java.io.OutputStream?=null):List<Float>{
    val extractor=MediaExtractor()
    var decoder:MediaCodec?=null
    val source=object:MediaDataSource(){
        override fun getSize()=audio.size.toLong()
        override fun readAt(position:Long,buffer:ByteArray,offset:Int,size:Int):Int{
            if(position<0||position>=audio.size)return -1
            val count=minOf(size,audio.size-position.toInt())
            audio.copyInto(buffer,offset,position.toInt(),position.toInt()+count)
            return count
        }
        override fun close(){}
    }
    try{
        extractor.setDataSource(source)
        val track=(0 until extractor.trackCount).firstOrNull{extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true}?:return emptyList()
        val format=extractor.getTrackFormat(track)
        val duration=format.getLong(MediaFormat.KEY_DURATION)
        if(duration<=0)return emptyList()
        onDuration(duration)
        var rate=format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels=format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var phase=0
        var sum=0L
        var frames=0
        extractor.selectTrack(track)
        val codec=MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)?:return emptyList())
        decoder=codec
        codec.configure(format,null,null,0)
        codec.start()
        val peaks=FloatArray(buckets)
        val info=MediaCodec.BufferInfo()
        var inputDone=false
        var outputDone=false
        var pcm16=true
        val deadline=android.os.SystemClock.elapsedRealtime()+if(pcm==null)15000L else duration/1000+15000L
        while(!outputDone&&android.os.SystemClock.elapsedRealtime()<deadline){
            if(!inputDone){
                val index=codec.dequeueInputBuffer(5000)
                if(index>=0){
                    val buffer=codec.getInputBuffer(index)?:return emptyList()
                    buffer.clear()
                    val count=extractor.readSampleData(buffer,0)
                    if(count<0){codec.queueInputBuffer(index,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);inputDone=true}
                    else{codec.queueInputBuffer(index,0,count,extractor.sampleTime,0);extractor.advance()}
                }
            }
            val index=codec.dequeueOutputBuffer(info,5000)
            if(index==MediaCodec.INFO_OUTPUT_FORMAT_CHANGED){
                val out=codec.outputFormat
                rate=out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                channels=out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                pcm16=!out.containsKey(MediaFormat.KEY_PCM_ENCODING)||out.getInteger(MediaFormat.KEY_PCM_ENCODING)==AudioFormat.ENCODING_PCM_16BIT
            }else if(index>=0){
                val buffer=codec.getOutputBuffer(index)
                if(pcm16&&buffer!=null&&info.size>=2){
                    buffer.position(info.offset);buffer.limit(info.offset+info.size)
                    buffer.order(java.nio.ByteOrder.LITTLE_ENDIAN)
                    if(pcm!=null){
                        require(rate in 8000..192000 && channels in 1..8)
                        val src=buffer.duplicate().order(java.nio.ByteOrder.LITTLE_ENDIAN)
                        val out=java.io.ByteArrayOutputStream()
                        while(src.remaining()>=2*channels){
                            var mono=0
                            repeat(channels){mono+=src.short.toInt()}
                            sum+=mono/channels
                            frames++
                            phase+=16000
                            if(phase>=rate){
                                val sample=(sum/frames).toInt()
                                while(phase>=rate){
                                    out.write(sample and 255)
                                    out.write((sample shr 8) and 255)
                                    phase-=rate
                                }
                                sum=0L;frames=0
                            }
                        }
                        if(out.size()>0)out.writeTo(pcm)
                    }
                    val bucket=(info.presentationTimeUs.coerceIn(0,duration-1)*buckets/duration).toInt()
                    while(buffer.remaining()>=2)peaks[bucket]=maxOf(peaks[bucket],kotlin.math.abs(buffer.short.toInt())/32768f)
                }
                outputDone=info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0
                codec.releaseOutputBuffer(index,false)
            }
        }
        return if(outputDone&&pcm16)peaks.toList() else emptyList()
    }catch(_:Exception){return emptyList()}
    finally{runCatching{decoder?.release()};runCatching{extractor.release()};source.close()}
}
