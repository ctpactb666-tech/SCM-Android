package com.scm.party

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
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
internal fun metalEdge() = Brush.linearGradient(listOf(Color(0xFF76511D),Color(0xFFFFF1B5),GoldMid,Color(0xFF93641D),GoldLight,GoldDeep))
internal fun goldFill() = Brush.verticalGradient(0f to Color(0xFFFFF8D7), .12f to Color(0xFFFFE489), .46f to Color(0xFFF2C347), .60f to Color(0xFFD69A14), .85f to Color(0xFFFFCC43), 1f to Color(0xFFFFE798))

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

// Static decoration, independent of content. Canvas scales to portrait, Fold and landscape.
@Composable internal fun ScmAtmosphere(modifier: Modifier = Modifier, city: Boolean = false) {
    Canvas(modifier) {
        val w=size.width; val h=size.height
        if(w<=0f || h<=0f) return@Canvas
        drawRect(Brush.verticalGradient(0f to Color(0xFF02110A),.34f to Color(0xFF03190E),.76f to Color(0xFF020B06),1f to Color(0xFF010503)))
        drawRect(Brush.radialGradient(listOf(Color(0x4D12743D),Color(0x19074621),Color.Transparent),center=Offset(w*.5f,h*.24f),radius=w*.85f))
        for(i in 0..14){
            val start=Offset(w*.5f,h*.47f)
            val end=Offset(w*(i-3)/8f,-h*.12f)
            drawLine(Brush.linearGradient(listOf(Color.Transparent,Color(0x1724AE4A),Color.Transparent),start=start,end=end),start,end,(2+(i%4)*2).dp.toPx())
            if(i%3==0)drawLine(Brush.linearGradient(listOf(Color.Transparent,Color(0x5536D65B),Color.Transparent),start=start,end=end),start,end,.75.dp.toPx())
        }
        for(i in 0..31){
            val x=w*((i*73+19)%101)/101f;val y=h*((i*37+7)%73)/100f
            val r=(if(i%7==0)1.5f else .6f).dp.toPx()
            drawCircle(if(i%7==0)Color(0x99A5FFC1)else Color(0x3371DFA2),r,Offset(x,y))
            if(i%7==0)drawCircle(Brush.radialGradient(listOf(Color(0x3369FF9B),Color.Transparent),center=Offset(x,y),radius=r*6),r*6,Offset(x,y))
        }
        if(city){
            drawRect(Brush.radialGradient(listOf(Color(0x77E8AD35),Color(0x22855514),Color.Transparent),center=Offset(w*.5f,h*.955f),radius=w*.36f))
            val horizon=h*.952f;val unit=w/24f
            val heights=intArrayOf(3,5,2,7,4,9,5,12,8,4,7,10,5,3,8,4,6,3,5,8,4,2,6,3)
            heights.forEachIndexed{i,n->
                val bh=n*minOf(h*.0065f,w*.012f);val x=i*unit
                drawRect(Brush.horizontalGradient(listOf(Color(0xFF251B08),Color(0xFF100E06),Color(0xFF060A04)),startX=x,endX=x+unit*.83f),Offset(x,horizon-bh),Size(unit*.83f,bh))
                drawLine(Color(0xCCDDAC42),Offset(x,horizon-bh),Offset(x,horizon),.7.dp.toPx())
                drawLine(Color(0xFFFFCF57),Offset(x,horizon-bh),Offset(x+unit*.83f,horizon-bh),.8.dp.toPx())
                for(j in 1..n){if(j%3!=0)for(col in 0..1)drawRect(Color(0xB3F8CF70),Offset(x+unit*(.18f+col*.33f),horizon-j*bh/(n+1)),Size(unit*.13f,minOf(h*.0018f,unit*.11f)))}
            }
            // Bridge cables, golden waterfront reflections and a crown-like central spire.
            val deck = horizon-h*.007f
            val left=w*.08f;val right=w*.36f;val towerTop=horizon-h*.035f
            drawLine(GoldLight.copy(alpha=.8f),Offset(left,deck),Offset(right,deck),1.4.dp.toPx())
            for(tower in listOf(w*.14f,w*.30f)){
                drawLine(GoldMid,Offset(tower,horizon),Offset(tower,towerTop),1.8.dp.toPx())
                for(j in 1..4){val dx=w*.014f*j;drawLine(GoldMid.copy(alpha=.55f),Offset(tower,towerTop),Offset(tower-dx,deck),.6.dp.toPx());drawLine(GoldMid.copy(alpha=.55f),Offset(tower,towerTop),Offset(tower+dx,deck),.6.dp.toPx())}
            }
            for(i in 0..18){val x=w*i/18f;val len=w*(.012f+(i%4)*.009f);val y=horizon+h*(.012f+(i%5)*.012f);drawLine(GoldMid.copy(alpha=.14f),Offset(x,y),Offset(x+len,y),1.dp.toPx())}
            drawLine(GoldMid.copy(alpha=.3f),Offset(0f,horizon),Offset(w,horizon),5.dp.toPx())
            drawLine(GoldLight,Offset(0f,horizon),Offset(w,horizon),1.dp.toPx())
            drawRect(Brush.verticalGradient(listOf(Color(0x33D4AF37),Color.Transparent),startY=horizon,endY=h),Offset(0f,horizon),Size(w,h-horizon))
        }
    }
}

