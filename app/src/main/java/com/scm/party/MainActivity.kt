package com.scm.party

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.FileProvider
import java.io.File
import androidx.fragment.app.FragmentActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.core.content.ContextCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.net.URL
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal const val SERVER = "https://bot-1787818964-2094-ivan-amen.bothost.tech/api/android/v1"
private val emerald: Color @Composable get() = MaterialTheme.colorScheme.primary
private val gold: Color @Composable get() = MaterialTheme.colorScheme.secondary

internal class ApiError(val status: Int, val detail: String = "", val phase:String="", val trace:String="") : Exception("HTTP $status")
internal suspend fun request(path: String, token: String? = null, post: Boolean = false, body: JSONObject? = null): JSONObject = withContext(Dispatchers.IO) {
    val connection = URL(if (path.substringBefore("?") in setOf("/api/city/access", "/api/city/catalog", "/api/city/state", "/api/city/action", "/api/city/testers", "/api/city/integrity", "/api/city/blocks")) SERVER.substringBefore("/api/android/v1") + path else SERVER + path).openConnection() as HttpsURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.connectTimeout = 12000
        connection.readTimeout = 12000
        connection.requestMethod = if (post) "POST" else "GET"
        connection.setRequestProperty("Accept", "application/json")
        token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            val encoded = body.toString().toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(encoded.size)
            connection.outputStream.use { it.write(encoded) }
        }
        val status = connection.responseCode
        if (status !in 200..299) {
            val detail = runCatching { connection.errorStream?.bufferedReader()?.use { JSONObject(it.readText()).optString("error") } }.getOrNull().orEmpty()
            throw ApiError(status, detail.take(300))
        }
        connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
    } finally { connection.disconnect() }
}

private suspend fun uploadProof(context: Context, uri: Uri, token: String, key: String): JSONObject = withContext(Dispatchers.IO) {
    require(key.matches(Regex("[0-9a-f]{32}")))
    val output = java.io.ByteArrayOutputStream()
    context.contentResolver.openInputStream(uri)?.use { input ->
        val buffer = ByteArray(65536)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(output.size() + count <= 10 * 1024 * 1024) { "Файл не должен превышать 10 МБ" }
            output.write(buffer, 0, count)
        }
    } ?: error("Не удалось открыть файл")
    require(output.size() > 0) { "Файл пуст" }
    val bytes = output.toByteArray()
    val connection = URL(SERVER + "/paid/$key/proof").openConnection() as HttpsURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.useCaches = false
        connection.connectTimeout = 15000
        connection.readTimeout = 60000
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Content-Type", "application/octet-stream")
        connection.setFixedLengthStreamingMode(bytes.size)
        connection.outputStream.use { it.write(bytes) }
        val status = connection.responseCode
        if (status !in 200..299) {
            val detail = runCatching { connection.errorStream?.bufferedReader()?.use { JSONObject(it.readText()).optString("error") } }.getOrNull().orEmpty()
            throw ApiError(status, detail.take(300))
        }
        connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
    } finally { connection.disconnect() }
}

internal class TokenVault(context: Context, namespace: String = "scm_secure") {
    private val prefs = context.getSharedPreferences(namespace, Context.MODE_PRIVATE)
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("scm_session_v1", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("scm_session_v1", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    fun save(value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val encoded = Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        prefs.edit().putString("session", encoded).apply()
    }
    fun read(): String? = runCatching {
        val blob = Base64.decode(prefs.getString("session", null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, blob.copyOfRange(0, 12))) }
        String(cipher.doFinal(blob.copyOfRange(12, blob.size)), Charsets.UTF_8)
    }.getOrNull()
    fun pending(): JSONObject? = runCatching { JSONObject(prefs.getString("join_pending", null) ?: return null) }.getOrNull()
    fun savePending(value: JSONObject) { check(prefs.edit().putString("join_pending", value.toString()).commit()) }
    fun clearPending() { prefs.edit().remove("join_pending").commit() }
    fun removalPending(): JSONObject? = runCatching { JSONObject(prefs.getString("remove_pending", null) ?: return null) }.getOrNull()
    fun saveRemoval(value: JSONObject) { check(prefs.edit().putString("remove_pending", value.toString()).commit()) }
    fun clearRemoval() { prefs.edit().remove("remove_pending").commit() }
    fun paidPending(): JSONObject? = runCatching { JSONObject(prefs.getString("paid_pending", null) ?: return null) }.getOrNull()
    fun savePaid(value: JSONObject) { check(prefs.edit().putString("paid_pending", value.toString()).commit()) }
    fun clearPaid() { prefs.edit().remove("paid_pending").commit() }
    fun staffPending(): JSONObject? = runCatching { JSONObject(prefs.getString("staff_pending", null) ?: return null) }.getOrNull()
    fun saveStaff(value: JSONObject) { check(prefs.edit().putString("staff_pending",value.toString()).commit()) }
    fun clearStaff() { prefs.edit().remove("staff_pending").commit() }
    fun trustedUid(): Long = prefs.getLong("trusted_uid", 0L)
    fun rememberTrusted(uid: Long) { if (uid > 0) prefs.edit().putLong("trusted_uid",uid).putBoolean("trusted_auto",true).apply() }
    fun trustedAuto(): Boolean = prefs.getBoolean("trusted_auto",false)
    fun stopTrustedAuto() { prefs.edit().putBoolean("trusted_auto",false).commit() }
    fun forgetTrusted() { prefs.edit().remove("trusted_uid").remove("trusted_auto").commit() }
    fun clear() { prefs.edit().remove("session").commit() }
}

class MainActivity : FragmentActivity() {
    private var staffAccess by mutableStateOf(StaffAccess())
    private var staffAuthMessage by mutableStateOf("")
    private var staffPrompt: BiometricPrompt? = null
    private val staffPins by lazy { StaffPinStore(this) }
    private var staffPinRevision by mutableIntStateOf(0)
    private var pinEnrollment:Pair<StaffIdentity,String>?=null

