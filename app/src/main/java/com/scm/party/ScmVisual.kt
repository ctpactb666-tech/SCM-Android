package com.scm.party

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.PressInteraction
import kotlinx.coroutines.flow.collect
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.composed
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val LocalScmMotion = compositionLocalOf { true }
internal val EmeraldBlack = Color(0xFF04110B)
internal val GoldLight = Color(0xFFFFEBA4)
internal val GoldMid = Color(0xFFD4AF37)
internal val GoldDeep = Color(0xFF795112)
internal fun metalEdge() = Brush.linearGradient(0f to Color(0xFF7C5219),.17f to Color(0xFFFFF4C4),.36f to Color(0xFFC69B38),.65f to Color(0xFF77551D),.88f to Color(0xFFFCE6A0),1f to Color(0xFF78521C))
internal fun goldFill() = Brush.verticalGradient(0f to Color(0xFFFFF9DE),.07f to Color(0xFFFFE9A2),.35f to Color(0xFFFBCB50),.57f to Color(0xFFCE8E0B),.69f to Color(0xFFF8B91E),.94f to Color(0xFFFFD568),1f to Color(0xFFFFF0B0))

// Finite, route-keyed transitions: no duplicated screens or perpetual background animation.
@Composable internal fun scmReveal(key: Any?, distance: Float = 9f): Modifier {
    val motion=LocalScmMotion.current
    val value = remember(key,motion) { Animatable(if(motion)0f else 1f) }
    val px = with(LocalDensity.current) { distance.dp.toPx() }
    LaunchedEffect(value) { if(motion)value.animateTo(1f, tween(230, easing = FastOutSlowInEasing)) }
    return Modifier.graphicsLayer {
        alpha = .72f + .28f * value.value
        translationY = px * (1f - value.value)
    }
}

/** Only major window changes trigger the fold effect, not IME or minor inset updates. */
internal fun scmViewportTransition(oldWidth:Int,oldHeight:Int,width:Int,height:Int):Int{
    if(minOf(oldWidth,oldHeight,width,height)<=0)return 0
    val widthChanged=kotlin.math.abs(width-oldWidth)>=96
    val rotated=(oldWidth>oldHeight)!=(width>height)&&kotlin.math.abs(width-oldWidth)>=48
    val classChanged=(oldWidth>=600)!=(width>=600)
    if(!widthChanged&&!rotated&&!classChanged)return 0
    return if(width>=oldWidth)1 else -1
}

/**
 * Reflow the existing composition, not a second copy of the navigation tree.
 * Android notifies us about the new viewport; this is a finite arrival animation.
 */
@Composable internal fun ScmViewportFrame(content:@Composable ()->Unit){
    val config=androidx.compose.ui.platform.LocalConfiguration.current
    val width=config.screenWidthDp
    val height=config.screenHeightDp
    val motion=LocalScmMotion.current
    var lastWidth by remember{mutableIntStateOf(width)}
    var lastHeight by remember{mutableIntStateOf(height)}
    var direction by remember{mutableIntStateOf(1)}
    val progress=remember{Animatable(1f)}
    LaunchedEffect(width,height,motion){
        val change=scmViewportTransition(lastWidth,lastHeight,width,height)
        lastWidth=width;lastHeight=height
        if(!motion){progress.snapTo(1f);return@LaunchedEffect}
        if(change!=0){
            direction=change
            progress.snapTo(0f)
            progress.animateTo(1f,tween(440,easing=FastOutSlowInEasing))
        }else if(progress.value<1f){
            progress.animateTo(1f,tween(200,easing=FastOutSlowInEasing))
        }
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)){
        Box(Modifier.fillMaxSize().graphicsLayer{
            val p=if(motion)progress.value else 1f
            val remaining=1f-p
            scaleX=1f-.085f*remaining
            scaleY=1f-.085f*remaining
            rotationZ=direction*(-4f)*remaining
            alpha=.80f+.20f*p
            clip=true
        }){content()}
    }
}

// Use the vector's alpha mask so outlines remain crisp and acquire a metallic finish.
internal fun Modifier.scmMetalIcon(): Modifier = graphicsLayer {
    compositingStrategy = CompositingStrategy.Offscreen
}.drawWithCache {
    val metal = Brush.verticalGradient(0f to GoldLight, .34f to Color(0xFFFFD96C), .63f to Color(0xFFB77D18), 1f to GoldLight)
    onDrawWithContent { drawContent(); drawRect(metal, blendMode = BlendMode.SrcIn) }
}

