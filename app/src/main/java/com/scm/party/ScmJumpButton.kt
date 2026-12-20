package com.scm.party

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

// Physical scroll deltas are independent of LazyColumn.reverseLayout.
internal class ScmJumpScroll(private val threshold:Float):NestedScrollConnection{
    var shown by mutableStateOf(false)
        private set
    private var distance=0f
    fun reset(){shown=false;distance=0f}
    fun reveal(){shown=true;distance=0f}
    override fun onPostScroll(consumed:Offset,available:Offset,source:NestedScrollSource):Offset{
        val dy=consumed.y
        if(dy==0f)return Offset.Zero
        if(dy*distance<0f)distance=0f
        distance+=dy
        if(distance<=-threshold)reveal() else if(distance>=threshold)reset()
        return Offset.Zero
    }
}
@Composable internal fun rememberJumpScroll(room:Any):ScmJumpScroll{
    val threshold=with(LocalDensity.current){100.dp.toPx()}
    return remember(room,threshold){ScmJumpScroll(threshold)}
}
internal fun Modifier.jumpScroll(scroll:ScmJumpScroll)=nestedScroll(scroll)

@Composable internal fun BoxScope.ScmJumpButton(
    list:LazyListState,scroll:ScmJumpScroll,reverse:Boolean,enabled:Boolean,
    newestFirst:List<Pair<Any,Boolean>>,motion:Boolean=LocalScmMotion.current
){
    val scope=rememberCoroutineScope()
    val away by remember(list,reverse){derivedStateOf{
        if(reverse)list.canScrollBackward else list.canScrollForward
    }}
    val latest=newestFirst.firstOrNull()?.first
    var previous by remember(scroll){mutableStateOf<Any?>(null)}
    var unseen by remember(scroll){mutableStateOf(emptySet<Any>())}
    LaunchedEffect(scroll,latest,away){
        val old=previous
        previous=latest
        if(!away||latest==null){
            unseen=emptySet()
            scroll.reset()
        }else if(old!=null&&old!=latest){
            val index=newestFirst.indexOfFirst{it.first==old}
            if(index>0){
                val arrivals=newestFirst.take(index).filter{it.second}.map{it.first}
                if(arrivals.isNotEmpty()){
                    unseen=unseen+arrivals
                    scroll.reveal()
                }
            }
        }
    }
    LaunchedEffect(scroll,unseen,enabled){
        if(!enabled||unseen.isEmpty())return@LaunchedEffect
        snapshotFlow{list.layoutInfo.visibleItemsInfo.map{it.key}.toSet()}.collect{seen->
            if(seen.any{it in unseen})unseen=unseen-seen
        }
    }
    val duration=if(motion)160 else 0
    androidx.compose.animation.AnimatedVisibility(
        visible=enabled&&away&&scroll.shown&&latest!=null,
        modifier=Modifier.align(Alignment.BottomEnd).padding(end=8.dp,bottom=6.dp),
        enter=fadeIn(tween(duration))+slideInVertically(tween(duration)){it/2},
        exit=fadeOut(tween(duration))+slideOutVertically(tween(duration)){it/2}
    ){
        Box(Modifier.width(48.dp).height(56.dp),contentAlignment=Alignment.BottomCenter){
            val tint=MaterialTheme.colorScheme.onSurfaceVariant
            Surface(onClick={
                scroll.reset()
                scope.launch{
                    val target=if(reverse)0 else (list.layoutInfo.totalItemsCount-1).coerceAtLeast(0)
                    if(motion)list.animateScrollToItem(target) else list.scrollToItem(target)
                    if(!reverse&&list.canScrollForward){
                        val height=list.layoutInfo.visibleItemsInfo.lastOrNull{it.index==target}?.size?:0
                        if(height>0)list.scrollToItem(target,height)
                    }
                }
            },shape=CircleShape,modifier=Modifier.size(42.dp).semantics{contentDescription="К последнему сообщению"},
                color=MaterialTheme.colorScheme.surfaceContainerHigh,shadowElevation=3.dp){
                Box(contentAlignment=Alignment.Center){
                    Canvas(Modifier.size(20.dp)){
                        val mid=Offset(size.width*.5f,size.height*.68f)
                        for(x in listOf(.16f,.84f))drawLine(tint,Offset(size.width*x,size.height*.34f),mid,2.4.dp.toPx(),StrokeCap.Round)
                    }
                }
            }
            if(unseen.isNotEmpty())Surface(shape=CircleShape,modifier=Modifier.align(Alignment.TopCenter),
                color=MaterialTheme.colorScheme.primary,contentColor=MaterialTheme.colorScheme.onPrimary){
                Text(if(unseen.size>99)"99+" else unseen.size.toString(),Modifier.padding(horizontal=7.dp,vertical=1.dp),
                    fontSize=12.sp,lineHeight=16.sp,maxLines=1)
            }
        }
    }
}
