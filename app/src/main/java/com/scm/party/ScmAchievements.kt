package com.scm.party

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal enum class ScmAchievementKind { SCM, DEALER, SPONSOR, GUEST, SEASON }
internal fun scmAchievementLevel(count:Long):Int=when {
    count<=0 -> 0
    count<=20 -> 1
    count<=100 -> 2
    count<=500 -> 3
    else -> 4
}
internal data class ScmAchievement(val kind:ScmAchievementKind,val title:String,val count:Long?,val level:Int,val reason:String)

@Composable internal fun ScmAchievementShelf(achievements:List<ScmAchievement>){
    val highest=achievements.groupBy{it.kind}.values.mapNotNull{it.maxByOrNull{a->a.level}}.sortedBy{it.kind.ordinal}
    if(highest.isEmpty())return
    var selected by remember(highest){mutableStateOf<ScmAchievement?>(null)}
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){
        Text("Достижения SCM",style=MaterialTheme.typography.titleSmall)
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            highest.forEach{achievement->
                Column(Modifier.width(80.dp).clickable(onClickLabel="Подробнее о достижении"){selected=achievement},horizontalAlignment=Alignment.CenterHorizontally){
                    ScmAchievementEmblem(achievement,Modifier.size(64.dp))
                    if(achievement.level>0)Text("Уровень ${achievement.level}",style=MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
    selected?.let{a->
        AlertDialog(onDismissRequest={selected=null},title={Text(a.title)},text={
            Column(horizontalAlignment=Alignment.CenterHorizontally,modifier=Modifier.fillMaxWidth()){
                val motion=LocalScmMotion.current
                val ringColor=MaterialTheme.colorScheme.primary
                val reveal=remember(a){androidx.compose.animation.core.Animatable(if(motion)0f else 1f)}
                LaunchedEffect(a,motion){
                    if(!motion)reveal.snapTo(1f)
                    else{
                        reveal.snapTo(0f)
                        reveal.animateTo(1f,androidx.compose.animation.core.tween(480))
                    }
                }
                Box(Modifier.size(132.dp),contentAlignment=Alignment.Center){
                    Canvas(Modifier.matchParentSize()){
                        val p=reveal.value
                        val radius=size.minDimension*(.30f+.18f*p)
                        drawCircle(ringColor.copy(alpha=if(motion)(1f-p)*.65f else 0f),radius,style=Stroke(2.dp.toPx()))
                        if(motion&&p<1f)drawCircle(ringColor.copy(alpha=(1f-p)*.18f),radius*.86f,style=Stroke(4.dp.toPx()))
                    }
                    ScmAchievementEmblem(a,Modifier.size(100.dp).graphicsLayer{
                        val p=if(motion)reveal.value else 1f
                        scaleX=.78f+.22f*p;scaleY=scaleX;alpha=.35f+.65f*p
                    })
                }
                if(a.level>0)Text("Уровень ${a.level}",style=MaterialTheme.typography.titleMedium)
                a.count?.let{Text("Участий: $it",style=MaterialTheme.typography.titleLarge)}
                if(a.reason.isNotBlank())Text(a.reason)
            }
        },confirmButton={TextButton(onClick={selected=null}){Text("Закрыть")}})
    }
}
@Composable private fun ScmAchievementEmblem(a:ScmAchievement,modifier:Modifier){
    val metal=when(a.level){1->Color(0xFFBD895B);2->Color(0xFFC5D5E4);3->Color(0xFFEBC363);4->Color(0xFF8CE9DA);else->Color(0xFF87938E)}
    val dark=Color(0xFF16352B)
    Canvas(modifier.semantics{contentDescription=a.title+(if(a.level>0)", уровень ${a.level}" else "")}){
        val w=size.width;val h=size.height
        fun point(x:Float,y:Float)=Offset(w*x,h*y)
        fun polygon(vararg coords:Float)=Path().apply{
            moveTo(w*coords[0],h*coords[1])
            for(i in 2 until coords.size step 2)lineTo(w*coords[i],h*coords[i+1])
            close()
        }
        val shield=polygon(.5f,.05f,.9f,.24f,.82f,.7f,.5f,.95f,.18f,.7f,.1f,.24f)
        drawPath(shield,dark)
        drawPath(shield,metal,style=Stroke(w*.025f))
        when(a.kind){
            ScmAchievementKind.SPONSOR->{
                val gem=polygon(.25f,.39f,.36f,.26f,.64f,.26f,.75f,.39f,.5f,.76f)
                drawPath(gem,metal.copy(alpha=.45f));drawPath(gem,metal,style=Stroke(w*.018f))
                drawLine(metal,point(.25f,.39f),point(.75f,.39f),w*.018f)
                for(x in listOf(.36f,.64f))drawLine(metal,point(x,.26f),point(.5f,.76f),w*.018f)
            }
            ScmAchievementKind.DEALER->{
                for(angle in listOf(-35f,35f)){
                    rotate(angle,point(.5f,.5f)){
                        drawRect(metal,point(.26f,.38f),Size(w*.48f,h*.24f))
                        drawRect(dark,point(.29f,.41f),Size(w*.42f,h*.18f),style=Stroke(w*.015f))
                        for(x in listOf(.35f,.65f))drawLine(dark,point(x,.38f),point(x,.62f),w*.018f)
                    }
                }
            }
            ScmAchievementKind.GUEST->{
                drawRect(metal,point(.32f,.25f),Size(w*.36f,h*.49f),style=Stroke(w*.025f))
                drawCircle(metal,w*.075f,point(.5f,.4f))
                drawOval(metal,point(.39f,.49f),Size(w*.22f,h*.13f))
                drawLine(metal,point(.4f,.68f),point(.6f,.68f),w*.018f)
            }
            ScmAchievementKind.SEASON->{
                drawPath(polygon(.31f,.29f,.69f,.29f,.64f,.49f,.5f,.58f,.36f,.49f),metal)
                drawLine(metal,point(.5f,.55f),point(.5f,.72f),w*.05f)
                drawLine(metal,point(.36f,.73f),point(.64f,.73f),w*.04f)
            }
            ScmAchievementKind.SCM->{
                drawPath(polygon(.5f,.24f,.57f,.42f,.76f,.45f,.61f,.57f,.65f,.76f,.5f,.65f,.35f,.76f,.39f,.57f,.24f,.45f,.43f,.42f),metal)
            }
        }
    }
}

internal fun scmProfileAchievements(profile:org.json.JSONObject):List<ScmAchievement>{
    val earned=profile.rows("achievements").mapNotNull{row->
        val kind=ScmAchievementKind.values().firstOrNull{it.name.equals(row.str("kind"),ignoreCase=true)}?:return@mapNotNull null
        val level=row.optInt("level")
        val title=row.str("title")
        if(level !in 1..4||title.isBlank())return@mapNotNull null
        ScmAchievement(kind,title,row.optLong("count").takeIf{row.has("count")&&!row.isNull("count")&&it>=0},level,row.str("reason"))
    }.groupBy{it.kind}.values.mapNotNull{it.maxByOrNull{a->a.level}}.sortedBy{it.kind.ordinal}
    if(earned.isNotEmpty())return earned
    val badge=profile.str("badge")
    if(badge.isBlank())return emptyList()
    val level=when(badge){"Первый сбор"->1;"Завсегдатай"->2;"Ветеран SCM"->3;"Легенда сезона"->4;else->0}
    return listOf(ScmAchievement(ScmAchievementKind.SCM,badge,null,level,"Текущее звание по действующей статистике сервера."))
}