@Composable internal fun scmSelectedIcon(selected: Boolean): Modifier {
    val factor by animateFloatAsState(if (selected) 1.13f else 1f, tween(if(LocalScmMotion.current)180 else 0, easing = FastOutSlowInEasing), label = "navSelection")
    return Modifier.graphicsLayer { scaleX = factor; scaleY = factor }
}

internal fun emeraldFill() = Brush.verticalGradient(0f to Color(0xFF23442A),.10f to Color(0xFF102A1D),.40f to Color(0xFF08190F),1f to Color(0xFF030B06))

// A Moscow-time daylight cycle. Keep the content area dark for readability.
internal data class ScmDaylight(val daylight:Float,val twilight:Float,val sunPosition:Float)
internal fun scmDaylight(minute:Int):ScmDaylight{
    val m=minute.coerceIn(0,1439).toFloat()
    fun smooth(t:Float):Float{val p=t.coerceIn(0f,1f);return p*p*(3f-2f*p)}
    val dawn=smooth((m-360f)/120f)
    val dusk=1f-smooth((m-960f)/120f)
    val day=dawn*dusk
    val tw=(4f*day*(1f-day)).coerceIn(0f,1f)
    return ScmDaylight(day,tw,((m-360f)/720f).coerceIn(0f,1f))
}
private fun scmMoscowMinute():Int{
    val t=java.time.ZonedDateTime.now(java.time.ZoneId.of("Europe/Moscow"))
    return t.hour*60+t.minute
}
// Scales to portrait, Fold and landscape; no video/network required.
@Composable internal fun ScmAtmosphere(modifier: Modifier = Modifier, city: Boolean = false, animate:Boolean=true) {
    val style=LocalScmStyle.current
    if(style==ScmStyle.LIQUID_GLASS){Box(modifier.background(Brush.linearGradient(listOf(Color(0xFF102D28),Color(0xFF315D56),Color(0xFF142A35)))));return}
    if(style!=ScmStyle.EMERALD){Box(modifier.background(style.background));return}
    val motion=LocalScmMotion.current&&animate
    val phase=remember{Animatable(0f)}
    var minute by remember{mutableIntStateOf(scmMoscowMinute())}
    LaunchedEffect(Unit){while(true){minute=scmMoscowMinute();kotlinx.coroutines.delay(30000)}}
    val light=scmDaylight(minute)
    LaunchedEffect(motion){if(motion){while(true){phase.animateTo(1f,tween(6500));phase.animateTo(0f,tween(6500))}}else phase.snapTo(0f)}
    Canvas(modifier) {
        val drift=phase.value
        val w=size.width; val h=size.height
        if(w<=0f || h<=0f) return@Canvas
        val scale=minOf(w,h*.62f)
        val day=light.daylight;val night=1f-day
        val horizon=h-minOf(18.dp.toPx(),h*.04f)
        val cityHeight=minOf(h*.105f,scale*.26f)
        drawRect(Brush.verticalGradient(0f to lerp(Color(0xFF010705),Color(0xFF103022),day),.48f to lerp(Color(0xFF041B0D),Color(0xFF10251A),day),.82f to lerp(Color(0xFF030E07),Color(0xFF233119),day),1f to Color(0xFF010503)))
        val sunX=w*(.12f+.76f*light.sunPosition)
        val sunY=horizon-h*.37f*kotlin.math.sin((Math.PI*light.sunPosition).toFloat())
        val sun=Offset(sunX,sunY)
        if(city&&(day>0f||light.twilight>0f)){
            val warmth=(day*.22f+light.twilight*.36f).coerceAtMost(.48f)
            drawCircle(Brush.radialGradient(listOf(Color(0xFFFFC46B).copy(alpha=warmth),Color(0xFF9B682F).copy(alpha=warmth*.35f),Color.Transparent),center=sun,radius=scale*.62f),scale*.62f,sun)
            drawCircle(Color(0xFFFFE3A0).copy(alpha=day*.25f),scale*.055f,sun)
        }
        val focus=if(city)Offset(w*.5f,horizon-cityHeight*.72f) else Offset(w*.5f,h*.39f)
        drawCircle(Brush.radialGradient(listOf(Color(0xFF1AC849).copy(alpha=.23f*night),Color(0xFF207137).copy(alpha=.08f*night),Color.Transparent),center=focus,radius=scale*.72f),scale*.72f,focus)
        // Evening laser beams start on the rooftops rather than the centre of the screen.
        if(night>.01f)for(i in 0..8){
            val source=if(city)Offset(w*(.12f+i*.095f),horizon-cityHeight*(.25f+(i%4)*.17f)) else focus
            val end=Offset(w*((i-1)/6f+(drift-.5f)*.14f),-h*.10f)
            val spread=scale*(.025f+(i%3)*.012f)
            val beam=Path().apply{moveTo(source.x,source.y);lineTo(end.x-spread,end.y);lineTo(end.x+spread,end.y);close()}
            drawPath(beam,Brush.linearGradient(listOf(Color(0xFF2BD64A).copy(alpha=.14f*night),Color(0xFF2BD64A).copy(alpha=.045f*night),Color.Transparent),start=source,end=end))
            if(i%2==0){
                drawLine(Brush.linearGradient(listOf(Color(0xFF39DE5B).copy(alpha=.22f*night),Color.Transparent),start=source,end=end),source,end,4.dp.toPx())
                drawLine(Brush.linearGradient(listOf(Color(0xFF49F875).copy(alpha=.55f*night),Color.Transparent),start=source,end=end),source,end,.65.dp.toPx())
            }
        }
        for(i in 0..25){
            val x=w*((i*73+19)%101)/101f;val y=h*((i*37+7)%43)/100f
            val r=(if(i%5==0)1.7f else .6f).dp.toPx()
            val pt=Offset(x,y+(if(i%5==0)drift*9.dp.toPx() else 0f))
            if(i%5==0)drawCircle(Brush.radialGradient(listOf(Color(0xFF39F560).copy(alpha=.53f*night),Color.Transparent),center=pt,radius=r*7),r*7,pt)
            drawCircle(if(i%5==0)Color(0xFFD3FFC0).copy(alpha=night)else Color(0xFF62E795).copy(alpha=.33f*night),r,pt)
        }
        if(city){
            val glow=Offset(w*.5f,horizon-cityHeight*.12f)
            drawCircle(Brush.radialGradient(listOf(Color(0xFFF6B926).copy(alpha=.56f+.18f*light.twilight),Color(0xFF7E4E07).copy(alpha=.32f),Color.Transparent),center=glow,radius=scale*.54f),scale*.54f,glow)
            // Layered skyline, illuminated roofs and reflections. Always anchored to bottom.
            val widths=26;val unit=w/widths
            val heights=intArrayOf(3,5,2,7,4,8,5,9,5,7,9,13,17,10,7,11,6,8,4,6,9,4,6,5,3,2)
            for(i in 0 until widths){
                val x=i*unit;val bh=cityHeight*heights[i]/17f;val roof=horizon-bh;val bw=unit*.84f
                drawRect(Brush.horizontalGradient(listOf(Color(0xFF1E1404),Color(0xFF030A05),Color(0xFF120E04)),startX=x,endX=x+bw),Offset(x,roof),Size(bw,bh))
                drawLine(Color(0xFFE7B64F),Offset(x,roof),Offset(x+bw,roof),.8.dp.toPx())
                drawLine(Color(0x889E7125),Offset(x,roof),Offset(x,horizon),.7.dp.toPx())
                if(i==12||i==11||i==15){
                    val p=Offset(x+bw*.5f,roof);val spire=Offset(p.x,roof-bh*.22f)
                    drawLine(Color(0x88FFC84A),spire,p,4.dp.toPx())
                    drawLine(GoldLight,spire,p,1.dp.toPx())
                    drawRect(Color(0xFF110D03),Offset(x+bw*.22f,roof-bh*.08f),Size(bw*.56f,bh*.08f))
                }
                for(j in 1..heights[i])for(col in 0..1)if((i+j+col)%4!=0){
                    val pt=Offset(x+bw*(.17f+col*.43f),horizon-j*bh/(heights[i]+1))
                    drawRect(if((i+j)%3==0)Color(0xFFFFE3A1).copy(alpha=.25f+.75f*night)else Color(0xFFA6772B).copy(alpha=.18f+.49f*night),pt,Size(bw*.16f,minOf(2.dp.toPx(),bh/(heights[i]+1)*.43f)))
                }
            }
            val deck=horizon-cityHeight*.075f
            drawLine(GoldMid,Offset(w*.04f,deck),Offset(w*.29f,deck),1.4.dp.toPx())
            for(x in listOf(w*.10f,w*.23f)){
                val top=Offset(x,horizon-cityHeight*.58f)
                drawLine(GoldLight,top,Offset(x,horizon),1.5.dp.toPx())
                for(j in 1..5){val dx=w*.012f*j;drawLine(GoldLight.copy(alpha=.7f),top,Offset(x-dx,deck),.55.dp.toPx());drawLine(GoldLight.copy(alpha=.7f),top,Offset(x+dx,deck),.55.dp.toPx())}
            }
            val bank=Offset(0f,horizon);val bankEnd=Offset(w,horizon)
            drawLine(Color(0x66FFBE2C),bank,bankEnd,5.dp.toPx())
            drawLine(Color(0xFFFFD97A),bank,bankEnd,1.dp.toPx())
            for(i in 0..30){val x=w*i/30f;val len=w*(.01f+(i%4)*.011f);val y=horizon+(h-horizon)*(.10f+(i%5)*.17f);drawLine(Color(0x66E2B23E),Offset(x,y),Offset(x+len,y),.7.dp.toPx())}
        }
    }
}