    private fun lockStaff() {
        staffAccess = staffAccess.lock()
        staffPrompt?.cancelAuthentication()
        staffPrompt = null
        pinEnrollment=null
        credentialTicket=null
        staffAuthMessage = ""
    }
    private var foreground by mutableStateOf(false)
    override fun onStart() {
        super.onStart()
        ScmLiveIcon.reconcile(this)
        foreground = true
    }
    override fun onStop() {
        GoldChatPresence.background()
        foreground = false
        staffAccess = staffAccess.background()
        super.onStop()
    }
    private var credentialTicket:Long?=null
    private val credentialLauncher=registerForActivityResult(ActivityResultContracts.StartActivityForResult()){result->
        val ticket=credentialTicket
        val enrollment=pinEnrollment
        pinEnrollment=null
        credentialTicket=null
        if(ticket!=null&&staffAccess.serial==ticket&&staffAccess.pending!=null){
            if(result.resultCode==android.app.Activity.RESULT_OK){if(enrollment!=null&&staffAccess.pending==enrollment.first)finishStaffPin(enrollment.first,enrollment.second,true,ticket) else staffAccess=staffAccess.success(ticket,lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))}
            else{staffAccess=staffAccess.fail(ticket);staffAuthMessage="Ввод кода отменён"}
        }
    }
    private fun finishStaffPin(identity:StaffIdentity,pin:String,create:Boolean,ticket:Long){
        lifecycleScope.launch{
            val error=try{withContext(Dispatchers.IO){if(create)staffPins.create(identity.userId,pin) else staffPins.verify(identity.userId,pin)}}
                catch(e:kotlinx.coroutines.CancellationException){throw e}
                catch(_:Exception){"Не удалось проверить PIN. Используйте защиту устройства."}
            if(staffAccess.serial!=ticket||staffAccess.pending!=identity)return@launch
            if(error==null){staffPinRevision++;staffAccess=staffAccess.success(ticket,foreground&&lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))}
            else{staffAccess=staffAccess.fail(ticket);staffAuthMessage=error}
        }
    }
    @Suppress("DEPRECATION")
    private fun submitStaffPin(identity:StaffIdentity,pin:String,create:Boolean){
        if(!foreground||staffAccess.pending!=null||!validStaffPin(pin))return
        if(create==staffPins.has(identity.userId)){staffAuthMessage="Состояние PIN изменилось. Повторите вход.";staffPinRevision++;return}
        staffAuthMessage=""
        val manager=getSystemService(android.app.KeyguardManager::class.java)
        // Enrolling a new app PIN must not bypass existing device protection.
        if(create&&manager?.isDeviceSecure==true){
            val intent=manager.createConfirmDeviceCredentialIntent("Создание PIN SCM","Подтвердите защиту устройства")
            if(intent==null){staffAuthMessage="Не удалось подтвердить защиту устройства.";return}
            staffAccess=staffAccess.begin(identity);credentialTicket=staffAccess.serial;pinEnrollment=identity to pin
            try{credentialLauncher.launch(intent)}catch(_:Exception){lockStaff();staffAuthMessage="Не удалось открыть проверку устройства."}
        }else{
            staffAccess=staffAccess.begin(identity)
            finishStaffPin(identity,pin,create,staffAccess.serial)
        }
    }
    @Suppress("DEPRECATION")
    private fun authenticateStaff(identity: StaffIdentity, credential:Boolean=false) {
        if (!foreground || staffAccess.pending != null) return
        if(credential){
            val manager=getSystemService(android.app.KeyguardManager::class.java)
            val intent=manager?.createConfirmDeviceCredentialIntent("Вход в SCM Party","Подтвердите защиту устройства")
            if(intent==null){staffAuthMessage="Сначала настройте защиту экрана Android.";return}
            staffAccess=staffAccess.begin(identity);credentialTicket=staffAccess.serial;staffAuthMessage=""
            try{credentialLauncher.launch(intent)}catch(_:Exception){staffAccess=staffAccess.lock();credentialTicket=null;staffAuthMessage="Не удалось открыть ввод кода устройства."}
            return
        }
        val flags = BiometricManager.Authenticators.BIOMETRIC_STRONG
        if (BiometricManager.from(this).canAuthenticate(flags) != BiometricManager.BIOMETRIC_SUCCESS) {
            staffAuthMessage = "Настройте отпечаток пальца или защиту экрана (PIN, пароль) в Android."
            return
        }
        staffAccess = staffAccess.begin(identity)
        val ticket = staffAccess.serial
        staffAuthMessage = ""
        try {
            val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    staffAccess = staffAccess.success(ticket, lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
                    if (staffAccess.serial == ticket) staffPrompt = null
                }
                override fun onAuthenticationError(code: Int, message: CharSequence) {
                    if (staffAccess.serial != ticket || staffAccess.pending == null) return
                    staffAccess = staffAccess.fail(ticket)
                    staffPrompt = null
                    staffAuthMessage = "Подтверждение не выполнено. $message"
                }
            })
            staffPrompt = prompt
            prompt.authenticate(BiometricPrompt.PromptInfo.Builder()
                .setTitle("Прислоните палец")
                .setSubtitle("Доступ к SCM Party")
                .setAllowedAuthenticators(flags).setNegativeButtonText("Ввести PIN").build())
        } catch (e: Exception) {
            staffAccess = staffAccess.fail(ticket)
            staffPrompt = null
            staffAuthMessage = "Не удалось открыть системную проверку. Повторите попытку."
        }
    }
    private var notificationSlot by mutableStateOf(0)
    private var updateOpenSignal by mutableIntStateOf(0)
    private var goldNotice by mutableStateOf<GoldNoticeRoute?>(null)
    private var noticeSequence=0
    private fun readGoldNotice(intent:Intent){goldNotice=goldNoticeFromIntent(intent,++noticeSequence)}
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if(intent.getBooleanExtra("scm_open_updates",false)) updateOpenSignal++
        readGoldNotice(intent)
        notificationSlot=if(intent.getBooleanExtra("scm_staff_receipt",false))0 else validCollectionSlot(intent.getIntExtra(ScmNotifications.EXTRA_SLOT,0))
    }
    override fun onResume() {
        super.onResume()
        GoldBackgroundDelivery.startIfEnabled(this)
        GoldPush.schedule(this)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if(!ScmPackageSignature.permitsStartup(this)) {
            android.widget.Toast.makeText(this,"Подпись SCM Party не подтверждена. Установите официальную версию.",android.widget.Toast.LENGTH_LONG).show()
            finishAndRemoveTask()
            return
        }
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        if (android.os.Build.VERSION.SDK_INT < 35) {
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
        }
        if(intent.getBooleanExtra("scm_open_updates",false)) updateOpenSignal++
        readGoldNotice(intent)
        notificationSlot=if(intent.getBooleanExtra("scm_staff_receipt",false))0 else validCollectionSlot(intent.getIntExtra(ScmNotifications.EXTRA_SLOT,0))
        ScmNotifications.channels(this)
        GoldPush.channels(this)
        val migration = getSharedPreferences("scm_gold_migration", Context.MODE_PRIVATE)
        if (!migration.getBoolean("v54", false)) {
            TokenVault(this).clear()
            ScmNotifications.clear(this)
            androidx.work.WorkManager.getInstance(this).cancelUniqueWork("scm_update_periodic")
            androidx.work.WorkManager.getInstance(this).cancelUniqueWork("scm_update_check")
            migration.edit().putBoolean("v54", true).apply()
        }
        // GoldParty schedules foreground work after the authenticated home is ready.
        val vault = goldVault(this)
        setContent {
            val appearance=remember { getSharedPreferences("scm_appearance",Context.MODE_PRIVATE) }
            var style by remember{mutableStateOf(ScmStyle.from(appearance.getString("style",null)))}
            var chatOverride by remember{mutableStateOf<String?>(null)}
            var fontPercent by remember{mutableIntStateOf(appearance.getInt("font_percent",100).coerceIn(90,115))}
            val systemDensity=androidx.compose.ui.platform.LocalDensity.current
            val appDensity=androidx.compose.ui.unit.Density(systemDensity.density,systemDensity.fontScale*fontPercent/100f)
            var language by remember{mutableStateOf(ScmTranslation.saved(this))}
            val light=style==ScmStyle.WHITE
            var motion by remember { mutableStateOf(appearance.getBoolean("motion",true)) }
            SideEffect {
                androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = light
                    isAppearanceLightNavigationBars = light
                }
            }
            ScmTheme(style) {
                CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides appDensity,LocalScmFontPercent provides fontPercent,LocalScmFontChange provides {p:Int->fontPercent=p.coerceIn(90,115);appearance.edit().putInt("font_percent",fontPercent).apply()},LocalScmLanguage provides language,LocalScmLanguageChange provides {l:ScmLanguage->language=l;appearance.edit().putString("language",l.name).apply();GoldPush.channels(this@MainActivity);ScmNotifications.channels(this@MainActivity)},LocalScmMotion provides (motion&&foreground),LocalScmStyleChange provides {s:ScmStyle->style=s;appearance.edit().putString("style",s.name).apply()},LocalScmChatStyle provides chatOverride?.let{ScmStyle.from(it)},LocalScmChatStyleChange provides {s:ScmStyle?->chatOverride=s?.name;appearance.edit().putString("chat_style",chatOverride).apply()}){
                    ScmFoldFrame(motion){ ScmViewportFrame {
                        GoldParty(vault, foreground, goldNotice, {seq->if(goldNotice?.sequence==seq)goldNotice=null}, staffAccess, staffAuthMessage, ::authenticateStaff, ::lockStaff, { uid -> staffPinRevision;staffPins.has(uid) }, ::submitStaffPin, BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)==BiometricManager.BIOMETRIC_SUCCESS, getSystemService(android.app.KeyguardManager::class.java)?.isDeviceSecure==true, motion, { enabled -> motion=enabled;appearance.edit().putBoolean("motion",enabled).apply() })
                    }
                } }
            }
        }
    }

    @OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
    @Composable private fun Party(vault: TokenVault, light: Boolean, onTheme: (Boolean) -> Unit) {
        var updateSettings by remember { mutableStateOf(false) }
        var iconConfirm by remember { mutableStateOf(false) }
        var iconHint by remember { mutableStateOf("") }
        if(iconConfirm) AlertDialog(onDismissRequest={iconConfirm=false}, title={Text("Заменить иконку SCM Party?")}, text={Text("Добавьте видеоиконку через системное подтверждение. После добавления уберите старый ярлык с рабочего стола, не удаляя приложение.")}, confirmButton={TextButton(onClick={iconConfirm=false; val manager=android.appwidget.AppWidgetManager.getInstance(this@MainActivity); val supported=android.os.Build.VERSION.SDK_INT>=26 && manager.isRequestPinAppWidgetSupported; val requested=if(supported) runCatching { manager.requestPinAppWidget(android.content.ComponentName(this@MainActivity,ScmLiveIcon::class.java),null,null) }.getOrDefault(false) else false; iconHint=if(requested) "Подтвердите добавление виджета. Затем уберите старый ярлык вручную." else "Добавьте SCM Live Icon через меню виджетов рабочего стола."}){Text("Да")}}, dismissButton={TextButton(onClick={iconConfirm=false}){Text("Нет")}})
        if(iconHint.isNotEmpty()) AlertDialog(onDismissRequest={iconHint=""},title={Text("Видеоиконка SCM Party")},text={Text(iconHint)},confirmButton={TextButton(onClick={iconHint=""}){Text("Понятно")}})
        var releasePanel by remember { mutableStateOf(false) }
        var reportPanel by remember { mutableStateOf(false) }
        var token by remember { mutableStateOf(vault.read()) }
        var pair by remember { mutableStateOf<JSONObject?>(null) }
        var dashboard by remember { mutableStateOf<JSONObject?>(null) }
        var splash by remember { mutableStateOf(true) }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf("") }
        var notice by remember { mutableStateOf("") }
        var confirm by remember { mutableStateOf<JSONObject?>(null) }
        var pending by remember { mutableStateOf(vault.pending()) }
        var removal by remember { mutableStateOf<JSONObject?>(null) }
        var removalName by remember { mutableStateOf("") }
        var removalPending by remember { mutableStateOf(vault.removalPending()) }
        var page by rememberSaveable { mutableStateOf(ScmPage.HOME) }
        var selectedSlot by rememberSaveable { mutableIntStateOf(0) }
        fun currentStaffIdentity() = staffIdentity(dashboard?.optLong("user_id") ?: 0L, dashboard?.optString("role"), token)
        fun staffAllowed() = page == ScmPage.STAFF && staffAccess.allows(currentStaffIdentity())
        val identity = currentStaffIdentity()
        val staffView = staffAllowed()
        var search by remember { mutableStateOf("") }
        var peopleView by remember { mutableStateOf(false) }
        var staffMenu by remember { mutableStateOf(true) }
        var registrationOpen by remember { mutableStateOf(false) }
        var registrationId by remember { mutableStateOf<Long?>(null) }
        var peopleSection by remember { mutableStateOf("telegram") }
        var peopleQuery by remember { mutableStateOf("") }
        var peopleData by remember { mutableStateOf<JSONObject?>(null) }
        var peopleResultFilter by remember { mutableStateOf<PeopleFilter?>(null) }
        fun currentPeopleFilter() = PeopleFilter(peopleSection, peopleQuery.trim(), staffAccess.serial)
        var actionConfirm by remember { mutableStateOf<JSONObject?>(null) }
        var actionName by remember { mutableStateOf("") }
        var actionReason by remember { mutableStateOf("") }
        var staffPending by remember { mutableStateOf(vault.staffPending()) }
        var launchSlot by remember { mutableStateOf<Int?>(null) }
        var paidOffer by remember { mutableStateOf<JSONObject?>(null) }
        var paidPending by remember { mutableStateOf(vault.paidPending()) }
        var proofKey by rememberSaveable { mutableStateOf<String?>(null) }
        var cameraPath by rememberSaveable { mutableStateOf<String?>(null) }
        var reviewSnapshot by remember { mutableStateOf<JSONObject?>(null) }
        var reviewProof by remember { mutableStateOf<ReceiptBytes?>(null) }
        var reviewName by remember { mutableStateOf("") }
        var reviewDetails by remember { mutableStateOf("") }
        val scope = rememberCoroutineScope()
        val refreshMutex = remember { Mutex() }
        var refreshing by remember { mutableStateOf(false) }
        var connectionState by remember { mutableStateOf(if (token == null) ConnectionState.SIGNED_OUT else ConnectionState.CHECKING) }
        var connectionFailures by remember { mutableIntStateOf(0) }
        var lastRefreshAt by remember { mutableLongStateOf(0L) }
        var notificationSession by remember { mutableStateOf<String?>(null) }
        fun hideUnverifiedData() {
            lockStaff(); dashboard=null; confirm=null; paidOffer=null
            reviewProof=null; reviewSnapshot=null; peopleData=null; actionConfirm=null
            reportPanel=false; releasePanel=false; registrationOpen=false; launchSlot=null; removal=null
        }
        suspend fun refresh() = refreshMutex.withLock {
            val current = token ?: return@withLock
            refreshing=true
            lastRefreshAt=android.os.SystemClock.elapsedRealtime()
            try {
                val fresh = request("/dashboard", current)
                if (token != current) return@withLock
                dashboard = fresh
                if (pending != null && kotlin.math.abs(pending!!.optLong("profile_id")) != dashboard!!.optLong("user_id")) {
                    vault.clearPending(); pending = null
                }
                if (removalPending != null && removalPending!!.optLong("actor_id") != dashboard!!.optLong("user_id")) {
                    vault.clearRemoval(); removalPending = null
                }
                if (paidPending != null && kotlin.math.abs(paidPending!!.optLong("profile_id")) != dashboard!!.optLong("user_id")) {
                    vault.clearPaid(); paidPending = null
                }
                if (staffPending != null && staffPending!!.optLong("actor_id") != dashboard!!.optLong("user_id")) {
                    vault.clearStaff(); staffPending = null
                }
                val role = dashboard!!.optString("role")
                val currentIdentity = currentStaffIdentity()
                if ((staffAccess.grant != null && staffAccess.grant != currentIdentity) ||
                    (staffAccess.pending != null && staffAccess.pending != currentIdentity)) lockStaff()
                page = permittedPage(page, role)
                if (role != "superadmin") { reportPanel=false; releasePanel=false }
                if (!isStaffRole(role)) { reviewProof = null; reviewSnapshot = null; peopleView=false; peopleData=null; actionConfirm=null; registrationOpen=false; launchSlot=null; removal=null }
                if (notificationSession != current) {
                    vault.save(current)
                    ScmNotifications.periodic(this@MainActivity)
                    ScmNotifications.enqueue(this@MainActivity)
                    notificationSession = current
                }
                val notificationPrefs=ScmNotifications.prefs(this@MainActivity)
                if(!notificationPrefs.getBoolean("onboarding_shown",false)) {
                    notificationPrefs.edit().putBoolean("onboarding_shown",true).apply()
                    lockStaff(); page=ScmPage.NOTIFICATIONS
                }
                pair = null
                connectionState = ConnectionState.ONLINE
                connectionFailures = 0
                error = ""
            } catch (e: ApiError) {
                if (token != current) return@withLock
                hideUnverifiedData()
                connectionState = dashboardFailure(e.status)
                connectionFailures = (connectionFailures + 1).coerceAtMost(10)
                if (e.status == 401) {
                    vault.clear(); ScmNotifications.clear(this@MainActivity); token = null; pair = null; notificationSession=null
                }
                if (e.status == 403) { ScmNotifications.clear(this@MainActivity); notificationSession=null }
                error = when(e.status) {
                    401 -> "Срок входа истёк. Войдите снова."
                    409 -> "Подтвердите вход в Telegram"
                    403 -> "Доступ запрещён. Обратитесь к администрации SCM"
                    else -> "${connectionMessage(connectionState)} (HTTP ${e.status})"
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (token != current) return@withLock
                hideUnverifiedData()
                connectionState = when(e) {
                    is javax.net.ssl.SSLException -> ConnectionState.SECURITY
                    is java.io.IOException -> ConnectionState.RETRY
                    else -> ConnectionState.UNAVAILABLE
                }
                connectionFailures = (connectionFailures + 1).coerceAtMost(10)
                error = connectionMessage(connectionState)
            }
            finally { lastRefreshAt=android.os.SystemClock.elapsedRealtime(); refreshing=false }
        }
        suspend fun submitPaid(payload: JSONObject) {
            val current = token ?: return
            if (busy) return
            busy=true; notice=""; error=""
            try {
                vault.savePaid(payload); paidPending=payload
                val result=request(if(payload.has("snapshot")) "/paid/retry" else "/paid/start",current,post=true,body=payload)
                vault.clearPaid(); paidPending=null; paidOffer=null
                notice=when(result.optString("status")) {
                    "awaiting_receipt" -> if(result.optBoolean("retry")) "Отправьте исправленный чек. Повторно оплачивать не нужно." else "Заявка создана. Отправьте подтверждение в течение 5 минут."
                    "submitted" -> "Подтверждение уже сохранено."
                    else -> "Заявка изменилась или истекла. Если уже оплатили, обратитесь к администратору."
                }
                refresh()
            } catch(e:ApiError) {
                if(e.status==409 || e.status==400) { vault.clearPaid();paidPending=null;paidOffer=null;refresh() }
                error=e.detail.ifBlank { "Не удалось создать заявку (HTTP ${e.status})" }
            } catch(e:Exception) {
                if(e is kotlinx.coroutines.CancellationException) throw e
                error="Ответ не получен. Проверьте результат повторным запросом."
            } finally { busy=false }
        }
        val proofPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val key=proofKey
            val current=token
            proofKey=null
            if(uri!=null && key!=null && current!=null) scope.launch {
                busy=true; notice=""; error=""
                try {
                    uploadProof(this@MainActivity,uri,current,key)
                    notice="Подтверждение сохранено. Ожидайте проверки администратора."
                    refresh()
                } catch(e:ApiError) {
                    refresh();error=e.detail.ifBlank { "Не удалось подтвердить загрузку (HTTP ${e.status}). Проверьте заявку." }
                } catch(e:Exception) {
                    if(e is kotlinx.coroutines.CancellationException) throw e
                    error=if(e is IllegalArgumentException) (e.message ?: "Некорректный файл") else "Ответ не получен. Обновите заявку и при необходимости выберите тот же файл."
                } finally { busy=false }
            }
        }
        val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { captured ->
            val path = cameraPath; val key = proofKey; val current = token
            cameraPath = null; proofKey = null
            if (path != null) {
                val file = File(path)
                if (captured && key != null && current != null) scope.launch {
                    busy = true; notice = ""; error = ""
                    try {
                        val uri = FileProvider.getUriForFile(this@MainActivity, packageName + ".files", file)
                        uploadProof(this@MainActivity, uri, current, key)
                        notice = "Подтверждение сохранено. Ожидайте проверки."
                        refresh()
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        error = "Не удалось отправить фото. Проверьте статус заявки, не переводите повторно."
                    } finally { file.delete(); busy = false }
                } else file.delete()
            }
        }
        suspend fun openReview(snap: JSONObject, name: String) {
            val current = token ?: return
            if (busy || !staffAllowed()) return
            val authSerial = staffAccess.serial
            busy=true; error=""; reviewProof=null; reviewSnapshot=null
            try {
                val payload=JSONObject().put("slot",snap.getInt("slot")).put("profile_id",snap.getLong("profile_id")).put("snapshot",snap.getString("snapshot"))
                if(snap.has("topup_id")) payload.put("topup_id",snap.getInt("topup_id"))
                val proof=downloadReceipt(SERVER,current,payload)
                if (!staffAllowed() || authSerial != staffAccess.serial) return
                reviewName=name; reviewDetails="${if(snap.has("topup_id")) "Докупка №${snap.optInt("topup_id")} · " else if(snap.optBoolean("topup")) "Докупка · " else ""}Сбор №${snap.optInt("slot")} · Количество: ${snap.optInt("amount")} · Сумма: ${snap.optLong("total")} ₽"
                reviewSnapshot=payload; reviewProof=proof
            } catch(e:Exception) {
                if(e is kotlinx.coroutines.CancellationException) throw e
                error=e.message ?: "Не удалось открыть чек"
            } finally { busy=false }
        }
        suspend fun submitReview(approve:Boolean) {
            val current=token ?: return
            val snap=reviewSnapshot ?: return
            if(busy || !staffAllowed()) return
            busy=true; error=""; notice=""
            try {
                val result=request("/admin/receipt/decision",current,true,JSONObject(snap.toString()).put("approve",approve))
                reviewProof=null; reviewSnapshot=null
                notice=if(result.optBoolean("approved")) "Подтверждение принято" else "Подтверждение отклонено"
                refresh()
            } catch(e:ApiError) {
                reviewProof=null; reviewSnapshot=null; refresh()
                error=e.detail.ifBlank { "Чек недоступен или уже обработан. Проверьте список." }
            } catch(e:Exception) {
                if(e is kotlinx.coroutines.CancellationException) throw e
                error="Ответ не получен. Повторите то же решение — повторной оплаты не будет."
            } finally { busy=false }
        }
        suspend fun submitJoin(payload: JSONObject) {
            val current = token ?: return
            if (busy) return
            busy = true
            notice = ""
            try {
                vault.savePending(payload)
                pending = payload
                val result = request("/guest/join", current, post = true, body = payload)
                vault.clearPending(); pending = null; confirm = null
                notice = if (result.optBoolean("replayed")) "Запрос уже был обработан. Проверьте текущий состав сбора." else "Вы записаны в сбор №${payload.optInt("slot")}."
                refresh()
            } catch (e: ApiError) {
                if (e.status == 409 || e.status == 400) {
                    vault.clearPending(); pending = null; confirm = null
                    refresh()
                    error = e.detail.ifBlank { "Условия записи изменились. Проверьте данные сбора." }
                } else {
                    if (e.status == 401) refresh()
                    error = "Не удалось подтвердить результат. Проверьте соединение и повторите тот же запрос."
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error = "Ответ не получен. Повторите тот же запрос, чтобы исключить двойное списание."
            } finally { busy = false }
        }
        suspend fun submitLaunch(payload: JSONObject) {
            val current = token ?: return
            if (busy || !staffAllowed()) return
            busy=true; notice=""; error=""
            try {
                val result=request("/admin/launch",current,post=true,body=payload)
                notice="Сбор №${result.optInt("slot")}: ${launchLabel(result.optString("status"))}"
                launchSlot=null; refresh()
            } catch(e: ApiError) {
                error=e.detail.ifBlank { "Сервер отклонил запрос (HTTP ${e.status})" }
                if (e.status==401 || e.status==403) { launchSlot=null; refresh() }
            } catch(e: Exception) {
                if(e is kotlinx.coroutines.CancellationException) throw e
                error="Ответ не получен. Повторите с тем же ключом или обновите статус сборов."
            } finally { busy=false }
        }
        suspend fun loadPeople(page: Int = 0) {
            val current=token ?: return
            if (!staffAllowed()) return
            val filter = currentPeopleFilter()
            peopleData=null; peopleResultFilter=null
            busy=true
            try {
                val result=request("/admin/people",current,true,JSONObject().put("section",filter.section).put("page",page).put("query",filter.query))
                if (!staffAllowed() || !peopleView || currentPeopleFilter() != filter || token != current) return
                peopleResultFilter=filter; peopleData=result
                error=""
            } catch(e: ApiError) {
                peopleData=null; error=e.detail.ifBlank { "Не удалось получить список пользователей" }
                if(e.status==401 || e.status==403) refresh()
            } catch(e: Exception) {
                if(e is kotlinx.coroutines.CancellationException) throw e
                peopleData=null; error="Не удалось получить список пользователей"
            } finally { busy=false }
        }
        fun prepareAction(kind:String, snap:JSONObject, name:String) {
            if (!staffAllowed()) return
            actionName=name; actionReason=""
            actionConfirm=JSONObject().put("kind",kind).put("payload",JSONObject(snap.toString()).put("request_id",UUID.randomUUID().toString().replace("-","")))
        }
        suspend fun submitStaffAction(saved:JSONObject) {
            val current=token ?: return
            val actor=dashboard?.optLong("user_id") ?: return
            if(busy || !staffAllowed()) return
            val kind=saved.optString("kind")
            if(kind !in listOf("transfer","block","release","registration","round_close","invite")) return
            if(saved.has("actor_id") && saved.optLong("actor_id") != actor) return
            busy=true; error=""; notice=""
            try {
                val payload=saved.getJSONObject("payload")
                val stored=JSONObject(saved.toString()).put("actor_id",actor)
                vault.saveStaff(stored); staffPending=stored
                val response=request("/admin/action/$kind",current,true,payload)
                vault.clearStaff(); staffPending=null; actionConfirm=null
                notice=when(kind) {
                    "transfer" -> "Участник перенесён в сбор №${3-response.optInt("slot")}. Проверьте статус чека."
                    "block" -> "Аккаунт заблокирован, заявки и Е аннулированы. Очистка кликера синхронизируется."
                    "registration" -> "Регистрация сохранена. Данные синхронизируются с ботом."
                    "invite" -> "Приглашение принято. Участники увидят его в Android; доставка Telegram поставлена в очередь."
                    "round_close" -> if(response.optString("outcome")=="closed") "Сбор отменён. Гостевые Е и пропуска возвращены." else "Сбор завершён. Участие учтено согласно режиму сбора."
                    else -> "Блокировка снята. Синхронизация может занять некоторое время."
                }
                refresh()
                if(peopleView && dashboard?.optString("role") in listOf("admin","superadmin")) loadPeople()
            } catch(e: ApiError) {
                if(e.status==400 || e.status==409) {
                    vault.clearStaff(); staffPending=null; actionConfirm=null
                    refresh(); if(peopleView) loadPeople()
                    error=e.detail.ifBlank { "Данные изменились. Подтвердите операцию заново." }
                } else {
                    if(e.status==401 || e.status==403) refresh()
                    error="Результат не подтверждён. Повторите тот же запрос после восстановления доступа."
                }
            } catch(e: Exception) {
                if(e is kotlinx.coroutines.CancellationException) throw e
                error="Ответ не получен. Повторите тот же запрос."
            } finally { busy=false }
        }
        suspend fun submitRemoval(payload: JSONObject) {
            val current = token ?: return
            if (busy) return
            val actor = dashboard?.optLong("user_id") ?: return
            if (!staffAllowed()) return
            busy = true; notice = ""
            try {
                vault.saveRemoval(JSONObject().put("actor_id",actor).put("payload",payload))
                removalPending = vault.removalPending()
                val result = request("/admin/remove",current,post=true,body=payload)
                vault.clearRemoval(); removalPending = null; removal = null
                notice = "Заявка удалена из сбора №${result.optInt("slot")}. " + when {
                    result.optLong("e") > 0 -> "Возвращено ${result.optLong("e")} Е."
                    result.optBoolean("pass") -> "Пропуск возвращён."
                    else -> "Место освобождено."
                }
                refresh()
            } catch (e: ApiError) {
                if (e.status == 409 || e.status == 400) {
                    vault.clearRemoval(); removalPending=null; removal=null; refresh()
                    error=e.detail.ifBlank { "Заявка изменилась. Обновите список." }
                } else {
                    if (e.status == 401 || e.status == 403) refresh()
                    error="Результат не подтверждён. Повторите тот же запрос после восстановления доступа."
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                error="Ответ не получен. Повторите тот же запрос."
            } finally { busy=false }
        }
        // Do not leave administrative dialogs or downloaded receipts visible
        // once the local gate closes, the role changes, or the page is left.
        LaunchedEffect(page, identity, staffView) {
            if (page != ScmPage.STAFF || identity == null) {
                if (staffAccess.grant != null || staffAccess.pending != null) lockStaff()
            }
            if (!staffView) {
                reviewProof=null; reviewSnapshot=null; peopleData=null; peopleResultFilter=null; peopleView=false; staffMenu=true
                reportPanel=false; releasePanel=false; registrationOpen=false; launchSlot=null
                removal=null; actionConfirm=null; search=""; peopleQuery=""
                actionReason=""; actionName=""; reviewName=""; reviewDetails=""; removalName=""
            }
        }
        SideEffect {
            if (page == ScmPage.STAFF && identity != null)
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
            else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        }
        LaunchedEffect(Unit) {
            // A short local intro plays while the saved session is being checked.
            val start = android.os.SystemClock.elapsedRealtime()
            refresh()
            delay((2200 - (android.os.SystemClock.elapsedRealtime() - start)).coerceAtLeast(0))
            splash = false
        }
        // Refresh only while visible. The manual refresh and mutation-result
        // reconciliation share the same mutex; the polling loop never submits POSTs.
        LaunchedEffect(foreground, splash, token) {
            if (!foreground || splash || token == null) return@LaunchedEffect
            if (connectionState == ConnectionState.ONLINE && android.os.SystemClock.elapsedRealtime() - lastRefreshAt > 3_000 && !busy && !refreshing) refresh()
            while (true) {
                val interval = refreshInterval(connectionState, connectionFailures)
                val elapsed = android.os.SystemClock.elapsedRealtime() - lastRefreshAt
                if (interval != null && elapsed >= interval && !busy && !refreshing) refresh()
                // Re-evaluate after manual refreshes: a 429 or a longer backoff
                // must not inherit an earlier, shorter timer.
                delay(if (interval == null || busy || refreshing) 1_000L else
                    (interval - (android.os.SystemClock.elapsedRealtime() - lastRefreshAt)).coerceIn(1_000L, 5_000L))
            }
        }
        LaunchedEffect(updateOpenSignal) { if(updateOpenSignal>0) updateSettings=true }
        LaunchedEffect(notificationSlot) {
            if(notificationSlot in 1..2) { lockStaff(); page=ScmPage.COLLECTIONS; selectedSlot=notificationSlot; peopleView=false; if(!splash) refresh() }
        }
        BackHandler(enabled = !splash && dashboard != null && page != ScmPage.HOME && !busy) {
            if (staffView && !staffMenu) {
                staffMenu=true; peopleView=false; peopleData=null; peopleResultFilter=null; registrationOpen=false
            } else { lockStaff(); page=ScmPage.HOME }
        }
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            if (splash) {
                ScmStartup(foreground)
            } else ScmShell(page, dashboard?.optString("role"), dashboard != null, busy || refreshing, token != null, connectionState == ConnectionState.ONLINE,
                onPage = { next -> if (!busy) { if (next != ScmPage.STAFF) lockStaff(); page=permittedPage(next,dashboard?.optString("role")); selectedSlot=0 } },
                onRefresh = { scope.launch { if(!busy) { busy=true; try { refresh() } finally { busy=false } } } },
                onNotifications = { if (!busy) { lockStaff(); page=ScmPage.NOTIFICATIONS } }) {
                if (error.isNotEmpty()) ScmBanner(error, failure=true)
                if (notice.isNotEmpty()) ScmBanner(notice)
                if (confirm != null) {
                    val payload = confirm!!
                    ScmDialog(onDismissRequest = { if (!busy) confirm = null }, title = { Text("Подтвердить запись") },
                        text = { Text(scmTr("Сбор №")+"${payload.optInt("slot")} · ${if(payload.optString("method") == "pass") "Использовать один гостевой пропуск" else "Списать ${payload.optInt("cost")} Е"}. Запись действует по общим правилам SCM: один гость за Е или пропуск за 14 суток.") },
                        confirmButton = { ScmButton(enabled = !busy, onClick = { scope.launch { submitJoin(payload) } }) { Text(scmTr("Подтвердить")) } },
                        dismissButton = { TextButton(enabled = !busy, onClick = { confirm = null }) { Text(scmTr("Отмена")) } })
                }
                paidOffer?.let { offer ->
                    PaidDialog(offer,dashboard?.optString("paid_consent").orEmpty(),busy,
                        onDismiss={paidOffer=null},onSubmit={payload -> scope.launch { submitPaid(payload) }})
                }
                if (staffView) launchSlot?.let { slot ->
                    LaunchDialog(slot,busy,onDismiss={launchSlot=null},onSubmit={ payload -> scope.launch { submitLaunch(payload) } })
                }
                if (staffView && removal != null) {
                    val payload = removal!!
                    ScmDialog(onDismissRequest = { if (!busy) removal = null }, title = { Text("Удалить участника?") },
                        text = { Text("$removalName · Сбор №${payload.optInt("slot")}. Место будет освобождено. Если гость оплатил участие Е или пропуском, исходная оплата будет возвращена. Другой сбор не изменится.") },
                        confirmButton = { ScmButton(enabled = !busy, onClick = { scope.launch { submitRemoval(payload) } }) { Text("Удалить и вернуть") } },
                        dismissButton = { TextButton(enabled = !busy, onClick = { removal = null }) { Text(scmTr("Отмена")) } })
                }
                if (staffView) actionConfirm?.let { saved ->
                    val kind=saved.optString("kind")
                    val payload=saved.getJSONObject("payload")
                    ScmDialog(onDismissRequest={if(!busy) actionConfirm=null},
                        title={Text(when(kind){"block"->"Заблокировать аккаунт?";"release"->"Снять блокировку?";"invite"->"Пригласить всех в игру?";"round_close"->if(payload.optString("outcome")=="closed") "Отменить сбор?" else "Завершить сбор?";else->"Перенести участника?"})},
                        text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            Text(actionName)
                            Text(when(kind){"block"->"Оба сбора будут очищены, Е и игровой прогресс аннулируются без возврата. Сеанс APK будет отозван.";"release"->"Доступ будет восстановлен после синхронизации. Аннулированные Е не возвращаются.";"invite"->"Приглашение получат только подтверждённые участники этого сбора. Повторная рассылка для раунда заблокирована. После публикации в Telegram действует обычное автозавершение.";"round_close"->if(payload.optString("outcome")=="closed") "Состав будет сохранён в архиве. Оплаченный гостевой вход возвращается без начисления рейтинга. Денежные переводы автоматически не возвращаются." else "Подтвердите, что игра состоялась. Подтверждённым участникам будет засчитано участие (кроме тестового режима).";else->"Сбор №${payload.optInt("slot")} → №${3-payload.optInt("slot")}. Старый чек архивируется. Для дилера или спонсора потребуется новое подтверждение."})
                            if(kind=="block") OutlinedTextField(value=actionReason,onValueChange={actionReason=it.take(500)},label={Text("Причина блокировки")},modifier=Modifier.fillMaxWidth())
                        }},
                        confirmButton={ScmButton(enabled=!busy && (kind!="block" || actionReason.isNotBlank()),onClick={
                            if(kind in listOf("block","release")) payload.put("reason",if(kind=="block") actionReason.trim() else "")
                            scope.launch{submitStaffAction(saved)}
                        }) { Text(scmTr("Подтвердить")) }},
                        dismissButton={TextButton(enabled=!busy,onClick={actionConfirm=null}){Text(scmTr("Отмена"))}})
                }
                if (staffView) reviewProof?.let { proof ->
                    ReceiptDialog(this@MainActivity, proof, reviewName, reviewDetails, busy,
                        onDismiss={ reviewProof=null; reviewSnapshot=null }, onDecision={ approved -> scope.launch { submitReview(approved) } })
                }
                val data = dashboard
                if(data == null) ScmActionTile("Обновления приложения", "Проверить доступную версию APK", R.drawable.ic_scm_download) { updateSettings=true }
                if(updateSettings) ScmDialog(onDismissRequest={updateSettings=false},title={Text("Обновления GitHub")},text={if(token!=null) GoldUpdatePanel(token!!,dashboard?.optString("role")) else Text("Войдите в аккаунт для проверки обновлений.")},confirmButton={TextButton(onClick={updateSettings=false}){Text("Закрыть")}})
                if (data == null) {
                    Image(painterResource(R.drawable.scm_logo), "SCM Party", Modifier.size(128.dp).align(Alignment.CenterHorizontally))
                    if (token == null) {
                        ScmSection("Вход в SCM", "Ваш существующий аккаунт")
                        Text("Подтвердите вход в личном чате SCM-бота. Повторная регистрация не нужна.")
                        ScmButton(enabled = !busy && !refreshing, onClick = { scope.launch {
                            busy = true
                            try {
                                val p = request("/pair", post = true)
                                token = p.getString("token"); pair = p; error = ""
                                connectionState = ConnectionState.PAIRING; connectionFailures=0
                                openTelegram(p)
                            } catch (e: Exception) {
                                if(e is kotlinx.coroutines.CancellationException) throw e
                                error = if (pair != null) "Откройте SCM-бота кнопкой ниже" else "Не удалось начать вход"
                            } finally { busy = false }
                        } }) { Text(scmTr("Войти через Telegram")) }
                    } else {
                        ScmSection(connectionMessage(connectionState), if (connectionState == ConnectionState.PAIRING) "Подтверждение входа" else "Сеанс сохранён")
                        if (connectionState != ConnectionState.PAIRING) {
                            Text("До проверки связи данные сборов и действия недоступны. Повторная регистрация не требуется.")
                            if (pending != null || paidPending != null || removalPending != null || staffPending != null)
                                Text("Есть операция с неподтверждённым результатом. После подключения проверьте её прежним запросом.", color=gold)
                        }
                        pair?.let { p ->
                            Text("Код подтверждения: ${p.optString("confirmation_code")}", color = gold)
                            ScmOutline(onClick = { openTelegram(p) }) { Text("Открыть SCM-бота") }
                        }
                        ScmButton(enabled=!busy && !refreshing,onClick = { scope.launch { refresh() } }) { Text(scmTr("Проверить подключение")) }
                        if (refreshInterval(connectionState, connectionFailures) != null)
                            Text("Повторная проверка выполняется автоматически, пока приложение открыто.", style=MaterialTheme.typography.bodySmall)
                    }
                } else {
                    if(page == ScmPage.CHAT && token!=null) key(token) { ScmChat(token!!,foreground) }
                    if(page == ScmPage.NOTIFICATIONS || page == ScmPage.SETTINGS) NotificationSettingsScreen(this@MainActivity)
                    if(page == ScmPage.PROFILE) {
                        ScmSection("Профиль", "Учётная запись и настройки приложения")
                        ScmProfile(data, token)
                        token?.let { current -> key(current) { AvatarSettings(current, data.avatarRef()) { refresh() } } }
                        ScmBalance(data)
                        ScmPersonalVideoSettings()
                        ScmActionTile("Видеоиконка SCM Party", "Заменить ярлык на анимированный виджет", R.drawable.ic_scm_settings) { iconConfirm=true }
                        ScmSettingSwitch("Светлая тема", "Чёрно-изумрудный стиль используется по умолчанию", light, onTheme)
                        ScmActionTile("Уведомления и разрешения", "Звук, напоминания и фон", R.drawable.ic_scm_notification) { lockStaff(); page=ScmPage.NOTIFICATIONS }
                        ScmActionTile("Обновления приложения", "Проверить доступную версию APK", R.drawable.ic_scm_download) { updateSettings=true }
                    }
                    if(data.optString("role")=="superadmin") {
                        val reportPermissions = data.optJSONObject("report_permissions")
                        if(reportPermissions?.optBoolean("party")==true) {
                            val bankAllowed = reportPermissions.optBoolean("bank")
                            if(staffView && reportPanel && token!=null) key(token,bankAllowed) {
                                ReportDialog(this@MainActivity,token!!,bankAllowed) { reportPanel=false }
                            }
                        }
                        if(staffView && releasePanel && token!=null) ScmDialog(onDismissRequest={releasePanel=false},title={Text("Выпуски GitHub")},text={GoldUpdatePanel(token!!,dashboard?.optString("role"))},confirmButton={TextButton(onClick={releasePanel=false}){Text("Закрыть")}})
                    }
                    if(page == ScmPage.HOME) {
                        ScmSection("Привет, ${data.optString("nickname").ifBlank { "игрок" }}!", "Sunday City Mafia · личный кабинет")
                        ScmBalance(data)
                        data.optString("guest_wait").takeIf { it.isNotBlank() }?.let { ScmBanner(it) }
                        ScmSection("Текущие сборы")
                        ScmHomeRounds(data) { slot -> selectedSlot=validCollectionSlot(slot);page=ScmPage.COLLECTIONS }
                    }
                    if (page == ScmPage.STAFF && identity != null && !staffView) {
                        ScmSection("Защищённый раздел", "Доступ к управлению подтверждается на устройстве")
                        ScmCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(20.dp), verticalArrangement=Arrangement.spacedBy(12.dp)) {
                            Text("Подтвердите личность с помощью биометрии или PIN телефона.")
                            if (staffAuthMessage.isNotBlank()) ScmBanner(staffAuthMessage, failure=true)
                            ScmButton(enabled=!busy && staffAccess.pending==null,onClick={authenticateStaff(identity)},modifier=Modifier.fillMaxWidth()) { Text("Разблокировать управление") }
                            if (staffAccess.pending!=null) ScmOutline(onClick={lockStaff()}) { Text("Отменить проверку") }
                        } }
                    }
                    if (isStaffRole(data.optString("role"))) {
                        if(staffView) {
                            ScmSection(staffRoleLabel(data.optString("role")), "Управление SCM")
                            ScmName(data.optString("nickname"), data.optString("role"))
                            if(staffMenu) {
                                val sections = staffSections(data.optString("role"), data.optJSONObject("report_permissions")?.optBoolean("party") == true)
                                val rounds = data.optJSONArray("collections").objects()
                                val checks = rounds.sumOf { round -> round.optJSONArray("roster").objects().count { it.optJSONObject("review") != null } + round.optJSONArray("topup_reviews").objects().size }
                                for(section in sections) when(section) {
                                    StaffSection.COLLECTIONS -> ScmActionTile("Сборы и приём участников", "Оба сбора · чеков на проверке: $checks", R.drawable.ic_scm_calendar, enabled=!busy) { staffMenu=false; peopleView=false; selectedSlot=0 }
                                    StaffSection.PEOPLE -> ScmActionTile("Пользователи и журнал", "Регистрация, блокировки, операции APK", R.drawable.ic_scm_profile, enabled=!busy) { staffMenu=false; peopleView=true; scope.launch { loadPeople() } }
                                    StaffSection.REPORTS -> ScmActionTile("Чеки и отчётность", "Оригиналы, архивы и отчёты", R.drawable.ic_scm_receipt, enabled=!busy) { reportPanel=true }
                                    StaffSection.RELEASES -> ScmActionTile("Управление выпусками APK", "Тестирование и публикация", R.drawable.ic_scm_download, enabled=!busy) { releasePanel=true }
                                }
                            } else ScmOutline(enabled=!busy,onClick={staffMenu=true;peopleView=false;peopleData=null;peopleResultFilter=null;registrationOpen=false}) { Text("← Меню управления") }
                            ScmActionTile("Заблокировать управление", "Закрыть защищённый раздел", R.drawable.ic_scm_lock) { lockStaff() }
                            if(!staffMenu) FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected=!peopleView,enabled=!busy,onClick={peopleView=false; peopleData=null; peopleResultFilter=null},label={Text(scmTr("Сборы"))})
                                FilterChip(selected=peopleView,enabled=!busy,onClick={peopleView=true; scope.launch{loadPeople()}},label={Text(scmTr("Пользователи"))})
                            }
                            staffPending?.let { saved ->
                                ScmCard(Modifier.fillMaxWidth()){ Column(Modifier.padding(16.dp)){
                                    Text("Результат операции не подтверждён")
                                    ScmButton(enabled=!busy,onClick={scope.launch{submitStaffAction(saved)}}){Text("Проверить / повторить")}
                                }}
                            }
                            if(!staffMenu && peopleView) {
                                ScmOutline(enabled=!busy && staffPending==null,onClick={registrationId=null;registrationOpen=true}) { Text("Создать / изменить регистрацию") }
                                if(registrationOpen && token!=null) RegistrationDialog(token!!,registrationId,onDismiss={registrationOpen=false},onSubmit={payload ->
                                    registrationOpen=false
                                    scope.launch { submitStaffAction(JSONObject().put("kind","registration").put("payload",payload)) }
                                })
                                FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                    FilterChip(selected=peopleSection=="telegram",enabled=!busy,onClick={peopleSection="telegram"; scope.launch{loadPeople()}},label={Text(scmTr("В боте"))})
                                    FilterChip(selected=peopleSection=="no_registration",enabled=!busy,onClick={peopleSection="no_registration";scope.launch{loadPeople()}},label={Text(scmTr("Без регистрации"))})
                                }
                                OutlinedTextField(value=peopleQuery,enabled=!busy,onValueChange={peopleQuery=it.take(80); peopleData=null; peopleResultFilter=null},label={Text("Ник, тег или ID")},singleLine=true,modifier=Modifier.fillMaxWidth())
                                ScmButton(enabled=!busy,onClick={scope.launch{loadPeople()}}){Text(scmTr("Найти"))}
                                peopleData?.takeIf { peopleResultFilter == currentPeopleFilter() }?.let { list ->
                                    Text(scmTr("Пользователей: ")+"${list.optInt("total")}")
                                    val rows=list.optJSONArray("people")
                                    if ((rows?.length() ?: 0) == 0) Text("Пользователи не найдены", style=MaterialTheme.typography.bodySmall)
                                    for(i in 0 until (rows?.length() ?: 0)) {
                                        val person=rows!!.getJSONObject(i)
                                        ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) { ScmAvatar(token,person.avatarRef()); ScmName(person.optString("nickname"),person.optString("staff_role")) }
                                            Text(person.optString("tag"),style=MaterialTheme.typography.bodySmall)
                                            Text("ID ${person.optLong("profile_id")} · ${if(person.optBoolean("blocked")) "Заблокирован" else "Не заблокирован"}")
                                            if(person.optLong("profile_id")>0 && !person.optBoolean("blocked")) ScmOutline(enabled=!busy && staffPending==null,onClick={registrationId=person.optLong("profile_id");registrationOpen=true}){Text("Изменить регистрацию")}
                                            person.optJSONObject("action")?.let { snap ->
                                                val blocked=snap.optBoolean("blocked")
                                                ScmOutline(enabled=!busy && staffPending==null,onClick={prepareAction(if(blocked) "release" else "block",snap,person.optString("nickname"))}) {Text(if(blocked) scmTr("Разблокировать") else scmTr("Заблокировать"))}
                                            }
                                        }}
                                    }
                                    val page=list.optInt("page"); val pages=list.optInt("pages",1)
                                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically){
                                        TextButton(enabled=!busy && page>0,onClick={scope.launch{loadPeople(page-1)}}){Text(scmTr("Назад"))}
                                        Text("${page+1}/$pages")
                                        TextButton(enabled=!busy && page+1<pages,onClick={scope.launch{loadPeople(page+1)}}){Text(scmTr("Далее"))}
                                    }
                                    Text("Последние операции APK",style=MaterialTheme.typography.titleMedium)
                                    val history=remember(list) { list.optJSONArray("history").objects() }
                                    ScmPagedRows(history,"history:$peopleSection:${peopleQuery.trim()}:$page",busy,"Нет операций") { item ->
                                        Text("${staffActionLabel(item.optString("kind"))} · ID ${item.optLong("profile_id")} · ${item.optString("at")}")
                                        item.optString("reason").takeIf{it.isNotBlank()}?.let { Text(it,style=MaterialTheme.typography.bodySmall) }
                                    }
                                }
                            }
                        }
                        if (staffView && !staffMenu && !peopleView) OutlinedTextField(value=search,onValueChange={search=it.take(80)},label={Text("Поиск по нику или тегу")},singleLine=true,modifier=Modifier.fillMaxWidth())
                        if(staffView) removalPending?.let { saved ->
                            ScmCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) {
                                Text("Не подтверждён результат удаления")
                                ScmButton(enabled = !busy, onClick = { scope.launch { submitRemoval(saved.getJSONObject("payload")) } }) { Text("Проверить результат / повторить") }
                            } }
                        }
                    }
                    if(page == ScmPage.COLLECTIONS) {
                        ScmSection("Сборы", "Единые заявки Android и Telegram")
                        Text(scmTr("Игровой профиль: ")+"${data.optString("active_nickname")} · ${data.optString("active_tag")}")
                        data.optString("guest_wait").takeIf { it.isNotBlank() }?.let { Text(it, color = gold) }
                    }
                    if(page == ScmPage.COLLECTIONS || (staffView && !staffMenu && !peopleView)) {
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            for(slot in 0..2) FilterChip(selected=selectedSlot==slot,onClick={selectedSlot=slot},label={Text(if(slot==0) "Оба сбора" else "Сбор №$slot")})
                        }
                    }
                    pending?.let { payload ->
                        ScmCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) {
                            Text("Ожидается результат записи в сбор №${payload.optInt("slot")}")
                            ScmButton(enabled = !busy, onClick = { scope.launch { submitJoin(payload) } }) { Text("Проверить результат / повторить") }
                        } }
                    }
                    paidPending?.let { payload ->
                        ScmCard(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp)) {
                            Text("Не подтверждён результат заявки в сбор №${payload.optInt("slot")}")
                            ScmButton(enabled=!busy,onClick={scope.launch{submitPaid(payload)}}) { Text("Проверить результат") }
                        } }
                    }
                    val collections = data.optJSONArray("collections")
                    if (collections != null && (page==ScmPage.COLLECTIONS || (staffView && !staffMenu && !peopleView))) for (i in 0 until collections.length()) {
                        val row = collections.getJSONObject(i)
                        if(selectedSlot!=0 && selectedSlot!=row.optInt("slot")) continue
                        key(row.optInt("slot")) {
                        val bring=remember { BringIntoViewRequester() }
                        LaunchedEffect(notificationSlot) {
                            if(notificationSlot==row.optInt("slot")) { delay(200);bring.bringIntoView();notificationSlot=0 }
                        }
                        ScmCard(Modifier.fillMaxWidth().bringIntoViewRequester(bring)) { Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ScmRoundHeader(row)
                            ScmFreePlaces(row)
                            if (staffView) {
                                val rosterCount=row.optJSONArray("roster")?.length() ?: 0
                                Text(scmTr("Участников в списке: ")+"$rosterCount", style=MaterialTheme.typography.labelLarge)
                                val jobs=data.optJSONArray("launches")
                                val last=(0 until (jobs?.length() ?: 0)).mapNotNull { jobs?.optJSONObject(it) }.firstOrNull { it.optInt("slot")==row.optInt("slot") }
                                val status=last?.optString("status") ?: ""
                                if(last!=null) {
                                    Text("Публикация: ${launchLabel(status)}",color=gold)
                                    last.optString("error").takeIf { it.isNotBlank() }?.let { Text(it,color=gold) }
                                }
                                if(!row.optBoolean("open") && status !in listOf("queued","sending","uncertain")) {
                                    ScmButton(enabled=!busy && pending==null && removalPending==null,onClick={launchSlot=row.optInt("slot")}) { Text("Создать сбор №${row.optInt("slot")}") }
                                }
                                row.optJSONObject("invite_snapshot")?.let { invite ->
                                    Text("Собиратель: ${invite.optString("collector_nick")} · ${invite.optString("collector_tag")}")
                                    ScmButton(enabled=!busy && staffPending==null,onClick={
                                        val payload=JSONObject().put("slot",invite.getInt("slot")).put("round",invite.getString("round")).put("snapshot",invite.getString("snapshot"))
                                        prepareAction("invite",payload,"Сбор №${row.optInt("slot")} · ${invite.optInt("count")} подтверждённых участников")
                                    }) { Text("Пригласить всех в игру") }
                                }
                                row.optJSONObject("invite_status")?.let { st ->
                                    Text("Приглашения: ${st.optInt("sent")}/${st.optInt("total")} доставлено в Telegram",color=emerald)
                                    Text("Очередь: ${st.optInt("queued")} · Не доставлено: ${st.optInt("failed")} · Пропущено: ${st.optInt("skipped")} · Неясно: ${st.optInt("uncertain")}")
                                    Text("Публикация: ${when(st.optString("group")){"sent"->"Отправлена";"failed"->"Не подтверждена";"skipped"->"Отменена";"sending"->"Попытка начата";else->"В очереди"}}")
                                }
                                row.optJSONObject("close_snapshot")?.let { close ->
                                    val pendingChecks=close.optInt("pending")
                                    Text("Заявок: ${close.optInt("count")} · Чеков на проверке: $pendingChecks")
                                    if(pendingChecks>0) Text("Сначала проверьте ожидающие чеки и докупки",color=gold)
                                    for(outcome in listOf("finished","closed")) {
                                        ScmOutline(enabled=!busy && staffPending==null && pendingChecks==0,onClick={
                                            val payload=JSONObject().put("slot",close.getInt("slot")).put("round",close.getString("round")).put("snapshot",close.getString("snapshot")).put("outcome",outcome)
                                            prepareAction("round_close",payload,"Сбор №${row.optInt("slot")} · ${close.optInt("count")} заявок")
                                        }) { Text(if(outcome=="finished") "Завершить сбор" else "Отменить сбор с возвратом") }
                                    }
                                }
                                if(status in listOf("queued","sending","uncertain")) {
                                    ScmOutline(enabled=!busy && !refreshing,onClick={scope.launch{refresh()}}) { Text("Проверить публикацию") }
                                }
                            }
                            val own = row.optJSONArray("own_entries")
                            Text(if (own != null && own.length() > 0) "Ваша заявка зарегистрирована" else "Нет вашей заявки")
                            if(!staffView) {
                                row.optJSONObject("invitation")?.let { invite ->
                                    Text("🎮 Приглашение в игру",color=emerald,style=MaterialTheme.typography.titleMedium)
                                    Text("Собиратель: ${invite.optString("nick")}")
                                    Text("Тег: ${invite.optString("tag")}")
                                    ScmOutline(onClick={
                                        val clipboard=getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("SCM",invite.optString("tag")))
                                    }) { Text("Скопировать тег") }
                                    val link=invite.optString("game_url")
                                    if(link.startsWith("https://")) ScmButton(onClick={
                                        try { startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(link))) } catch(_:Exception) { error="Не удалось открыть игру" }
                                    }) { Text("Войти в игру") }
                                }
                                if(own!=null) for(j in 0 until own.length()) {
                                    val entry=own.optJSONObject(j) ?: continue
                                    ScmParticipant(entry.optString("nickname"), entry.optString("tag"), entry.optString("role"), entry.optString("source"), entry.optString("staff_role"), entry.avatarRef(), token)
                                    if(row.optInt("slot")==1) {
                                        if(entry.optInt("tickets")>0) Text("Зачислено: ${entry.optInt("tickets")} билетов · ${entry.optLong("total_price")} ₽",color=gold)
                                        if(entry.optInt("ruby_amount")>0) Text("Зачислено: ${entry.optInt("ruby_amount")} алмазов",color=gold)
                                    }
                                    ScmReceiptStatus(entry.optString("receipt_status"))
                                }
                                val topups=remember(row) { row.optJSONArray("own_topups").objects() }
                                if(topups.isNotEmpty()) {
                                    Text("Докупки",style=MaterialTheme.typography.titleMedium)
                                    ScmPagedRows(topups,"own:${row.optInt("slot")}:${data.optLong("active_profile_id")}",busy,"Нет докупок") { t ->
                                        val status=when(t.optString("status")){"awaiting_receipt"->"Ожидает чека";"pending_review"->"На проверке";"approved"->"Зачислено";"rejected"->"Отклонено";"cancelled"->"Отменено";"expired"->"Срок истёк";else->"Не активно"}
                                        Text("№${t.optInt("id")} · +${t.optInt("amount")} ${if(t.optString("role")=="donat") "билетов · ${t.optLong("total")} ₽" else "алмазов"} · $status")
                                    }
                                }
                                val draft=row.optJSONObject("paid_draft")
                                if(draft!=null) {
                                    Text("${if(draft.optString("role")=="donat") "Дилер · ${draft.optInt("amount")} билетов · ${draft.optLong("total")} ₽" else "Спонсор · ${draft.optInt("amount")} алмазов"}",color=gold)
                                    if(draft.optBoolean("topup")) Text("Докупка: количество зачислится только после проверки",color=gold)
                                    Text(draft.optString("instructions"))
                                    draft.optString("details").takeIf{it.isNotBlank()}?.let{Text(it)}
                                    var remaining by remember(draft) { mutableStateOf(draft.optInt("seconds_left").coerceAtLeast(0)) }
                                    LaunchedEffect(draft) {
                                        val until=android.os.SystemClock.elapsedRealtime()+remaining*1000L
                                        while(remaining>0) {
                                            delay(1000)
                                            remaining=((until-android.os.SystemClock.elapsedRealtime()+999)/1000).toInt().coerceAtLeast(0)
                                        }
                                    }
                                    Text(if(remaining>0) "Срок отправки: ${remaining/60}:${(remaining%60).toString().padStart(2,'0')}" else "Срок истёк. Обновите данные или обратитесь к администратору.",color=gold)
                                    ScmButton(modifier=Modifier.fillMaxWidth(),enabled=!busy && remaining>0,onClick={proofKey=draft.getString("request_id");proofPicker.launch(arrayOf("image/jpeg","image/png","image/webp","application/pdf"))}) { Text("Выбрать фото или PDF") }
                                    ScmOutline(modifier=Modifier.fillMaxWidth(),enabled=!busy && remaining>0,onClick={
                                        try {
                                            val dir=File(cacheDir,"captures").apply { mkdirs() }
                                            val file=File.createTempFile("proof_",".jpg",dir)
                                            cameraPath=file.absolutePath; proofKey=draft.getString("request_id")
                                            cameraLauncher.launch(FileProvider.getUriForFile(this@MainActivity,packageName+".files",file))
                                        } catch(e:Exception) {
                                            cameraPath?.let{File(it).delete()}; cameraPath=null; proofKey=null
                                            error="Камера недоступна. Выберите фото или PDF."
                                        }
                                    }) { Text("Сфотографировать чек") }
                                    Text("До 10 МБ. Если уже оплатили, не переводите повторно.",style=MaterialTheme.typography.bodySmall)
                                } else {
                                    row.optJSONObject("rejected_offer")?.let { rejected ->
                                        Text("Чек отклонён. Можно отправить исправленный файл по прежней заявке. Повторная оплата не требуется.",color=gold)
                                        ScmOutline(enabled=!busy && paidPending==null && pending==null,onClick={
                                            val payload=JSONObject().put("slot",rejected.getInt("slot")).put("profile_id",rejected.getLong("profile_id"))
                                                .put("snapshot",rejected.getString("snapshot")).put("request_id",UUID.randomUUID().toString().replace("-",""))
                                            scope.launch{submitPaid(payload)}
                                        }){Text("Повторно отправить чек")}
                                    }
                                    row.optJSONObject("topup_offer")?.let { topup ->
                                        val proposal=JSONObject(topup.toString()).apply {
                                            put("slot",row.optInt("slot"));put("profile_id",data.getLong("active_profile_id"));put("consent_version",data.getString("paid_consent_version"));put("request_id",UUID.randomUUID().toString().replace("-",""))
                                        }
                                        ScmOutline(enabled=!busy && paidPending==null && pending==null,onClick={paidOffer=proposal}) { Text(if(proposal.optString("role")=="donat") "Докупить билеты" else "Добавить алмазы") }
                                    }
                                }
                                if(row.optBoolean("open")) {
                                    val places=row.optJSONObject("places")
                                    val paid=row.optJSONArray("paid_offers").objects()
                                    val operationBlocked=busy || paidPending!=null || pending!=null || draft!=null
                                    ScmSection("Выбор участия", "Выберите подходящую роль для этого сбора")
                                    for(role in listOf("donat", "ruby")) {
                                        val dealer=role=="donat"
                                        val raw=paid.firstOrNull { it.optString("role")==role }
                                        val placeKey=if(dealer) "dealer" else "ruby"
                                        val free=places?.takeIf { it.has(placeKey) }?.optInt(placeKey,-1)
                                        val enabled=paidRoleEnabled(true,raw!=null,free,operationBlocked)
                                        ScmRoleCard(if(dealer) "Дилер" else "За алмазы",
                                            if(dealer) "Участие с покупкой билетов" else "Спонсорское участие без денежного перевода",
                                            roleAvailability(true,free,raw!=null,operationBlocked),
                                            if(dealer) R.drawable.ic_scm_crown else R.drawable.ic_scm_diamond, enabled) {
                                            if(raw!=null) Text(if(dealer) "От ${raw.optInt("minimum")} бил. · ${raw.optLong("unit_price")} ₽ за билет" else "От ${raw.optInt("minimum")} алмазов", style=MaterialTheme.typography.bodySmall)
                                            ScmButton(enabled=enabled,modifier=Modifier.fillMaxWidth(),onClick={
                                                raw?.let { proposal -> paidOffer=JSONObject(proposal.toString()).apply {
                                                    put("slot",row.optInt("slot"));put("profile_id",data.getLong("active_profile_id"));put("consent_version",data.getString("paid_consent_version"));put("request_id",UUID.randomUUID().toString().replace("-",""))
                                                } }
                                            }) { Text(if(dealer) "Записаться дилером" else "Участвовать за алмазы") }
                                        }
                                    }
                                    val offer=row.optJSONObject("guest_offer")
                                    val guestFree=places?.takeIf { it.has("guest") }?.optInt("guest",-1)
                                    val available=offer?.optInt("available") ?: 0
                                    val guestMode=places?.optString("guest_mode").orEmpty()
                                    val passes=offer?.optJSONArray("passes")
                                    val cost=offer?.optInt("cost") ?: 0
                                    val guestEnabled=guestRoleEnabled(true,offer!=null,guestMode,guestFree,available,operationBlocked)
                                    val enough=data.optLong("balance",-1)>=cost
                                    val guestPayable=guestEnabled && (enough || (passes?.length() ?: 0)>0)
                                    ScmRoleCard("Гость", "Участие за Е или гостевой пропуск", guestAvailability(guestMode,guestFree,available,operationBlocked),R.drawable.ic_scm_guests,guestPayable) {
                                        if(offer!=null && available>0) {
                                            fun payload(method: String, passId: Long) = JSONObject().apply {
                                                put("slot",row.optInt("slot")); put("profile_id", data.getLong("active_profile_id"))
                                                put("round",offer.getString("round")); put("method",method); put("cost",cost)
                                                put("pass_id",passId); put("request_id",UUID.randomUUID().toString().replace("-", ""))
                                            }
                                            if(!enough) Text("Недостаточно Е для оплаты", style=MaterialTheme.typography.bodySmall)
                                            ScmButton(enabled=guestEnabled && enough,modifier=Modifier.fillMaxWidth(),onClick={confirm=payload("e",0L)}) { Text("Стать гостем за $cost Е") }
                                            if(passes!=null && passes.length()>0) ScmOutline(enabled=guestEnabled,modifier=Modifier.fillMaxWidth(),onClick={confirm=payload("pass",passes.getJSONObject(0).getLong("id"))}) { Text("Использовать пропуск (${passes.length()})") }
                                        }
                                    }
                                }
                            }
                            if(staffView) {
                                val allRoster=remember(row) { row.optJSONArray("roster").objects() }
                                val allTopups=remember(row) { row.optJSONArray("topup_reviews").objects() }
                                val allReviews=remember(allRoster) { allRoster.filter { it.optJSONObject("review")!=null } }
                                val rosterReset="${row.optInt("slot")}:${row.optBoolean("open")}:${row.optJSONObject("close_snapshot")?.optString("round")}:${search.trim()}"
                                var showReceipts by remember(row.optInt("slot"),row.optJSONObject("close_snapshot")?.optString("round")) { mutableStateOf(false) }
                                ScmStaffTabs(showReceipts,allRoster.size,allReviews.size+allTopups.size,busy) { showReceipts=it }
                                if(showReceipts) {
                                    val reviews=remember(allReviews,search) { allReviews.filter { matchesParticipant(it.optString("nickname"),it.optString("tag"),search) } }
                                    val topups=remember(allTopups,search) { allTopups.filter { matchesParticipant(it.optString("nickname"),it.optString("tag"),search) } }
                                    ScmPagedRows(reviews,"reviews:$rosterReset",busy,"Нет чеков заявок на проверке") { p ->
                                        val nickname=p.optString("nickname"); val tag=p.optString("tag")
                                        HorizontalDivider()
                                        ScmParticipant(nickname,tag,p.optString("role"),p.optString("source"),p.optString("staff_role"),p.avatarRef(),token)
                                        ScmReceiptStatus("pending")
                                        p.optJSONObject("review")?.let { snap -> ScmButton(enabled=!busy,modifier=Modifier.fillMaxWidth(),onClick={scope.launch{openReview(snap,"$nickname · $tag")}}) { Text(scmTr("Открыть чек")) } }
                                    }
                                    Text("Чеки докупок",style=MaterialTheme.typography.titleMedium)
                                    ScmPagedRows(topups,"topups:$rosterReset",busy,"Нет чеков докупок на проверке") { snap ->
                                        val name="${snap.optString("nickname")} · ${snap.optString("tag")}"
                                        ScmName(name,snap.optString("staff_role"))
                                        Text("+${snap.optInt("amount")} · ${snap.optLong("total")} ₽")
                                        ScmOutline(enabled=!busy,modifier=Modifier.fillMaxWidth(),onClick={scope.launch{openReview(snap,name)}}){Text("Проверить докупку №${snap.optInt("topup_id")}")}
                                    }
                                } else {
                                    val roster=remember(allRoster,search) { allRoster.filter { matchesParticipant(it.optString("nickname"),it.optString("tag"),search) } }
                                    ScmPagedRows(roster,"roster:$rosterReset",busy,"Нет подходящих участников") { p ->
                                        val nickname=p.optString("nickname"); val tag=p.optString("tag")
                                        HorizontalDivider()
                                        ScmParticipant(nickname,tag,p.optString("role"),p.optString("source"),p.optString("staff_role"),p.avatarRef(),token)
                                        ScmReceiptStatus(p.optString("receipt_status"))
                                        ScmParticipantActions(p, busy) {
                                            p.optJSONObject("review")?.let { snap -> ScmButton(enabled=!busy,modifier=Modifier.fillMaxWidth(),onClick={scope.launch{openReview(snap,"$nickname · $tag")}}) { Text("Посмотреть и проверить чек") } }
                                            p.optJSONObject("transfer")?.let { snap -> ScmOutline(enabled=!busy && staffPending==null,modifier=Modifier.fillMaxWidth(),onClick={prepareAction("transfer",snap,"$nickname · $tag")}){Text("Перенести в сбор №${3-row.optInt("slot")}")} }
                                            p.optJSONObject("removal")?.let { snap -> ScmOutline(enabled=!busy && pending==null && removalPending==null,modifier=Modifier.fillMaxWidth(),onClick={
                                                removalName="$nickname · $tag"
                                                removal=JSONObject(snap.toString()).put("request_id",UUID.randomUUID().toString().replace("-",""))
                                            }) { Text("Удалить из сбора") } }
                                        }
                                    }
                                }
                            }
                        } }
                        }
                    }
                    if(page == ScmPage.PROFILE) TextButton(enabled = !busy && pending == null && paidPending == null && removalPending == null && staffPending == null, onClick = { scope.launch {
                        if (busy) return@launch
                        busy=true
                        try { lockStaff(); request("/logout", token, true); vault.clear(); ScmNotifications.clear(this@MainActivity); token = null; dashboard = null; pair = null; notificationSession=null; connectionState=ConnectionState.SIGNED_OUT; connectionFailures=0; page=ScmPage.HOME; error = "" }
                        catch (e: Exception) { if(e is kotlinx.coroutines.CancellationException) throw e; error = "Не удалось завершить сеанс на сервере. Повторите подключение." } finally { busy=false }
                    } }) { Text("Выйти") }
                }
                if(data == null || page == ScmPage.PROFILE) Text("SCM Party · ${packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()}", style = MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    private fun openTelegram(pair: JSONObject) {
        val uri = Uri.parse("https://t.me/SCM_Party_bot?start=android_${pair.getString("challenge")}")
        startActivity(Intent(Intent.ACTION_VIEW, uri))
    }
}


