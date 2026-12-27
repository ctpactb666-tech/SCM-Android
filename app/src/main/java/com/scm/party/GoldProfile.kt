package com.scm.party

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream

internal suspend fun goldAvatarBytes(ctx:Context,uri:Uri):String=withContext(Dispatchers.IO){
    val options=BitmapFactory.Options().apply{inJustDecodeBounds=true}
    ctx.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,options)}
    require(options.outWidth>0&&options.outHeight>0){"Некорректное изображение"}
    var sample=1;while(maxOf(options.outWidth,options.outHeight)/sample>1024)sample*=2
    val src=ctx.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply{inSampleSize=sample})}?:error("Не удалось открыть изображение")
    val side=minOf(src.width,src.height);val cropped=Bitmap.createBitmap(src,(src.width-side)/2,(src.height-side)/2,side,side);val scaled=Bitmap.createScaledBitmap(cropped,256,256,true)
    val out=ByteArrayOutputStream();scaled.compress(Bitmap.CompressFormat.JPEG,85,out);val bytes=out.toByteArray();require(bytes.size<=256*1024);Base64.encodeToString(bytes,Base64.NO_WRAP)
}
@Composable internal fun GoldAvatar(token:String,version:String,uid:Long?=null,room:String?=null,size:Dp=44.dp,showBorder:Boolean=true){
    val ctx=LocalContext.current
    var bitmap by remember(token,version,uid,room){mutableStateOf<Bitmap?>(null)}
    LaunchedEffect(token,version,uid,room){
        if(!Regex("[0-9a-f]{32}").matches(version))return@LaunchedEffect
        repeat(3){
            try{
                bitmap=ScmAvatarCache.loadGold(ctx.applicationContext,token,version){
                    val req=if(uid!=null&&room!=null)json("uid" to uid,"room" to room)else JSONObject()
                    val res=goldAction(token,"chat","avatar_get",req)
                    if(res.str("avatar_version")==version)Base64.decode(res.str("avatar"),Base64.DEFAULT)else null
                }
                if(bitmap!=null)return@LaunchedEffect
            }catch(e:CancellationException){throw e}catch(_:Exception){}
            kotlinx.coroutines.delay(1500)
        }
    }
    Box(Modifier.size(size).clip(CircleShape).then(if(showBorder)Modifier.border(2.dp,metalEdge(),CircleShape) else Modifier),contentAlignment=Alignment.Center){val b=bitmap;if(b!=null)Image(b.asImageBitmap(),"Аватар",Modifier.fillMaxSize().then(scmReveal(version,0f)),contentScale=ContentScale.Crop)else Image(painterResource(R.drawable.scm_avatar_default),"Аватар по умолчанию",Modifier.fillMaxSize(),contentScale=ContentScale.Crop)}
}
@Composable internal fun GoldIdentity(token:String,home:JSONObject,user:JSONObject?,editable:Boolean=false,onChanged:(JSONObject)->Unit={},onRating:(()->Unit)?=null,profileView:Boolean=false,gameSwitch:(@Composable ()->Unit)?=null){
    val ctx=LocalContext.current;val scope=rememberCoroutineScope()
    var error by remember(token){mutableStateOf("")};var status by remember(token){mutableStateOf("")}
    var busy by remember(token){mutableStateOf(false)};var confirmRemove by remember(token){mutableStateOf(false)};var photoMenu by remember(token){mutableStateOf(false)}
    suspend fun save(value:String?){
        busy=true;error="";status=""
        try{
            val saved=goldAction(token,"chat","avatar_set",json("avatar" to value))
            val version=saved.str("avatar_version")
            // Confirm server persistence, not just the local image picker result.
            val stored=goldAction(token,"chat","avatar_get")
            check(stored.str("avatar_version")==version && (if(value==null)stored.isNull("avatar") else stored.str("avatar").isNotBlank())){"Сервер не подтвердил сохранение фотографии"}
            val updated=JSONObject((user?:JSONObject()).toString()).put("avatar_version",if(version.isBlank())JSONObject.NULL else version)
            onChanged(updated)
            status=if(value==null)"Аватар удалён" else "Аватар сохранён на сервере"
        }catch(e:CancellationException){throw e}catch(e:Exception){error=if(e is ApiError)goldError(e) else e.message?.take(160) ?: "Не удалось сохранить аватар"}finally{busy=false}
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetContent()){uri->
        if(uri!=null&&editable&&!busy)scope.launch{
            busy=true
            try{val bytes=goldAvatarBytes(ctx,uri);save(bytes)}catch(e:CancellationException){throw e}catch(e:Exception){error=e.message?.take(160)?:"Не удалось открыть фотографию"}finally{busy=false}
        }
    }
    val profile=home.optJSONObject("profile")?:JSONObject()
    val owner=user?.optLong("uid")?.takeIf{it>0}?:profile.optLong("uid")
    var ownDesign by remember(token,owner){mutableStateOf<JSONObject?>(null)}
    var verifiedAvatarVersion by remember(token,owner,user?.str("avatar_version")){mutableStateOf<String?>(null)}
    LaunchedEffect(token,owner,user?.str("avatar_version"),profileView){
        if(profileView&&!editable){
            try{
                val stored=goldAction(token,"chat","avatar_get")
                verifiedAvatarVersion=stored.str("avatar_version").takeIf{it.matches(Regex("[0-9a-f]{32}"))}.orEmpty()
            }catch(e:CancellationException){throw e}catch(_:Exception){}
        }
    }
    val displayAvatarVersion=verifiedAvatarVersion?:user?.str("avatar_version").orEmpty().ifBlank{profile.str("avatar_version")}

    LaunchedEffect(token,owner,profileView,editable){
        if(profileView&&!editable&&owner>0){
            try{
                val fresh=goldAction(token,"chat","studio_get")
                if(fresh.optLong("uid")==owner)ownDesign=fresh.getJSONObject("profile")
            }catch(e:CancellationException){throw e}catch(_:Exception){}
        }
    }
    @Composable fun identityDetails(modifier:Modifier=Modifier){
        Row(modifier,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            GoldAvatar(token,user?.str("avatar_version").orEmpty(),size=68.dp)
            Column(Modifier.weight(1f)){
                ScmName(profile.str("nickname"),profile.str("role"))
                ScmCopyText(profile.str("tag"),"Игровой тег")
                (user?.optLong("uid")?.takeIf{it>0}?:profile.optLong("uid").takeIf{it>0})?.let{Text("ID: $it",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                if(user!=null)Text(scmTr("● Онлайн"),color=Color(0xFF71E9A1),style=MaterialTheme.typography.labelSmall)
                GoldRoleBadge(profile.str("role"))
            }
        }
    }
    @Composable fun avatarAction(remove:Boolean,modifier:Modifier=Modifier){
        TextButton(onClick={if(remove)confirmRemove=true else picker.launch("image/*")},modifier=modifier.heightIn(min=48.dp),enabled=!busy,contentPadding=PaddingValues(horizontal=4.dp,vertical=4.dp)){
            Icon(painterResource(if(remove)R.drawable.ic_scm_delete else R.drawable.ic_scm_edit),null,Modifier.size(18.dp))
            Spacer(Modifier.width(5.dp))
            Text(scmTr(if(remove)"Удалить аватарку" else if(user?.str("avatar_version").isNullOrBlank())"Выбрать аватарку" else "Заменить аватарку"),style=MaterialTheme.typography.labelMedium,maxLines=2)
        }
    }
    Column(Modifier.fillMaxWidth().padding(vertical=2.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)){
        if(editable||profileView){
            Column(Modifier.widthIn(max=640.dp).fillMaxWidth().then(if(profileView&&!editable) Modifier.padding(vertical=4.dp) else Modifier.padding(vertical=2.dp)),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(if(profileView&&!editable)4.dp else 3.dp)){
                Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center){
                    
                    Box(contentAlignment=Alignment.BottomEnd){
                    val design=ownDesign
                    if(profileView&&!editable){
                        StudioHero(token,JSONObject().put("uid",owner).put("nickname",profile.str("nickname")).put("avatar_version",displayAvatarVersion),design?:JSONObject(),own=true)
                    }else GoldAvatar(token,user?.str("avatar_version").orEmpty(),size=if(profileView&&!editable)112.dp else 96.dp)
                    if(editable)IconButton(onClick={photoMenu=true},enabled=!busy,modifier=Modifier.size(40.dp).background(MaterialTheme.colorScheme.surface,CircleShape)){Icon(painterResource(R.drawable.ic_scm_edit),"Изменить фото",Modifier.size(20.dp))}
                    if(editable)DropdownMenu(expanded=photoMenu,onDismissRequest={photoMenu=false}){
                        DropdownMenuItem(text={Text("Выбрать фото")},onClick={photoMenu=false;picker.launch("image/*")})
                        if(!user?.str("avatar_version").isNullOrBlank())DropdownMenuItem(text={Text("Удалить фото")},onClick={photoMenu=false;confirmRemove=true})
                    }
                }
                }
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    if(onRating!=null)Spacer(Modifier.width(48.dp))
                    Box(Modifier.weight(1f),contentAlignment=Alignment.Center){ScmProfileIdentity(profile.str("nickname"),profile.str("tag"),profile.str("role"),user!=null)}
                    if(onRating!=null)IconButton(onClick=onRating,modifier=Modifier.size(48.dp)){ScmCityIcon(R.drawable.scm_city_ranking,Modifier.size(32.dp))}
                }
                if(profileView&&!editable&&owner>0){
                    ScmAchievementShelf(ownDesign?.let{scmProfileAchievements(it)}.orEmpty())
                }
                if(gameSwitch!=null&&!profileView)gameSwitch()
            }
        }else identityDetails(Modifier.fillMaxWidth())
        if(owner>0){
            if(editable)ScmOwnBio(owner,token)
            else if(profileView)ScmPublicBio(ownDesign?.str("bio").orEmpty())
        }
        if(editable){
            if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
            if(status.isNotBlank())ScmBanner(status)
        }
        if(error.isNotBlank())ScmBanner(error,true)
    }
    if(confirmRemove&&editable)ScmDialog(onDismissRequest={confirmRemove=false},title={Text(scmTr("Удалить аватарку?"))},text={Text(scmTr("Вместо фотографии будет показан стандартный значок SCM."))},confirmButton={TextButton(enabled=!busy,onClick={confirmRemove=false;scope.launch{save(null)}}){Text(scmTr("Удалить"))}},dismissButton={TextButton(onClick={confirmRemove=false}){Text(scmTr("Отмена"))}})
}
internal fun scmRatingMilestones(category:String,item:JSONObject):Int {
    val (value,thresholds)=when(category){
        "donat"->item.optLong("tickets") to listOf(50,100,200,700,1200,1700,2200,2700)
        "ruby"->item.optLong("diamonds") to listOf(2000,10000,100000,300000,500000,700000,900000,1100000)
        "guest"->item.optLong("guest") to listOf(10,50,200,700,1200,1700,2200,2700)
        else->item.optLong("total",item.optLong("donat")+item.optLong("ruby")+item.optLong("guest")) to listOf(10,50,100,300,500,700,900,1100)
    }
    return thresholds.count{value>=it}
}