@Composable internal fun scmPress(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val motion=LocalScmMotion.current
    val glass=LocalScmStyle.current==ScmStyle.LIQUID_GLASS
    var touch by remember(source){mutableStateOf<Offset?>(null)}
    LaunchedEffect(source,glass){if(glass)source.interactions.collect{event->if(event is PressInteraction.Press)touch=event.pressPosition}else touch=null}
    val scale by animateFloatAsState(
        targetValue=if(pressed&&motion) (if(glass).975f else .965f) else 1f,
        animationSpec=if(!motion)tween(0) else if(pressed)tween(95) else androidx.compose.animation.core.spring(dampingRatio=.68f,stiffness=550f),
        label="scmLivingPress")
    val glow by animateFloatAsState(if(pressed&&motion)(if(glass).24f else .12f) else 0f,tween(if(motion)140 else 0),label="scmLivingGlow")
    val tracking=if(glass&&motion)Modifier.pointerInput(source){
        awaitEachGesture{
            val down=awaitFirstDown(requireUnconsumed=false,pass=PointerEventPass.Initial)
            touch=down.position
            do{
                val event=awaitPointerEvent(PointerEventPass.Initial)
                val finger=event.changes.firstOrNull{it.id==down.id}
                if(finger!=null&&finger.pressed)touch=finger.position
            }while(finger?.pressed==true)
        }
    }else Modifier
    return tracking.graphicsLayer { scaleX=scale;scaleY=if(glass&&motion)1f-(1f-scale)*1.5f else scale }.drawWithCache {
        val light=Brush.radialGradient(listOf(Color.White,Color.Transparent),center=if(glass)touch?.let{Offset(it.x.coerceIn(0f,size.width),it.y.coerceIn(0f,size.height))}?:Offset(size.width*.5f,size.height*.35f) else Offset(size.width*.5f,size.height*.35f),radius=maxOf(size.width,size.height).coerceAtLeast(1f)*.65f)
        onDrawWithContent { drawContent();if(glow>0f)drawRoundRect(light,alpha=glow,cornerRadius=androidx.compose.ui.geometry.CornerRadius(11.dp.toPx())) }
    }
}

