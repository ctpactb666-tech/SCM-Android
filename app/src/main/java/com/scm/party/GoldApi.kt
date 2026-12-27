package com.scm.party

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import java.io.ByteArrayOutputStream

internal val GOLD_SERVER = BuildConfig.PARTY_API_BASE.trimEnd('/')
internal data class GoldRejectedSession(val token:String,val notice:String)
internal val scmWalletChanges = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity=8)
internal val goldRejectedSessions = kotlinx.coroutines.flow.MutableSharedFlow<GoldRejectedSession>(extraBufferCapacity=8)
internal fun goldRejectionNotice(message:String):String = when(message){
    "⛔ Доступ к SCM Party заблокирован администратором." -> "Доступ ко всем сервисам SCM заблокирован администратором. Обратитесь к администрации SCM."
    "session_revoked" -> "Сеанс отозван. Войдите заново через Telegram."
    "Перенос аккаунта: вход временно недоступен." -> "Перенос аккаунта: вход временно недоступен."
    else -> "Доступ к аккаунту прекращён. Обратитесь к администратору SCM."
}
internal fun goldSessionRejected(status:Int,detail:String,token:String?):Boolean =
    !token.isNullOrBlank() && ((status==401 && detail in setOf("", "unauthorized")) || (status==403 && detail=="access_denied"))