@Composable internal fun scmPress(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if(pressed&&LocalScmMotion.current) .975f else 1f, tween(if(LocalScmMotion.current)120 else 0),label="goldPress")
    return Modifier.graphicsLayer { scaleX=scale;scaleY=scale }
}

@Composable internal fun ScmGoldMedallion(icon:Int, modifier:Modifier=Modifier, diameter:Int=48){
    val shape=RoundedCornerShape(50)
    Box(modifier.size(diameter.dp).clip(shape).background(Brush.radialGradient(listOf(Color(0xFF254B2E),EmeraldBlack))).border(1.dp,metalEdge(),shape),contentAlignment=Alignment.Center){
        ScmGlyph(icon,Modifier.size((diameter*.56f).dp))
    }
}

@Composable internal fun ScmHeroMark(icon:Int, positive:Boolean=false){
    val motion=LocalScmMotion.current
    val scale=remember(icon,motion){Animatable(if(motion).86f else 1f)}
    LaunchedEffect(scale){if(motion)scale.animateTo(1f,tween(260))}
    val c=if(positive)Color(0xFF54E896) else Color(0xFF45BFFF)
    Box(Modifier.fillMaxWidth().padding(vertical=6.dp),contentAlignment=Alignment.Center){
        Box(Modifier.size(94.dp).graphicsLayer{scaleX=scale.value;scaleY=scale.value}.background(Brush.radialGradient(listOf(c.copy(alpha=.28f),Color.Transparent))),contentAlignment=Alignment.Center){
            Box(Modifier.size(80.dp).border(1.5.dp,c.copy(alpha=.9f),shape=RoundedCornerShape(50)),contentAlignment=Alignment.Center){
                Box(Modifier.size(66.dp).clip(CircleShape).background(Brush.radialGradient(if(positive)listOf(Color(0xFF2CAF42),Color(0xFF087A25),Color(0xFF063415))else listOf(Color(0xFF28B8F5),Color(0xFF0A85BF),Color(0xFF074465)))).border(1.5.dp,c,CircleShape),contentAlignment=Alignment.Center){Icon(painterResource(icon),null,Modifier.size(36.dp),tint=Color.White)}
            }
        }
    }
}