@Composable internal fun ScmGoldMedallion(icon:Int, modifier:Modifier=Modifier, diameter:Int=48){
    val shape=RoundedCornerShape(50)
    val style=LocalScmStyle.current
    val brush=if(style==ScmStyle.EMERALD)Brush.radialGradient(listOf(Color(0xFF254B2E),EmeraldBlack))else Brush.radialGradient(listOf(style.panel,style.background))
    val edge=if(style==ScmStyle.EMERALD)metalEdge()else Brush.linearGradient(listOf(style.accent.copy(alpha=.65f),style.accent.copy(alpha=.35f)))
    Box(modifier.size(diameter.dp).clip(shape).then(if(style==ScmStyle.LIQUID_GLASS)Modifier.then(scmGlassSurface()).border(1.dp,Color.White.copy(alpha=.35f),shape)else Modifier.background(brush).border(1.dp,edge,shape)),contentAlignment=Alignment.Center){
        ScmGlyph(icon,Modifier.size((diameter*.56f).dp))
    }
}

@Composable internal fun ScmHeroMark(icon:Int, positive:Boolean=false){
    val motion=LocalScmMotion.current
    val scale=remember(icon,motion){Animatable(if(motion).86f else 1f)}
    LaunchedEffect(scale){if(motion)scale.animateTo(1f,tween(260))}
    val c=if(positive)Color(0xFF54E896) else Color(0xFF45BFFF)
    Box(Modifier.fillMaxWidth().padding(vertical=2.dp),contentAlignment=Alignment.Center){
        Box(Modifier.size(94.dp).graphicsLayer{scaleX=scale.value;scaleY=scale.value}.background(Brush.radialGradient(listOf(c.copy(alpha=.60f),c.copy(alpha=.28f),Color.Transparent))),contentAlignment=Alignment.Center){
            Box(Modifier.size(76.dp).border(2.dp,c.copy(alpha=.95f),shape=RoundedCornerShape(50)),contentAlignment=Alignment.Center){
                Box(Modifier.size(66.dp).clip(CircleShape).background(Brush.radialGradient(if(positive)listOf(Color(0xFF2CAF42),Color(0xFF087A25),Color(0xFF063415))else listOf(Color(0xFF28B8F5),Color(0xFF0A85BF),Color(0xFF074465)))).border(1.5.dp,c,CircleShape),contentAlignment=Alignment.Center){Icon(painterResource(icon),null,Modifier.size(36.dp),tint=Color.White)}
            }
        }
    }
}