@Composable private fun GoldRatingStats(category:String,item:JSONObject){
    when(category){
        "guest"->Text("🎮 ${item.optInt("guest")}")
        "donat"->Text("🎮 ${item.optInt("donat")}  ·  🎫 ${item.optLong("tickets")}")
        "ruby"->Text("🎮 ${item.optInt("ruby")}  ·  💎 ${item.optLong("diamonds")}")
        else->{
            Text("${item.optInt("total",item.optInt("donat")+item.optInt("ruby")+item.optInt("guest"))} сб")
            Text("💰 ${item.optInt("donat")}  ·  💎 ${item.optInt("ruby")}  ·  🎲 ${item.optInt("guest")}",style=MaterialTheme.typography.bodySmall)
        }
    }
    val filled=scmRatingMilestones(category,item)
    val color=when(item.optInt("rank")){1->Color(0xFFEAC65A);2->Color(0xFFCED3DC);3->Color(0xFFC78949);else->Color(0xFF5598DB)}
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(3.dp)){
        repeat(8){index->Box(Modifier.weight(1f).height(7.dp).clip(MaterialTheme.shapes.small).background(if(index<filled)color else MaterialTheme.colorScheme.onSurface.copy(alpha=.14f)))}
    }
}
internal fun ratingCount(category:String,item:JSONObject):Long = when(category){
    "donat"->item.optLong("tickets")
    "ruby"->item.optLong("diamonds")
    "guest"->item.optLong("guest")
    else->item.optLong("total",item.optLong("donat")+item.optLong("ruby")+item.optLong("guest"))
}

internal fun ratingMetricLabel(category:String)=when(category){"donat"->"Билеты";"ruby"->"Алмазы";else->"Сборы"}

