package com.scm.party

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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

internal val EmeraldBlack = Color(0xFF04110B)
internal val GoldLight = Color(0xFFFFEBA4)
internal val GoldMid = Color(0xFFD4AF37)
internal val GoldDeep = Color(0xFF795112)
internal fun metalEdge() = Brush.linearGradient(listOf(GoldDeep, GoldLight, GoldMid, GoldDeep, GoldLight))
internal fun goldFill() = Brush.verticalGradient(0f to Color(0xFFFFF8D7), .12f to Color(0xFFFFE489), .46f to Color(0xFFF2C347), .60f to Color(0xFFD69A14), .85f to Color(0xFFFFCC43), 1f to Color(0xFFFFE798))

// Finite, route-keyed transitions: no duplicated screens or perpetual background animation.
@Composable internal fun scmReveal(key: Any?, distance: Float = 9f): Modifier {
    val value = remember(key) { Animatable(0f) }
    val px = with(LocalDensity.current) { distance.dp.toPx() }
    LaunchedEffect(value) { value.animateTo(1f, tween(230, easing = FastOutSlowInEasing)) }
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
    val factor by animateFloatAsState(if (selected) 1.13f else 1f, tween(180, easing = FastOutSlowInEasing), label = "navSelection")
    return Modifier.graphicsLayer { scaleX = factor; scaleY = factor }
}

internal fun emeraldFill() = Brush.verticalGradient(0f to Color(0xFF193D27),.13f to Color(0xFF102A1D),.54f to Color(0xFF07160E),1f to Color(0xFF030B06))

// Static decoration, independent of content. Canvas scales to portrait, Fold and landscape.
@Composable internal fun ScmAtmosphere(modifier: Modifier = Modifier, city: Boolean = false) {
    Canvas(modifier) {
        val w=size.width; val h=size.height
        if(w<=0f || h<=0f) return@Canvas
        drawRect(Brush.verticalGradient(listOf(Color(0xFF08251A),EmeraldBlack,Color(0xFF020805))))
        drawRect(Brush.radialGradient(listOf(Color(0x66329D65),Color(0x00102F20)),center=Offset(w*.48f,h*.05f),radius=w*.9f))
        for(i in 0..6){
            val x=w*(i-1)/5f
            val ray=Path().apply{moveTo(w*.48f,-h*.08f);lineTo(x,h*.75f);lineTo(x+w*.10f,h*.75f);close()}
            drawPath(ray,Brush.verticalGradient(listOf(Color(0x1937C67D),Color.Transparent),endY=h*.72f))
        }
        if(city){
            val horizon=h*.965f;val unit=w/24f
            val heights=intArrayOf(3,5,2,7,4,9,5,12,8,4,7,10,5,3,8,4,6,3,5,8,4,2,6,3)
            heights.forEachIndexed{i,n->
                val bh=n*h*.0048f;val x=i*unit
                drawRect(Color(0xFF09140C),Offset(x,horizon-bh),Size(unit*.83f,bh))
                drawLine(Color(0xA6D4AF37),Offset(x,horizon-bh),Offset(x+unit*.83f,horizon-bh),1.dp.toPx())
                for(j in 1..n){if(j%3!=0)drawRect(Color(0x80EAC45E),Offset(x+unit*.24f,horizon-j*h*.0042f),Size(unit*.15f,h*.003f))}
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
            drawLine(GoldMid,Offset(0f,horizon),Offset(w,horizon),1.dp.toPx())
            drawRect(Brush.verticalGradient(listOf(Color(0x33D4AF37),Color.Transparent),startY=horizon,endY=h),Offset(0f,horizon),Size(w,h-horizon))
        }
    }
}

@Composable internal fun scmPress(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if(pressed) .975f else 1f, tween(120),label="goldPress")
    return Modifier.graphicsLayer { scaleX=scale;scaleY=scale }
}

@Composable internal fun ScmGoldMedallion(icon:Int, modifier:Modifier=Modifier, diameter:Int=48){
    val shape=RoundedCornerShape(50)
    Box(modifier.size(diameter.dp).clip(shape).background(emeraldFill()).border(1.dp,metalEdge(),shape),contentAlignment=Alignment.Center){
        ScmGlyph(icon,Modifier.size((diameter*.56f).dp))
    }
}

