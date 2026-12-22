package com.scm.party

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.math.BigDecimal

internal fun tonAmount(nano:Long):String=BigDecimal.valueOf(nano,9).stripTrailingZeros().toPlainString()
private fun openContact(ctx:Context,contact:String){
    val uri=when{
        contact.matches(Regex("@[A-Za-z0-9_]{5,32}"))->Uri.parse("https://t.me/"+contact.drop(1))
        contact.matches(Regex("[1-9][0-9]{0,18}"))->Uri.parse("tg://user?id="+contact)
        else->return
    }
    try{ctx.startActivity(Intent(Intent.ACTION_VIEW,uri))}catch(_:Exception){Toast.makeText(ctx,"Не удалось открыть Telegram",Toast.LENGTH_SHORT).show()}
}
private fun openTon(ctx:Context,wallet:String,nano:Long,memo:String){
    try{
        require(nano in 1..10000000000000000L)
        require(memo.matches(Regex("SCM-[0-9a-f]{32}")))
        val uri=Uri.Builder().scheme("ton").authority("transfer").appendPath(wallet).appendQueryParameter("amount",nano.toString()).appendQueryParameter("text",memo).build()
        ctx.startActivity(Intent(Intent.ACTION_VIEW,uri))
    }catch(_:Exception){Toast.makeText(ctx,"Откройте TON-кошелёк вручную и сохраните код перевода",Toast.LENGTH_LONG).show()}
}
internal const val SCM_FOUNDATION = "Август 2026"
internal const val SCM_WALT_LINK = "https://t.me/walt"
internal const val SCM_DEFAULT_HISTORY = "В августе 2026 года началась история SCM Party — Sunday City Mafia. По инициативе Марии (@Scm_maria) и благодаря работе разработчика @Ivan_Amen появилась идея объединить участников сообщества, сделать организацию сборов удобнее, а общение — ближе.\n\nПервые шаги. Всё началось с Telegram-бота: записи на сборы, списков участников и управления заявками. Постепенно появились дневные и вечерние сборы, роли дилера, спонсора и гостя, билеты-пропуска, проверка чеков и инструменты администрации.\n\nНовый этап. SCM Party вырос в самостоятельное Android-приложение. Профили, уведомления, общий чат, отчёты и игровой оверлей объединяют важные возможности в одном месте. Мы совершенствуем интерфейс, исправляем ошибки и стремимся сделать каждое обновление удобнее предыдущего.\n\nЛюди — наша главная ценность. За каждым улучшением стоят идеи, предложения и помощь участников. Особая благодарность тестерам и всем, кто помогает находить ошибки, делится обратной связью и верит в развитие проекта.\n\nУверенно в будущее. Нас вдохновляет наше сообщество, желание создавать новое и делать привычные вещи лучше. Мы не останавливаемся на достигнутом: впереди новые возможности, более удобные инструменты и дальнейшее развитие SCM. Вместе мы строим пространство, в котором важен каждый участник.\n\nSCM Party — больше, чем приложение. Это команда, общие цели и движение вперёд. Спасибо, что вы с нами!"
private fun openWalt(ctx:Context){
    try{ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(SCM_WALT_LINK)))}
    catch(_:Exception){Toast.makeText(ctx,"Не удалось открыть Walt в Telegram",Toast.LENGTH_SHORT).show()}
}
@Composable internal fun GoldScmHistory(founded:String,history:String){
    ScmSection("История SCM","Sunday City Mafia")
    ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            ScmGoldMedallion(R.drawable.ic_scm_calendar,diameter=46)
            Column(Modifier.weight(1f)){Text(scmTr("Дата основания"),style=MaterialTheme.typography.labelMedium);Text(founded.ifBlank{SCM_FOUNDATION},color=GoldLight,style=MaterialTheme.typography.titleLarge)}
        }
        HorizontalDivider(color=GoldDeep)
        history.ifBlank{SCM_DEFAULT_HISTORY}.split(Regex("\\n\\s*\\n")).filter{it.isNotBlank()}.forEachIndexed{i,paragraph->
            if(i>0)HorizontalDivider(color=GoldDeep.copy(alpha=.45f))
            val title=paragraph.substringBefore(". ")
            if(i>0&&title.length<=38&&paragraph.contains(". ")){
                Text(title,color=GoldLight,style=MaterialTheme.typography.titleMedium)
                Text(paragraph.substringAfter(". "),style=MaterialTheme.typography.bodyMedium)
            }else Text(paragraph,style=MaterialTheme.typography.bodyMedium)
        }
    }}
}
@Composable private fun GoldWaltTile(ctx:Context){
    ScmActionTile("Кошелёк Walt","t.me/walt · открыть в Telegram",R.drawable.ic_scm_wallet){openWalt(ctx)}
}
internal fun scmCreditIcon(role:String):Int=when(role){
    "Заказчик"->R.drawable.ic_scm_crown
    "Разработчик"->R.drawable.ic_scm_code
    "Тестер"->R.drawable.ic_scm_test
    else->R.drawable.ic_scm_heart
}
@Composable internal fun GoldAboutOfflineTeam(onContact:(String)->Unit){
    ScmSection("Команда SCM","Благодарим за участие в разработке · базовые сведения")
    listOf(Triple("Мария","Заказчик","@Scm_maria"),Triple("Разработчик SCM","Разработчик","@Ivan_Amen"),
        Triple("@SCMKsyuta","Тестер","@SCMKsyuta"),Triple("@fabunass","Тестер","@fabunass"),Triple("@imass92","Тестер","@imass92")).forEach{(name,role,contact)->
        ScmActionTile(name,if(name==contact)role else "$role · $contact",scmCreditIcon(role)){onContact(contact)}
    }
}
@Composable internal fun GoldDonationUnavailable(loading:Boolean,onRetry:()->Unit){
    ScmSection("Поддержка проекта","Добровольная поддержка разработки")
    ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){ScmGoldMedallion(R.drawable.ic_scm_heart,diameter=42);Column(Modifier.weight(1f)){Text(scmTr("Поддержать SCM в Telegram Stars"),color=GoldLight,style=MaterialTheme.typography.titleSmall);Text(scmTr("Оплата через Telegram"),style=MaterialTheme.typography.bodySmall)}}
        Text(if(loading)scmTr("Проверяем доступность сервера…") else scmTr("Telegram Stars временно недоступны."),style=MaterialTheme.typography.bodySmall)
        ScmButton({},Modifier.fillMaxWidth(),false){Text(scmTr("Поддержать проект"))}
        ScmOutline(onRetry,Modifier.fillMaxWidth(),!loading){Text(scmTr("Проверить подключение"))}
    }}
}
@Composable internal fun GoldAbout(token:String,onSupport:()->Unit){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var data by remember(token){mutableStateOf<JSONObject?>(null)}
    var error by remember(token){mutableStateOf("")}
    var busy by remember(token){mutableStateOf(false)}
    var donatingStars by remember{mutableStateOf(false)}
    suspend fun reload(){data=goldAction(token,"chat","about_get")}
    fun task(block:suspend ()->Unit){if(busy)return;busy=true;error="";scope.launch{try{block()}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{busy=false}}}
    LaunchedEffect(token){task{reload()};while(true){delay(if(data==null||error.isNotBlank())30000 else 15000);if(!busy)task{reload()}}}
    ScmBrandHeader("О приложении")
    ScmCard(Modifier.fillMaxWidth()){Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){ScmGoldMedallion(R.drawable.ic_scm_crown,diameter=46);Column(Modifier.weight(1f)){Text("Sunday City Mafia",color=GoldLight,style=MaterialTheme.typography.titleMedium);Text(scmTr("Версия ")+BuildConfig.VERSION_NAME,style=MaterialTheme.typography.bodySmall);Text(scmTr("Официальное приложение сообщества"),style=MaterialTheme.typography.labelSmall)}}}
    ScmActionTile("Поддержка","Личное обращение к администрации",R.drawable.ic_scm_support,onClick=onSupport)
    if(error.isNotBlank())ScmBanner("Не удалось обновить сведения. "+error,true)
    ScmOutline({task{reload()}},Modifier.fillMaxWidth(),!busy){Text(scmTr("Обновить сведения"))}
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    if(data==null){
        GoldDonationUnavailable(busy){task{reload()}}
    }
    data?.let{d->
        ScmSection("Поддержка проекта","Добровольная поддержка разработки")
        ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){ScmGoldMedallion(R.drawable.ic_scm_heart,diameter=42);Text("Telegram Stars ★",color=MaterialTheme.colorScheme.secondary,style=MaterialTheme.typography.titleMedium)}
            Text(scmTr("Добровольная поддержка проекта. Stars не дают преимуществ и не пополняют игровой баланс."),style=MaterialTheme.typography.bodySmall)
            ScmButton({donatingStars=true},Modifier.fillMaxWidth(),!busy&&d.optBoolean("stars_available")){Text(scmTr("Поддержать звёздами"))}
            if(!d.optBoolean("stars_available"))Text(scmTr("Stars временно недоступны на сервере."),style=MaterialTheme.typography.bodySmall)
            d.rows("stars_own").forEach{r->
                Text("${r.optInt("amount")} ★ · "+when(r.str("status")){"paid"->"Подтверждено";"refunded"->"Возвращено";"checkout"->"Ожидание подтверждения Telegram";else->"Счёт создан"},style=MaterialTheme.typography.bodySmall)
            }
        }}
        if(donatingStars){
            val forceAnonymous=d.optBoolean("donation_force_anonymous")
            var anonymous by remember{mutableStateOf(forceAnonymous)}
            var stars by remember{mutableStateOf("10")}
            var consent by remember{mutableStateOf(false)}
            val amount=stars.toIntOrNull()
            ScmDialog(onDismissRequest={if(!busy)donatingStars=false},title={Text(scmTr("Поддержать SCM в Stars"))},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                listOf(listOf(10,100),listOf(250,500)).forEach{group->Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){group.forEach{n->FilterChip(selected=amount==n,onClick={stars=n.toString()},label={Text("$n ★")},modifier=Modifier.weight(1f))}}}
                OutlinedTextField(stars,{stars=it.filter(Char::isDigit).take(6)},label={Text(scmTr("Своя сумма · от 10 Stars"))},singleLine=true,modifier=Modifier.fillMaxWidth(),keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Number))
                Row(verticalAlignment=Alignment.CenterVertically){Checkbox(anonymous||forceAnonymous,{anonymous=it},enabled=!forceAnonymous);Text("Не отображать моё имя")}
                if(forceAnonymous)Text("Пожертвования администрации этого уровня всегда анонимны.",style=MaterialTheme.typography.bodySmall)
                Row(verticalAlignment=Alignment.CenterVertically){Checkbox(consent,{consent=it});Text(if(anonymous||forceAnonymous)"Подтверждаю пожертвование и публикацию суммы без имени." else "Подтверждаю пожертвование и публикацию имени и суммы. Оплата в Telegram.")}
            }},confirmButton={ScmButton({task{
                val invoice=goldAction(token,"chat","stars_invoice",json("amount" to amount,"confirm" to true,"anonymous" to (anonymous||forceAnonymous)))
                val uri=Uri.parse(invoice.str("url"))
                require(uri.scheme=="https"&&uri.host=="t.me"&&uri.getQueryParameter("start")?.matches(Regex("scmstars_[0-9a-f]{32}"))==true)
                donatingStars=false
                try{ctx.startActivity(Intent(Intent.ACTION_VIEW,uri))}catch(_:Exception){Toast.makeText(ctx,"Не удалось открыть Telegram",Toast.LENGTH_LONG).show()}
                reload()
            }},enabled=!busy&&consent&&amount!=null&&amount in 10..100000){Text(scmTr("Перейти к оплате"))}},dismissButton={TextButton(onClick={donatingStars=false},enabled=!busy){Text(scmTr("Отмена"))}})
        }
    }
    ScmDebugFooter()
}
