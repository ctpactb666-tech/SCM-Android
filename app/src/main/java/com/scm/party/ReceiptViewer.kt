package com.scm.party

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal data class ReceiptBytes(val bytes: ByteArray, val mime: String)
internal data class ReceiptPage(val image: Bitmap, val pages: Int)

internal suspend fun downloadReceipt(server: String, token: String, snapshot: JSONObject): ReceiptBytes = withContext(Dispatchers.IO) {
    val connection = URL(server + "/admin/receipt/preview").openConnection() as HttpsURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 12000
        connection.readTimeout = 45000
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Content-Type", "application/json")
        connection.outputStream.use { it.write(snapshot.toString().toByteArray(Charsets.UTF_8)) }
        check(connection.responseCode == 200) { "Чек недоступен (HTTP ${connection.responseCode})" }
        val mime = connection.contentType.orEmpty().substringBefore(';')
        require(mime in listOf("image/jpeg", "image/png", "image/webp", "application/pdf"))
        val output = java.io.ByteArrayOutputStream()
        connection.inputStream.use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(output.size() + count <= 10 * 1024 * 1024) { "Чек превышает 10 МБ" }
                output.write(buffer, 0, count)
            }
        }
        ReceiptBytes(output.toByteArray(), mime)
    } finally { connection.disconnect() }
}

internal suspend fun renderReceipt(context: Context, proof: ReceiptBytes, index: Int, thumbnail:Boolean=false,inlinePreview:Boolean=false): ReceiptPage = withContext(Dispatchers.IO) {
    if (proof.mime != "application/pdf") {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(proof.bytes, 0, proof.bytes.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0)
        var sample = 1
        val maxW=if(thumbnail) 192 else if(inlinePreview) 1080 else 2400
        val maxH=if(thumbnail) 256 else if(inlinePreview) 1800 else 4800
        while (bounds.outWidth / sample > maxW || bounds.outHeight / sample > maxH) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        ReceiptPage(requireNotNull(BitmapFactory.decodeByteArray(proof.bytes, 0, proof.bytes.size, opts)), 1)
    } else {
        val file = File.createTempFile("receipt_", ".pdf", context.cacheDir)
        try {
            file.writeBytes(proof.bytes)
            val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = try { PdfRenderer(fd) } catch (e: Exception) { fd.close(); throw e }
            renderer.use { pdf ->
                require(pdf.pageCount in 1..100 && index in 0 until pdf.pageCount)
                pdf.openPage(index).use { page ->
                    val scale = minOf((if(thumbnail)192f else if(inlinePreview)1080f else 1800f) / page.width, (if(thumbnail)256f else if(inlinePreview)1800f else 3000f) / page.height, 3f)
                    val bitmap = Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    ReceiptPage(bitmap, pdf.pageCount)
                }
            }
        } finally { file.delete() }
    }
}

