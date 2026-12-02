package com.scm.party

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

private const val MAX_REPORT = 100L * 1024 * 1024
private data class ReportFile(val file: File, val name: String, val mime: String)

private suspend fun fetchReport(context: Context, token: String, payload: JSONObject): ReportFile = withContext(Dispatchers.IO) {
    val kind = payload.getString("kind")
    val name = when(kind) {
        "bank_collection" -> "SCM-collection-${payload.getInt("collection_id")}.pdf"
        "bank_period" -> "SCM-bank-report.zip"
        "bank_archive" -> "SCM-bank-receipts.zip"
        "party_archive" -> "SCM-party-originals.zip"
        else -> error("Неизвестный отчёт")
    }
    val mime = if (kind == "bank_collection") "application/pdf" else "application/zip"
    val temp = File.createTempFile("scm-report-", ".tmp", context.cacheDir)
    val conn = URL(SERVER + "/admin/reports/export").openConnection() as HttpsURLConnection
    var complete = false
    try {
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 15000
        conn.readTimeout = 180000
        conn.requestMethod = "POST"
        conn.doOutput = true
        conn.setRequestProperty("Authorization", "Bearer $token")
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conn.setRequestProperty("Accept", mime)
        conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        val status = conn.responseCode
        if (status !in 200..299) {
            val detail = runCatching { conn.errorStream?.bufferedReader()?.use { JSONObject(it.readText()).optString("error") } }.getOrNull().orEmpty()
            throw ApiError(status, detail.take(300))
        }
        require(conn.contentType?.substringBefore(';') == mime) { "Неверный формат ответа" }
        require(conn.contentLengthLong <= MAX_REPORT) { "Файл слишком большой" }
        val expected = conn.getHeaderField("X-Content-SHA256").orEmpty()
        require(expected.matches(Regex("[0-9a-f]{64}"))) { "Нет контрольной суммы отчёта" }
        val digest = MessageDigest.getInstance("SHA-256")
        var total = 0L
        temp.outputStream().use { out -> conn.inputStream.use { input ->
            val buffer = ByteArray(65536)
            while(true) {
                val count = input.read(buffer)
                if(count < 0) break
                total += count
                require(total <= MAX_REPORT) { "Файл слишком большой" }
                digest.update(buffer,0,count)
                out.write(buffer,0,count)
            }
        } }
        val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        require(total > 0 && actual == expected && (conn.contentLengthLong < 0 || total == conn.contentLengthLong)) { "Неполная или повреждённая загрузка" }
        complete = true
        ReportFile(temp,name,mime)
    } finally {
        conn.disconnect()
        if (!complete) temp.delete()
    }
}

@Composable
internal fun ReportDialog(context: Context, token: String, bankAllowed: Boolean, onDismiss: () -> Unit) {
    var years by remember { mutableIntStateOf(1) }
    var id by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var ready by remember { mutableStateOf<ReportFile?>(null) }
    val scope = rememberCoroutineScope()
    // A report stays in private app cache until the administrator explicitly exports it.
    // Remove the temporary copy on closing the screen; crash remnants older than an hour are removed on open.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            context.cacheDir.listFiles()?.filter { it.name.startsWith("scm-report-") && System.currentTimeMillis() - it.lastModified() > 3600000L }?.forEach { it.delete() }
        }
    }
    DisposableEffect(ready) {
        val current = ready
        onDispose { current?.file?.delete() }
    }
    fun save(uri: Uri?) {
        val report = ready ?: return
        if (uri == null) return
        busy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri,"wt")?.use { out -> report.file.inputStream().use { it.copyTo(out) } }
                        ?: error("Не удалось открыть файл для записи")
                }
                message = "Отчёт сохранён. Храните документы в защищённом месте."
                ready = null
            } catch (e: Exception) { message = "Не удалось сохранить файл. Выберите другое место." }
            finally { busy = false }
        }
    }
    val saveZip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { save(it) }
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { save(it) }
    fun generate(kind: String) {
        val data = JSONObject().put("kind",kind)
        if(kind == "bank_collection") {
            val cid = id.toIntOrNull()
            if(cid == null || cid <= 0) { message = "Укажите ID денежного сбора"; return }
            data.put("collection_id",cid)
        } else data.put("years",years)
        busy = true; message = ""; ready = null
        scope.launch {
            try { ready = fetchReport(context,token,data); message = "Файл готов. Выберите место сохранения." }
            catch (e: ApiError) { message = e.detail.ifBlank { "Отчёт недоступен (HTTP ${e.status})" } }
            catch (e: Exception) { message = "Не удалось загрузить или проверить отчёт." }
            finally { busy = false }
        }
    }
    ScmDialog(wide = true, onDismissRequest={if(!busy) onDismiss()}, title={Text(scmTr("Чеки и отчётность"))}, text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            ScmSection("Период выгрузки")
            Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                for(y in 1..3) FilterChip(selected=years==y,enabled=!busy,onClick={years=y},label={Text(if(y==1) "1 год" else "$y года")})
            }
            ScmSection("Архив чеков", "Оригиналы подтверждений SCM Party")
            Text(scmTr("Локальные файлы, включая отклонённые. Чеки, доступные только в Telegram, не включены."))
            ScmOutline(enabled=!busy,onClick={generate("party_archive")},modifier=Modifier.fillMaxWidth()){Text(scmTr("Архив Android-чеков (ZIP)"))}
            if(bankAllowed) {
                HorizontalDivider()
                ScmSection("Отчёт для банка", "Денежные взносы")
                Text(scmTr("Денежные взносы в игровые пакеты, не Е-баллы и не алмазы. PDF по подтверждённым взносам; период по дате открытия сбора (МСК)."))
                ScmButton(enabled=!busy,onClick={generate("bank_period")},modifier=Modifier.fillMaxWidth()){Text(scmTr("Отчёты за период (ZIP)"))}
                ScmOutline(enabled=!busy,onClick={generate("bank_archive")},modifier=Modifier.fillMaxWidth()){Text(scmTr("Архив документов (ZIP)"))}
                OutlinedTextField(value=id,onValueChange={id=it.filter(Char::isDigit).take(10)},label={Text(scmTr("ID денежного сбора"))},singleLine=true,enabled=!busy,modifier=Modifier.fillMaxWidth())
                ScmOutline(enabled=!busy && id.isNotBlank(),onClick={generate("bank_collection")},modifier=Modifier.fillMaxWidth()){Text(scmTr("PDF одного сбора"))}
            }
            if(busy) { Text(scmTr("Подготовка и проверка файла…")); LinearProgressIndicator(Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.secondary) }
            if(message.isNotBlank()) Text(message)
            ready?.let { report ->
                ScmBanner("Документ готов: ${report.name}")
                ScmButton(enabled=!busy,onClick={if(report.mime=="application/pdf") savePdf.launch(report.name) else saveZip.launch(report.name)},modifier=Modifier.fillMaxWidth()){Text(scmTr("Сохранить файл"))}
            }
        }
    },confirmButton={TextButton(enabled=!busy,onClick=onDismiss){Text(scmTr("Закрыть"))}})
}
