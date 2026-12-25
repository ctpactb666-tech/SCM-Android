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

@Composable internal fun GoldRoundDashboard(rows:List<JSONObject>,token:String?,role:String?,pending:Int?,open:(Int)->Unit,create:()->Unit,inbox:()->Unit,manage:()->Unit,events:()->Unit={},eventData:JSONObject?=null,openEvents:(()->Unit)?=null,openRating:(()->Unit)?=null){
    val staff=isStaffRole(role)
    val ctx=androidx.compose.ui.platform.LocalContext.current
    val prefs=remember(ctx){ctx.getSharedPreferences("scm_collection_layout",android.content.Context.MODE_PRIVATE)}
    var compact by remember(staff){mutableStateOf(staff&&prefs.getBoolean("compact",true))}
    val palette=MaterialTheme.colorScheme
    val emerald=LocalScmStyle.current==ScmStyle.EMERALD
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){
            if(openRating!=null)OutlinedButton(onClick=openRating,contentPadding=PaddingValues(horizontal=10.dp,vertical=4.dp)){
                ScmCityIcon(R.drawable.scm_city_ranking,Modifier.size(24.dp))
                Spacer(Modifier.width(5.dp))
                Text("Рейтинг")
            }
            Spacer(Modifier.weight(1f))
            if(role=="superadmin"){
                val shape=RoundedCornerShape(50)
                Row(Modifier.then(if(emerald)Modifier.border(1.dp,metalEdge(),shape)else Modifier.border(1.dp,palette.secondary.copy(alpha=.6f),shape)).background(if(emerald)EmeraldBlack else palette.surface,shape).padding(horizontal=14.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
                    ScmGlyph(R.drawable.ic_scm_crown,Modifier.size(21.dp))
                    Text(scmTr("Роль: Суперадмин"),color=MaterialTheme.colorScheme.secondary,style=MaterialTheme.typography.labelLarge)
                }
            }
        }
        if(staff)Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text("Компактный вид",Modifier.weight(1f));Switch(checked=compact,onCheckedChange={compact=it;prefs.edit().putBoolean("compact",it).apply()})}
        val rounds=rows.filter{it.optInt("slot") in 1..2}.sortedBy{it.optInt("slot")}
        if(rounds.isEmpty())ScmBanner("Данные сборов пока недоступны")
        BoxWithConstraints(Modifier.fillMaxWidth()){
            if(maxWidth>=740.dp&&LocalDensity.current.fontScale<=1.2f&&rounds.size==2){
                Row(horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    rounds.forEach{row->Box(Modifier.weight(1f)){GoldRoundDashboardCard(row,token,compact){open(row.optInt("slot"))}}}
                }
            }else Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
                rounds.forEach{row->GoldRoundDashboardCard(row,token,compact){open(row.optInt("slot"))}}
            }
        }
        if(openEvents!=null)GoldEventDashboardCard(eventData,token,compact,openEvents)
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
    if(compact){
        ScmCard(Modifier.fillMaxWidth().testTag("round_card_$slot")){
            Row(Modifier.fillMaxWidth().padding(8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                ScmRoundArtwork(slot,Modifier.size(64.dp),showLabel=false,token=token)
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                    Text("Сбор №$slot · ${if(slot==1) "Дневной" else "Вечерний"}",color=MaterialTheme.colorScheme.secondary,fontWeight=FontWeight.Bold)
                    ScmRoundStatus(active,full)
                    RoundMeta(R.drawable.ic_scm_calendar,row.str("time").ifBlank{"Не назначено"})
                    if(active)Text("Занято мест: $count",style=MaterialTheme.typography.labelSmall)
                    if(diamondsOnly)Text(diamondMinimumLabel(row),style=MaterialTheme.typography.labelSmall)
                }
                TextButton(onClick=open){ScmGlyph(R.drawable.ic_scm_arrow,Modifier.size(20.dp))}
            }
        };return
    }
    ScmCard(Modifier.fillMaxWidth().testTag("round_card_$slot")){
        Box(Modifier.fillMaxWidth().padding(if(compact)9.dp else 11.dp)){
            Column(verticalArrangement=Arrangement.spacedBy(if(compact)6.dp else 9.dp)){
                ScmRoundArtwork(slot,Modifier.fillMaxWidth().aspectRatio(if(active)1.9f else 2.8f),showLabel=false,token=token)
                Text(scmTr("Сбор №")+"$slot · ${if(slot==1)"Дневной" else "Вечерний"}",color=MaterialTheme.colorScheme.secondary,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleLarge)
                ScmRoundStatus(active,full)
                RoundMeta(R.drawable.ic_scm_calendar,row.str("time").ifBlank{"Не назначено"})
                if(active){
                    Text(if(count=="—")"Занятые места: —" else "Занято мест: $count",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    if(breakdown)Text("Подтверждено: ${counters.sumOf{it.optInt("confirmed")}} · На проверке: ${counters.sumOf{it.optInt("pending")}}",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    if(!diamondsOnly)RoundMeta(R.drawable.ic_scm_settings,mode)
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
                                    Text(cap.optJSONObject(key)?.takeIf{it.has("free")&&!it.isNull("free")}?.optInt("free")?.toString()?:"—",color=MaterialTheme.colorScheme.secondary,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.headlineMedium)
                                }
                            }
                        }
                    }
                    if(!diamondsOnly)cap.optJSONObject("ticket")?.takeIf{it.has("free")}?.let{Text("Билетов осталось: ${it.optInt("free")}",Modifier.fillMaxWidth(),textAlign=if(compact)TextAlign.Start else TextAlign.Center,style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                }
                if(full){ScmBanner("Все доступные места заняты. Набор завершён.")}
                RoundDashboardButton(active,full,Modifier.fillMaxWidth(),open)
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
        val columns=if(maxWidth>=300.dp&&LocalDensity.current.fontScale<=1.2f)2 else 1
        val tiles=listOf(Triple("Создать сбор",R.drawable.ic_scm_plus,create),Triple("Создать мероприятие",R.drawable.ic_scm_gold_calendar,events),Triple("Заявки на сборы",R.drawable.ic_scm_receipt,inbox),Triple("Управление сборами",R.drawable.ic_scm_settings,manage))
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

@Composable private fun GoldEventDashboardCard(data:JSONObject?,token:String?,compact:Boolean,open:()->Unit){
    val event=data?.optJSONObject("giveaway")
    val state=if(data==null)"Нет данных" else if(event==null)"Закрыто" else "Открыто"
    val date=event?.let{e->if(e.optInt("day")>0&&e.optInt("month")>0&&e.optInt("year")>0)"%02d.%02d.%04d %s".format(e.optInt("day"),e.optInt("month"),e.optInt("year"),e.str("time")).trim() else e.str("time")}.orEmpty()
    ScmCard(Modifier.fillMaxWidth().testTag("round_events_card")){
        Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            if(!compact)Box(Modifier.fillMaxWidth().aspectRatio(2.8f),contentAlignment=Alignment.Center){
                if(token!=null&&event!=null&&event.optLong("id")>0)GoldArtworkLayer(token,0,Modifier.matchParentSize(),eventId=event.optLong("id"))
                else ScmGoldMedallion(R.drawable.ic_scm_gold_calendar,diameter=64)
            }
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                if(compact)ScmGoldMedallion(R.drawable.ic_scm_gold_calendar,diameter=48)
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                    Text("Мероприятия",color=MaterialTheme.colorScheme.secondary,fontWeight=FontWeight.Bold,style=if(compact)MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
                    ScmPill(state,event!=null)
                    if(event!=null)Text(announcementTitle(event),style=MaterialTheme.typography.bodySmall)
                    Text(date.ifBlank{if(data==null)"Статус недоступен" else if(event==null)"Нет активных мероприятий" else "Дата уточняется"},style=MaterialTheme.typography.bodySmall)
                }
                if(compact)TextButton(onClick=open){ScmGlyph(R.drawable.ic_scm_arrow,Modifier.size(20.dp))}
            }
            if(!compact)ScmOutline(open,Modifier.fillMaxWidth()){Text("Информация")}
        }
    }
}
