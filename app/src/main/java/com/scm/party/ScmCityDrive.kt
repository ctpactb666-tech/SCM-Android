package com.scm.party

import kotlin.math.*

internal class ScmCityDrive {
    private data class Profile(val idle: Float,val red: Float,val radius: Float,val finalDrive: Float,val response: Float)
    private val profiles = mapOf(
        "compact" to Profile(850f,6200f,.30f,8.1f,.92f),
        "sedan" to Profile(850f,6500f,.32f,8f,1f),
        "sport" to Profile(950f,7400f,.34f,8.3f,1.14f),
        "g_class" to Profile(750f,5600f,.39f,9.5f,1.02f),
        "gt_r" to Profile(950f,7300f,.35f,8.2f,1.23f),
        "hyper" to Profile(1050f,8000f,.36f,8.8f,1.32f),
        "police" to Profile(800f,6400f,.32f,8.1f,1.08f))
    private val ratios = floatArrayOf(3.60f,2.15f,1.50f,1.14f,.89f,.72f)
    private var model = ""
    private var gear = 1
    private var shift = 0f
    private var cooldown = 0f
    private var range = "P"
    var rpm = 0f
        private set
    val gearLabel get() = if (range == "D") gear.toString() else range
    fun update(vehicle: String,speed: Float,cap: Float,throttle: Float,brake: Boolean,hasFuel: Boolean,dt: Float): Float {
        val p = profiles[vehicle] ?: profiles.getValue("sedan")
        val step = dt.coerceIn(0f,.1f)
        if (model != vehicle) { model=vehicle; gear=1; rpm=p.idle; shift=0f; cooldown=0f; range="P" }
        val pedal = abs(throttle).coerceIn(0f,1f)
        val kmh = abs(speed)*.22f
        val counter = throttle*speed<0
        val powered = hasFuel && pedal>0 && !brake && !counter
        val direction = if(abs(speed)>.15f) sign(speed) else sign(throttle)
        range = if(direction<0) "R" else if(direction>0) "D" else "N"
        val wheel = kmh/3.6f/p.radius*60f/(2f*PI.toFloat())
        shift = max(0f,shift-step); cooldown=max(0f,cooldown-step)
        if(range!="D" || kmh<2) { gear=1; shift=0f; cooldown=0f }
        else if(cooldown==0f && hasFuel) {
            val engine=wheel*p.finalDrive*ratios[gear-1]
            val up=p.red*(.66f+.21f*pedal)
            val down=p.red*(.27f+.07f*pedal)
            val nextRpm=if(gear>1) wheel*p.finalDrive*ratios[gear-2] else Float.POSITIVE_INFINITY
            val next=if(rpm>up && gear<ratios.size) gear+1 else if(engine<down && nextRpm<up*.92f) gear-1 else gear
            if(next!=gear){gear=next;shift=.2f;cooldown=.48f}
        }
        val ratio=if(range=="R") 2.9f else ratios[gear-1]
        val targetRpm=if(hasFuel) max(wheel*p.finalDrive*ratio,p.idle+if(powered) pedal*1050f else 0f).coerceIn(p.idle,p.red) else 0f
        rpm+=(targetRpm-rpm)*(1f-exp(-step/if(shift>0) .065f else .13f))
        val stop=brake||counter
        val target=if(stop) 0f else if(throttle<0) -pedal*min(cap*.45f,18f/.22f) else pedal*cap
        val band=((rpm-p.idle)/(p.red-p.idle)).coerceIn(0f,1f)
        val torque=.62f+.38f*sin(PI.toFloat()*band)
        val advantage=.60f+.40f*ratio/ratios[0]
        val engagement=if(shift>0) .36f+.64f*(1f-shift/.2f) else 1f
        val rate=if(stop) cap*4f else if(pedal==0f) cap*.65f else if(hasFuel) cap*.78f*p.response*torque*advantage*engagement else cap*.95f
        return speed+sign(target-speed)*min(abs(target-speed),rate*step)
    }
}
