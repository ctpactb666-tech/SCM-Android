package com.scm.party

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable internal fun GoldRoundDashboard(rows:List<JSONObject>,token:String?,role:String?,pending:Int?,open:(Int)->Unit,create:()->Unit,inbox:()->Unit,manage:()->Unit,events:()->Unit={}){
    val staff=isStaffRole(role)
    val palette=MaterialTheme.colorScheme
    val emerald=LocalScmStyle.current==ScmStyle.EMERALD
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
        if(role=="superadmin"){
            Box(Modifier.fillMaxWidth(),contentAlignment=Alignment.Center){
                val shape=RoundedCornerShape(50)
                Row(Modifier.then(if(emerald)Modifier.border(1.dp,metalEdge(),shape)else Modifier.border(1.dp,palette.secondary.copy(alpha=.6f),shape)).background(if(emerald)EmeraldBlack else palette.surface,shape).padding(horizontal=14.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
                    ScmGlyph(R.drawable.ic_scm_crown,Modifier.size(21.dp))
                    Text(scmTr("Роль: Суперадмин"),color=MaterialTheme.colorScheme.secondary,style=MaterialTheme.typography.labelLarge)
                }
            }
        }
        Text(scmTr("Дневной и вечерний"),style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
        val rounds=rows.filter{it.optInt("slot") in 1..2}.sortedBy{it.optInt("slot")}
        if(rounds.isEmpty())ScmBanner("Данные сборов пока недоступны")
        BoxWithConstraints(Modifier.fillMaxWidth()){
            if(maxWidth>=740.dp&&LocalDensity.current.fontScale<=1.2f&&rounds.size==2){
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    rounds.forEach{row->Box(Modifier.weight(1f)){GoldRoundDashboardCard(row,token,staff){open(row.optInt("slot"))}}}
                }
            }else Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                rounds.forEach{row->GoldRoundDashboardCard(row,token,staff){open(row.optInt("slot"))}}
            }
        }
        if(staff)GoldRoundQuickActions(pending,create,inbox,manage,events)
    }
}

internal fun roundRoleEnabled(row:JSONObject,role:String):Boolean{
    if(role=="guest"&&row.str("guest_mode")=="none")return false
    val capacity=row.optJSONObject("capacity")?.optJSONObject(role)
    return capacity==null||!capacity.has("limit")||capacity.isNull("limit")||capacity.optInt("limit")>0
}

internal fun diamondOnlyRound(row:JSONObject):Boolean{
    if(!row.optBoolean("open"))return false
    if(row.has("diamonds_only"))return row.optBoolean("diamonds_only")
    val cap=row.optJSONObject("capacity")?:return false
    val dealer=cap.optJSONObject("dealer")?:return false
    val sponsor=cap.optJSONObject("sponsor")?:return false
    val guest=cap.optJSONObject("guest")
    return dealer.has("limit")&&dealer.optInt("limit")==0&&sponsor.optInt("limit")>0&&(row.str("guest_mode")=="none"||(guest?.has("limit")==true&&guest.optInt("limit")==0))
}
internal fun diamondMinimumLabel(row:JSONObject):String{
    val min=row.optInt("min_diamonds").takeIf{it>0}?:row.optJSONObject("terms")?.optInt("min_diamonds")?.takeIf{it>0}
    return if(min!=null)"Минимум для участия: $min алмазов" else "Минимум для участия: уточняется"
}