internal fun json(vararg pairs: Pair<String, Any?>) = JSONObject().apply { pairs.forEach { (k,v) -> put(k,v ?: JSONObject.NULL) } }
internal fun JSONObject.rows(key: String): List<JSONObject> = optJSONArray(key)?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
internal fun JSONObject.str(key: String): String = if(isNull(key)) "" else optString(key)
internal data class GoldResponse(val bytes: ByteArray, val mime: String) { fun json() = JSONObject(bytes.toString(Charsets.UTF_8)) }
internal fun java.io.InputStream.goldRead(max: Int): ByteArray {
    val out=ByteArrayOutputStream(); val b=ByteArray(65536)
    while(true) { val n=read(b); if(n<0)break; require(out.size()+n<=max){"Файл слишком большой"};out.write(b,0,n) }
    return out.toByteArray()
}
internal suspend fun goldHttp(path: String, token: String? = null, data: JSONObject? = null, raw: ByteArray? = null, max: Int = 4*1024*1024, connectMs:Int=15000, readMs:Int=if(raw!=null)75000 else 30000): GoldResponse = withContext(Dispatchers.IO) {
    require(path.startsWith("/") && !path.startsWith("//"))
    val c=URL(GOLD_SERVER+path).openConnection() as HttpsURLConnection
    try {
        c.instanceFollowRedirects=false;c.useCaches=false;c.connectTimeout=connectMs;c.readTimeout=readMs
        token?.let { c.setRequestProperty("Authorization","Bearer $it") }
        val body=raw ?: data?.toString()?.toByteArray(Charsets.UTF_8)
        if(body!=null){c.requestMethod="POST";c.doOutput=true;c.setRequestProperty("Content-Type",if(raw!=null)"application/octet-stream" else "application/json; charset=utf-8");c.setFixedLengthStreamingMode(body.size);c.outputStream.use{it.write(body)}}
        val status=c.responseCode
        if(status !in 200..299){val failure=runCatching{JSONObject(c.errorStream.use{it.goldRead(8192)}.toString(Charsets.UTF_8))}.getOrDefault(JSONObject());val detail=failure.str("error").take(300);if(goldSessionRejected(status,detail,token))goldRejectedSessions.tryEmit(GoldRejectedSession(token!!,goldRejectionNotice(failure.str("message")) + if(failure.str("message")=="⛔ Доступ к SCM Party заблокирован администратором." && failure.str("block_reason").isNotBlank()) "\n\nПричина: "+failure.str("block_reason").take(500) else ""));throw ApiError(status,detail,failure.str("phase").takeIf{it.matches(Regex("[a-z_]{1,40}"))}.orEmpty(),failure.str("trace").takeIf{it.matches(Regex("[a-f0-9]{12}"))}.orEmpty())}
        GoldResponse(c.inputStream.use{it.goldRead(max)},c.contentType?.substringBefore(';').orEmpty())
    }finally{c.disconnect()}
}
internal suspend fun gold(path:String,token:String?=null,data:JSONObject?=null)=goldHttp(path,token,data).json()
internal suspend fun goldAction(token:String,group:String,action:String,data:JSONObject=JSONObject())=gold("/$group/$action",token,data)
internal fun goldVault(ctx: Context) = TokenVault(ctx,"scm_gold_session")
internal fun goldError(e:Exception):String = if(e is ApiError) when(e.status){401->"Сеанс недействителен. Войдите заново.";403->when(e.detail){"edit_window_expired"->"Редактировать можно только первые 5 минут.";"delete_window_expired"->"Удалять сообщение можно только первые 48 часов.";"invalid_activation_code"->"Неверный код активации.";"release_activation_required"->"Сначала активируйте управление обновлениями.";"forbidden"->"Нет доступа к этому разделу.";else->"Доступ запрещён: ${e.detail}"};400->when(e.detail){"invalid_slot","invalid slot"->"Сервер не поддерживает общую очередь заявок. Требуется обновление SCM Bot.";"invalid_media"->"Документ повреждён или формат не поддерживается.";"invalid_size"->"Файл пуст или превышает допустимый размер.";else->"Сервер отклонил запрос: ${e.detail.ifBlank{"HTTP 400"}}"};409->if(e.detail=="invalid_media")"Файл чека недоступен или пуст." else if(e.detail=="activation_already_used")"Код уже использован. Проверьте состояние активации." else when(e.detail){"Сбор закрыт","Сбор не настроен","Приглашение уже опубликовано","Сначала обработайте незавершённые заявки","Неизвестный способ оплаты","Укажите время ЧЧ:ММ"->e.detail;"stale_selection"->"Данные изменились. Обновите раздел и повторите действие.";"collector_not_configured"->"Собиратель не настроен для этого сбора.";"group_not_configured"->"Группа для учёта Е-баллов не привязана.";"Введите игровой ник и тег собирателя","Ник должен быть 2–64 символа, тег — 1–64 символа","Ник и тег должны быть в одной строке","Уберите служебные символы из ника и тега","Сбор №1 уже закрыт. Собиратель не изменён.","Сбор №2 уже закрыт. Собиратель не изменён.","Сбор №1 изменился. Выберите сбор заново.","Сбор №2 изменился. Выберите сбор заново.","Приглашения сбора №1 уже опубликованы. Замена собирателя заблокирована.","Приглашения сбора №2 уже опубликованы. Замена собирателя заблокирована."->e.detail;else->"Операция конфликтует с текущими данными."};404,405->when(e.detail){"not_found"->"Запись не найдена, удалена или больше недоступна.";"unknown_action"->"Эта функция требует обновления серверной части SCM Bot.";else->"Маршрут Android API недоступен (HTTP ${e.status}). Проверьте совместимость версий приложения и сервера."};503->when(e.detail){"release_signing_not_configured"->"На сервере не настроена проверка сертификата APK.";"activation_not_configured"->"Код активации не настроен на сервере.";else->"Сервер временно недоступен. Повторите подключение позже."};413->"Файл превышает допустимый размер.";415->"Формат файла не поддерживается.";502->when(e.detail){"receipt_storage_unavailable"->"Сервер не смог сохранить документ в Telegram. Файл не отправлен."; "upload_failed_check_status"->"Сервер не подтвердил отправку. Сначала проверьте статус заявки.";else->"Сервер не смог обработать файл (HTTP 502). Проверьте статус заявки."};429->"Сервер занят обработкой документов. Повторите позже.";else->"Сервер: ${e.detail.ifBlank{ "HTTP ${e.status}" }}"} else goldNetworkError(e)
internal fun enc(s:String)=java.net.URLEncoder.encode(s,"UTF-8")
internal suspend fun goldFile(ctx:Context,uri:Uri,max:Int)=withContext(Dispatchers.IO){ctx.contentResolver.openInputStream(uri)?.use{it.goldRead(max)}?:error("Не удалось открыть файл")}

internal fun ApiError.isMissingApi()=status==405||(status==404&&detail in listOf("unknown_action",""))

/** Report only a bounded error category, never request URLs, headers or credentials. */
internal fun goldNetworkError(e:Exception):String {
    val causes=generateSequence<Throwable>(e){it.cause}.take(8).toList()
    val message=when {
        causes.any{it is java.net.UnknownHostException}->"DNS: не удалось определить адрес SCM-сервера."
        causes.any{it is javax.net.ssl.SSLException || it is java.security.cert.CertificateException}->"HTTPS: не удалось установить защищённое соединение с SCM."
        causes.any{it is java.net.SocketTimeoutException}->"Тайм-аут: SCM-сервер не ответил вовремя."
        causes.any{it is java.net.NoRouteToHostException}->"Сеть: отсутствует маршрут до SCM-сервера."
        causes.any{it is java.net.ConnectException}->"Сеть: не удалось установить соединение с SCM-сервером."
        causes.any{it is java.net.SocketException}->"Сеть: соединение с SCM-сервером прервано."
        else->"Не удалось выполнить запрос. Проверьте связь."
    }
    return "$message Если операция изменяла данные, сначала обновите их."
}