@Composable private fun GoldRatingAvatar(token:String,version:String,modifier:Modifier=Modifier){
    val ctx=LocalContext.current
    var bitmap by remember(token,version){mutableStateOf<Bitmap?>(null)}
    LaunchedEffect(token,version){
        if(token.isBlank()||!Regex("[0-9a-f]{32}").matches(version))return@LaunchedEffect
        try{
            bitmap=ScmAvatarCache.loadGold(ctx.applicationContext,token,version){
                val result=goldAction(token,"reports","rating_avatar",json("avatar_version" to version))
                if(result.str("avatar_version")==version)Base64.decode(result.str("avatar"),Base64.DEFAULT)else null
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){}
    }
    val photo=bitmap
    if(photo!=null)Image(photo.asImageBitmap(),"Аватар",modifier,contentScale=ContentScale.Crop)
    else Image(painterResource(R.drawable.scm_avatar_default),"Аватар по умолчанию",modifier,contentScale=ContentScale.Crop)
}

@Composable internal fun GoldRatingLeaderboard(category:String,items:List<JSONObject>,mine:JSONObject?,query:String,section:Int=0,token:String=""){
    val needle=query.trim()
    val rows=items.filter{item->listOf("name","nickname","tag").any{item.str(it).contains(needle,ignoreCase=true)}}
    val top=if(needle.isBlank())rows.filter{it.optInt("rank") in 1..3}.associateBy{it.optInt("rank")} else emptyMap()
    val rest=if(needle.isBlank()&&section!=2)rows.filter{it.optInt("rank") !in 1..3} else rows
    val colors=listOf(Color(0xFFEAC65A),Color(0xFFCED3DC),Color(0xFFC78949))
    if(top.isNotEmpty()&&section!=2){
        BoxWithConstraints(Modifier.fillMaxWidth()){
            val compactPodium=maxWidth<360.dp
            val stackedPodium=maxWidth<300.dp||androidx.compose.ui.platform.LocalDensity.current.fontScale>1.3f
            @Composable fun Podium(rank:Int,modifier:Modifier=Modifier){
                val item=top[rank]
                val color=colors[rank-1]
                Column(modifier.padding(horizontal=2.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Bottom){
                    if(item!=null){
                        Box(Modifier.size(if(rank==1){if(compactPodium)100.dp else 114.dp}else{if(compactPodium)82.dp else 92.dp}),contentAlignment=Alignment.Center){
                            Canvas(Modifier.fillMaxSize()){
                                val w=size.width;val h=size.height
                                for(side in listOf(-1f,1f)){
                                    fun p(x:Float,y:Float)=Offset(w*(.5f+side*x),h*y)
                                    val stem=androidx.compose.ui.graphics.Path().apply{
                                        moveTo(p(.04f,.96f).x,p(.04f,.96f).y)
                                        quadraticBezierTo(p(.48f,.89f).x,p(.48f,.89f).y,p(.43f,.34f).x,p(.43f,.34f).y)
                                    }
                                    drawPath(stem,color,style=androidx.compose.ui.graphics.drawscope.Stroke(2.2.dp.toPx()))
                                    for(i in 0..6){
                                        val t=i/6f
                                        val angle=(78f-76f*t)*kotlin.math.PI/180.0
                                        val x=(.43*kotlin.math.cos(angle)).toFloat()
                                        val y=(.49+.43*kotlin.math.sin(angle)).toFloat()
                                        for(outer in listOf(true,false)){
                                            val a=p(x,y)
                                            val b=p((x+(if(outer).105f else -.095f)*(1f-.25f*t)).coerceAtMost(.49f),y-.18f)
                                            val mid=Offset((a.x+b.x)/2,(a.y+b.y)/2)
                                            val dx=b.x-a.x;val dy=b.y-a.y
                                            val leaf=androidx.compose.ui.graphics.Path().apply{
                                                moveTo(a.x,a.y)
                                                quadraticBezierTo(mid.x-dy*.34f,mid.y+dx*.34f,b.x,b.y)
                                                quadraticBezierTo(mid.x+dy*.34f,mid.y-dx*.34f,a.x,a.y)
                                                close()
                                            }
                                            val shadow=when(rank){1->Color(0xFF795019);2->Color(0xFF505966);else->Color(0xFF70401F)}
                                            val highlight=when(rank){1->Color(0xFFFFF1B8);2->Color(0xFFF4FAFF);else->Color(0xFFFFD1A0)}
                                            drawPath(leaf,Brush.linearGradient(listOf(shadow,color,highlight,color,shadow),start=Offset(mid.x-dy*.34f,mid.y+dx*.34f),end=Offset(mid.x+dy*.34f,mid.y-dx*.34f)))
                                            drawPath(leaf,shadow.copy(alpha=.8f),style=androidx.compose.ui.graphics.drawscope.Stroke(.45.dp.toPx()))
                                            drawLine(highlight.copy(alpha=.85f),a,b,strokeWidth=.55.dp.toPx())
                                            for(v in 1..3){
                                                val f=v/4f
                                                val root=Offset(a.x+dx*f,a.y+dy*f)
                                                val tip=Offset(root.x-dy*.09f,root.y+dx*.09f)
                                                drawLine(highlight.copy(alpha=.55f),root,tip,strokeWidth=.35.dp.toPx())
                                            }
                                        }
                                    }
                                }
                            }
                            Box(Modifier.size(if(rank==1){if(compactPodium)80.dp else 92.dp}else{if(compactPodium)64.dp else 72.dp}).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surface.copy(alpha=.94f)).border(3.dp,Brush.linearGradient(listOf(Color(0xFFFFF3CE),color,Color(0xFF57452B),color)),CircleShape),contentAlignment=Alignment.Center){
                                GoldRatingAvatar(token,item.str("avatar_version"),Modifier.fillMaxSize())
                            }
                        }
                        Box(Modifier.offset(y=(-20).dp).size(if(rank==1)42.dp else 36.dp),contentAlignment=Alignment.Center){
                            Canvas(Modifier.fillMaxSize()){
                                val shield=androidx.compose.ui.graphics.Path().apply{moveTo(size.width*.5f,1f);lineTo(size.width*.94f,size.height*.23f);lineTo(size.width*.82f,size.height*.73f);lineTo(size.width*.5f,size.height*.97f);lineTo(size.width*.18f,size.height*.73f);lineTo(size.width*.06f,size.height*.23f);close()}
                                drawPath(shield,Brush.verticalGradient(listOf(color,Color(0xFF34291B),Color(0xFF101A15))))
                                drawPath(shield,color,style=androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                            }
                            Text("$rank",color=Color.White,style=MaterialTheme.typography.titleMedium)
                        }
                        Column(Modifier.fillMaxWidth().heightIn(min=when(rank){1->154.dp;2->130.dp;else->108.dp})
                            .background(Brush.horizontalGradient(listOf(color.copy(alpha=.85f),Color(0xFF142C24),Color(0xFF001B13),Color(0xFF142C24),color.copy(alpha=.75f))),RoundedCornerShape(topStart=6.dp,topEnd=6.dp))
                            .border(2.dp,color,RoundedCornerShape(topStart=6.dp,topEnd=6.dp))
                            .padding(5.dp)
                            .background(Brush.verticalGradient(listOf(Color(0xFF174238),Color(0xFF001B13),Color(0xFF000E09))),RoundedCornerShape(3.dp))
                            .border(1.dp,color.copy(alpha=.65f),RoundedCornerShape(3.dp)).padding(horizontal=3.dp,vertical=10.dp),
                            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                            val displayName=item.str("nickname").ifBlank{item.str("name")}.ifBlank{"—"}
                            val nameSize=when{displayName.length>18->10;displayName.length>12->11;displayName.length>9->12;else->15}
                            Box(Modifier.fillMaxWidth().heightIn(min=44.dp),contentAlignment=Alignment.Center){
                                Text(displayName,style=MaterialTheme.typography.titleMedium,fontSize=nameSize.sp,maxLines=if(displayName.contains(' '))2 else 1,softWrap=displayName.contains(' '),overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                            }
                            Text(scmTr(ratingMetricLabel(category)),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(ratingCount(category,item).toString(),color=color,style=MaterialTheme.typography.headlineSmall)
                        }
                    }
                }
            }
            if(stackedPodium)Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(12.dp)){listOf(1,2,3).filter{top.containsKey(it)}.forEach{Podium(it,Modifier.fillMaxWidth())}}
            else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.Bottom){listOf(2,1,3).forEach{Podium(it,Modifier.weight(1f))}}
        }
        Canvas(Modifier.fillMaxWidth().height(22.dp)){
            val w=size.width;val h=size.height
            drawRect(Brush.verticalGradient(listOf(Color(0xFF72501E),Color(0xFFFFE6A0),Color(0xFFC29A49),Color(0xFF392B16),Color(0xFF071E16),Color(0xFF17382B),Color(0xFFD8B45D),Color(0xFF62451B))))
            drawLine(GoldLight,Offset(0f,h*.18f),Offset(w,h*.18f),strokeWidth=1.dp.toPx())
            for(i in -7..7){drawLine(GoldLight,Offset(w*.5f,h*.88f),Offset(w*.5f+i*w*.021f,h*.15f),strokeWidth=.8.dp.toPx())}
            drawLine(Color(0xFF9B773C),Offset(0f,h*.91f),Offset(w,h*.91f),strokeWidth=1.dp.toPx())
            drawLine(Color(0xFFFFE6A0),Offset(0f,h*.07f),Offset(w,h*.07f),strokeWidth=.7.dp.toPx())
        }
    }
    if(section!=1&&rest.isNotEmpty())Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
        Text(scmTr(if(needle.isBlank())"Все участники" else "Результаты поиска"),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,color=GoldLight)
        Text(scmTr(ratingMetricLabel(category)),style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if(section!=1)rest.forEach{item->
        val rank=item.optInt("rank")
        val isMine=mine!=null&&rank>0&&rank==mine.optInt("rank")
        val shape=RoundedCornerShape(10.dp)
        Row(Modifier.fillMaxWidth().background(if(isMine)MaterialTheme.colorScheme.primaryContainer.copy(alpha=.75f) else Color.Transparent,shape)
            .then(if(isMine)Modifier.border(1.dp,GoldLight.copy(alpha=.8f),shape) else Modifier)
            .heightIn(min=60.dp).padding(horizontal=12.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            Text("$rank",color=GoldLight,style=MaterialTheme.typography.titleMedium,modifier=Modifier.widthIn(min=28.dp))
            GoldRatingAvatar(token,item.str("avatar_version"),Modifier.size(42.dp).clip(CircleShape).border(1.dp,GoldLight.copy(alpha=.7f),CircleShape))
            Column(Modifier.weight(1f)){ScmCopyText(item.str("nickname").ifBlank{item.str("name")},"Имя");if(item.str("tag").isNotBlank())Text(item.str("tag"),style=MaterialTheme.typography.labelSmall);if(isMine)Text(scmTr("Это вы"),color=GoldLight,style=MaterialTheme.typography.labelSmall)}
            Text(ratingCount(category,item).toString(),style=MaterialTheme.typography.titleMedium)
        }
        if(!isMine)HorizontalDivider(color=GoldLight.copy(alpha=.20f))
    }
    if(section!=1&&items.isNotEmpty()&&rows.isEmpty())Text(scmTr("Никого не найдено среди показанных участников"))
}

@Composable private fun GoldRatingTabs(categories:List<Pair<String,String>>,selected:String,onSelect:(String)->Unit){
    BoxWithConstraints(Modifier.fillMaxWidth()){
        val scroll=maxWidth<310.dp||androidx.compose.ui.platform.LocalDensity.current.fontScale>1.3f
        Row(Modifier.fillMaxWidth().then(if(scroll)Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()) else Modifier).selectableGroup(),horizontalArrangement=Arrangement.spacedBy(5.dp)){
            categories.forEach{(key,title)->
                val active=key==selected
                Box((if(scroll)Modifier.widthIn(min=88.dp) else Modifier.weight(1f)).heightIn(min=44.dp)
                    .clip(CircleShape).background(if(active)MaterialTheme.colorScheme.primaryContainer.copy(alpha=.9f) else MaterialTheme.colorScheme.surface.copy(alpha=.75f))
                    .border(1.dp,if(active)MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurface.copy(alpha=.28f),CircleShape)
                    .selectable(selected=active,role=Role.Tab,onClick={onSelect(key)}).padding(horizontal=5.dp,vertical=8.dp),contentAlignment=Alignment.Center){
                    Text(scmTr(title),style=MaterialTheme.typography.labelMedium,maxLines=2,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
    }
}

@Composable internal fun GoldRating(token:String){
    val firstPages=remember(token){mutableMapOf<String,JSONObject>()}
    var result by remember(token){mutableStateOf<JSONObject?>(null)}
    var category by remember{mutableStateOf("all")}
    var error by remember{mutableStateOf("")}
    var query by remember{mutableStateOf("")}
    var reload by remember{mutableIntStateOf(0)}
    var legacy by remember(token){mutableStateOf(false)}
    var loadingNext by remember(token){mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    val categories=listOf("all" to "Общий","donat" to "Дилеры","ruby" to "Спонсоры","guest" to "Гости")
    LaunchedEffect(token,category,query,reload){
        result=if(query.isBlank())firstPages[category] else null;error="";loadingNext=false
        if(query.isNotBlank())kotlinx.coroutines.delay(350)
        try{
            val response=try{goldAction(token,"reports","rating_page",json("category" to category,"limit" to 30,"offset" to 0,"query" to query.trim()))}
            catch(e:ApiError){if(!e.isMissingApi())throw e;legacy=true;goldAction(token,"reports","rating",json("category" to category,"limit" to 50))}
            if(response.has("has_more"))legacy=false
            if(query.isBlank())firstPages[category]=response
            result=response
        }catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}
    }
    ScmSection("Рейтинг игроков","Успешно завершённые сборы · текущий период")
    GoldRatingTabs(categories,category){category=it}
    result?.str("reset_date")?.takeIf{it.isNotBlank()}?.let{Text("Обнулится: $it",color=GoldLight)}
    val mine=result?.optJSONObject("mine")
    val rows=result?.rows("rows").orEmpty()
    GoldRatingLeaderboard(category,rows,mine,query,section=1,token=token)
    OutlinedTextField(query,{query=it.take(50)},Modifier.fillMaxWidth(),label={Text(scmTr(if(legacy)"Поиск среди первых 50" else "Поиск по нику или тегу"))},singleLine=true)
    TextButton(onClick={reload++},modifier=Modifier.heightIn(min=48.dp)){Text(scmTr("Обновить рейтинг"))}
    if(legacy)Text(scmTr("Показаны первые 50 мест. Для полного рейтинга требуется обновление сервера."),style=MaterialTheme.typography.bodySmall)
    if(error.isNotBlank())ScmBanner(error,true)
    if(result==null&&error.isBlank())LinearProgressIndicator(Modifier.fillMaxWidth())
    GoldRatingLeaderboard(category,rows,mine,query,section=2,token=token)
    if(result!=null&&rows.isEmpty())Text(scmTr(if(query.isBlank())"Нет участников в выбранном рейтинге" else "По вашему запросу ничего не найдено"))
    if(result?.optBoolean("has_more")==true){
        ScmOutline({
            val selectedCategory=category;val selectedQuery=query;val previous=result
            scope.launch{
                if(loadingNext)return@launch
                loadingNext=true
                try{
                    val page=goldAction(token,"reports","rating_page",json("category" to selectedCategory,"limit" to 30,"offset" to rows.size,"query" to selectedQuery.trim()))
                    if(category==selectedCategory&&query==selectedQuery&&result===previous){
                        val combined=org.json.JSONArray();rows.forEach{combined.put(it)};page.rows("rows").forEach{combined.put(it)}
                        result=JSONObject(page.toString()).put("rows",combined);error=""
                    }
                }catch(e:CancellationException){throw e}catch(e:Exception){if(category==selectedCategory&&query==selectedQuery)error=goldError(e)}finally{loadingNext=false}
            }
        },Modifier.fillMaxWidth(),!loadingNext){Text(scmTr(if(loadingNext)"Загрузка…" else "Показать ещё"))}
    }
    mine?.let{ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
        Text(scmTr("Ваше место: ")+it.optInt("rank").takeIf{rank->rank>0}.let{rank->rank?.toString()?:"—"},color=GoldLight,style=MaterialTheme.typography.titleLarge)
        GoldRatingStats(category,it)
    }}}
}

internal fun ownPaymentState(row:JSONObject):String{
    val status=row.str("status")
    val hasReceipt=row.optBoolean("has_receipt")
    if(row.str("role")=="guest")return "confirmed"
    if(!hasReceipt)return if(row.str("payment_state")=="expired")"expired" else "draft"
    return when(status){"approved"->"confirmed";"pending","processing","pending_review"->"review";"rejected"->"rejected";else->"unknown"}
}

@Composable internal fun GoldPersonalCollections(token:String,rounds:List<JSONObject>,slot:Int?=null,home:Boolean=false,onOpen:((Int,Boolean)->Unit)?=null){
    val snapshots=LocalReceiptSessionSnapshots.current
    fun filterOwn(data:JSONObject)=data.rows("receipts").filter{(slot==null||it.optInt("slot")==slot)&&it.str("role") in listOf("donat","ruby","guest")}
    var rows by remember(token,slot,snapshots){mutableStateOf(snapshots?.own?.let(::filterOwn))}
    var error by remember(token,slot){mutableStateOf("")}
    var refreshing by remember(token,slot){mutableStateOf(false)}
    val scope=rememberCoroutineScope()
    suspend fun load(){
        if(refreshing)return
        refreshing=true
        try{
            val fresh=filterOwn(snapshots?.own{goldAction(token,"receipts","mine")}?:goldAction(token,"receipts","mine"))
            if(rows?.toString()!=fresh.toString())rows=fresh
            error=""
        }catch(e:CancellationException){throw e}catch(e:Exception){if(e is ApiError&&e.status in listOf(401,403))rows=null;error=goldError(e)}finally{refreshing=false}
    }
    val liveChanges=LocalScmCollectionChanges.current
    LaunchedEffect(token,slot,liveChanges){while(true){val seen=liveChanges.value;load();scmAwaitCollectionChange(liveChanges,seen,20000)}}
    if(home&&rows?.isEmpty()==true&&error.isBlank())return
    ScmSection(if(home)"Мои текущие сборы" else "Текущие заявки")
    if(error.isNotBlank())ScmBanner(error,true)
    if(rows==null&&error.isBlank())Text(scmTr("Проверяем ваши заявки…"))
    if(!home&&rows?.isEmpty()==true)Text(scmTr("Нет чеков в текущих сборах"))
    rows.orEmpty().sortedBy{it.optInt("slot")}.forEach{r->
        val s=r.optInt("slot")
        val state=ownPaymentState(r)
        val active=r.optBoolean("active_profile")
        val time=rounds.firstOrNull{it.optInt("slot")==s}?.str("time").orEmpty()
        val role=r.str("role")
        ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                ScmGoldMedallion(when(role){"ruby"->R.drawable.ic_scm_diamond;"guest"->R.drawable.ic_scm_guests;else->R.drawable.ic_scm_receipt},diameter=36)
                Column(Modifier.weight(1f)){Text(scmTr("Сбор №")+"${s} · "+scmTr(roleLabel(role)),style=MaterialTheme.typography.titleMedium,color=GoldLight);if(r.str("nick").isNotBlank())Text(r.str("nick"),style=MaterialTheme.typography.bodySmall)}
            }
            if(time.isNotBlank())Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){ScmGlyph(R.drawable.ic_scm_calendar,Modifier.size(18.dp));Text(scmTr("Начало: ")+time+" МСК")}
            val amount=when(role){"donat"->listOf(scmTr("Билеты: ")+r.optInt("tickets"),scmTr("Сумма: ")+r.optLong("price")+" ₽").joinToString(" · ");"ruby"->scmTr("Алмазы: ")+r.optInt("diamonds");else->""}
            if(amount.isNotBlank())Text(amount,style=MaterialTheme.typography.bodyMedium)
            HorizontalDivider(color=GoldMid.copy(alpha=.28f))
            val label=when(state){
                "draft"->"Чек не отправлен"
                "review"->"Чек получен · ожидает проверки"
                "confirmed"->if(role=="guest")"Участие подтверждено" else "Оплата подтверждена"
                "rejected"->"Чек отклонён"
                "expired"->"Срок отправки чека истёк"
                else->"Статус чека уточняется"
            }
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){if(state=="confirmed")ScmGlyph(R.drawable.ic_scm_check,Modifier.size(20.dp));Text(scmTr(label),color=when(state){"confirmed"->Color(0xFF79DDA0);"rejected","expired"->MaterialTheme.colorScheme.error;else->GoldLight},style=MaterialTheme.typography.titleSmall)}
            if(state=="draft")Text(scmTr("Если уже оплатили, просто приложите чек. Не оплачивайте повторно."),style=MaterialTheme.typography.bodySmall)
            val canSend=state in listOf("draft","rejected")&&r.optBoolean("can_resume")&&active
            if(onOpen!=null&&s in 1..2&&active){
                if(canSend)ScmButton({onOpen(s,true)},Modifier.fillMaxWidth()){Text(scmTr(if(role=="ruby")"Отправить скриншот алмазов" else "Отправить чек"))}
                else ScmOutline({onOpen(s,false)},Modifier.fillMaxWidth()){Text(scmTr("Открыть сбор"))}
            }
            if(r.has("active_profile")&&!active)Text(scmTr("Другой игровой профиль. Переключите профиль для действий."),style=MaterialTheme.typography.bodySmall)
        }}
    }
    if(!home||error.isNotBlank())ScmOutline({scope.launch{load()}},Modifier.fillMaxWidth(),!refreshing){Text(scmTr("Обновить список"))}
}