internal data class ScmTileSpec(val title:String,val subtitle:String,val icon:Int,val action:()->Unit)
@Composable internal fun ScmTileGrid(tiles:List<ScmTileSpec>,dense:Boolean=false){
    BoxWithConstraints(Modifier.fillMaxWidth()){
        val fontScale=LocalDensity.current.fontScale
        val style=LocalScmStyle.current
        val columns=if(maxWidth>=680.dp&&fontScale<=1.15f)3 else if(maxWidth>=270.dp&&fontScale<=1.3f)2 else 1
        Column(verticalArrangement=Arrangement.spacedBy(9.dp)){
            tiles.chunked(columns).forEach{group->Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(9.dp)){
                group.forEach{tile->
                    val source=remember{MutableInteractionSource()}
                    Surface(onClick=tile.action,interactionSource=source,modifier=Modifier.weight(1f).fillMaxHeight().then(scmPress(source)).heightIn(min=if(dense)76.dp else 96.dp).then(if(style==ScmStyle.LIQUID_GLASS)Modifier.clip(MaterialTheme.shapes.medium).then(scmGlassSurface()) else Modifier.shadow(2.dp,MaterialTheme.shapes.medium)).border(1.dp,if(style==ScmStyle.EMERALD)metalEdge()else Brush.linearGradient(listOf(style.accent.copy(alpha=.6f),style.accent.copy(alpha=.25f))),MaterialTheme.shapes.medium),shape=MaterialTheme.shapes.medium,color=if(style==ScmStyle.LIQUID_GLASS)Color.Transparent else if(style==ScmStyle.EMERALD)EmeraldBlack else MaterialTheme.colorScheme.surface,contentColor=MaterialTheme.colorScheme.onSurface){
                        Column(Modifier.fillMaxWidth().fillMaxHeight().heightIn(min=if(dense)76.dp else 96.dp).then(if(style==ScmStyle.EMERALD)Modifier.background(emeraldFill()).scmPanelLight()else if(style==ScmStyle.LIQUID_GLASS)Modifier else Modifier.background(style.panel)).padding(if(dense)7.dp else 11.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp,Alignment.CenterVertically)){
                            Box(Modifier.size(if(dense)34.dp else 46.dp).background(Brush.radialGradient(listOf(style.accent.copy(alpha=.24f),Color.Transparent))),contentAlignment=Alignment.Center){ScmGlyph(tile.icon,Modifier.size(if(dense)30.dp else 38.dp))}
                            Text(scmTr(tile.title),color=MaterialTheme.colorScheme.onSurface,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center,style=MaterialTheme.typography.titleSmall)
                            if(tile.subtitle.isNotBlank()&&(!dense||fontScale<=1.15f))Text(scmTr(tile.subtitle),color=MaterialTheme.colorScheme.onSurfaceVariant,textAlign=TextAlign.Center,style=MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                repeat(columns-group.size){Spacer(Modifier.weight(1f))}
            }}
        }
    }
}

@Composable internal fun ScmCapacity(label:String,occupied:Int?,limit:Int?,modifier:Modifier=Modifier){
    val fraction=if(occupied!=null&&limit!=null&&limit>0)(occupied.toFloat()/limit).coerceIn(0f,1f)else 0f
    val progress by animateFloatAsState(fraction,tween(if(LocalScmMotion.current)240 else 0),label="capacity")
    Column(modifier,verticalArrangement=Arrangement.spacedBy(4.dp)){
        Text(scmTr(label),style=MaterialTheme.typography.labelSmall)
        Text(if(occupied==null||limit==null)"—" else "$occupied/$limit",color=MaterialTheme.colorScheme.secondary,fontWeight=FontWeight.SemiBold)
        LinearProgressIndicator(progress={progress},modifier=Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)),color=MaterialTheme.colorScheme.secondary,trackColor=MaterialTheme.colorScheme.surfaceVariant)
    }
}

// Native vector-style lounge artwork. No downloaded photos or fabricated event data.
@Composable internal fun ScmRoundArtwork(slot:Int,modifier:Modifier=Modifier.fillMaxWidth().height(132.dp),showLabel:Boolean=true,token:String?=null){
    val shape=MaterialTheme.shapes.medium
    Box(modifier.clip(shape).border(1.dp,metalEdge(),shape)){
        Canvas(Modifier.matchParentSize()){
            val w=size.width;val h=size.height
            if(w<=0f||h<=0f)return@Canvas
            drawRect(Brush.verticalGradient(if(slot==1)listOf(Color(0xFF345C83),Color(0xFFB88768),Color(0xFFF6B767),Color(0xFF352317)) else listOf(Color(0xFF061327),Color(0xFF282454),Color(0xFF814D65),Color(0xFF10140C))))
            drawRect(Brush.radialGradient(listOf(if(slot==1)Color(0xAAF8C681) else Color(0x668A5BCC),Color.Transparent),center=Offset(w*.72f,h*.48f),radius=w*.48f))
            val heights=intArrayOf(3,7,4,9,5,12,8,6,10,4,8,6,11,5,7,4,9,5)
            val unit=w/heights.size
            heights.forEachIndexed{i,n->
                val x=i*unit;val top=h*.64f-n*h*.026f
                drawRect(Color(0xFF101528),Offset(x,top),Size(unit*.85f,h*.64f-top))
                for(j in 1..n)for(col in 0..1)if((i+j+col)%4!=0)drawRect(if(slot==1)Color(0x6687B3CB) else if((i+j)%3==0)Color(0xFFFFC86B)else Color(0xFF7D91B5),Offset(x+unit*(.18f+col*.32f),h*.64f-j*h*.024f),Size(unit*.11f,h*.008f))
            }
            drawRect(Color(0xFF24180F),Offset(0f,h*.73f),Size(w,h*.27f))
            for(i in 0..4){
                val x=w*i/4f
                drawLine(Color(0xFF080F10),Offset(x,0f),Offset(x,h*.77f),w*.016f)
                drawLine(Color(0xFFBB7B36),Offset(x+w*.008f,0f),Offset(x+w*.008f,h*.77f),1.dp.toPx())
            }
            drawLine(Color(0xFFDAA65A),Offset(0f,h*.76f),Offset(w,h*.76f),2.dp.toPx())
            for(i in 0..2){
                val x=w*(.20f+i*.30f);val y=h*.86f
                drawOval(Color(0xFF4F2C17),Offset(x-w*.12f,y-h*.05f),Size(w*.24f,h*.10f))
                drawOval(Color(0xFFB97B38),Offset(x-w*.09f,y-h*.055f),Size(w*.18f,h*.052f))
                drawCircle(Color(0x66FFCC70),h*.09f,Offset(x,y-h*.055f))
                drawCircle(Color(0xFFFFE4A4),h*.016f,Offset(x,y-h*.055f))
            }
            drawRect(Brush.verticalGradient(0f to Color(0x66000000),.45f to Color.Transparent,1f to Color(0x77000000)))
        }
        if(token!=null)GoldArtworkLayer(token,slot,Modifier.matchParentSize())
        if(showLabel)Surface(Modifier.align(Alignment.BottomStart).padding(8.dp),shape=RoundedCornerShape(6.dp),color=Color(0xDD06140C),contentColor=GoldLight){
            Text(if(slot==1)scmTr("ДНЕВНОЙ СБОР") else scmTr("ВЕЧЕРНИЙ СБОР"),Modifier.padding(horizontal=8.dp,vertical=4.dp),style=MaterialTheme.typography.labelSmall,fontWeight=FontWeight.Bold)
        }
    }
}

@Composable internal fun ScmTabStrip(labels: List<String>, selected: Int, enabled: Boolean = true, onSelect: (Int) -> Unit) {
    val shape=RoundedCornerShape(10.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().clip(shape).background(if(LocalScmStyle.current==ScmStyle.EMERALD)EmeraldBlack else MaterialTheme.colorScheme.surface).border(1.dp,MaterialTheme.colorScheme.secondary.copy(alpha=.65f),shape).padding(3.dp)){
        val translatedLabels = labels.map { scmTr(it) }
        val widestLabel = translatedLabels.maxOfOrNull { it.length } ?: 0
        val minCellWidth = (widestLabel * 5 + 15).coerceIn(64, 200).dp
        val fit=(maxWidth.value / (minCellWidth.value*LocalDensity.current.fontScale.coerceAtLeast(1f))).toInt().coerceIn(1,labels.size.coerceAtLeast(1))
        val cells=if(labels.size==4&&fit==3)2 else fit
        Column(Modifier.fillMaxWidth().selectableGroup(),verticalArrangement=Arrangement.spacedBy(3.dp)){
            labels.withIndex().chunked(cells).forEach{group->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(3.dp)){
                    group.forEach{(i,title)->ScmSegment(title,i==selected,enabled,Modifier.weight(1f)){onSelect(i)}}
                    repeat(cells-group.size){Spacer(Modifier.weight(1f))}
                }
            }
        }
    }
}
@Composable private fun ScmSegment(title:String,active:Boolean,enabled:Boolean,modifier:Modifier,onClick:()->Unit){
    val motion=LocalScmMotion.current
    val selection by animateFloatAsState(if(active)1f else 0f,tween(if(motion)180 else 0),label="segmentSelection")
    val interaction=remember{MutableInteractionSource()}
    val shape=RoundedCornerShape(7.dp)
    val palette=MaterialTheme.colorScheme
    val emerald=LocalScmStyle.current==ScmStyle.EMERALD
    val gradientColors = if (emerald) {
        listOf(Color(0xFFF9E5A0).copy(alpha = selection), Color(0xFFC79632).copy(alpha = selection))
    } else {
        listOf(palette.primaryContainer.copy(alpha = selection), palette.primaryContainer.copy(alpha = selection))
    }
    Box(modifier.heightIn(min=48.dp).clip(shape).background(Brush.verticalGradient(gradientColors))
        .border(1.dp,if(active)palette.secondary else Color.Transparent,shape).selectable(selected=active,enabled=enabled,role=Role.Tab,interactionSource=interaction,indication=null,onClick=onClick)
        .then(scmPress(interaction)).padding(horizontal=3.dp,vertical=7.dp),contentAlignment=Alignment.Center){
        Text(scmTr(title),color=if(!enabled)palette.onSurfaceVariant.copy(alpha=.55f) else if(active&&emerald)Color(0xFF201606) else if(active)palette.onPrimaryContainer else palette.onSurface,textAlign=TextAlign.Center,
            fontWeight=if(active)FontWeight.Bold else FontWeight.Medium,style=MaterialTheme.typography.labelMedium)
    }
}

