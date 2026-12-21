package com.scm.party

import android.content.Context
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.launch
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

internal class FoldStyle(enabled:Boolean){
    var enabled by mutableStateOf(enabled)
    var expanded by mutableStateOf(false)
    var wheel by mutableFloatStateOf(0f)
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
internal fun ScmFoldFrame(motion:Boolean,content:@Composable ()->Unit){
    val ctx=LocalContext.current
    val style=remember{FoldStyle(ctx.getSharedPreferences("scm_appearance",Context.MODE_PRIVATE).getBoolean("fold_prism",true))}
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
    LaunchedEffect(short){
        if(short<=0)return@LaunchedEffect
        val change=foldChange(baseline,short)
        if(change!=0){
            unfolded=change>0
            closing=change<0
            baseline=short
            sequence++
        }else if(baseline<=0 || short<520 && baseline<520 || short>=560 && baseline>=560)baseline=short
        style.expanded=unfolded && short>=560
    }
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
    val camera=remember{android.graphics.Camera()}
    val matrix=remember{android.graphics.Matrix()}
    CompositionLocalProvider(LocalFoldStyle provides style){
        Box(Modifier.fillMaxSize().drawWithContent{
            val t=progress.value
            if(!motion || !style.enabled || t>=1f || size.minDimension<=0f){ drawContent();return@drawWithContent }
            // One live display list, clipped into facets. Never capture the chat to a bitmap.
            layer.record{this@drawWithContent.drawContent()}
            drawPrism(t,closing,camera,matrix){drawLayer(layer)}
        }){content()}
    }
}

internal fun DrawScope.drawPrism(t:Float,closing:Boolean,camera:android.graphics.Camera,transform:android.graphics.Matrix,paint:DrawScope.()->Unit){
    val w=size.width
    val h=size.height
    val gold=Color(0xFFFFE6A7)
    drawRect(Color(0xFF02110F))
    val rows=5
    val cols=if(closing)4 else 6
    val width=w/cols
    val height=h/rows
    val canvas=drawContext.canvas.nativeCanvas
    // Hinges along each tile edge. The two sides converge towards the same live display list.
    for(i in 0 until cols)for(j in 0 until rows){
        val sign=if(i<cols/2)-1f else 1f
        val distance=abs(i+.5f-cols/2f)-.5f
        val lag=(if(closing)cols/2-1-distance else distance)*.096f+abs(j-2)*.046f
        val start=if(distance==0f).72f else 0f
        val p=start+(1f-start)*FastOutSlowInEasing.transform(((t-lag)/.71f).coerceIn(0f,1f))
        val x=width*i
        val y=height*j
        val pivot=if(sign<0)x+width else x
        val k=1f-p
        val angle=sign*k*(if(closing)-76f else 88f)
        if(p<=0f)continue
        camera.save()
        camera.setLocation(0f,0f,-max(10f,width/24f))
        camera.rotateY(angle)
        camera.rotateX((j-2)*5f*k)
        camera.getMatrix(transform)
        camera.restore()
        transform.preTranslate(-pivot,-y-height/2f)
        transform.postTranslate(pivot-sign*distance*width*.55f*k,y+height/2f+(2-j)*height*.2f*k)
        canvas.save()
        try{
            canvas.concat(transform)
            val gap=3.dp.toPx()*k
            clipRect(x+gap,y+gap,x+width-gap+.55f,y+height-gap+.55f){
                paint()
                if(k>.001f){
                    val glow=if(sign>0)p else k
                    val mid=x+glow*width
                    drawRect(Color.Black.copy(alpha=.46f*k))
                    drawRect(Brush.horizontalGradient(listOf(Color.Transparent,gold.copy(alpha=.48f*k),Color.Transparent),mid-width*.28f,mid+width*.28f))
                    drawRect(gold.copy(alpha=.8f*k),Offset(x+gap,y+gap),Size(width-2*gap,height-2*gap),style=Stroke(1.6.dp.toPx()))
                }
            }
        }finally{canvas.restore()}
    }
}

@Composable
internal fun FoldPreferences(motion:Boolean){
    val style=LocalFoldStyle.current ?: return
    val ctx=LocalContext.current
    ScmSettingSwitch("Призма","Объёмное раскрытие и вращающееся меню на большом экране",style.enabled){
        style.enabled=it
        ctx.getSharedPreferences("scm_appearance",Context.MODE_PRIVATE).edit().putBoolean("fold_prism",it).apply()
    }
    if(style.enabled && motion)ScmOutline({style.preview++},Modifier.fillMaxWidth()){
        Text("Посмотреть эффект раскрытия")
    }
}

private data class WheelItem(val id:String,val title:String,val page:ScmPage,val action:()->Unit)
@Composable
internal fun FoldArc(busy:Boolean,unread:Int,onPage:(ScmPage)->Unit,modifier:Modifier=Modifier,
    role:String?=null,onStaff:(Boolean)->Unit={},onShortcut:((String)->Unit)?=null,
    onNotifications:()->Unit={},onCinema:(()->Unit)?=null){
    val style=LocalFoldStyle.current?:return
    val items=mainNavigation().map{page->WheelItem(page.name,scmTr(page.label),page){onPage(page)}}.toMutableList()
    if(isStaffRole(role)){
        items+=WheelItem("STAFF","Админ",ScmPage.STAFF){onStaff(false)}
        if(onShortcut!=null){
            items+=WheelItem("INBOX","Заявки",ScmPage.STAFF){onShortcut("inbox")}
            items+=WheelItem("CREATE","Создать сбор",ScmPage.COLLECTIONS){onShortcut("create")}
        }
        if(role=="superadmin")items+=WheelItem("SUPER","Суперадмин",ScmPage.STAFF){
            if(onShortcut!=null)onShortcut("super") else onStaff(true)
        }
        if(onShortcut!=null){
            items+=WheelItem("ROUNDS","Управление",ScmPage.STAFF){onShortcut("rounds")}
            items+=WheelItem("USERS","Участники",ScmPage.STAFF){onShortcut("users")}
            items+=WheelItem("EVENTS","События",ScmPage.STAFF){onShortcut("events_admin")}
        }
    }
    items+=WheelItem("NOTIFICATIONS","Уведомления",ScmPage.NOTIFICATIONS,onNotifications)
    if(onCinema!=null)items+=WheelItem("MOVIE","Кинотеатр",ScmPage.PROFILE,onCinema)
    val count=items.size
    val animate=LocalScmMotion.current
    val gold=Color(0xFFFFDE94)
    val pitch=with(LocalDensity.current){77.dp.toPx()}
    val scope=rememberCoroutineScope()
    var settling by remember{mutableStateOf<kotlinx.coroutines.Job?>(null)}
    fun settle(delta:Float){
        settling?.cancel()
        val target=(style.wheel+delta).roundToInt().toFloat()
        if(!animate){style.wheel=target%count;return}
        settling=scope.launch{
            androidx.compose.animation.core.animate(style.wheel,target,animationSpec=spring(dampingRatio=.86f,stiffness=380f)){v,_->style.wheel=v}
            style.wheel=target%count
        }
    }
    val drag=rememberDraggableState{dy->style.wheel-=dy/pitch}
    val enter=remember{Animatable(if(animate)0f else 1f)}
    LaunchedEffect(animate){if(animate)enter.animateTo(1f,tween(470,90)) else enter.snapTo(1f)}
    Box(modifier.size(188.dp,404.dp).selectableGroup().testTag("scm_prism_arc")
        .graphicsLayer{alpha=enter.value;translationX=(1-enter.value)*size.width}
        .draggable(drag,Orientation.Vertical,enabled=!busy,
            onDragStarted={settling?.cancel()},onDragStopped={v->settle((-v/pitch*.095f).coerceIn(-3f,3f))})
        .semantics{customActions=listOf(
            CustomAccessibilityAction("Следующий раздел"){settle(1f);true},
            CustomAccessibilityAction("Предыдущий раздел"){settle(-1f);true})}){
        Canvas(Modifier.matchParentSize()){
            val origin=Offset(size.width+98.dp.toPx(),center.y)
            val radius=222.dp.toPx()
            drawCircle(Brush.radialGradient(listOf(Color(0xF2001613),Color(0xCE0D4236),Color.Transparent),origin,radius*1.3f),radius*1.3f,origin)
            for(k in listOf(.76f,1f,1.22f)){
                val r=radius*k
                drawArc(gold.copy(alpha=if(k==1f).85f else .39f),132f,96f,false,origin-Offset(r,r),Size(r*2,r*2),style=Stroke(1.dp.toPx()))
            }
            for(i in -12..12){
                val a=(i-style.wheel%1*5)*.068f
                if(abs(a)<.77f)drawCircle(gold.copy(alpha=.62f),1.6.dp.toPx(),origin-Offset(radius*cos(a),radius*sin(a)))
            }
        }
        val centerIndex=style.wheel.roundToInt()
        for(i in centerIndex-2..centerIndex+2){
            val index=Math.floorMod(i+2,count)
            val item=items[index]
            val distance=i-style.wheel
            val a=distance*.35f
            val selected=item.page==ScmPage.HOME
            key(item.id){
                Column(Modifier.align(Alignment.CenterEnd)
                    .offset((156f-222f*cos(a)).dp,(222f*sin(a)).dp)
                    .size(110.dp,66.dp).graphicsLayer{
                        alpha=((2.49f-abs(distance))*2.2f).coerceIn(.02f,1f)
                        scaleX=1f-.054f*abs(distance);scaleY=scaleX
                    }
                    .semantics{contentDescription=item.title}
                    .selectable(selected=selected,enabled=!busy,role=Role.Tab,onClick={
                        settling?.cancel();style.wheel=i.toFloat()%count;item.action()
                    }).testTag("scm_nav_"+item.id),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                    Box(Modifier.size(42.dp).background(if(selected)Color(0xFF156046) else Color(0xFF082620),CircleShape)
                        .border(if(selected)2.dp else 1.dp,gold.copy(alpha=if(selected)1f else .7f),CircleShape),contentAlignment=Alignment.Center){
                        CompositionLocalProvider(LocalContentColor provides gold){
                            when(item.id){
                                "SUPER"->ScmGlyph(R.drawable.ic_scm_crown,Modifier.size(24.dp))
                                "MOVIE"->CinemaMark(Modifier.size(24.dp))
                                "INBOX"->ScmGlyph(R.drawable.ic_scm_receipt,Modifier.size(24.dp))
                                "USERS"->ScmGlyph(R.drawable.ic_scm_guests,Modifier.size(24.dp))
                                "EVENTS"->ScmGlyph(R.drawable.ic_scm_gold_calendar,Modifier.size(24.dp))
                                "ROUNDS"->ScmGlyph(R.drawable.ic_scm_calendar,Modifier.size(24.dp))
                                else->ScmNavIcon(item.page,if(item.page==ScmPage.CHAT)unread else 0,selected,30)
                            }
                        }
                    }
                    Text(item.title,Modifier.background(Color(0xF0092C23),RoundedCornerShape(10.dp)).padding(horizontal=6.dp,vertical=1.dp),
                        fontSize=12.sp,lineHeight=15.sp,color=gold,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
            }
        }
    }
}
