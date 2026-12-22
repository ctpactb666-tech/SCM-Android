package com.scm.party

import android.content.Context
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlin.math.*

internal class FoldStyle(enabled:Boolean,val supported:Boolean=true){
    var enabled by mutableStateOf(enabled)
    var expanded by mutableStateOf(false)
    var preview by mutableIntStateOf(0)
}

internal val LocalFoldStyle=staticCompositionLocalOf<FoldStyle?>{null}

// The short edge stays constant on rotation. Use window sizes, never a model whitelist.
internal fun foldChange(before:Int,after:Int):Int=when{
    before in 1..519 && after>=560 && after>=before*1.25f -> 1
    after in 1..519 && before>=560 && before>=after*1.25f -> -1
    else -> 0
}

@Composable
internal fun ScmFoldFrame(motion:Boolean,hingeCapabilityOverride:Boolean?=null,content:@Composable ()->Unit){
    val ctx=LocalContext.current
    val debug=scmDebugConfig()
    val hardwareSupported=remember(ctx){
        android.os.Build.VERSION.SDK_INT>=30 &&
            ctx.getSystemService(android.hardware.SensorManager::class.java)?.getDefaultSensor(android.hardware.Sensor.TYPE_HINGE_ANGLE)!=null
    }
    val supported=hingeCapabilityOverride ?: (hardwareSupported||debug.prism)
    val style=remember(supported,debug.prism){FoldStyle(supported&&(debug.prism||ctx.getSharedPreferences("scm_appearance",Context.MODE_PRIVATE).getBoolean("fold_prism",true)),supported)}
    val config=LocalConfiguration.current
    val short=min(config.screenWidthDp,config.screenHeightDp)
    var baseline by rememberSaveable{mutableIntStateOf(short)}
    var unfolded by rememberSaveable{
        mutableStateOf(short>=560 && android.os.Build.VERSION.SDK_INT>=30 &&
            ctx.getSystemService(android.hardware.SensorManager::class.java)?.getDefaultSensor(android.hardware.Sensor.TYPE_HINGE_ANGLE)!=null)
    }
    var sequence by remember{mutableIntStateOf(0)}
    var closing by remember{mutableStateOf(false)}
    var lastPreview by remember{mutableIntStateOf(0)}
    val progress=remember{Animatable(1f)}
    LaunchedEffect(short,supported){
        if(short<=0)return@LaunchedEffect
        val change=foldChange(baseline,short)
        if(supported&&change!=0){
            unfolded=change>0
            closing=change<0
            baseline=short
            sequence++
        }else if(baseline<=0 || short<520 && baseline<520 || short>=560 && baseline>=560)baseline=short
        style.expanded=supported && unfolded && short>=560
    }
    LaunchedEffect(debug.preview){if(debug.preview>0&&debug.prism)style.preview++}
    LaunchedEffect(sequence,style.preview){
        if(style.preview!=lastPreview){closing=false;lastPreview=style.preview}
        if(!style.enabled || !motion || sequence==0 && style.preview==0 || !android.animation.ValueAnimator.areAnimatorsEnabled()){
            progress.snapTo(1f)
        }else{
            progress.snapTo(0f)
            progress.animateTo(1f,tween(if(closing)530 else 1050,easing=LinearEasing))
        }
    }
    LaunchedEffect(style.enabled,motion){if(!style.enabled || !motion)progress.snapTo(1f)}
    val layer=rememberGraphicsLayer()
    CompositionLocalProvider(LocalFoldStyle provides style){
        Box(Modifier.fillMaxSize().drawWithContent{
            val t=progress.value
            if(!motion || !style.enabled || t>=1f || size.minDimension<=0f){ drawContent();return@drawWithContent }
            // One live display list, clipped into facets. Never capture the chat to a bitmap.
            layer.record{this@drawWithContent.drawContent()}
            drawPrism(t,closing){drawLayer(layer)}
        }){content();if(debug.fps)ScmDebugFps(Modifier.align(Alignment.TopEnd))}
    }
}