@Composable internal fun ScmRoomTile(title:String, subtitle:String, icon:Int, unread:Int, enabled:Boolean=true, onClick:()->Unit){
    val interaction=remember{MutableInteractionSource()}
    val shape=MaterialTheme.shapes.medium
    val emerald=LocalScmStyle.current==ScmStyle.EMERALD
    val c=MaterialTheme.colorScheme
    val frame=if(emerald)Modifier.border(1.dp,metalEdge(),shape)else Modifier.border(1.dp,c.secondary.copy(alpha=.45f),shape)
    Surface(onClick=onClick,enabled=enabled,interactionSource=interaction,modifier=Modifier.fillMaxWidth().then(scmPress(interaction)).then(frame),shape=shape,color=if(emerald)EmeraldBlack else c.surface,contentColor=c.onSurface){
        Row(Modifier.then(if(emerald)Modifier.background(emeraldFill())else Modifier).padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            ScmGoldMedallion(icon,diameter=43)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                Text(scmTr(title),color=c.secondary,fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.titleMedium)
                Text(scmTr(subtitle),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if(unread>0) Badge(containerColor=c.secondary,contentColor=c.onSecondary){Text(if(unread>99)"99+" else unread.toString())}
            else ScmGlyph(R.drawable.ic_scm_arrow)
        }
    }
}

@Composable internal fun ScmBrandHeader(subtitle:String){
    Column(Modifier.fillMaxWidth().padding(vertical=2.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(2.dp)){
        Box(Modifier.size(36.dp).background(Brush.radialGradient(listOf(Color(0x66FFD459),Color.Transparent))),contentAlignment=Alignment.Center){ScmGlyph(R.drawable.ic_scm_crown,Modifier.size(34.dp))}
        Text("SCM Party",color=MaterialTheme.colorScheme.secondary,fontFamily=FontFamily.Serif,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.headlineSmall)
        Text(scmTr(subtitle),color=MaterialTheme.colorScheme.onSurface,textAlign=TextAlign.Center,fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.titleLarge)
    }
}

/** One short highlight per composition; no background animation loop. */
@Composable internal fun scmButtonGlint():Modifier {
    val motion=LocalScmMotion.current
    val phase=remember(motion){Animatable(-.6f)}
    LaunchedEffect(phase){if(motion)phase.animateTo(1.5f,tween(700,delayMillis=120,easing=FastOutSlowInEasing))}
    return if(!motion)Modifier else Modifier.drawWithCache {
        onDrawWithContent {
            drawContent()
            val center=size.width*phase.value
            val band=size.width*.22f
            if(center+band>0&&center-band<size.width&&band>0f){
                drawRect(Brush.linearGradient(listOf(Color.Transparent,Color.White.copy(alpha=.22f),Color.Transparent),start=Offset(center-band,0f),end=Offset(center+band,size.height)))
            }
        }
    }
}

@Composable internal fun ScmReadyMark(){
    Box(Modifier.size(24.dp).clip(CircleShape).background(Brush.radialGradient(listOf(Color(0xFF4BE575),Color(0xFF169447),Color(0xFF0A6E32)))).border(1.dp,Color(0xFF79ED9E),CircleShape),contentAlignment=Alignment.Center){
        Icon(painterResource(R.drawable.ic_scm_check),"Доступно",Modifier.size(17.dp),tint=Color.White)
    }
}
internal fun Modifier.scmPanelLight():Modifier=drawWithCache{
    val glow=Brush.verticalGradient(listOf(Color(0x40FFE6A1),Color(0x0FFFE6A1),Color.Transparent),endY=12.dp.toPx())
    onDrawWithContent{drawContent();drawRect(glow,size=Size(size.width,minOf(size.height,12.dp.toPx())))}
}

/** Lightweight glass material. Actual backdrop refraction requires a separate renderer. */
internal fun scmGlassSurface():Modifier=Modifier.composed{
    var origin by remember{mutableStateOf(Offset.Zero)}
    val config=androidx.compose.ui.platform.LocalConfiguration.current
    val density=LocalDensity.current
    val viewportWidth=with(density){config.screenWidthDp.dp.toPx()}.coerceAtLeast(1f)
    val viewportHeight=with(density){config.screenHeightDp.dp.toPx()}.coerceAtLeast(1f)
    val context=androidx.compose.ui.platform.LocalContext.current
    val lowRam=remember(context){(context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager)?.isLowRamDevice==true}
    val motion=LocalScmMotion.current
    val lens=remember(viewportWidth,viewportHeight,lowRam,motion){if(android.os.Build.VERSION.SDK_INT>=33&&!lowRam&&motion)runCatching{ScmGlassShader.Lens(viewportWidth,viewportHeight)}.getOrNull()else null}
    Modifier.onGloballyPositioned{if(lens!=null)origin=it.positionInRoot()}.drawWithCache{
    val tint=Brush.linearGradient(listOf(Color(0x335D9C8D),Color(0x183C716A),Color(0x55142125)))
    val highlight=Brush.radialGradient(listOf(Color.White.copy(alpha=.20f),Color.Transparent),center=Offset(size.width*.22f,0f),radius=maxOf(size.width,size.height,1f)*.85f)
    onDrawWithContent{
        drawRect(tint)
        val optical=if(android.os.Build.VERSION.SDK_INT>=33&&lens!=null&&size.width>0&&size.height>0)runCatching{
            lens.frame(ScmGlassFrames.frame);lens.update(size.width,size.height,origin.x,origin.y);lens.brush
        }.getOrNull()else null
        if(optical!=null)drawRect(optical)else drawRect(highlight)
        drawContent()
    }
}

}