@Composable
internal fun ReceiptDialog(context: Context, proof: ReceiptBytes, name: String, details: String, busy: Boolean, onDismiss: () -> Unit, failure:String="", preferredDecision:Boolean?=null, onDecision: (Boolean) -> Unit) {
    var index by remember(proof) { mutableIntStateOf(0) }
    var page by remember(proof) { mutableStateOf<ReceiptPage?>(null) }
    var error by remember(proof) { mutableStateOf("") }
    var retry by remember(proof) { mutableIntStateOf(0) }
    var submitting by remember(proof) { mutableStateOf(false) }
    LaunchedEffect(busy){if(!busy)submitting=false}
    LaunchedEffect(proof, index, retry) {
        page = null; error = ""
        try { page = renderReceipt(context, proof, index) }
        catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; error = "Не удалось открыть страницу чека" }
    }
    ScmDialog(onDismissRequest = { if (!busy && !submitting) onDismiss() }, wide = true, title = { Text(scmTr("Проверка заявки")) },
        text = { Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ScmCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(name, style = MaterialTheme.typography.titleMedium)
                ScmReceiptStatus("pending")
                Text(details)
            } }
            if (error.isNotEmpty()) { ScmBanner(error, failure = true); TextButton(onClick={retry++},enabled=!busy&&!submitting){Text(scmTr("Повторить"))} }
            if (failure.isNotBlank()) ScmBanner(failure, failure=true)
            if (page == null && error.isEmpty()) { Text(scmTr("Загрузка страницы чека…")); LinearProgressIndicator(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.secondary) }
            page?.let { rendered ->
                GoldReceiptZoom(rendered.image,"Подтверждение оплаты")
                if (rendered.pages > 1) Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    TextButton(enabled = index > 0 && !busy && !submitting, onClick = { index-- }) { Text(scmTr("Назад")) }
                    Text("${index + 1}/${rendered.pages}")
                    TextButton(enabled = index + 1 < rendered.pages && !busy && !submitting, onClick = { index++ }) { Text(scmTr("Далее")) }
                }
            }
            Text(scmTr("Сверьте сумму, дату и исполнение операции. Подтверждение фиксирует ответственного администратора."))
            if(preferredDecision!=null)Text(if(preferredDecision)"Выбрано принятие. Проверьте документ и подтвердите решение." else "Выбрано отклонение. Проверьте документ и подтвердите решение.",color=MaterialTheme.colorScheme.secondary,style=MaterialTheme.typography.bodySmall)
        } },
        confirmButton = {
            Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
                if(busy||submitting)LinearProgressIndicator(Modifier.fillMaxWidth(),color=MaterialTheme.colorScheme.secondary)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    Button(enabled=!busy&&!submitting&&page!=null,onClick={submitting=true;onDecision(true)},modifier=Modifier.weight(1f).heightIn(min=48.dp),colors=ButtonDefaults.buttonColors(containerColor=androidx.compose.ui.graphics.Color(0xFF176B36),contentColor=androidx.compose.ui.graphics.Color.White)){
                        Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_scm_check),null,Modifier.size(18.dp),tint=androidx.compose.ui.graphics.Color.White);Spacer(Modifier.width(4.dp));Text(scmTr("Принять"))
                    }
                    Button(enabled=!busy&&!submitting&&page!=null,onClick={submitting=true;onDecision(false)},modifier=Modifier.weight(1f).heightIn(min=48.dp),colors=ButtonDefaults.buttonColors(containerColor=androidx.compose.ui.graphics.Color(0xFFA42B27),contentColor=androidx.compose.ui.graphics.Color.White)){
                        Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_scm_close),null,Modifier.size(18.dp),tint=androidx.compose.ui.graphics.Color.White);Spacer(Modifier.width(4.dp));Text(scmTr("Отклонить"))
                    }
                }
                TextButton(enabled=!busy&&!submitting,onClick=onDismiss,modifier=Modifier.fillMaxWidth()){Text(scmTr("Закрыть"))}
            }
        })

}

@Composable internal fun GoldOwnReceiptDialog(context:Context,proof:ReceiptBytes,onClose:()->Unit){
    var index by remember(proof){mutableIntStateOf(0)}
    var rendered by remember(proof){mutableStateOf<ReceiptPage?>(null)}
    var failed by remember(proof){mutableStateOf(false)}
    LaunchedEffect(proof,index){
        rendered=null;failed=false
        try{rendered=renderReceipt(context,proof,index)}catch(e:kotlinx.coroutines.CancellationException){throw e}catch(_:Exception){failed=true}
    }
    ScmDialog(onDismissRequest=onClose,wide=true,title={Text(scmTr("Отправленный чек"))},text={
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())){
            if(failed)ScmBanner("Не удалось открыть чек",true)
            else if(rendered==null)LinearProgressIndicator(Modifier.fillMaxWidth())
            rendered?.let{p->GoldReceiptZoom(p.image,"Ваш чек");if(p.pages>1)Row{TextButton(enabled=index>0,onClick={index--}){Text(scmTr("Назад"))};Text("${index+1}/${p.pages}");TextButton(enabled=index+1<p.pages,onClick={index++}){Text(scmTr("Далее"))}}}
        }
    },confirmButton={TextButton(onClick=onClose){Text(scmTr("Закрыть"))}})
}