@Composable internal fun GoldRoundDashboardCard(row:JSONObject,token:String?,compact:Boolean,open:()->Unit){
    val cap=row.optJSONObject("capacity")
    val active=row.optBoolean("open")
    val full=roundRecruitmentFull(row)
    val slot=row.optInt("slot")
    val diamondsOnly=diamondOnlyRound(row)
    val roles=listOf(Triple("dealer","Дилеры",R.drawable.ic_scm_crown),Triple("sponsor","Спонсоры",R.drawable.ic_scm_diamond),Triple("guest","Гости",R.drawable.ic_scm_guests)).filter{roundRoleEnabled(row,it.first)}
    val counters=roles.mapNotNull{cap?.optJSONObject(it.first)}
    val count=if(counters.size==roles.size&&counters.all{it.has("occupied")&&it.has("limit")}) "${counters.sumOf{it.optInt("occupied")}} / ${counters.sumOf{it.optInt("limit")}}" else "—"
    val breakdown=counters.size==roles.size&&counters.all{it.has("confirmed")&&!it.isNull("confirmed")&&it.has("pending")&&!it.isNull("pending")}
    val mode=when(row.str("guest_mode")){"e","legacy"->"За ебалы";"random"->"Рандомайзер";"none"->"Без гостей";else->"Не указан"}
    ScmCard(Modifier.fillMaxWidth().testTag("round_card_$slot")){
        BoxWithConstraints(Modifier.fillMaxWidth().padding(if(compact)9.dp else 11.dp)){
            val scale=LocalDensity.current.fontScale
            val availableWidth=maxWidth
            val thumbnail=availableWidth>=244.dp&&scale<=1.35f
            val inline=compact&&availableWidth>=310.dp&&scale<=1.10f
            val combineMeta=thumbnail&&availableWidth>=302.dp&&scale<=1.1f&&active&&!diamondsOnly
            Column(verticalArrangement=Arrangement.spacedBy(if(compact)6.dp else 9.dp)){
                if(!thumbnail)ScmRoundArtwork(slot,Modifier.fillMaxWidth().height(104.dp),showLabel=false,token=token)
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
                    if(thumbnail)ScmRoundArtwork(slot,Modifier.width(if(compact)66.dp else 80.dp).height(if(compact)73.dp else 88.dp),showLabel=false,token=token)
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                        Text(scmTr("Сбор №")+"$slot · ${if(slot==1)"Дневной" else "Вечерний"}",color=MaterialTheme.colorScheme.secondary,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleSmall)
                        ScmRoundStatus(active,full)
                        if(active){
                            Text(if(count=="—")"Занятые места: —" else "Занято мест: $count",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                            if(breakdown)Text("Подтверждено: ${counters.sumOf{it.optInt("confirmed")}} · На проверке: ${counters.sumOf{it.optInt("pending")}}",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if(combineMeta){
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                                RoundMeta(R.drawable.ic_scm_calendar,row.str("time").ifBlank{"—"})
                                Text("·",color=MaterialTheme.colorScheme.secondary)
                                RoundMeta(R.drawable.ic_scm_settings,mode,Modifier.weight(1f))
                            }
                        }else{
                            RoundMeta(R.drawable.ic_scm_calendar,row.str("time").ifBlank{"Не назначено"})
                            if(active&&!diamondsOnly)RoundMeta(R.drawable.ic_scm_settings,mode)
                        }
                    }
                    if(inline&&!active)RoundDashboardButton(false,false,Modifier.widthIn(max=124.dp),open)
                }
                if(diamondsOnly){
                    RoundMeta(R.drawable.ic_scm_diamond,"Сбор за алмазы")
                    Text(diamondMinimumLabel(row),color=MaterialTheme.colorScheme.secondary,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.bodyMedium)
                }
                if(active&&cap!=null){
                    HorizontalDivider(color=MaterialTheme.colorScheme.outline.copy(alpha=.4f))
                    Text("Свободные места",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                        Row(Modifier.weight(1f),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                            roles.forEach{(key,label,icon)->
                                Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)){
                                    ScmGlyph(icon,Modifier.size(if(compact)19.dp else 24.dp))
                                    Text(scmTr(label),style=MaterialTheme.typography.labelSmall,textAlign=TextAlign.Center)
                                    Text(cap.optJSONObject(key)?.takeIf{it.has("free")&&!it.isNull("free")}?.optInt("free")?.toString()?:"—",color=MaterialTheme.colorScheme.secondary,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                        if(inline&&!full)RoundDashboardButton(true,false,Modifier.widthIn(max=128.dp),open)
                    }
                    if(!diamondsOnly)cap.optJSONObject("ticket")?.takeIf{it.has("free")}?.let{Text("Билетов осталось: ${it.optInt("free")}",Modifier.fillMaxWidth(),textAlign=if(compact)TextAlign.Start else TextAlign.Center,style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                }
                if(full){ScmBanner("Все доступные места заняты. Набор завершён.")}
                if(!inline||full||(active&&cap==null))RoundDashboardButton(active,full,Modifier.fillMaxWidth(),open)
            }
        }
    }
}

@Composable private fun RoundMeta(icon:Int,label:String,modifier:Modifier=Modifier){
    Row(modifier,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
        ScmGlyph(icon,Modifier.size(15.dp))
        Text(scmTr(label),style=MaterialTheme.typography.bodySmall)
    }
}

@Composable private fun RoundDashboardButton(active:Boolean,full:Boolean,modifier:Modifier,open:()->Unit){
    if(active&&!full)ScmButton(open,modifier){Text(scmTr("Участвовать"),fontWeight=FontWeight.Bold,style=MaterialTheme.typography.labelLarge)}
    else ScmOutline(open,modifier){Text(if(full)"Информация и участники" else "Информация",fontWeight=FontWeight.Bold,style=MaterialTheme.typography.labelLarge)}
}

@Composable internal fun GoldRoundQuickActions(count:Int?,create:()->Unit,inbox:()->Unit,manage:()->Unit,events:()->Unit={}){
    val palette=MaterialTheme.colorScheme
    val emerald=LocalScmStyle.current==ScmStyle.EMERALD
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
        ScmGlyph(R.drawable.ic_scm_bolt,Modifier.size(21.dp))
        Text(scmTr("Быстрые действия"),style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Bold)
        HorizontalDivider(Modifier.weight(1f),color=palette.secondary.copy(alpha=.48f))
    }
    BoxWithConstraints(Modifier.fillMaxWidth()){
        val columns=if(maxWidth>=680.dp&&LocalDensity.current.fontScale<=1.2f)3 else 1
        val tiles=listOf(Triple("Создать сбор",R.drawable.ic_scm_plus,create),Triple("Мероприятия",R.drawable.ic_scm_gold_calendar,events),Triple("Заявки на сборы",R.drawable.ic_scm_receipt,inbox),Triple("Управление сборами",R.drawable.ic_scm_settings,manage))
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            tiles.chunked(columns).forEachIndexed{r,group->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    group.forEachIndexed{i,(title,icon,action)->
                        val index=r*columns+i
                        Surface(onClick=action,modifier=Modifier.weight(1f).fillMaxHeight().heightIn(min=48.dp).testTag("round_quick_$index").then(if(emerald)Modifier.border(1.dp,metalEdge(),MaterialTheme.shapes.medium)else Modifier.border(1.dp,palette.secondary.copy(alpha=.55f),MaterialTheme.shapes.medium)),
                            shape=MaterialTheme.shapes.medium,color=if(emerald)EmeraldBlack else palette.surface,contentColor=palette.onSurface){
                            Row(Modifier.fillMaxWidth().fillMaxHeight().then(if(emerald)Modifier.background(emeraldFill()).scmPanelLight()else Modifier).padding(horizontal=10.dp,vertical=7.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                ScmGlyph(icon,Modifier.size(24.dp))
                                Text(scmTr(title),Modifier.weight(1f),style=MaterialTheme.typography.labelLarge,fontWeight=FontWeight.SemiBold)
                                if(title=="Заявки на сборы"&&count!=null&&count>0)Badge(Modifier.semantics{contentDescription="Новых заявок: $count"},containerColor=Color(0xFFD52B28),contentColor=Color.White){Text(if(count>99)"99+" else "+$count",fontWeight=FontWeight.Bold)}
                                ScmGlyph(R.drawable.ic_scm_arrow,Modifier.size(16.dp))
                            }
                        }
                    }
                    repeat(columns-group.size){Spacer(Modifier.weight(1f))}
                }
            }
        }
    }
}
