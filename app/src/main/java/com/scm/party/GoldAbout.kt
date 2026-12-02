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
    ScmSection("Добавь благодарности","Добровольная поддержка разработки")
    ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){ScmGoldMedallion(R.drawable.ic_scm_heart,diameter=42);Column(Modifier.weight(1f)){Text(scmTr("Поддержать SCM в TON"),color=GoldLight,style=MaterialTheme.typography.titleSmall);Text(scmTr("Публикация после подтверждения перевода"),style=MaterialTheme.typography.bodySmall)}}
        Text(if(loading)scmTr("Проверяем доступность сервера…") else scmTr("Оплата временно недоступна: сервер должен создать уникальный код перевода."),style=MaterialTheme.typography.bodySmall)
        ScmButton({},Modifier.fillMaxWidth(),false){Text(scmTr("Добавить благодарность"))}
        ScmOutline(onRetry,Modifier.fillMaxWidth(),!loading){Text(scmTr("Проверить подключение"))}
    }}
    ScmSection("Пожертвования","Список пока не загружен")
}
@Composable internal fun GoldAbout(token:String,onSupport:()->Unit){
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var data by remember(token){mutableStateOf<JSONObject?>(null)}
    var error by remember(token){mutableStateOf("")}
    var busy by remember(token){mutableStateOf(false)}
    var editing by remember{mutableStateOf(false)}
    var donating by remember{mutableStateOf(false)}
    var donatingStars by remember{mutableStateOf(false)}
    var commenting by remember{mutableStateOf<JSONObject?>(null)}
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
        GoldScmHistory(SCM_FOUNDATION,SCM_DEFAULT_HISTORY)
        GoldAboutOfflineTeam{openContact(ctx,it)}
        GoldDonationUnavailable(busy){task{reload()}}
    }
    data?.let{d->
        GoldScmHistory(d.str("founded"),d.str("history"))
        ScmSection("Команда SCM","Спасибо всем, кто помогает развитию проекта")
        d.rows("team").filter{it.str("role")!="Модератор"}.forEach{r->
            ScmActionTile(r.str("name").ifBlank{r.str("contact")},r.str("role")+" · "+r.str("contact"),scmCreditIcon(r.str("role"))){openContact(ctx,r.str("contact"))}
        }
        if(d.optBoolean("can_edit"))ScmOutline({editing=true},Modifier.fillMaxWidth(),!busy&&error.isBlank()){Text(scmTr("Редактировать историю и команду"))}
        ScmSection("Добавь благодарности","Добровольная поддержка разработки")
        ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){ScmGoldMedallion(R.drawable.ic_scm_heart,diameter=42);Text(scmTr("Поддержать SCM в TON"),color=GoldLight,style=MaterialTheme.typography.titleMedium)}
            Text(scmTr("Пожертвования в TON (GRAM) добровольны, не дают игровых преимуществ и не пополняют игровой баланс."),style=MaterialTheme.typography.bodySmall)
            Text(scmTr("Адрес получателя в сети TON"),color=GoldLight,style=MaterialTheme.typography.labelMedium)
            Text(d.str("wallet"),style=MaterialTheme.typography.bodySmall)
            ScmOutline({shortlistCopy(ctx,d.str("wallet"))},Modifier.fillMaxWidth(),d.str("wallet").isNotBlank()){Text(scmTr("Скопировать адрес кошелька"))}
            ScmOutline({runCatching{ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("ton://transfer/"+d.str("wallet"))))}.onFailure{Toast.makeText(ctx,"TON-кошелёк не установлен. Получите кошелёк ниже.",Toast.LENGTH_LONG).show()}},Modifier.fillMaxWidth(),d.str("wallet").isNotBlank()){Text(scmTr("Открыть установленный TON-кошелёк"))}
            GoldWaltTile(ctx)
            Text(scmTr("Если кошелька нет, получите Walt. Для автоматического учёта используйте платёж с уникальным кодом ниже."),style=MaterialTheme.typography.bodySmall)
            Text(scmTr("Создайте платёж с уникальным кодом. Без него перевод не будет связан с вашим профилем."),style=MaterialTheme.typography.bodySmall)
            if(error.isNotBlank())Text(scmTr("Показаны последние полученные сведения."),style=MaterialTheme.typography.bodySmall)
            if(!d.optBoolean("automatic_ton"))ScmBanner("Автоматическая проверка ещё недоступна на сервере.",true)
            ScmButton({donating=true},Modifier.fillMaxWidth(),!busy&&error.isBlank()&&d.optBoolean("automatic_ton")){Text(scmTr("Добавить благодарность"))}
        }}
        ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){ScmGoldMedallion(R.drawable.ic_scm_heart,diameter=42);Text("Telegram Stars ★",color=MaterialTheme.colorScheme.secondary,style=MaterialTheme.typography.titleMedium)}
            Text(scmTr("Добровольная поддержка проекта. Stars не дают преимуществ и не пополняют игровой баланс."),style=MaterialTheme.typography.bodySmall)
            ScmButton({donatingStars=true},Modifier.fillMaxWidth(),!busy&&d.optBoolean("stars_available")){Text(scmTr("Поддержать звёздами"))}
            if(!d.optBoolean("stars_available"))Text(scmTr("Stars временно недоступны на сервере."),style=MaterialTheme.typography.bodySmall)
            d.rows("stars_own").forEach{r->
                Text("${r.optInt("amount")} ★ · "+when(r.str("status")){"paid"->"Подтверждено";"refunded"->"Возвращено";"checkout"->"Ожидание подтверждения Telegram";else->"Счёт создан"},style=MaterialTheme.typography.bodySmall)
            }
        }}
        ScmSection("Пожертвования","Общая лента поддержки SCM")
        if(d.optBoolean("donation_feed_supported")){
            val totals=d.optJSONObject("donation_totals")
            ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                Text("Всего подтверждено: "+(totals?.optInt("count")?:0),style=MaterialTheme.typography.labelMedium)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    Column(Modifier.weight(1f)){Text((totals?.optLong("stars")?:0L).toString()+" ★",color=GoldLight,style=MaterialTheme.typography.titleLarge);Text("Telegram Stars",style=MaterialTheme.typography.bodySmall)}
                    Column(Modifier.weight(1f)){Text(tonAmount(totals?.optLong("ton_nano")?:0L)+" TON",color=GoldLight,style=MaterialTheme.typography.titleLarge);Text("Фактически получено",style=MaterialTheme.typography.bodySmall)}
                }
            }}
            val feed=d.rows("donation_feed")
            if(feed.isEmpty())Text("Пока нет подтверждённых пожертвований.")
            feed.forEach{r->
                val anonymous=r.optBoolean("anonymous",true)
                val display=if(anonymous)"Анонимное пожертвование" else r.str("nickname").ifBlank{"Участник SCM"}
                val sum=if(r.str("currency")=="XTR")r.optLong("amount").toString()+" ★" else tonAmount(r.optLong("amount_nano"))+" TON"
                val time=java.time.Instant.ofEpochSecond(r.optDouble("created",0.0).toLong()).atZone(java.time.ZoneId.of("Europe/Moscow")).format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
                ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                        ScmGoldMedallion(R.drawable.ic_scm_heart,diameter=34)
                        Column(Modifier.weight(1f)){Text(display,style=MaterialTheme.typography.titleSmall);Text(time+" МСК",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                        Text(sum,color=GoldLight,style=MaterialTheme.typography.titleMedium)
                    }
                    if(!anonymous&&r.str("comment").isNotBlank())Text(r.str("comment"),style=MaterialTheme.typography.bodySmall)
                }}
            }
            if(feed.size>=100)Text("Показаны 100 последних подтверждённых пожертвований.",style=MaterialTheme.typography.bodySmall)
        }else{
            if(d.rows("donations").isEmpty())Text("Пока нет подтверждённых пожертвований.")
            d.rows("donations").forEach{r->
                ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                    Text(r.str("nickname").ifBlank{"Анонимное пожертвование"},style=MaterialTheme.typography.titleSmall)
                    Text(tonAmount(r.optLong("amount_nano"))+" TON",color=GoldLight)
                    if(r.str("comment").isNotBlank())Text(r.str("comment"))
                }}
            }
        }
        if(d.rows("own").isNotEmpty()){
            ScmSection("Мои переводы","Проверка блокчейна выполняется автоматически")
            d.rows("own").forEach{r->
                ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                    val status=r.str("status")
                    Text(tonAmount(r.optLong("amount_nano"))+" TON · "+when(status){"approved"->"Средства поступили";"expired"->"Срок оплаты истёк";else->"Ожидание поступления"},color=GoldLight)
                    if(status=="pending"){
                        Text(scmTr("Код перевода: ")+r.str("memo"),style=MaterialTheme.typography.bodySmall)
                        ScmOutline({shortlistCopy(ctx,r.str("memo"))},Modifier.fillMaxWidth()){Text(scmTr("Скопировать код перевода"))}
                        ScmOutline({shortlistCopy(ctx,d.str("wallet"))},Modifier.fillMaxWidth()){Text(scmTr("Скопировать адрес кошелька"))}
                        Text(scmTr("Срок оплаты — 24 часа. Не меняйте код в комментарии кошелька."),style=MaterialTheme.typography.bodySmall)
                        ScmOutline({openWalt(ctx)},Modifier.fillMaxWidth()){Text(scmTr("Открыть Walt в Telegram"))}
                        ScmOutline({openTon(ctx,d.str("wallet"),r.optLong("requested"),r.str("memo"))},Modifier.fillMaxWidth()){Text(scmTr("Открыть кошелёк"))}
                        ScmOutline({task{reload()}},Modifier.fillMaxWidth(),!busy){Text(scmTr("Проверить поступление"))}
                    }else if(status=="approved"){
                        if(r.str("comment").isNotBlank())Text(r.str("comment"))
                        ScmButton({commenting=r},Modifier.fillMaxWidth(),!busy){Text(scmTr(if(r.str("comment").isBlank())"Оставить комментарий" else "Изменить комментарий"))}
                    }
                }}
            }
        }
        if(editing&&d.optBoolean("can_edit")){
            var founded by remember{mutableStateOf(d.str("founded"))}
            var history by remember{mutableStateOf(d.str("history"))}
            var team by remember{mutableStateOf(d.str("team_raw").lineSequence().filterNot{it.substringBefore("|").trim()=="Модератор"}.joinToString("\n"))}
            ScmDialog(onDismissRequest={editing=false},title={Text(scmTr("История и команда"))},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                OutlinedTextField(founded,{founded=it.take(100)},label={Text(scmTr("Дата основания"))},modifier=Modifier.fillMaxWidth())
                OutlinedTextField(history,{history=it.take(4000)},label={Text(scmTr("История SCM"))},modifier=Modifier.fillMaxWidth(),minLines=4)
                Text("Каждая строка: роль | Telegram ID или @username | имя. Роли: Заказчик, Разработчик, Тестер, Помощник.",style=MaterialTheme.typography.bodySmall)
                OutlinedTextField(team,{team=it.take(12000)},label={Text(scmTr("Команда"))},modifier=Modifier.fillMaxWidth(),minLines=5)
            }},confirmButton={ScmButton({task{goldAction(token,"chat","about_save",json("founded" to founded,"history" to history,"team" to team,"confirm" to true));editing=false;reload()}},enabled=!busy&&history.isNotBlank()){Text(scmTr("Сохранить"))}},dismissButton={TextButton(onClick={editing=false}){Text(scmTr("Отмена"))}})
        }
        if(donating){
            val forceAnonymous=d.optBoolean("donation_force_anonymous")
            var anonymous by remember{mutableStateOf(forceAnonymous)}
            var amount by remember{mutableStateOf("")}
            var consent by remember{mutableStateOf(false)}
            ScmDialog(onDismissRequest={donating=false},title={Text(scmTr("Поддержать SCM"))},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
                OutlinedTextField(amount,{amount=it.take(20)},label={Text(scmTr("Сумма TON"))},singleLine=true,modifier=Modifier.fillMaxWidth())
                Text(scmTr("После создания платежа откроется TON-кошелёк с суммой и уникальным кодом. Запись появится только после подтверждения поступления в блокчейне; затем можно оставить комментарий."))
                Row(verticalAlignment=Alignment.CenterVertically){Checkbox(anonymous||forceAnonymous,{anonymous=it},enabled=!forceAnonymous);Text("Не отображать моё имя")}
                if(forceAnonymous)Text("Пожертвования администрации этого уровня всегда анонимны.",style=MaterialTheme.typography.bodySmall)
                Row(verticalAlignment=Alignment.CenterVertically){Checkbox(consent,{consent=it});Text(if(anonymous||forceAnonymous)"Подтверждаю добровольный перевод и публикацию суммы без имени." else "Подтверждаю добровольный перевод и публикацию суммы, имени и комментария.")}
            }},confirmButton={ScmButton({task{
                val invoice=goldAction(token,"chat","donation_invoice",json("amount" to amount.replace(',','.'),"consent" to consent,"anonymous" to (anonymous||forceAnonymous)))
                donating=false
                openTon(ctx,invoice.str("wallet"),invoice.optLong("requested"),invoice.str("memo"))
                reload()
            }},enabled=!busy&&consent&&amount.isNotBlank()){Text(scmTr("Создать платёж"))}},dismissButton={TextButton(onClick={donating=false}){Text(scmTr("Отмена"))}})
        }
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
        commenting?.let{r->
            var comment by remember(r.str("memo")){mutableStateOf(r.str("comment"))}
            ScmDialog(onDismissRequest={commenting=null},title={Text(scmTr("Оставьте благодарность"))},text={OutlinedTextField(comment,{comment=it.take(300)},label={Text(scmTr("Комментарий"))},modifier=Modifier.fillMaxWidth(),minLines=3)},confirmButton={ScmButton({task{goldAction(token,"chat","donation_comment",json("memo" to r.str("memo"),"comment" to comment));commenting=null;reload()}},enabled=!busy){Text(scmTr("Опубликовать комментарий"))}},dismissButton={TextButton(onClick={commenting=null}){Text(scmTr("Закрыть"))}})
        }
    }
}