private fun launchLabel(status: String): String = when(status) {
    "queued" -> "Ожидает отправки"
    "sending" -> "Публикуется — проверьте результат"
    "published" -> "Анонс опубликован, сбор открыт"
    "failed" -> "Не открыт"
    "uncertain" -> "Требуется ручная проверка топика"
    else -> "Не определено"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LaunchDialog(slot: Int, busy: Boolean, onDismiss: () -> Unit, onSubmit: (JSONObject) -> Unit) {
    var mode by remember(slot) { mutableStateOf("manual") }
    var guest by remember(slot) { mutableStateOf("none") }
    var time by remember(slot) { mutableStateOf("") }
    var announce by remember(slot) { mutableStateOf("") }
    var nick by remember(slot) { mutableStateOf("") }
    var tag by remember(slot) { mutableStateOf("") }
    var warning by remember(slot) { mutableStateOf("") }
    var confirmed by remember(slot) { mutableStateOf(false) }
    val key=remember(slot) { UUID.randomUUID().toString().replace("-", "") }
    val fields=remember(slot) { mutableStateMapOf("max_donat" to "0","max_ruby" to "0","max_guest" to "0","max_tickets" to "0","min_tickets" to "0","min_ruby" to "0","ticket_price" to "0","party_count" to "0","guest_cost" to "0") }
    @Composable fun number(name: String,label: String) {
        OutlinedTextField(value=fields[name] ?: "",onValueChange={fields[name]=it.filter(Char::isDigit).take(10);confirmed=false},enabled=!busy,label={Text(label)},singleLine=true,modifier=Modifier.fillMaxWidth())
    }
    ScmDialog(wide=true,onDismissRequest={if(!busy)onDismiss()},title={Text("Создание сбора №$slot")},text={
        Column(Modifier.heightIn(max=460.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("Сбор откроется после подтверждения публикации сервером. Используются действующие реквизиты этого сбора.")
            FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                for((value,label) in listOf("manual" to "Ручной","auto" to "Авто","test" to "Тест")) FilterChip(selected=mode==value,onClick={mode=value;if(mode=="test"&&guest=="e")guest="none";confirmed=false},enabled=!busy,label={Text(label)})
            }
            OutlinedTextField(time,{time=it;confirmed=false},label={Text("Время (ЧЧ:ММ)")},enabled=!busy,singleLine=true)
            OutlinedTextField(announce,{announce=it;confirmed=false},label={Text("Текст анонса")},enabled=!busy,modifier=Modifier.fillMaxWidth())
            OutlinedTextField(nick,{nick=it;confirmed=false},label={Text("Ник собирателя")},enabled=!busy,singleLine=true)
            OutlinedTextField(tag,{tag=it;confirmed=false},label={Text("Тег собирателя")},enabled=!busy,singleLine=true)
            ScmSection("Дилеры", "Лимит мест и стоимость билетов")
            number("max_donat","Места дилеров")
            if((fields["max_donat"]?.toIntOrNull() ?: 0)>0) {
                number("max_tickets","Всего билетов");number("min_tickets","Минимум билетов");number("ticket_price","Цена билета, ₽");number("party_count","Номер вечеринки")
            }
            ScmSection("За алмазы", "Лимит мест и минимальное количество")
            number("max_ruby","Места спонсоров")
            if((fields["max_ruby"]?.toIntOrNull() ?: 0)>0) number("min_ruby","Минимум алмазов")
            ScmSection("Гости", "Режим допуска и стоимость")
            for((value,label) in listOf("none" to "Без гостей","e" to "За Е / пропуск","random" to "Рандомайзер")) FilterChip(selected=guest==value,onClick={guest=value;confirmed=false},enabled=!busy && (value!="e"||mode!="test"),label={Text(label)})
            if(guest!="none")number("max_guest","Места гостей")
            if(guest=="e")number("guest_cost","Цена места, Е")
            Row(verticalAlignment=Alignment.CenterVertically) { Checkbox(checked=confirmed,onCheckedChange={confirmed=it},enabled=!busy);Text("Подтверждаю параметры и публикацию") }
            if(warning.isNotBlank())Text(warning,color=gold)
        }
    },confirmButton={ScmButton(enabled=!busy&&confirmed,onClick={
        val p=JSONObject().put("slot",slot).put("request_id",key).put("mode",mode).put("time",time.trim()).put("announcement",announce).put("collector_nick",nick).put("collector_tag",tag).put("guest_mode",guest)
        if(!Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]").matches(time.trim())||announce.isBlank()||nick.isBlank()||tag.isBlank()||fields.values.any{it.toIntOrNull()==null}) warning="Заполните все поля, время и числовые параметры"
        else { fields.forEach { (k,v)->p.put(k,v.toInt()) };onSubmit(p) }
    }){Text("Опубликовать")}},dismissButton={TextButton(enabled=!busy,onClick=onDismiss){Text(scmTr("Отмена"))}})
}


@Composable
private fun PaidDialog(offer:JSONObject, consent:String, busy:Boolean, onDismiss:()->Unit, onSubmit:(JSONObject)->Unit) {
    val minimum=offer.optInt("minimum",1)
    var amount by remember(offer) { mutableStateOf(minimum.toString()) }
    var accepted by remember(offer) { mutableStateOf(false) }
    val count=amount.toIntOrNull() ?: 0
    val maximum=offer.optInt("maximum",1000)
    val valid=count in minimum..maximum
    val dealer=offer.optString("role")=="donat"
    val total=count.toLong()*offer.optLong("unit_price")
    ScmDialog(onDismissRequest={if(!busy)onDismiss()},title={Text(scmTr("Сбор №")+"${offer.optInt("slot")} · ${if(offer.optBoolean("topup")) "Докупка" else if(dealer) "Дилер" else "Спонсор"}")},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(value=amount,onValueChange={if(it.length<=4 && it.all(Char::isDigit))amount=it},label={Text(if(dealer) "Количество билетов ($minimum–$maximum)" else "Количество алмазов ($minimum–$maximum)")},singleLine=true, modifier=Modifier.fillMaxWidth(), isError=!valid, keyboardOptions=androidx.compose.foundation.text.KeyboardOptions(keyboardType=androidx.compose.ui.text.input.KeyboardType.Number))
            ScmBanner(if(dealer) "Стоимость: $total ₽" else "Денежный перевод не требуется")
            if(!valid) Text("Введите количество от $minimum до $maximum",color=MaterialTheme.colorScheme.error)
            Text(consent)
            Row(verticalAlignment=Alignment.CenterVertically){Checkbox(checked=accepted,onCheckedChange={accepted=it});Text("С правилами ознакомлен, согласен")}
        }},confirmButton={ScmButton(enabled=!busy && valid && accepted && consent.isNotBlank(),onClick={
            val payload=JSONObject()
            for(k in listOf("slot","profile_id","round","role","quote","consent_version","request_id"))payload.put(k,offer.get(k))
            if(offer.optBoolean("topup")) payload.put("topup",true)
            payload.put("amount",count);payload.put("total",total);payload.put("accepted",true);onSubmit(payload)
        }){Text(scmTr("Подтвердить"))}},dismissButton={TextButton(enabled=!busy,onClick=onDismiss){Text(scmTr("Отмена"))}})
}