internal fun DrawScope.drawPrism(t:Float,closing:Boolean,paint:DrawScope.()->Unit){
    val w=size.width
    val h=size.height
    val phase=FastOutSlowInEasing.transform(t)
    val gleam=Color(0xFFFFE6A7)
    drawRect(Color(0xFF02110F))
    val core=w*(if(closing) .64f+.36f*phase else .33f+.67f*phase)
    val left=(w-core)/2
    clipRect(left,0f,w-left,h){paint()}
    for(side in listOf(-1,1)){
        val seam=if(side<0)left else w-left
        val spread=min(left,36.dp.toPx())
        if(spread<.2f)continue
        drawRect(Brush.horizontalGradient(listOf(Color.Transparent,gleam.copy(alpha=(1-phase)*.55f),Color.Transparent),seam-spread,seam+spread),
            Offset(seam-spread,0f),Size(spread*2,h))
        for(i in 0..5){
            val p=FastOutSlowInEasing.transform(((t-(i%3)*.06f)/.8f).coerceIn(0f,1f))
            val seed=(i*7+side*3+12)%5
            val x=seam+side*left*(.36f+seed*.07f)
            val y=h*(i+.48f)/6
            val r=min(w*.086f,h*.069f)*(1-p)
            if(r<1f)continue
            val path=Path().apply{
                moveTo(x-r,y-r*.86f);lineTo(x+r*.75f,y-r*1.13f)
                lineTo(x+r,y+r*.82f);lineTo(x-r*.74f,y+r);close()
            }
            rotate(side*(1-p)*(if(i%2==0)38f else -31f),Offset(x,y)){
                clipPath(path){translate(side*r*.46f,r*.25f){paint()}}
                drawPath(path,Brush.linearGradient(listOf(Color(0x9952DABD),Color(0x1203171C),Color(0x77FFF0BD)),Offset(x-r,y-r),Offset(x+r,y+r)))
                drawPath(path,gleam.copy(alpha=.78f*(1-p)),style=Stroke(1.dp.toPx()))
            }
        }
    }
}

@Composable
internal fun FoldPreferences(motion:Boolean){
    val style=LocalFoldStyle.current ?: return
    if(!style.supported)return
    val ctx=LocalContext.current
    ScmSettingSwitch("Призма","Стеклянный переход при раскрытии и меню по дуге на главной",style.enabled){
        style.enabled=it
        ctx.getSharedPreferences("scm_appearance",Context.MODE_PRIVATE).edit().putBoolean("fold_prism",it).apply()
    }
    if(style.enabled && motion)ScmOutline({style.preview++},Modifier.fillMaxWidth()){
        Text("Посмотреть эффект раскрытия")
    }
}

@Composable
internal fun FoldArc(busy:Boolean,unread:Int,onPage:(ScmPage)->Unit,modifier:Modifier=Modifier){
    val items=mainNavigation()
    val gold=Color(0xFFFFDE94)
    val entrance=remember{Animatable(0f)}
    val animate=LocalScmMotion.current
    LaunchedEffect(animate){
        if(animate)entrance.animateTo(1f,tween(670,150)) else entrance.snapTo(1f)
    }
    Box(modifier.size(154.dp,330.dp).selectableGroup().testTag("scm_prism_arc")
        .graphicsLayer{
            alpha=entrance.value
            translationX=(1-entrance.value)*size.width
        }){
        Canvas(Modifier.matchParentSize()){
            val origin=Offset(size.width+18.dp.toPx(),center.y)
            val radius=134.dp.toPx()
            drawCircle(Brush.radialGradient(listOf(Color(0xF2001613),Color(0xCC0D4236),Color.Transparent),origin,radius*1.24f),radius*1.24f,origin)
            for(k in listOf(.49f,.73f,1f,1.19f)){
                val r=radius*k
                drawArc(gold.copy(alpha=if(k==1f).85f else .39f),111f,138f,false,origin-Offset(r,r),Size(r*2,r*2),style=Stroke(1.dp.toPx()))
            }
        }
        items.forEachIndexed{i,page->
            val angle=Math.toRadians(51.0-102.0*i/(items.size-1).coerceAtLeast(1))
            val selected=page==ScmPage.HOME
            val label=scmTr(page.label)
            Box(Modifier.align(Alignment.CenterEnd)
                .offset((44-134*cos(angle)).dp,(-134*sin(angle)).dp)
                .size(52.dp).background(if(selected)Color(0xFF156046) else Color(0xFF082620),CircleShape)
                .border(if(selected)2.dp else 1.dp,gold.copy(alpha=if(selected)1f else .6f),CircleShape)
                .semantics{contentDescription=label}
                .selectable(selected=selected,enabled=!busy,role=Role.Tab,onClick={onPage(page)})
                .testTag("scm_nav_"+page.name),contentAlignment=Alignment.Center){
                ScmNavIcon(page,0,selected,34)
                if(page==ScmPage.CHAT && unread>0){
                    Badge(Modifier.align(Alignment.TopEnd).offset(4.dp,(-3).dp),
                        containerColor=gold,contentColor=Color(0xFF092C23)){
                        Text(if(unread>99)"99+" else unread.toString())
                    }
                }
            }
        }
    }
}