@Composable internal fun ScmHeroMark(icon:Int, positive:Boolean=false){
    val scale=remember{androidx.compose.animation.core.Animatable(.86f)}
    LaunchedEffect(icon){scale.snapTo(.86f);scale.animateTo(1f,tween(260))}
    val c=if(positive)Color(0xFF54E896) else Color(0xFF45BFFF)
    Box(Modifier.fillMaxWidth().padding(vertical=6.dp),contentAlignment=Alignment.Center){
        Box(Modifier.size(94.dp).graphicsLayer{scaleX=scale.value;scaleY=scale.value}.background(Brush.radialGradient(listOf(c.copy(alpha=.28f),Color.Transparent))),contentAlignment=Alignment.Center){
            Box(Modifier.size(80.dp).border(1.dp,c.copy(alpha=.65f),shape=RoundedCornerShape(50)),contentAlignment=Alignment.Center){
                Box(Modifier.size(66.dp).clip(CircleShape).background(Brush.radialGradient(if(positive)listOf(Color(0xFF227A37),Color(0xFF063415))else listOf(Color(0xFF158DD0),Color(0xFF074465)))).border(1.dp,c,CircleShape),contentAlignment=Alignment.Center){Icon(painterResource(icon),null,Modifier.size(36.dp),tint=Color.White)}
            }
        }
    }
}

internal data class ScmTileSpec(val title:String,val subtitle:String,val icon:Int,val action:()->Unit)
@Composable internal fun ScmTileGrid(tiles:List<ScmTileSpec>){
    BoxWithConstraints(Modifier.fillMaxWidth()){
        val fontScale=LocalDensity.current.fontScale
        val columns=if(maxWidth>=680.dp&&fontScale<=1.15f)3 else if(maxWidth>=288.dp&&fontScale<=1.3f)2 else 1
        Column(verticalArrangement=Arrangement.spacedBy(9.dp)){
            tiles.chunked(columns).forEach{group->Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(9.dp)){
                group.forEach{tile->
                    val source=remember{MutableInteractionSource()}
                    Surface(onClick=tile.action,interactionSource=source,modifier=Modifier.weight(1f).then(scmPress(source)).heightIn(min=108.dp).border(1.dp,metalEdge(),MaterialTheme.shapes.medium),shape=MaterialTheme.shapes.medium,color=EmeraldBlack,contentColor=Color(0xFFF8F5EB)){
                        Column(Modifier.fillMaxWidth().background(emeraldFill()).padding(10.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(5.dp)){
                            ScmGoldMedallion(tile.icon,diameter=40)
                            Text(tile.title,color=GoldLight,fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center,style=MaterialTheme.typography.titleSmall)
                            if(tile.subtitle.isNotBlank())Text(tile.subtitle,color=MaterialTheme.colorScheme.onSurfaceVariant,textAlign=TextAlign.Center,style=MaterialTheme.typography.labelSmall)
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
    val progress by animateFloatAsState(fraction,tween(240),label="capacity")
    Column(modifier,verticalArrangement=Arrangement.spacedBy(4.dp)){
        Text(label,style=MaterialTheme.typography.labelSmall)
        Text(if(occupied==null||limit==null)"—" else "$occupied/$limit",color=GoldLight,fontWeight=FontWeight.SemiBold)
        LinearProgressIndicator(progress={progress},modifier=Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(50)),color=GoldMid,trackColor=Color(0xFF294435))
    }
}

@Composable internal fun ScmRoundArtwork(slot:Int){
    val shape=MaterialTheme.shapes.medium
    Box(Modifier.fillMaxWidth().height(108.dp).clip(shape).border(1.dp,metalEdge(),shape)){
        ScmAtmosphere(Modifier.matchParentSize(),city=true)
        Row(Modifier.align(Alignment.CenterStart).padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            ScmGoldMedallion(R.drawable.ic_scm_crown,diameter=52)
            Column{Text("SCM PARTY",color=GoldLight,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleLarge);Text(if(slot==1)"ДНЕВНОЙ СБОР" else "ВЕЧЕРНИЙ СБОР",color=GoldMid,style=MaterialTheme.typography.labelMedium)}
        }
    }
}

@Composable internal fun ScmTabStrip(labels: List<String>, selected: Int, enabled: Boolean = true, onSelect: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < (labels.size * 94).dp || LocalDensity.current.fontScale > 1.25f
        if (compact) Column(verticalArrangement=Arrangement.spacedBy(5.dp)) {
            labels.forEachIndexed { i, title ->
                if(i==selected) ScmButton({onSelect(i)}, Modifier.fillMaxWidth(), enabled){Text(title)}
                else ScmOutline({onSelect(i)}, Modifier.fillMaxWidth(), enabled){Text(title)}
            }
        } else Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
            labels.forEachIndexed { i,title ->
                if(i==selected) ScmButton({onSelect(i)},Modifier.weight(1f),enabled){Text(title,style=MaterialTheme.typography.labelMedium)}
                else ScmOutline({onSelect(i)},Modifier.weight(1f),enabled){Text(title,style=MaterialTheme.typography.labelMedium)}
            }
        }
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
        ScmGlyph(R.drawable.ic_scm_crown,Modifier.size(40.dp))
        Text("SCM Party",color=GoldLight,fontFamily=FontFamily.Serif,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.headlineMedium)
        Text(subtitle,color=Color(0xFFF8F5EB),textAlign=TextAlign.Center,fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.titleLarge)
    }
}