@Composable internal fun GoldMyReceipts(token:String,slot:Int?=null,rounds:List<JSONObject> = emptyList(),onOpen:((Int,Boolean)->Unit)?=null){
    GoldPersonalCollections(token,rounds,slot,false,onOpen)
    if(slot==null)GoldPaymentHistory(token)
}

@Composable private fun GoldPaymentHistory(token:String){
    var payments by remember(token){mutableStateOf(emptyList<JSONObject>())}
    var before by remember(token){mutableLongStateOf(0L)}
    var next by remember(token){mutableLongStateOf(0L)}
    var total by remember(token){mutableStateOf<Long?>(null)}
    var retry by remember(token){mutableIntStateOf(0)}
    var error by remember(token){mutableStateOf("")}
    var loading by remember(token){mutableStateOf(true)}
    val format=remember{java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy · HH:mm").withZone(java.time.ZoneId.systemDefault())}
    LaunchedEffect(token,before,retry){
        loading=true;error=""
        try{
            val page=goldAction(token,"receipts","my_history",if(before>0)json("before" to before) else JSONObject())
            val sum=page.getLong("total")
            payments=if(before==0L)page.rows("payments") else payments+page.rows("payments")
            total=sum;next=page.optLong("next_before",0L)
        }catch(e:CancellationException){throw e}
        catch(e:Exception){
            if(e is ApiError&&e.status in listOf(401,403)){payments=emptyList();total=null}
            error=if(e is ApiError&&e.isMissingApi())"История станет доступна после обновления сервера" else goldError(e)
        }finally{loading=false}
    }
    ScmSection("История оплат","Подтверждённые чеки обоих профилей · время проверки")
    total?.let{sum->
        ScmCard(Modifier.fillMaxWidth()){
            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                Text("Всего по сохранённым чекам",style=MaterialTheme.typography.labelLarge)
                Text("$sum ₽",style=MaterialTheme.typography.headlineMedium,color=MaterialTheme.colorScheme.secondary)
                if(payments.isEmpty())Text("Подтверждённых оплат пока нет")
                payments.forEach{p->
                    HorizontalDivider(color=MaterialTheme.colorScheme.outline.copy(alpha=.22f))
                    val date=runCatching{format.format(java.time.Instant.parse(p.str("reviewed_at")))}.getOrDefault("")
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        Column(Modifier.weight(1f)){
                            Text("Сбор №"+p.optInt("slot")+" · Профиль "+p.optInt("profile"),style=MaterialTheme.typography.titleSmall)
                            Text(date,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(p.optLong("price").toString()+" ₽",style=MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
    if(loading)LinearProgressIndicator(Modifier.fillMaxWidth())
    else if(error.isNotBlank()){ScmBanner(error,true);TextButton(onClick={retry++}){Text("Повторить")}}
    else if(next>0L)ScmOutline({before=next},Modifier.fillMaxWidth()){Text("Показать ещё")}
}

@Composable internal fun GoldNoticeSettings(token:String,staff:Boolean=false,openNotice:(GoldNoticeRoute)->Unit={},settingsOnly:Boolean=false,actorId:Long=0,openTask:(StaffNoticeTarget)->Unit={}){
    var data by remember(token){mutableStateOf<JSONObject?>(null)}
    var error by remember(token){mutableStateOf("")}
    var busy by remember(token){mutableStateOf(false)}
    val tab=if(settingsOnly)1 else 0
    val scope=rememberCoroutineScope();val ctx=LocalContext.current
    var noticeGeneration by remember(token){mutableLongStateOf(0L)}
    val noticeChanges=LocalScmCollectionChanges.current
    suspend fun load(background:Boolean=false){val epoch=noticeGeneration;val fresh=goldAction(token,"chat","notifications");if(!background||(!busy&&epoch==noticeGeneration)){data=fresh;error=""}}
    suspend fun task(f:suspend ()->Unit){if(busy)return;noticeGeneration++;busy=true;try{f();error=""}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{busy=false}}
    LaunchedEffect(token,noticeChanges){while(true){val seen=noticeChanges.value;if(!busy)try{load(background=true)}catch(e:CancellationException){throw e}catch(e:Exception){if(data==null)error=goldError(e)};scmAwaitCollectionChange(noticeChanges,seen,12000)}}
    LaunchedEffect(token,tab){if(tab==1)GoldPush.schedule(ctx)}
    val settings=data?.optJSONObject("settings")
    val rows=data?.rows("notifications").orEmpty().filter{goldNoticeVisible(it,BuildConfig.VERSION_CODE.toLong(),staff,System.currentTimeMillis()/1000)}
    val hiddenPrefs=remember(token){ctx.getSharedPreferences("scm_notice_hidden",0)}
    val legacyHiddenKey=remember(token){java.security.MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString(""){"%02x".format(it.toInt() and 255)}}
    val hiddenKey=if(actorId>0)"account_$actorId" else legacyHiddenKey
    var hidden by remember(token,hiddenKey){mutableStateOf(hiddenPrefs.getStringSet(hiddenKey,emptySet())?.toSet().orEmpty()+hiddenPrefs.getStringSet(legacyHiddenKey,emptySet())?.toSet().orEmpty())}
    LaunchedEffect(hiddenKey,legacyHiddenKey){if(actorId>0&&hiddenPrefs.contains(legacyHiddenKey)){hiddenPrefs.edit().putStringSet(hiddenKey,hidden).remove(legacyHiddenKey).apply()}}
    fun hide(ids:Set<String>){hidden=hidden+ids.filter{it.isNotBlank()};hiddenPrefs.edit().putStringSet(hiddenKey,hidden).apply()}
    val visibleRows=rows.filter{it.str("kind")=="staff_receipt"||it.str("id") !in hidden}
    val unread=visibleRows.count{!it.optBoolean("read")||it.str("kind")=="staff_receipt"}
    if(!settingsOnly)ScmSection("Уведомления")
    if(error.isNotBlank())ScmBanner(error,true)
    if(busy||(data==null&&error.isBlank()))LinearProgressIndicator(Modifier.fillMaxWidth())
    if(tab==0){
        ScmCard(Modifier.fillMaxWidth()){Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            ScmGoldMedallion(R.drawable.ic_scm_notification,diameter=38)
            Column(Modifier.weight(1f)){Text(scmTr("Центр уведомлений"),color=GoldLight,style=MaterialTheme.typography.titleMedium);Text(scmTr("Непрочитанных: ")+"$unread",style=MaterialTheme.typography.bodySmall)}
            IconButton(enabled=!busy,onClick={scope.launch{task{load()}}}){Icon(painterResource(R.drawable.ic_scm_refresh),"Обновить уведомления",tint=GoldLight)}
        }}
        if(visibleRows.any{!it.optBoolean("read")&&it.str("kind")!="staff_receipt"})ScmOutline({scope.launch{task{visibleRows.filter{!it.optBoolean("read")&&it.str("kind")!="staff_receipt"}.forEach{GoldPush.acknowledge(ctx,token,it.str("id"))};load()}}},Modifier.fillMaxWidth()){Text("Прочитать все")}
        val pending=visibleRows.filter{staff&&it.str("kind")=="staff_receipt"}
        val rest=visibleRows.filterNot{staff&&it.str("kind")=="staff_receipt"}.sortedBy{if(it.str("kind")=="broadcast")0 else 1}
        if(pending.isNotEmpty()){
            ScmSection("Требуют проверки","Заявки и чеки")
            pending.forEach{n->GoldNoticeCard(n,true,openTask){}}
        }
        if(rest.isNotEmpty()){
            ScmSection("Сообщения")
            ScmOutline({scope.launch{task{rest.filter{!it.optBoolean("read")}.forEach{GoldPush.acknowledge(ctx,token,it.str("id"))};hide(rest.map{it.str("id")}.toSet());load()}}},Modifier.fillMaxWidth()){Text("Очистить сообщения")}
            rest.forEach{n->val route=goldNoticeRoute(n.str("kind"),n.optInt("slot"),n.str("room"),n.str("id"),0,0,(n.str("id").hashCode()));GoldNoticeCard(n,false,openTask,openDestination=route?.let{target->{openNotice(target)}},remove={scope.launch{task{if(!n.optBoolean("read"))GoldPush.acknowledge(ctx,token,n.str("id"));hide(setOf(n.str("id")));load()}}}){scope.launch{task{GoldPush.acknowledge(ctx,token,n.str("id"));load()}}}}
        }
        if(data!=null&&visibleRows.isEmpty())ScmCard(Modifier.fillMaxWidth()){Column(Modifier.fillMaxWidth().padding(18.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)){ScmGoldMedallion(R.drawable.ic_scm_check,diameter=48);Text(scmTr("Новых уведомлений нет"),color=GoldLight);Text(scmTr("Здесь появятся сообщения о сборах и статусах заявок."),style=MaterialTheme.typography.bodySmall)}}
    }else{
        ScmSection("События и напоминания")
        listOf("chat" to "Новые сообщения","support" to "Поддержка","receipts" to "Статусы чеков","collection_opened" to "Открытие сборов","reminder_30" to "За 30 минут","reminder_10" to "За 10 минут","updates" to "Новые версии","sound" to "Звук","lockscreen_preview" to "Текст на заблокированном экране").forEach{(k,label)->
            if(settings!=null)ScmSettingSwitch(label,"",settings.optBoolean(k)){v->scope.launch{task{goldAction(token,"chat","notification_settings_set",json(k to v));load()}}}
        }
        ScmCategorySounds(staff)
    }
}

@Composable internal fun GoldNoticeCard(n:JSONObject,staffTask:Boolean,openTask:(StaffNoticeTarget)->Unit,openDestination:(()->Unit)?=null,remove:(()->Unit)?=null,ack:()->Unit){
    val kind=n.str("kind")
    val unread=!n.optBoolean("read")
    val icon=when(kind){
        "invite"->R.drawable.ic_scm_crown
        "staff_receipt","receipt"->R.drawable.ic_scm_receipt
        "chat"->R.drawable.ic_scm_chat
        "support"->R.drawable.ic_scm_support
        "update"->R.drawable.ic_scm_download
        "reminder","reminder_15","reminder_10","reminder_5","collection","collection_opened"->R.drawable.ic_scm_calendar
        else->R.drawable.ic_scm_notification
    }
    ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(7.dp)){
        Row(verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(9.dp)){
            ScmGoldMedallion(icon,diameter=40)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                Text(if(kind=="receipt"&&n.optInt("slot") in 1..2)scmFormat("Заявка · Сбор №%1\$d",n.optInt("slot")) else scmTr(n.str("title").ifBlank{"SCM Party"}),color=GoldLight,style=MaterialTheme.typography.titleMedium)
                if(kind=="broadcast"&&!n.str("id").startsWith("broadcast:reset_")){
                    val body=n.str("body")
                    val ctx=LocalContext.current
                    androidx.compose.foundation.text.selection.SelectionContainer{
                        Text(body,style=MaterialTheme.typography.bodyMedium)
                    }
                    TextButton(onClick={
                        ctx.getSystemService(android.content.ClipboardManager::class.java)?.setPrimaryClip(
                            android.content.ClipData.newPlainText("SCM Party",body))
                    }){Text("Скопировать объявление")}
                }else Text(if(kind in listOf("chat","support"))n.str("body") else scmTr(n.str("body")),style=MaterialTheme.typography.bodyMedium)
            }
            if(unread)Box(Modifier.size(9.dp).clip(CircleShape).background(Color(0xFF70E6A2)))
        }
        if(kind=="invite")GoldInviteDetails(n)
        if(staffTask)ScmButton({openTask(staffApplicationTarget(n))},Modifier.fillMaxWidth()){Text(scmTr("Перейти к проверке"))}
        else {
            if(openDestination!=null&&(kind!="broadcast"||n.str("id").startsWith("broadcast:reset_")))ScmOutline(openDestination,Modifier.fillMaxWidth()){Text(scmTr("Открыть"))}
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.End){
                if(unread)TextButton(onClick=ack){Text(scmTr("Прочитано"))}
                if(remove!=null)TextButton(onClick=remove){Text("Удалить")}
            }
        }
    }}
}

@Composable internal fun GoldOwnStats(token:String){
    var data by remember(token){mutableStateOf<JSONObject?>(null)}
    var error by remember(token){mutableStateOf("")}
    LaunchedEffect(token){try{data=goldAction(token,"reports","rating",json("category" to "all","limit" to 1)).optJSONObject("mine")}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}}
    ScmSection("Статистика участия")
    if(error.isNotBlank())ScmBanner(error,true)
    val mine=data
    if(mine!=null)ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        val total=listOf("donat","ruby","guest").sumOf{mine.optInt(it)}
        Text("Всего участий · $total",style=MaterialTheme.typography.titleLarge,color=MaterialTheme.colorScheme.secondary)
        for((key,label,icon) in listOf(Triple("donat","Дилер",R.drawable.ic_scm_crown),Triple("ruby","Спонсор",R.drawable.ic_scm_diamond),Triple("guest","Гость",R.drawable.ic_scm_guests))){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){ScmGlyph(icon);Text(label,Modifier.weight(1f));Text(mine.optInt(key).toString(),color=GoldLight)}
            LinearProgressIndicator(progress={mine.optInt(key).toFloat()/total.coerceAtLeast(1)},modifier=Modifier.fillMaxWidth().clip(CircleShape))
        }
    }}else if(error.isBlank())Text(scmTr("Статистика пока недоступна"),color=MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable internal fun GoldRoleBadge(role:String){
    val shape=androidx.compose.foundation.shape.RoundedCornerShape(50)
    Surface(shape=shape,color=GoldMid,contentColor=Color(0xFF211600)){
        Row(Modifier.padding(horizontal=8.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
            Icon(painterResource(if(role=="superadmin")R.drawable.ic_scm_crown else if(role=="admin")R.drawable.ic_scm_staff else R.drawable.ic_scm_gold_profile),null,Modifier.size(15.dp))
            Text(staffRoleLabel(role),style=MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable internal fun ScmProfileIdentity(nickname:String,tag:String,role:String,online:Boolean){
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(6.dp)){
        ScmName(nickname.ifBlank{"Участник SCM"},role)
        if(online)Text("● Онлайн",color=Color(0xFF71E9A1),style=MaterialTheme.typography.labelSmall)
        if(tag.isNotBlank())ScmCopyText(tag,"Игровой тег")
        if(role.isNotBlank())GoldRoleBadge(role)
    }
}
@Composable private fun ScmOwnBio(uid:Long,token:String){
    val ctx=LocalContext.current
    val prefs=remember(ctx,uid){ctx.getSharedPreferences("scm_profile_draft_$uid",Context.MODE_PRIVATE)}
    val scope=rememberCoroutineScope()
    var saved by remember(uid,token){mutableStateOf<String?>(null)}
    var draft by remember(uid,token){mutableStateOf(prefs.getString("bio",null))}
    var editing by remember(uid,token){mutableStateOf(false)}
    var value by remember(uid,token){mutableStateOf("")}
    var busy by remember(uid,token){mutableStateOf(false)}
    var error by remember(uid,token){mutableStateOf("")}
    var retry by remember(uid,token){mutableIntStateOf(0)}
    LaunchedEffect(uid,token,retry){
        try{
            val result=goldAction(token,"chat","studio_get")
            check(result.getLong("uid")==uid)
            saved=result.getJSONObject("profile").str("bio")
        }catch(e:CancellationException){throw e}
        catch(_:Exception){error="Не удалось загрузить опубликованный текст"}
    }
    GoldProfileRow("О себе",draft?.let{"Черновик · "+it.take(60)}?:saved?.take(60)?.ifBlank{"Добавить описание"}?:"Загрузка…",R.drawable.ic_scm_edit,!busy){
        value=draft?:saved.orEmpty()
        editing=true
    }
    if(error.isNotBlank())ScmBanner(error,true)
    if(saved==null&&error.isNotBlank())TextButton(onClick={error="";retry++}){Text("Загрузить заново")}
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(editing)AlertDialog(onDismissRequest={editing=false},title={Text("О себе")},text={
        Column{
            OutlinedTextField(value=value,onValueChange={if(it.length<=500)value=it},modifier=Modifier.fillMaxWidth(),minLines=3,maxLines=6)
            Text("${value.length}/500 · Видимость задаётся в конфиденциальности",style=MaterialTheme.typography.bodySmall)
            TextButton(onClick={draft=value;prefs.edit().putString("bio",value).apply();editing=false}){Text("Оставить черновик на телефоне")}
            if(draft!=null)TextButton(onClick={draft=null;prefs.edit().remove("bio").apply();value=saved.orEmpty()}){Text("Удалить черновик")}
        }
    },confirmButton={TextButton(enabled=saved!=null&&!busy,onClick={
        val previous=saved?:return@TextButton
        val body=value.trim()
        draft=body
        prefs.edit().putString("bio",body).apply()
        editing=false;busy=true;error=""
        scope.launch{
            try{
                val result=goldAction(token,"chat","studio_bio",json("previous" to previous,"bio" to body))
                check(result.getLong("uid")==uid&&result.getString("bio")==body)
                saved=body;draft=null
                prefs.edit().remove("bio").apply()
            }catch(e:CancellationException){throw e}
            catch(e:Exception){
                error=if((e as? ApiError)?.detail=="bio_changed")"Профиль изменён на другом устройстве. Проверьте черновик перед публикацией." else "Не удалось опубликовать. Черновик сохранён на телефоне."
                saved=null;retry++
            }finally{busy=false}
        }
    }){Text(if(value.isBlank())"Очистить" else "Опубликовать")}},dismissButton={TextButton(onClick={editing=false}){Text("Отмена")}})
}