internal data class ScmTileSpec(val title:String,val subtitle:String,val icon:Int,val action:()->Unit)
@Composable internal fun ScmTileGrid(tiles:List<ScmTileSpec>,dense:Boolean=false){
    BoxWithConstraints(Modifier.fillMaxWidth()){
        val fontScale=LocalDensity.current.fontScale
        val columns=if((maxWidth>=680.dp || (dense&&maxWidth>=300.dp))&&fontScale<=1.15f)3 else if(maxWidth>=288.dp&&fontScale<=1.3f)2 else 1
        Column(verticalArrangement=Arrangement.spacedBy(9.dp)){
            tiles.chunked(columns).forEach{group->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp)){
                group.forEach{tile->
                    val source=remember{MutableInteractionSource()}
                    Surface(onClick=tile.action,interactionSource=source,modifier=Modifier.weight(1f).then(scmPress(source)).heightIn(min=if(dense)104.dp else 124.dp).shadow(3.dp,MaterialTheme.shapes.medium).border(1.dp,metalEdge(),MaterialTheme.shapes.medium),shape=MaterialTheme.shapes.medium,color=EmeraldBlack,contentColor=Color(0xFFF8F5EB)){
                        Column(Modifier.fillMaxWidth().heightIn(min=if(dense)104.dp else 124.dp).background(emeraldFill()).scmPanelLight().padding(if(dense)7.dp else 11.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp,Alignment.CenterVertically)){
                            Box(Modifier.size(if(dense)40.dp else 54.dp).background(Brush.radialGradient(listOf(Color(0x33F6C34C),Color.Transparent))),contentAlignment=Alignment.Center){ScmGlyph(tile.icon,Modifier.size(if(dense)32.dp else 44.dp))}
                            Text(tile.title,color=Color(0xFFF8F5EB),fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center,style=MaterialTheme.typography.titleSmall)
                            if(tile.subtitle.isNotBlank()&&!dense)Text(tile.subtitle,color=MaterialTheme.colorScheme.onSurfaceVariant,textAlign=TextAlign.Center,style=MaterialTheme.typography.labelSmall)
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
        Text(label,style=MaterialTheme.typography.labelSmall)
        Text(if(occupied==null||limit==null)"—" else "$occupied/$limit",color=GoldLight,fontWeight=FontWeight.SemiBold)
        LinearProgressIndicator(progress={progress},modifier=Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)),color=GoldMid,trackColor=Color(0xFF294435))
    }
}

// Native vector-style lounge artwork. No downloaded photos or fabricated event data.
@Composable internal fun ScmRoundArtwork(slot:Int,modifier:Modifier=Modifier.fillMaxWidth().height(132.dp),showLabel:Boolean=true){
    val shape=MaterialTheme.shapes.medium
    Box(modifier.clip(shape).border(1.dp,metalEdge(),shape)){
        Canvas(Modifier.matchParentSize()){
            val w=size.width;val h=size.height
            if(w<=0f||h<=0f)return@Canvas
            drawRect(Brush.verticalGradient(listOf(Color(0xFF081B33),Color(0xFF382042),Color(0xFFAD5C45),Color(0xFF10140C))))
            drawRect(Brush.radialGradient(listOf(Color(0x77F0A55F),Color.Transparent),center=Offset(w*.72f,h*.58f),radius=w*.48f))
            val heights=intArrayOf(3,7,4,9,5,12,8,6,10,4,8,6,11,5,7,4,9,5)
            val unit=w/heights.size
            heights.forEachIndexed{i,n->
                val x=i*unit;val top=h*.64f-n*h*.026f
                drawRect(Color(0xFF101528),Offset(x,top),Size(unit*.85f,h*.64f-top))
                for(j in 1..n)for(col in 0..1)if((i+j+col)%4!=0)drawRect(if((i+j)%3==0)Color(0xFFFFC86B)else Color(0xFF7D91B5),Offset(x+unit*(.18f+col*.32f),h*.64f-j*h*.024f),Size(unit*.11f,h*.008f))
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
        if(showLabel)Surface(Modifier.align(Alignment.BottomStart).padding(8.dp),shape=RoundedCornerShape(6.dp),color=Color(0xDD06140C),contentColor=GoldLight){
            Text(if(slot==1)"ДНЕВНОЙ СБОР" else "ВЕЧЕРНИЙ СБОР",Modifier.padding(horizontal=8.dp,vertical=4.dp),style=MaterialTheme.typography.labelSmall,fontWeight=FontWeight.Bold)
        }
    }
}

@Composable internal fun ScmTabStrip(labels: List<String>, selected: Int, enabled: Boolean = true, onSelect: (Int) -> Unit) {
    val shape=RoundedCornerShape(10.dp)
    BoxWithConstraints(Modifier.fillMaxWidth().clip(shape).background(EmeraldBlack).border(1.dp,metalEdge(),shape).padding(3.dp)){
        val stacked=maxWidth < (labels.size * 76).dp || LocalDensity.current.fontScale > 1.3f
        if(stacked)Column(Modifier.selectableGroup(),verticalArrangement=Arrangement.spacedBy(3.dp)){
            labels.forEachIndexed{i,title->ScmSegment(title,i==selected,enabled,Modifier.fillMaxWidth()){onSelect(i)}}
        }else Row(Modifier.fillMaxWidth().selectableGroup(),horizontalArrangement=Arrangement.spacedBy(3.dp)){
            labels.forEachIndexed{i,title->ScmSegment(title,i==selected,enabled,Modifier.weight(1f)){onSelect(i)}}
        }
    }
}
@Composable private fun ScmSegment(title:String,active:Boolean,enabled:Boolean,modifier:Modifier,onClick:()->Unit){
    val motion=LocalScmMotion.current
    val selection by animateFloatAsState(if(active)1f else 0f,tween(if(motion)180 else 0),label="segmentSelection")
    val interaction=remember{MutableInteractionSource()}
    val shape=RoundedCornerShape(7.dp)
    Box(modifier.heightIn(min=48.dp).clip(shape).background(Brush.verticalGradient(listOf(Color(0xFF213B22).copy(alpha=selection),Color(0xFF122517).copy(alpha=selection))))
        .border(1.dp,if(active)GoldMid else Color.Transparent,shape).selectable(selected=active,enabled=enabled,role=Role.Tab,interactionSource=interaction,indication=null,onClick=onClick)
        .then(scmPress(interaction)).padding(horizontal=3.dp,vertical=7.dp),contentAlignment=Alignment.Center){
        Text(title,color=if(!enabled)Color(0xFF9DA99F)else if(active)GoldLight else Color(0xFFF0F2E9),textAlign=TextAlign.Center,
            fontWeight=if(active)FontWeight.Bold else FontWeight.Medium,style=MaterialTheme.typography.labelMedium)
    }
}

@Composable internal fun ScmRoomTile(title:String, subtitle:String, icon:Int, unread:Int, enabled:Boolean=true, onClick:()->Unit){
    val interaction=remember{MutableInteractionSource()}
    val shape=MaterialTheme.shapes.medium
    Surface(onClick=onClick,enabled=enabled,interactionSource=interaction,modifier=Modifier.fillMaxWidth().then(scmPress(interaction)).border(1.dp,metalEdge(),shape),shape=shape,color=EmeraldBlack,contentColor=Color(0xFFF8F5EB)){
        Row(Modifier.background(emeraldFill()).padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            ScmGoldMedallion(icon,diameter=43)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                Text(title,color=GoldLight,fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.titleMedium)
                Text(subtitle,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if(unread>0) Badge(containerColor=GoldMid,contentColor=Color(0xFF211600)){Text(if(unread>99)"99+" else unread.toString())}
            else ScmGlyph(R.drawable.ic_scm_arrow)
        }
    }
}

@Composable internal fun ScmBrandHeader(subtitle:String){
    Column(Modifier.fillMaxWidth().padding(vertical=5.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)){
        Box(Modifier.size(42.dp).background(Brush.radialGradient(listOf(Color(0x44FFD459),Color.Transparent))),contentAlignment=Alignment.Center){ScmGlyph(R.drawable.ic_scm_crown,Modifier.size(36.dp))}
        Text("SCM Party",color=GoldLight,fontFamily=FontFamily.Serif,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.headlineSmall)
        Text(subtitle,color=Color(0xFFF8F5EB),textAlign=TextAlign.Center,fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.titleLarge)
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
    val glow=Brush.verticalGradient(listOf(Color(0x22FFE6A1),Color.Transparent),endY=12.dp.toPx())
    onDrawWithContent{drawContent();drawRect(glow,size=Size(size.width,minOf(size.height,12.dp.toPx())))}
}
