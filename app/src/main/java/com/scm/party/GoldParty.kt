package com.scm.party

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import org.json.JSONObject

// Only a fresh login may require account enrollment. An existing valid session
// does not become a login screen just because the asynchronous status is unknown.
internal fun scmPasswordSetupRequired(configured:Boolean?,apiMissing:Boolean,newLogin:Boolean,freshLogin:Boolean):Boolean =
    newLogin || (!apiMissing && freshLogin && configured==false)

internal fun scmShowOfflineHome(ready:Boolean,hasCache:Boolean,failed:Boolean,graceElapsed:Boolean):Boolean =
    !ready&&hasCache&&(failed||graceElapsed)

@Composable internal fun GoldParty(vault:TokenVault, foreground:Boolean, notice:GoldNoticeRoute?, consumeNotice:(Int)->Unit, staffAccess:StaffAccess, staffAuthMessage:String, authenticate:(StaffIdentity,Boolean)->Unit, lockStaff:()->Unit, hasStaffPin:(Long)->Boolean, submitStaffPin:(StaffIdentity,String,Boolean)->Unit, staffBiometric:Boolean, staffDeviceSecure:Boolean, motion:Boolean, onMotion:(Boolean)->Unit) {
    val ctx=LocalContext.current
    val style=LocalScmStyle.current
    val changeStyle=LocalScmStyleChange.current
    val prefs=remember { ctx.getSharedPreferences("scm_gold_setup",Context.MODE_PRIVATE) }
    var configured by remember { mutableStateOf(prefs.getBoolean("done",false)) }
    var needsSecuritySetup by remember { mutableStateOf(prefs.getBoolean("security_setup_pending",false)) }
    var token by remember { mutableStateOf(vault.read()) }
    var challenge by remember { mutableStateOf<JSONObject?>(null) }
    var restoringDevice by remember(token){mutableStateOf(token==null && vault.trustedAuto() && vault.trustedUid()>0)}
    var trustedAttempt by remember { mutableIntStateOf(0) }
    var home by remember { mutableStateOf<JSONObject?>(null) }
    var identityData by remember(token){mutableStateOf<JSONObject?>(null)}
    var wallet by remember(token){mutableStateOf<JSONObject?>(null)}
    var walletError by remember(token){mutableStateOf("")}
    var identityRevision by remember(token){mutableIntStateOf(0)}
    var page by rememberSaveable { mutableStateOf(ScmPage.HOME) }
    var sub by rememberSaveable { mutableStateOf("") }
    var slot by rememberSaveable { mutableIntStateOf(0) }
    var collectionTab by rememberSaveable { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var connectionLost by remember(token){mutableStateOf(false)}
    var homeFailures by remember(token){mutableIntStateOf(0)}
    val refreshLock=remember(token){kotlinx.coroutines.sync.Mutex()}
    var walletRevision by remember(token){mutableIntStateOf(0)}
    val collectionChanges=remember(token){kotlinx.coroutines.flow.MutableStateFlow(0L)}
    var verified by remember { mutableStateOf(false) }
    var actorId by remember { mutableLongStateOf(0) }
    var unreadChats by remember(token) { mutableIntStateOf(0) }
    val badgeRevision by ScmDirectDelivery.badgeRevision.collectAsState()
    val unreadDirect=remember(actorId,badgeRevision){ScmDirectDelivery.total(ctx,actorId)}
    var unreadNotices by remember(token){mutableStateOf(false)}
    var staffSection by remember(token){mutableStateOf("")}
    var staffInitialSlot by remember(token){mutableIntStateOf(1)}
    var pendingStaffNotice by remember(token){mutableStateOf<StaffNoticeTarget?>(null)}
    var staffPending by remember(token){mutableStateOf<Int?>(null)}
    var staffTasks by remember(token){mutableStateOf<List<JSONObject>>(emptyList())}
    var staffFromCollections by remember(token){mutableStateOf(false)}
    var chatFocus by remember(token){mutableStateOf<GoldNoticeRoute?>(null)}
    var publicRelease by remember(token){mutableStateOf<Release?>(null)}
    val availableVersion=publicRelease?.name.orEmpty()
    var updateSnoozedUntil by rememberSaveable(token){mutableLongStateOf(0L)}
    var updateClock by remember{mutableLongStateOf(System.currentTimeMillis())}
    var lastPromptVersion by rememberSaveable(token){mutableLongStateOf(0L)}
    var forceUpdateCheck by remember(token){mutableIntStateOf(0)}
    val inviteFeed by GoldGameInvites.feed.collectAsState()
    val invites=inviteFeed?.takeIf{it.token==token}?.rows.orEmpty()
    var selectedInvite by remember(token){mutableStateOf("")}
    val shownInvites=remember(token){mutableSetOf<String>()}
    var trustedLoginReady by remember{mutableStateOf(false)}
    var activationBot by remember{mutableStateOf("")}
    var authHealth by remember { mutableStateOf<Boolean?>(null) }
    var deviceSecurityRequired by remember { mutableStateOf(false) }
    var deviceApproval by remember { mutableStateOf<JSONObject?>(null) }
    var showTelegramRecovery by remember { mutableStateOf(false) }
    val scope=rememberCoroutineScope()
    var logoutNotice by remember{mutableStateOf("")}
    var artworkRequest by remember{mutableStateOf<Pair<String,Int>?>(null)}
    var artworkSelection by remember(token){mutableStateOf<Pair<Int,Uri>?>(null)}
    val artworkPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        val request=artworkRequest;artworkRequest=null
        if(uri!=null&&request!=null&&request.first==token){artworkSelection=request.second to uri;staffSection="artwork"}
    }
    val profile=home?.optJSONObject("profile")
    val role=profile?.str("role")
    val receiptSnapshots=remember(token,actorId,role){ReceiptSessionSnapshots()}
    var overlayQuick by remember(token,actorId){mutableStateOf(false)}
    val ready=configured&&token!=null&&home!=null&&actorId>0
    val homeCache=remember{GoldHomeCache(ctx)}
    var cachedHome by remember(token){mutableStateOf<JSONObject?>(null)}
    var startupGraceElapsed by remember(token){mutableStateOf(false)}
    LaunchedEffect(token,ready,foreground){
        if(token!=null&&!ready&&foreground){
            delay(2500L)
            startupGraceElapsed=true
        }
    }
    val showOffline=scmShowOfflineHome(ready,cachedHome!=null,connectionLost,startupGraceElapsed)
    LaunchedEffect(token){
        val current=token?:return@LaunchedEffect
        val saved=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){homeCache.load(current)}
        if(token==current&&home==null)cachedHome=saved
    }
    LaunchedEffect(token,home,actorId){
        val current=token?:return@LaunchedEffect
        val snapshot=home?:return@LaunchedEffect
        if(snapshot.optJSONObject("profile")?.optLong("uid")!=actorId||actorId<=0)return@LaunchedEffect
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
            runCatching{homeCache.save(current,snapshot)}
        }
    }
    val localActor=if(actorId>0)actorId else cachedHome?.optLong("uid")?:0L
    val unlockIdentity=appIdentity(localActor,token)
    val securityPrefs=remember{ctx.getSharedPreferences("scm_app_unlock_v1",Context.MODE_PRIVATE)}
    var pinEnabled by remember(localActor){mutableStateOf(securityPrefs.getBoolean("${localActor}_pin",false))}
    var biometricEnabled by remember(localActor){mutableStateOf(securityPrefs.getBoolean("${localActor}_biometric",false))}
    val appUnlocked=(!pinEnabled&&!biometricEnabled)||staffAccess.allows(unlockIdentity)
    fun setPinEnabled(value:Boolean){
        if(actorId<=0)return
        if(securityPrefs.edit().putBoolean("${actorId}_pin",value).commit())pinEnabled=value
    }
    fun setBiometricEnabled(value:Boolean){
        if(actorId<=0||value&&!staffBiometric)return
        if(securityPrefs.edit().putBoolean("${actorId}_biometric",value).commit())biometricEnabled=value
    }
    val priorityReceipt=notice?.kind=="staff_receipt"||pendingStaffNotice!=null
    fun clear(){GoldVoiceStore.clearAll(ctx);homeCache.clear(token);cachedHome=null;runCatching{GoldArtworkCache(ctx).clearAll()};if(actorId>0){val old=actorId;GoldChatOutbox.clear(ctx,old);runCatching{GoldChatCache(ctx).use{it.clear(old)}}};notice?.let{consumeNotice(it.sequence)};chatFocus=null;ctx.stopService(Intent(ctx,GoldRosterOverlay::class.java));ctx.stopService(Intent(ctx,ScmDynamicOverlay::class.java));artworkRequest=null;artworkSelection=null;lockStaff();actorId=0;unreadChats=0;vault.clear();ScmAvatarCache.clear(ctx);GoldPush.clear(ctx);token=null;home=null;verified=false;challenge=null;page=ScmPage.HOME;sub="";slot=0;error=""}
    LaunchedEffect(token){
        val current=token?:return@LaunchedEffect
        goldRejectedSessions.collect{rejected->
            if(rejected.token==current && token==current){clear();logoutNotice=rejected.notice}
        }
    }
    suspend fun logout(){val current=token;busy=true;logoutNotice="";vault.stopTrustedAuto();trustedAttempt=0;clear();try{if(current!=null)gold("/auth/logout",current,JSONObject())}catch(e:CancellationException){throw e}catch(e:Exception){logoutNotice="Вы вышли на этом устройстве. Сервер не подтвердил завершение сеанса."}finally{busy=false}}
    LaunchedEffect(token,foreground,trustedAttempt){
        if(token!=null || !foreground || challenge!=null || deviceApproval!=null || showTelegramRecovery || (!vault.trustedAuto() && trustedAttempt==0))return@LaunchedEffect
        val uid=vault.trustedUid()
        if(uid<=0)return@LaunchedEffect
        val manual=trustedAttempt>0
        if(manual){busy=true;error=""}else restoringDevice=true
        try{
            val key=ScmTrustedDeviceKey.publicKey()
            val proof=gold("/auth/device/trusted_start",data=json("uid" to uid,"public_key" to key))
            require(proof.getLong("uid")==uid && proof.str("purpose")=="login")
            val signature=ScmTrustedDeviceKey.sign(uid,proof.str("generation"),proof.str("purpose"),proof.str("request_id"),proof.str("nonce"))
            val result=gold("/auth/device/complete",data=json("request_id" to proof.str("request_id"),"public_key" to key,"signature" to signature))
            require(result.str("status")=="approved")
            val next=result.getString("access_token")
            if(token==null && challenge==null){
                vault.rememberTrusted(uid);vault.save(next);token=next
                verified=manual
                error="";logoutNotice=""
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){if(manual)error="Не удалось войти с доверенного устройства. Войдите через Telegram."}finally{restoringDevice=false;if(manual)busy=false}
    }
    suspend fun refresh(collectionOnly:Boolean=false,periodic:Boolean=false){
        val current=token?:return
        // Periodic refreshes never queue behind an explicit refresh or mutation.
        if(periodic){if(!refreshLock.tryLock())return}else refreshLock.lock()
        try{
        if(token!=current)return
        val revision=identityRevision
        try{
            val started=android.os.SystemClock.elapsedRealtime()
            val h=goldHttp("/home",current,connectMs=7000,readMs=15000).json()
            if(token!=current)return
            val authenticatedUid=h.optJSONObject("profile")?.optLong("uid")?:0L
            val knownUid=if(actorId>0)actorId else cachedHome?.optLong("uid")?:0L
            if(authenticatedUid>0&&knownUid>0&&authenticatedUid!=knownUid){clear();return}
            if(authenticatedUid>0)actorId=authenticatedUid
            if(home?.toString()!=h.toString())home=h
            error="";connectionLost=false;homeFailures=0
            android.util.Log.i("SCM_STARTUP","home_ms="+(android.os.SystemClock.elapsedRealtime()-started))
            if(collectionOnly&&actorId>0){walletRevision++;return}
            // Legacy servers omit the authenticated UID. Only that case needs
            // an extra profile request on the critical startup path.
            if(actorId<=0){
                val identity=goldHttp("/chat/profile",current,JSONObject(),connectMs=7000,readMs=15000).json()
                if(token!=current)return
                val legacyUid=identity.optLong("uid")
                require(legacyUid>0){"Authenticated actor missing"}
                if(knownUid>0&&legacyUid!=knownUid){clear();return}
                actorId=legacyUid
                if(revision==identityRevision)identityData=identity
            }
        }catch(e:CancellationException){throw e}catch(e:Exception){
            if(token!=current)return
            if(e is ApiError && (e.status==401 || (e.status==403 && e.detail=="access_denied")))clear() else {connectionLost=true;homeFailures=(homeFailures+1).coerceAtMost(5);error=goldError(e);return}
        }
        if(token==current)walletRevision++
        }finally{refreshLock.unlock()}
    }
    LaunchedEffect(token,foreground,ready,walletRevision,priorityReceipt){
        val current=token?:return@LaunchedEffect
        if(!foreground||!ready||priorityReceipt||walletRevision==0)return@LaunchedEffect
        if(walletRevision==1&&identityData!=null)return@LaunchedEffect
        delay(350)
        val revision=identityRevision
        try{
            val identity=goldAction(current,"chat","profile")
            if(token!=current)return@LaunchedEffect
            if(identity.optLong("uid")!=actorId){clear();return@LaunchedEffect}
            if(revision==identityRevision)identityData=identity
        }catch(e:CancellationException){throw e}catch(e:Exception){
            if(token==current&&e is ApiError&&(e.status==401||(e.status==403&&e.detail=="access_denied")))clear()
        }
    }
    LaunchedEffect(token,foreground,ready,walletRevision,priorityReceipt){
        val current=token?:return@LaunchedEffect
        if(!foreground||!ready||priorityReceipt||walletRevision==0)return@LaunchedEffect
        delay(850)
        try{
            val result=try{goldAction(current,"collections","wallet")}catch(e:ApiError){
                if(e.status !in listOf(404,405))throw e
                goldAction(current,"collections","guest_offer",json("slot" to 1))
            }
            if(token==current){wallet=result;walletError=""}
        }catch(e:CancellationException){throw e}catch(e:Exception){if(token==current)walletError=goldError(e)}
    }
    LaunchedEffect(token,foreground,ready){
        val current=token?:return@LaunchedEffect
        if(!foreground||!ready)return@LaunchedEffect
        scmWalletChanges.collect{changed->if(changed==current&&token==current)walletRevision++}
    }
    LaunchedEffect(token,foreground,ready,page,sub){
        if(token!=null&&foreground&&ready&&(page==ScmPage.HOME||page==ScmPage.PROFILE)&&sub.isBlank())walletRevision++
    }
    fun updateIdentity(value:JSONObject){identityRevision++;identityData=value}
    fun openPage(p:ScmPage){chatFocus=null;staffFromCollections=false;if(p==ScmPage.STAFF&&!isStaffRole(role))return;if(p!=ScmPage.STAFF){pendingStaffNotice=null};page=p;sub="";slot=0;error="";staffSection="";staffInitialSlot=1}
    fun openCollectionStaff(section:String){
        if(!isStaffRole(role))return
        openPage(ScmPage.STAFF);staffFromCollections=true;staffSection=section;pendingStaffNotice=null
    }
    fun openApplication(target:StaffNoticeTarget){
        if(!isStaffRole(role)||target.slot !in 1..2||target.uid==0L)return
        openCollectionStaff("inbox")
        staffInitialSlot=target.slot;pendingStaffNotice=target
    }
    suspend fun refreshApplications(current:String){
        try{
            val result=goldAction(current,"collections","staff_inbox")
            if(token==current){staffTasks=result.rows("tasks");staffPending=result.optInt("count")}
        }catch(e:CancellationException){throw e}catch(_:Exception){if(token==current){/* retain last successful inbox on transient failure */}}
    }
    LaunchedEffect(token,foreground,configured){if(token==null&&foreground&&configured){authHealth=null;try{val status=gold("/health");activationBot=status.str("bot_username");trustedLoginReady=status.optBoolean("trusted_device_login_ready");authHealth=status.optBoolean("enabled")&&status.optBoolean("auth_ready");deviceSecurityRequired=status.optBoolean("device_security_required")}catch(e:CancellationException){throw e}catch(e:ApiError){authHealth=if(e.status in listOf(404,405,503))false else null}catch(_:Exception){authHealth=null}}}
    LaunchedEffect(token,foreground,configured){
        if(token!=null&&foreground&&configured){
            refresh()
            while(true){
                delay(scmHomeRefreshDelay(home!=null&&actorId>0,homeFailures))
                refresh(periodic=true)
            }
        }
    }
    LaunchedEffect(token,foreground,ready){if(foreground&&ready){GoldBackgroundDelivery.startIfEnabled(ctx);delay(1200);GoldPush.schedule(ctx)}}
    LaunchedEffect(token,foreground,ready,receiptSnapshots){
        val current=token?:return@LaunchedEffect
        if(!foreground||!ready)return@LaunchedEffect
        delay(1800)
        var backoff=5000L
        while(true){
            val socket=runCatching{GoldChatLive(current,collections=true)}.getOrNull()
            if(socket!=null){
                try{for(signal in socket.changes){backoff=5000L;receiptSnapshots.invalidate();collectionChanges.value++;GoldPush.enqueue(ctx)}}finally{socket.close()}
            }
            delay(backoff)
            backoff=(backoff*2).coerceAtMost(60000L)
        }
    }
    LaunchedEffect(token,foreground,ready){
        if(token==null||!foreground||!ready)return@LaunchedEffect
        scmConsumeCollectionChanges(collectionChanges){refresh(collectionOnly=true)}
    }
    LaunchedEffect(token,actorId,foreground,ready,appUnlocked){
        val current=token?:return@LaunchedEffect
        if(ready&&foreground&&appUnlocked&&actorId>0)ScmDirectDelivery.run(ctx,actorId,current)
    }
    androidx.compose.runtime.DisposableEffect(foreground,appUnlocked,ready){
        ScmDirectDelivery.foreground=foreground&&appUnlocked&&ready
        onDispose{ScmDirectDelivery.foreground=false}
    }
    var viewingScmChat by remember(token){mutableStateOf(false)}
    LaunchedEffect(token,foreground,ready,actorId){
        val t=token?:return@LaunchedEffect
        val uid=actorId
        if(!foreground||!ready||uid<=0)return@LaunchedEffect
        delay(5000)
        while(true){
            try{
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){GoldVoiceStore.cleanInterruptedFiles(ctx)}
                val rid="scm"
                val ids=kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){GoldVoiceStore.ids(ctx,uid,rid)}
                for(batch in ids.chunked(200)){
                    val result=goldAction(t,"chat","voice_status",json("room" to rid,"ids" to org.json.JSONArray(batch)))
                    val gone=result.getJSONArray("deleted")
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){GoldVoiceStore.remove(ctx,uid,rid,(0 until gone.length()).map{gone.getLong(it)}.filter{it in batch})}
                }
            }catch(e:CancellationException){throw e}catch(_:Exception){}
            delay(300000)
        }
    }
    LaunchedEffect(token,foreground,ready,viewingScmChat){
        val t=token?:return@LaunchedEffect
        if(!foreground||!ready)return@LaunchedEffect
        if(viewingScmChat){unreadChats=0;return@LaunchedEffect}
        delay(2400)
        var retryDelay=20000L
        while(true){
            try{
                val count=try{goldAction(t,"chat","sync",json("room" to "scm")).optInt("unread").coerceIn(0,999)}catch(e:ApiError){
                    if(e.status !in listOf(400,404,405))throw e
                    goldAction(t,"chat","rooms").rows("rooms").firstOrNull{it.str("id")=="scm"}?.optInt("unread")?.coerceIn(0,999)?:0
                }
                if(token==t)unreadChats=count
                retryDelay=20000L
            }catch(e:CancellationException){throw e}catch(_:Exception){retryDelay=(retryDelay*2).coerceAtMost(60000L)}
            delay(retryDelay)
        }
    }
    LaunchedEffect(challenge,foreground){
        val c=challenge?:return@LaunchedEffect
        if(!foreground)return@LaunchedEffect
        while(challenge==c){
            try{
                val key=ScmTrustedDeviceKey.publicKey()
                val r=gold("/auth/exchange",data=json("challenge" to c.str("challenge"),"device_secret" to c.str("device_secret"),"public_key" to key))
                if(challenge!=c)break
                if(r.str("status")=="device_confirmation_required"){
                    // This token cannot access the account. It can only request a signed device challenge.
                    val ch=gold("/auth/security/pair_start",data=json("pair_token" to r.str("pair_token"),"public_key" to key))
                    val signature=ScmTrustedDeviceKey.sign(ch.getLong("uid"),ch.str("generation"),ch.str("purpose"),ch.str("request_id"),ch.str("nonce"))
                    if(ch.optBoolean("trusted")){
                        require(ch.str("purpose")=="login")
                        val result=gold("/auth/device/complete",data=json("request_id" to ch.str("request_id"),"public_key" to key,"signature" to signature))
                        val next=result.getString("access_token");vault.rememberTrusted(ch.getLong("uid"));vault.save(next);token=next;verified=true
                    }else{
                        require(ch.str("purpose")=="enroll")
                        deviceApproval=gold("/auth/security/request",data=json("request_id" to ch.str("request_id"),"public_key" to key,"signature" to signature,"label" to (android.os.Build.MANUFACTURER+" "+android.os.Build.MODEL).trim().take(100)))
                    }
                    challenge=null;error="";break
                }else if(r.str("status")=="approved"){
                    val next=r.getString("access_token")
                    if(authHealth==true && trustedLoginReady){
                        // Strict pairing returns a full Telegram session only for first enrollment.
                        prefs.edit().putBoolean("security_setup_pending",true).apply()
                        needsSecuritySetup=true
                    }
                    vault.save(next);token=next;challenge=null;verified=true;error="";break
                }else if(r.str("status")=="pending")error=""
            }catch(e:CancellationException){throw e}catch(e:ApiError){
                if(e.status in listOf(401,403,409)){challenge=null;error=when{e.status==401->"Код входа истёк. Нажмите «Войти через Telegram» ещё раз.";e.detail=="device_confirmation_unavailable"->"Подтверждение устройства сейчас недоступно. Попробуйте позже.";else->goldError(e)};break}else error=goldError(e)
            }catch(e:Exception){error=goldError(e)}
            delay(3000)
        }
    }
    fun openNotice(target:GoldNoticeRoute){
        val current=token
        if(target.kind !in listOf("staff_receipt","invite","direct","broadcast")&&current!=null&&target.eventId.isNotBlank()&&!target.eventId.startsWith("test:"))scope.launch{try{GoldPush.acknowledge(ctx,current,target.eventId)}catch(e:CancellationException){throw e}catch(_:Exception){}}
        if(target.kind=="update"&&target.eventId.removePrefix("update:").toLongOrNull()?.let{it<=BuildConfig.VERSION_CODE}==true)return
        when(target.kind){
            "credential_owner"->{openPage(ScmPage.SETTINGS);sub="security"}
            "credential_review","login_lock"->if(role=="superadmin"){
                openPage(ScmPage.STAFF);staffSection=if(target.kind=="login_lock")"super" else "credential_review"
            }
            "invite"->{selectedInvite=target.eventId;GoldPush.enqueue(ctx,target.eventId)}
            "staff_receipt"->if(isStaffRole(role))target.staff?.let{selectedInvite="";overlayQuick=false;openApplication(it)}
            "chat","support","direct"->{openPage(ScmPage.CHAT);sub=if(target.kind=="support")"support" else "";chatFocus=target}
            "update"->{updateSnoozedUntil=0L;forceUpdateCheck++}
            "receipt"->{openPage(ScmPage.PROFILE);sub="receipts"}
            "collection"->{openPage(ScmPage.COLLECTIONS);slot=target.slot}
            else->{openPage(ScmPage.SETTINGS);sub="notice_inbox"}
        }
    }
    LaunchedEffect(notice,token,home!=null,actorId,role,configured,verified,appUnlocked){
        val target=notice?:return@LaunchedEffect
        if(!configured||token==null||home==null||actorId<=0||verified||!appUnlocked)return@LaunchedEffect
        openNotice(target);consumeNotice(target.sequence)
    }
    LaunchedEffect(token,foreground,ready,role){
        if(token==null||!foreground||!ready)return@LaunchedEffect
        delay(2000)
        while(true){if(!GoldBackgroundDelivery.running)GoldPush.enqueue(ctx);delay(if(isStaffRole(role))5000 else 10000)}
    }
    LaunchedEffect(token,foreground,role,ready,priorityReceipt){
        val current=token
        if(current==null||!isStaffRole(role)){staffPending=null;staffTasks=emptyList();return@LaunchedEffect}
        if(!foreground||!ready||priorityReceipt)return@LaunchedEffect
        delay(2800)
        while(true){
            val seen=collectionChanges.value
            refreshApplications(current)
            scmAwaitCollectionChange(collectionChanges,seen,20000)
        }
    }
    LaunchedEffect(token,foreground,ready,forceUpdateCheck,priorityReceipt){
        val t=token?:return@LaunchedEffect
        if(!foreground||!ready||BuildConfig.DEBUG||priorityReceipt)return@LaunchedEffect
        if(forceUpdateCheck==0)delay(3500)
        while(true){
            try{
                val release=latestRelease(t)
                if(token==t){
                    publicRelease=release
                    if(release!=null&&release.code!=lastPromptVersion){
                        lastPromptVersion=release.code
                        updateSnoozedUntil=0L
                    }
                }
            }catch(e:CancellationException){throw e}catch(e:Exception){
                if(e is ApiError&&e.status in listOf(401,403))publicRelease=null
            }
            updateClock=System.currentTimeMillis()
            delay(15*60*1000L)
        }
    }
    LaunchedEffect(foreground,updateSnoozedUntil){
        if(!foreground)return@LaunchedEffect
        val remaining=(updateSnoozedUntil-System.currentTimeMillis()).coerceAtLeast(0L)
        if(remaining>0L)delay(remaining)
        updateClock=System.currentTimeMillis()
    }
    fun goBack(){if(page==ScmPage.STAFF&&staffFromCollections){if(pendingStaffNotice!=null){pendingStaffNotice=null;staffSection="inbox"}else openPage(ScmPage.COLLECTIONS);return};if(page==ScmPage.CHAT&&sub=="support"){openPage(ScmPage.SETTINGS);sub="about";return};if(page==ScmPage.STAFF&&staffSection.isNotBlank()){pendingStaffNotice=null;staffSection=staffParentSection(staffSection,role);return};if(sub.isNotEmpty())sub="" else if(slot!=0)slot=0 else openPage(ScmPage.HOME)}
    BackHandler(enabled=appUnlocked&&home!=null && (page!=ScmPage.HOME||sub.isNotEmpty()||slot!=0)){goBack()}
    if(!configured){GoldSetup{prefs.edit().putBoolean("done",true).putBoolean("security_setup_pending",true).apply();needsSecuritySetup=true;configured=true};return}
    if((ready||showOffline)&&unlockIdentity!=null&&(!appUnlocked||(pinEnabled&&!hasStaffPin(unlockIdentity.userId)))){
        GoldEntryFrame("unlock"){
            ScmBrandHeader("Защита приложения")
            GoldStaffUnlock(unlockIdentity,staffAccess.pending!=null,staffAuthMessage,hasStaffPin(unlockIdentity.userId),staffBiometric&&biometricEnabled,staffDeviceSecure,foreground,submitStaffPin,pinEnabled,authenticate)
            ScmOutline({scope.launch{logout()}},Modifier.fillMaxWidth(),!busy){Text("Войти заново через Telegram")}
        }
        return
    }
    if(token!=null&&showOffline&&appUnlocked&&!needsSecuritySetup){
        val saved=cachedHome!!
        GoldEntryFrame("cached_home"){
            ScmBrandHeader("Офлайн-режим")
            ScmBanner(if(connectionLost)"Нет связи с сервером. Показаны сохранённые данные." else "Подключение занимает больше времени. Только просмотр.",connectionLost)
            ScmSection("Мой профиль",saved.str("nickname"))
            if(saved.str("tag").isNotBlank())Text(saved.str("tag"))
            ScmSection("Сборы","Последнее сохранённое состояние")
            saved.rows("collections").forEach{row->
                ScmCard(Modifier.fillMaxWidth()){
                    Column(Modifier.padding(12.dp)){
                        Text("Сбор №"+row.optInt("slot"),fontWeight=FontWeight.Bold)
                        Text(if(row.optBoolean("open"))"Был открыт · "+row.str("time") else "Был закрыт")
                    }
                }
            }
            Text("Обновлено: "+java.text.DateFormat.getDateTimeInstance().format(java.util.Date(saved.optLong("saved_at"))),style=MaterialTheme.typography.bodySmall)
            ScmOutline({scope.launch{refresh()}},Modifier.fillMaxWidth()){Text("Обновить подключение")}
            ScmOutline({scope.launch{logout()}},Modifier.fillMaxWidth(),!busy){Text("Выйти из аккаунта")}
        }
        return
    }
    if(token==null && restoringDevice && challenge==null){ScmStartup(foreground,connecting=true);return}
    if(configured&&token!=null&&!ready&&error.isBlank()&&!connectionLost){ScmStartup(foreground,connecting=true);return}
    if(!ready || verified){GoldEntryFrame(if(verified && home!=null) "verified" else if(token!=null) "connecting" else "auth") {
        ScmBrandHeader(if(verified && home!=null) "Авторизация" else if(token!=null) "Подключение" else "Авторизация")
        if(error.isNotEmpty()&&token!=null)ScmBanner(error,true)
        if(token==null&&logoutNotice.isNotBlank())ScmBanner(logoutNotice)
        if(verified && ready){GoldVerifiedContent(profile?.str("nickname").orEmpty(),staffRoleLabel(role),wallet,walletError){verified=false}}
        else if(token!=null){Box(Modifier.fillMaxWidth().padding(16.dp),contentAlignment=Alignment.Center){CircularProgressIndicator(color=GoldMid)};ScmSection("Проверка регистрации","Подключение к SCM Bot и загрузка профиля");ScmButton({scope.launch{refresh()}},Modifier.fillMaxWidth()){Text(scmTr("Проверить подключение"))};ScmOutline({scope.launch{logout()}},Modifier.fillMaxWidth()){ScmGlyph(R.drawable.ic_scm_logout);Spacer(Modifier.width(6.dp));Text(scmTr("Выйти из аккаунта"))}}
        else {
            if(showTelegramRecovery){
                GoldTelegramRecovery(onClose={showTelegramRecovery=false})
            }else{
            val awaiting=deviceApproval
            if(awaiting!=null){
                GoldNewDeviceApproval(busy,awaiting,onSubmit={code->
                    scope.launch{
                        busy=true;error=""
                        try{
                            val key=ScmTrustedDeviceKey.publicKey()
                            val proof=gold("/auth/security/code_challenge",data=json(
                                "request_id" to awaiting.str("request_id"),"public_key" to key))
                            val sig=ScmTrustedDeviceKey.sign(
                                proof.getLong("uid"),proof.str("generation"),proof.str("purpose"),
                                proof.str("request_id"),proof.str("nonce"))
                            val label=(android.os.Build.MANUFACTURER+" "+android.os.Build.MODEL).trim().take(100).ifBlank{"Android"}
                            val result=gold("/auth/security/finish",data=json(
                                "request_id" to awaiting.str("request_id"),"code" to code,
                                "proof_id" to proof.str("request_id"),"public_key" to key,
                                "signature" to sig,"label" to label))
                            val next=result.getString("access_token")
                            vault.rememberTrusted(proof.getLong("uid"));vault.save(next);token=next;verified=true;deviceApproval=null;logoutNotice=""
                        }catch(e:CancellationException){throw e}catch(e:Exception){error=passwordError(e)}finally{busy=false}
                    }
                },onReset={deviceApproval=null;error=""})
                if(error.isNotBlank())ScmBanner(error,true)
            }else{
                var passwordExpanded by remember{mutableStateOf(false)}
                ScmOutline({passwordExpanded=!passwordExpanded;error=""},Modifier.fillMaxWidth(),!busy&&challenge==null){Text(if(passwordExpanded)"Скрыть вход по паролю" else "Войти по логину и паролю SCM")}
                if(challenge==null)TextButton(enabled=!busy,modifier=Modifier.fillMaxWidth(),onClick={
                    if(activationBot.matches(Regex("[A-Za-z0-9_]{5,32}")))try{
                        ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://t.me/$activationBot?start=scmactivate")))
                    }catch(_:Exception){error="Откройте личный чат бота и отправьте /scmid"}
                    else error="Откройте личный чат бота и отправьте /scmid"
                }){Text("Активировать SCM ID")}
                if(passwordExpanded&&challenge==null)Text("Первый телефон? После активации войдите через Telegram и нажмите «Сделать устройство доверенным». В дальнейшем логин и пароль вводить не нужно.",style=MaterialTheme.typography.bodySmall)
                if(passwordExpanded&&challenge==null)GoldPasswordLogin(busy){login,password->
                    scope.launch{
                        busy=true;error=""
                        try{
                            val key=ScmTrustedDeviceKey.publicKey()
                            val proof=gold("/auth/device/start",data=json("login" to login,"password" to password,"public_key" to key))
                            val uid=proof.getLong("uid")
                            val sig=ScmTrustedDeviceKey.sign(uid,proof.str("generation"),proof.str("purpose"),proof.str("request_id"),proof.str("nonce"))
                            if(proof.optBoolean("trusted")){
                                val result=gold("/auth/device/complete",data=json("request_id" to proof.str("request_id"),"public_key" to key,"signature" to sig))
                                val next=result.getString("access_token")
                                vault.rememberTrusted(uid);vault.save(next);token=next;verified=true;logoutNotice=""
                            }else{
                                val pending=gold("/auth/security/request",data=json("request_id" to proof.str("request_id"),"public_key" to key,"signature" to sig,"label" to (Build.MANUFACTURER+" "+Build.MODEL).trim().take(100)))
                                require(pending.str("request_id").isNotBlank())
                                deviceApproval=pending
                            }
                        }catch(e:CancellationException){throw e}catch(e:Exception){error=passwordError(e)}finally{busy=false}
                    }
                }
            }
            ScmOutline({showTelegramRecovery=true;error=""},Modifier.fillMaxWidth(),!busy){
                Text("Потерял доступ к старому Telegram")
            }
            }
            
            
            if(!showTelegramRecovery&&deviceApproval==null){
                if(authHealth!=null&&error.isBlank())Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically){if(authHealth==true){ScmReadyMark();Spacer(Modifier.width(6.dp));Text(scmTr("Сервер готов к авторизации"),color=Color(0xFF81E7A8),style=MaterialTheme.typography.labelSmall)}else{ScmGlyph(R.drawable.ic_scm_warning,Modifier.size(16.dp));Spacer(Modifier.width(6.dp));Text(scmTr("Android API пока недоступен"),color=GoldLight,style=MaterialTheme.typography.labelSmall)}};GoldAuthContent(busy,error,challenge?.str("verification_code"),onEnter={
            scope.launch{busy=true;error="";logoutNotice="";try{val c=challenge?:gold("/auth/begin",data=JSONObject()).also{challenge=it;authHealth=true};val u=Uri.parse(c.str("telegram_url"));require(u.scheme=="https"&&u.host=="t.me"&&u.userInfo==null&&u.port==-1&&u.fragment==null&&u.pathSegments.size==1);ctx.startActivity(Intent(Intent.ACTION_VIEW,u))}catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}finally{busy=false}}
        },onReset={challenge=null;error=""})
                if(vault.trustedUid()>0 && challenge==null){
                    ScmOutline({trustedAttempt++},Modifier.fillMaxWidth(),!busy){Text("Войти с доверенного устройства")}
                }
            }
        }

    };return}
    if(needsSecuritySetup){
        GoldFirstSecuritySetup(token!!,actorId,vault,staffBiometric,
            onComplete={pin,biometric->
                setPinEnabled(pin);setBiometricEnabled(biometric)
                prefs.edit().putBoolean("security_setup_pending",false).apply()
                needsSecuritySetup=false
            },onLogout={scope.launch{logout()}})
        return
    }
    val t=token!!;val h=home!!
    LaunchedEffect(role,actorId,token){if(!isStaffRole(role)||token==null)ctx.stopService(Intent(ctx,GoldRosterOverlay::class.java))}
    LaunchedEffect(token,foreground,ready,page,slot,role,receiptSnapshots){
        val current=token?:return@LaunchedEffect
        if(!foreground||!ready||page!=ScmPage.COLLECTIONS||slot!=0||!isStaffRole(role))return@LaunchedEffect
        try{receiptSnapshots.staff{goldAction(current,"receipts","applications").also{require(it.optJSONArray("tasks")!=null)}}}catch(e:CancellationException){throw e}catch(_:Exception){}
    }
    CompositionLocalProvider(LocalScmCollectionChanges provides collectionChanges,LocalReceiptSessionSnapshots provides receiptSnapshots,LocalScmProfileViewerRole provides role.orEmpty()){
    ScmTheme(if(page==ScmPage.CHAT)LocalScmChatStyle.current?:style else style){
    if(overlayQuick&&actorId>0)ScmDynamicOverlayEntry(t){overlayQuick=false}
    if(foreground&&appUnlocked&&actorId>0&&!(page==ScmPage.SETTINGS&&sub=="security")){
        GoldDeviceRequestPrompt(t)
    }

    val updateOffer=publicRelease
    if(pendingStaffNotice==null&&updateOffer!=null&&!BuildConfig.DEBUG&&actorId>0&&updateClock>=updateSnoozedUntil&&selectedInvite.isBlank()&&!overlayQuick&&!(page==ScmPage.SETTINGS&&sub=="updates")){
        // Keep this composition alive during the system installation permission screen.
        GoldReleasePrompt(t,updateOffer,role,foreground){
            updateClock=System.currentTimeMillis()
            updateSnoozedUntil=updateClock+15*60*1000L
        }
    }
    LaunchedEffect(invites,foreground,selectedInvite,overlayQuick){
        if(foreground&&!overlayQuick&&selectedInvite.isBlank()){
            invites.firstOrNull{!it.optBoolean("read")&&it.str("id") !in shownInvites&&goldInviteActive(it)}?.let{
                shownInvites.add(it.str("id"));selectedInvite=it.str("id")
            }
        }
    }
    val chosenInvite=invites.firstOrNull{it.str("id")==selectedInvite&&goldInviteActive(it)}
    if(foreground&&chosenInvite!=null)GoldInviteDialog(chosenInvite){
        val id=chosenInvite.str("id")
        shownInvites.add(id);selectedInvite=""
        scope.launch{try{GoldPush.acknowledge(ctx,t,id);GoldPush.enqueue(ctx)}catch(e:CancellationException){throw e}catch(_:Exception){}}
    }
    LaunchedEffect(selectedInvite,inviteFeed){
        if(selectedInvite.isNotBlank()&&inviteFeed?.token==t&&chosenInvite==null){
            delay(10000);if(invites.none{it.str("id")==selectedInvite&&goldInviteActive(it)})selectedInvite=""
        }
    }
    var islandBaseline by remember(t,actorId){mutableStateOf<Int?>(null)}
    var islandEvent by remember(t,actorId){mutableIntStateOf(0)}
    var islandVisible by remember(t,actorId){mutableStateOf(false)}
    val islandUnread=unreadChats+unreadDirect
    LaunchedEffect(foreground,islandUnread,page,selectedInvite,overlayQuick){
        val previous=islandBaseline
        islandBaseline=islandUnread
        if(!foreground||page==ScmPage.CHAT||selectedInvite.isNotBlank()||overlayQuick||islandUnread==0){islandVisible=false}
        else if(previous!=null&&islandUnread>previous){islandEvent++;islandVisible=true}
    }
    LaunchedEffect(islandEvent){if(islandEvent>0){delay(4500);islandVisible=false}}
    LaunchedEffect(t,role,foreground,sub){
        if(!foreground)return@LaunchedEffect
        while(true){
            try{unreadNotices=goldAction(t,"chat","notifications").rows("notifications").any{goldNoticeVisible(it,BuildConfig.VERSION_CODE.toLong(),isStaffRole(role),System.currentTimeMillis()/1000)&&(!it.optBoolean("read")||it.str("kind")=="staff_receipt")}}catch(e:CancellationException){throw e}catch(_:Exception){}
            delay(12000)
        }
    }
    ScmShell(if(page==ScmPage.STAFF&&staffFromCollections)ScmPage.COLLECTIONS else page,role,true,busy,true,!connectionLost,{openPage(it)},{scope.launch{refresh()}},{openPage(ScmPage.SETTINGS);sub="notice_inbox"},cinemaToken=t,cinemaForeground=foreground,unreadChats=unreadChats+unreadDirect,unreadNotices=unreadNotices,onOverlay=if(actorId>0)({overlayQuick=true})else null,onStaffMode={advanced->openPage(ScmPage.STAFF);staffSection=if(advanced&&role=="superadmin")"super" else ""},routeKey=Triple(page,sub,slot),onBack=if(page!=ScmPage.HOME||sub.isNotBlank()||slot!=0)({goBack()})else null,screenTitle=when{slot in 1..2&&page==ScmPage.COLLECTIONS->"Сбор №$slot";sub=="events"->"Мероприятия";sub=="settings"->"Настройки";sub=="account"->"Мой аккаунт";sub=="security"->"Вход и безопасность";sub=="notifications"->"Настройки уведомлений";sub=="privacy"->"Конфиденциальность";sub=="direct_data"->"Данные и хранилище";sub=="notice_inbox"->"Уведомления";sub=="appearance"->"Оформление";sub=="updates"->"Обновления";sub=="permissions"->"Разрешения";sub=="rating"->"Рейтинг";sub=="receipts"->"Мои чеки";sub=="participation"->"Мои участия";sub=="personal_video"->"Личный видеофон";sub=="about"->"О приложении";sub=="support"->"Поддержка";sub=="language"->"Язык";sub=="moderation"->"Модерация чата";page==ScmPage.STAFF->when{staffFromCollections&&staffSection=="inbox"->"Заявки на сборы";staffFromCollections&&staffSection=="events_admin"->"Мероприятия";staffFromCollections&&staffSection=="create"->"Создать сбор";staffFromCollections->"Сборы · управление";staffSection=="super"->"Панель суперадмина";else->"Панель администратора"};page==ScmPage.HOME||page==ScmPage.PROFILE->"Профиль";else->page.label}) {
        val islandAllowed=foreground&&page!=ScmPage.CHAT&&selectedInvite.isBlank()&&!overlayQuick
        if(islandAllowed) androidx.compose.animation.AnimatedVisibility(visible=islandVisible,enter=if(motion)androidx.compose.animation.expandVertically()+androidx.compose.animation.fadeIn() else androidx.compose.animation.EnterTransition.None,exit=if(motion)androidx.compose.animation.shrinkVertically()+androidx.compose.animation.fadeOut() else androidx.compose.animation.ExitTransition.None){
            Box(Modifier.fillMaxWidth().padding(vertical=4.dp),contentAlignment=Alignment.Center){
                Surface(modifier=Modifier.widthIn(max=320.dp),shape=RoundedCornerShape(28.dp),color=MaterialTheme.colorScheme.inverseSurface,contentColor=MaterialTheme.colorScheme.inverseOnSurface){
                    Row(Modifier.clickable(enabled=islandVisible){islandVisible=false;openPage(ScmPage.CHAT)}.padding(horizontal=16.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically){
                        Icon(painterResource(R.drawable.scm_city_notification),null,Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp));Text("Новые сообщения",style=MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.width(8.dp));Text("$islandUnread",style=MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
        if(connectionLost)ScmBanner("Нет связи с сервером. Отображаются последние полученные данные.",true)
        else if(error.isNotEmpty())ScmBanner(error,true)
        if(isStaffRole(role)&&((page==ScmPage.HOME&&sub.isBlank())||(page==ScmPage.COLLECTIONS&&slot==0&&sub.isBlank()))&&staffTasks.isNotEmpty()){
            val newest=staffTasks.first()
            ScmActionTile("Новая заявка · Сбор №"+newest.optInt("slot"),newest.str("nickname").ifBlank{"Открыть заявку"}+" · Ожидают: "+staffTasks.size,R.drawable.ic_scm_receipt){openApplication(staffApplicationTarget(newest))}
        }
        when(page){
            ScmPage.HOME,ScmPage.PROFILE->{when(sub){
                    "receipts"->GoldMyReceipts(t,rounds=h.rows("collections"),onOpen={selected,resume->openPage(ScmPage.COLLECTIONS);slot=selected;sub=if(resume)"receipt" else ""})
                    "participation"->{GoldOwnStats(t);GoldPersonalCollections(t,home=true,rounds=h.rows("collections"),onOpen={selected,resume->openPage(ScmPage.COLLECTIONS);slot=selected;sub=if(resume)"receipt" else ""})}
                    else->{
                        GoldIdentity(t,h,identityData,editable=false,onChanged=::updateIdentity,profileView=true,gameSwitch={GoldOwnProfileAccounts(t,h.optJSONObject("profile")?:JSONObject()){result->val selected=result.rows("profiles").firstOrNull{it.optInt("slot")==result.optInt("active")};if(selected!=null){home=JSONObject(h.toString()).apply{put("profile",JSONObject(h.optJSONObject("profile")!!.toString()).put("nickname",selected.str("nickname")).put("tag",selected.str("tag")))}};scope.launch{refresh()}}})
                        GoldHomeBalance(wallet,walletError)
                        StudioButton(t,actorId,h,identityData,galleryOnly=true)


                        invites.filter(::goldInviteActive).forEach{row->GoldInviteCard(row){selectedInvite=row.str("id")}}
                        if(availableVersion.isNotBlank())ScmActionTile("Доступно обновление $availableVersion","Открыть сведения о выпуске",R.drawable.ic_scm_download){updateSnoozedUntil=0L;forceUpdateCheck++}


                    }
                }
            }
            ScmPage.COLLECTIONS->{
                if(sub=="rating"){GoldRating(t)}else if(sub=="events"){GoldEvents(t,h){scope.launch{refresh()}}}else if(slot==0){
                    GoldRoundDashboard(h.rows("collections"),t,role,staffPending,{slot=it},{openCollectionStaff("create")},{openCollectionStaff("inbox")},{openCollectionStaff("rounds")},{openCollectionStaff("events_admin")},eventData=h.optJSONObject("events"),openEvents={sub="events"},openRating={sub="rating"})
                }else{h.rows("collections").firstOrNull{it.optInt("slot")==slot}?.let{GoldCollection(t,it,role,autoResume=sub=="receipt",onStaffReceipts={selected->openCollectionStaff("current_receipts");staffInitialSlot=selected}){receiptSnapshots.invalidate();collectionChanges.value++;scope.launch{refresh()}}}}
            }
            ScmPage.CHAT->key(sub,chatFocus?.sequence){GoldChats(t,role,foreground,supportOnly=sub=="support",actorId=actorId,onBack={goBack()},noticeRoom=chatFocus?.room.orEmpty(),noticeMessage=chatFocus?.messageId?:0L,onApplications={openCollectionStaff("inbox")},pendingApplications=staffPending?:0,openModeration=sub=="moderation",commonUnread=unreadChats,onCommonVisible={viewingScmChat=it})}
            ScmPage.SETTINGS,ScmPage.NOTIFICATIONS->{
                when(sub){
                    "receipts"->GoldMyReceipts(t,rounds=h.rows("collections"),onOpen={selected,resume->openPage(ScmPage.COLLECTIONS);slot=selected;sub=if(resume)"receipt" else ""})
                    "participation"->{GoldOwnStats(t);GoldPersonalCollections(t,home=true,rounds=h.rows("collections"),onOpen={selected,resume->openPage(ScmPage.COLLECTIONS);slot=selected;sub=if(resume)"receipt" else ""})}
                    "account"->{
                        GoldIdentity(t,h,identityData,editable=true,onChanged=::updateIdentity)
                        var preview by remember(t){mutableStateOf(false)}
                        if(preview)ScmPublicPerson(t,json("uid" to actorId,"public_preview" to true),viewer=0L,close={preview=false})
                        GoldProfileRow("Предпросмотр профиля","Как меня видят участники",R.drawable.scm_city_profile,actorId>0){preview=true}
                        GoldProfileRow("Конфиденциальность","Фото, описание, подарки и статус",R.drawable.scm_city_lock){sub="privacy"}
                        var credentials by remember(t){mutableStateOf(false)}
                        GoldProfileRow("Мои данные для входа","Логин и пароль · Только для вас",R.drawable.scm_city_lock){credentials=true}
                        if(credentials)AlertDialog(onDismissRequest={credentials=false},
                            properties=androidx.compose.ui.window.DialogProperties(securePolicy=androidx.compose.ui.window.SecureFlagPolicy.SecureOn),
                            title={Text("Мои данные для входа")},
                            text={Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){
                                GoldCredentialSettings(t)
                            }},confirmButton={TextButton(onClick={credentials=false}){Text("Закрыть")}})
                        GoldProfileRow("Вход и безопасность","PIN, биометрия и доверенные устройства",R.drawable.scm_city_lock){sub="security"}
                        StudioButton(t,actorId,h,identityData)
                        GoldGameProfiles(t){result->val selected=result.rows("profiles").firstOrNull{it.optInt("slot")==result.optInt("active")};if(selected!=null){home=JSONObject(h.toString()).apply{put("profile",JSONObject(h.optJSONObject("profile")!!.toString()).put("nickname",selected.str("nickname")).put("tag",selected.str("tag")))}};scope.launch{refresh()}}
                        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface.copy(alpha=.88f),RoundedCornerShape(topStart=32.dp,topEnd=22.dp,bottomEnd=32.dp,bottomStart=22.dp)).padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                            GoldProfileRow("Мои участия и история","Текущие заявки и статистика",R.drawable.scm_city_calendar){sub="participation"}
                            GoldProfileRow("Мои чеки","Текущие заявки и суммы оплат",R.drawable.scm_city_receipt){sub="receipts"}
                        }
                        var confirmClose by remember(t){mutableStateOf(false)}
                        TextButton(onClick={confirmClose=true},enabled=actorId>0&&!busy,modifier=Modifier.fillMaxWidth()){
                            Text("Удалить аккаунт",color=MaterialTheme.colorScheme.error)
                        }
                        if(confirmClose)AlertDialog(onDismissRequest={confirmClose=false},
                            title={Text("Удалить аккаунт SCM?")},
                            text={Text("Профиль, коллекция и доступ на всех устройствах удалятся сразу после подтверждения в боте. Оплаченные места могут освободиться без автоматического возврата. Финансовая история сборов хранится отдельно три года. Восстановить профиль нельзя.")},
                            confirmButton={TextButton(onClick={
                                val bot=h.optJSONObject("events")?.str("bot_username").orEmpty()
                                confirmClose=false
                                if(!bot.matches(Regex("[A-Za-z0-9_]{5,32}")))error="Откройте личный чат с ботом SCM и отправьте /delete_me"
                                else try{
                                    ctx.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://t.me/$bot?start=scmdelete_$actorId")))
                                }catch(_:Exception){error="Не удалось открыть Telegram. Отправьте /delete_me в личном чате с ботом."}
                            }){Text("Продолжить в Telegram")}},
                            dismissButton={TextButton(onClick={confirmClose=false}){Text("Отмена")}})
                        var confirmLogout by remember(t){mutableStateOf(false)}
                        TextButton(onClick={confirmLogout=true},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp),enabled=!busy,colors=ButtonDefaults.textButtonColors(contentColor=MaterialTheme.colorScheme.error)){Text(scmTr("Выйти из аккаунта"))}
                        if(confirmLogout)ScmDialog(onDismissRequest={confirmLogout=false},title={Text("Выйти из аккаунта?")},text={Text("Завершить текущий сеанс на этом устройстве?")},confirmButton={TextButton(onClick={confirmLogout=false;scope.launch{logout()}}){Text("Выйти")}},dismissButton={TextButton(onClick={confirmLogout=false}){Text("Отмена")}})
                    }
                    "security"->{
                        DisposableEffect(ctx){
                            val window=(ctx as? android.app.Activity)?.window
                            val flag=android.view.WindowManager.LayoutParams.FLAG_SECURE
                            val alreadySecure=((window?.attributes?.flags?:0) and flag)!=0
                            window?.addFlags(flag)
                            val activity=ctx as? android.app.Activity
                            if(Build.VERSION.SDK_INT>=33)activity?.setRecentsScreenshotEnabled(false)
                            onDispose{
                                if(!alreadySecure)window?.clearFlags(flag)
                                if(Build.VERSION.SDK_INT>=33&&!alreadySecure)activity?.setRecentsScreenshotEnabled(true)
                            }
                        }
                        ScmCard(Modifier.fillMaxWidth()){
                            Column(Modifier.fillMaxWidth().padding(16.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
                                ScmGlyph(R.drawable.ic_scm_lock,Modifier.size(42.dp))
                                Text("Вход и безопасность",style=MaterialTheme.typography.titleLarge,color=MaterialTheme.colorScheme.secondary,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
                                Text("Настройки входа на этом устройстве",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,textAlign=TextAlign.Center)
                                GoldSecuritySwitch(R.drawable.ic_scm_pin,"Вход по PIN","Запрашивать PIN при открытии приложения",pinEnabled,::setPinEnabled)
                                GoldSecuritySwitch(R.drawable.ic_scm_fingerprint,"Биометрия","Вход по отпечатку пальца",biometricEnabled,::setBiometricEnabled,staffBiometric)
                                if(!staffBiometric)Text("Настройте биометрию в параметрах Android.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                if(!pinEnabled&&!biometricEnabled)Text("Вход без PIN-кода и биометрии.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                                if(!pinEnabled&&biometricEnabled&&!staffBiometric)ScmBanner("Используйте системную защиту устройства или повторный вход.",true)
                            }
                        }
                        GoldCredentialSettings(t)
                        GoldTrustedDeviceSettings(t,actorId,vault)
                    }
                    "notice_inbox"->{GoldNoticeSettings(t,isStaffRole(role),actorId=actorId,openNotice={target->openNotice(target)}){target->openApplication(target)}}
                    "notifications"->{GoldNoticeSettings(t,isStaffRole(role),settingsOnly=true,actorId=actorId,openNotice={target->openNotice(target)}){target->openApplication(target)}}
                    "privacy"->ScmPrivacySettings(actorId,t)
                    "direct_data"->ScmDirectSettingsContent()
                    "appearance"->{ScmThemeDrag(style,changeStyle);ScmFontSettings();ScmSettingSwitch("Анимации интерфейса","Переходы, золотые блики и эффекты нажатия",motion,onMotion);FoldPreferences(motion);ScmCitySettings()}
                    "language"->{
                        val language=LocalScmLanguage.current
                        val changeLanguage=LocalScmLanguageChange.current
                        ScmSection("Язык приложения")
                        ScmCard(Modifier.fillMaxWidth()){
                            Column(Modifier.padding(8.dp)){
                                ScmLanguage.entries.forEach{option->
                                    Row(Modifier.fillMaxWidth().heightIn(min=52.dp).clickable{if(language!=option)changeLanguage(option)}.padding(horizontal=10.dp),verticalAlignment=Alignment.CenterVertically){
                                        Text(option.title,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                                        RadioButton(selected=language==option,onClick=null)
                                    }
                                }
                            }
                        }
                        Text(scmTr("Перевод остальных экранов пока дополняется."),style=MaterialTheme.typography.bodySmall)
                    }
                    "updates"->GoldUpdatePanel(t,role)
                    "permissions"->{ScmSection("Разрешения приложения","Доступ можно изменить в любой момент");GoldPermissionRows()}
                    "about"->GoldAbout(t){openPage(ScmPage.CHAT);sub="support"}
                    else->{
                        Column(Modifier.fillMaxWidth().padding(horizontal=8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                            Text(scmTr("Настройки приложения"),style=MaterialTheme.typography.headlineSmall,color=MaterialTheme.colorScheme.onSurface)
                            Spacer(Modifier.height(12.dp))
                            NoirSettingRow("Мой аккаунт","Аватар, о себе и игровые аккаунты",R.drawable.scm_city_profile){sub="account"}
NoirSettingRow("Оформление","Темы, видеофоны и анимации",R.drawable.scm_city_appearance){sub="appearance"};
                            NoirSettingRow("Конфиденциальность","Личные сообщения и видимость профиля",R.drawable.scm_city_lock){sub="privacy"};
                            NoirSettingRow("Вход и безопасность","PIN, биометрия и доверенные устройства",R.drawable.scm_city_lock){sub="security"};
                                                        NoirSettingRow("Уведомления","Звук, вибрация, напоминания",R.drawable.scm_city_notification){sub="notifications"};
                            NoirSettingRow("Данные и хранилище","Автозагрузка и сохранение медиа",R.drawable.scm_city_permissions){sub="direct_data"};
                            NoirSettingRow("Язык",LocalScmLanguage.current.title,R.drawable.scm_city_language){sub="language"};
                            NoirSettingRow("Разрешения приложения","Системные доступы и работа в фоне",R.drawable.scm_city_permissions){sub="permissions"};
                            NoirSettingRow("Обновления приложения",if(availableVersion.isNotBlank())"Доступна $availableVersion" else "Версия ${BuildConfig.VERSION_NAME}",R.drawable.scm_city_updates){sub="updates"};
                            NoirSettingRow("О приложении","Информация, команда и поддержка",R.drawable.scm_city_about){sub="about"}
                        }
                    }
                }
            }
            ScmPage.STAFF->{if(!isStaffRole(role))Text(scmTr("Доступ запрещён"))else key(staffFromCollections,staffSection,pendingStaffNotice){GoldStaff(t,role!!,actorId=actorId,notice=pendingStaffNotice,initialSection=staffSection,initialSlot=staffInitialSlot,collectionOnly=staffFromCollections&&collectionWorkAllowed(role,staffSection),onReceiptTask={target->openApplication(target)},onSectionChanged={pendingStaffNotice=null;staffSection=it},artworkSelection=artworkSelection,onArtworkConsumed={artworkSelection=null},pickArtwork={selectedSlot->artworkRequest=t to selectedSlot;artworkPicker.launch(arrayOf("image/jpeg","image/png","video/mp4"))},back={openPage(if(staffFromCollections)ScmPage.COLLECTIONS else ScmPage.HOME)},moderation={openPage(ScmPage.CHAT);sub="moderation"},notifications={openPage(ScmPage.SETTINGS);sub="notifications"},onReviewed={receiptSnapshots.invalidate();collectionChanges.value++;if(staffFromCollections||pendingStaffNotice!=null){pendingStaffNotice=null;staffSection="inbox"};scope.launch{refreshApplications(t);refresh()}}){scope.launch{refresh()}}}}
        }
    }
}
}
}
@Composable internal fun GoldEntryFrame(stage:Any? = "setup", footer:(@Composable ColumnScope.()->Unit)?=null,content:@Composable ColumnScope.()->Unit){
    Box(Modifier.fillMaxSize()){
        ScmCityBackground(Modifier.matchParentSize(),animate=stage!="connecting"&&stage!="cached_home"&&stage!="unlock",city=true)
        Column(Modifier.safeDrawingPadding().align(Alignment.TopCenter).widthIn(max=440.dp).fillMaxWidth().fillMaxHeight().padding(horizontal=12.dp,vertical=6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).then(scmReveal(stage)).padding(top=4.dp,bottom=if(footer==null)64.dp else 8.dp),verticalArrangement=Arrangement.spacedBy(6.dp),content=content)
            if(footer!=null) Column(Modifier.fillMaxWidth().padding(horizontal=4.dp,vertical=4.dp),verticalArrangement=Arrangement.spacedBy(6.dp),content=footer)
        }
        ScmWindowEdge(Modifier.matchParentSize())
    }
}
@Composable internal fun GoldAccessRow(icon:Int,title:String,description:String,ready:Boolean?,action:(()->Unit)?=null){
    val body:@Composable ()->Unit={Row(Modifier.fillMaxWidth().background(emeraldFill()).heightIn(min=48.dp).padding(horizontal=10.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        ScmGlyph(icon,Modifier.size(32.dp))
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
            Text(scmTr(title),fontWeight=FontWeight.SemiBold,color=MaterialTheme.colorScheme.onSurface,style=MaterialTheme.typography.titleSmall);Text(scmTr(description),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if(ready==true)ScmReadyMark()
        else if(action!=null)ScmGlyph(R.drawable.ic_scm_arrow)
    }}
    if(action!=null)Surface(onClick=action,modifier=Modifier.fillMaxWidth().border(1.dp,metalEdge(),MaterialTheme.shapes.medium),shape=MaterialTheme.shapes.medium,color=EmeraldBlack,contentColor=Color(0xFFF8F5EB)){body()}
    else ScmCard(Modifier.fillMaxWidth()){body()}
}
@Composable internal fun GoldPermissionRows(onProgress:((Int)->Unit)?=null):Boolean {
    val ctx=LocalContext.current;var tick by remember{mutableIntStateOf(0)}
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){tick++}
    LaunchedEffect(Unit){while(true){delay(1000);tick++}}
    val granted=remember(tick){ScmNotifications.allowed(ctx)}
    val pm=ctx.getSystemService(android.os.PowerManager::class.java)
    val background=remember(tick){pm?.isIgnoringBatteryOptimizations(ctx.packageName)==true}
    val notificationSettings={ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,ctx.packageName));Unit}
    GoldAccessRow(R.drawable.ic_scm_notification,"Уведомления","Сообщения, сборы и обновления",granted){if(Build.VERSION.SDK_INT>=33&&!granted)launcher.launch(Manifest.permission.POST_NOTIFICATIONS)else notificationSettings()}
    val mic=remember(tick){ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==android.content.pm.PackageManager.PERMISSION_GRANTED}
    val camera=remember(tick){ctx.checkSelfPermission(Manifest.permission.CAMERA)==android.content.pm.PackageManager.PERMISSION_GRANTED}
    val appSettings={runCatching{ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+ctx.packageName)))};Unit}
    GoldAccessRow(R.drawable.ic_scm_sound,"Микрофон","Голосовые сообщения и рация",mic){if(mic)appSettings()else launcher.launch(Manifest.permission.RECORD_AUDIO)}
    GoldAccessRow(R.drawable.ic_scm_camera,"Камера","Съёмка фото и видео",camera){if(camera)appSettings()else launcher.launch(Manifest.permission.CAMERA)}
    GoldAccessRow(R.drawable.ic_scm_folder,"Фото и видео","Доступ к выбранным медиа через системный выбор",true)
    GoldAccessRow(R.drawable.ic_scm_folder,"Документы и файлы","Доступ только к выбранным файлам",true)
    val overlay=remember(tick){Settings.canDrawOverlays(ctx)}
    GoldAccessRow(R.drawable.ic_scm_settings,"Поверх других приложений","SCM Overlay",overlay){runCatching{ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+ctx.packageName)))};Unit}
    Text("Микрофон, камера и оверлей необязательны. Если разрешение отклонено, его можно включить в системных настройках.",style=MaterialTheme.typography.bodySmall)
    TextButton(onClick=appSettings){Text("Системные разрешения приложения")}
    GoldAccessRow(R.drawable.ic_scm_battery,"Работа в фоне",if(background)"Ограничение батареи снято" else "Нажмите и разрешите работу в фоне",if(background)true else null){
        val request=Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,Uri.parse("package:"+ctx.packageName))
        if(!background){
            if(runCatching{ctx.startActivity(request)}.isFailure)runCatching{ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))}
        }else runCatching{ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+ctx.packageName)))}
        Unit
    }
    if(!background&&Build.MANUFACTURER.equals("samsung",true))Text(scmTr("Samsung: в настройках батареи добавьте SCM Party в список приложений, которые никогда не переходят в спящий режим."),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    if(Build.VERSION.SDK_INT>=28&&ctx.getSystemService(android.app.ActivityManager::class.java)?.isBackgroundRestricted==true){
        ScmOutline({runCatching{ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+ctx.packageName)))};Unit},Modifier.fillMaxWidth()){Text(scmTr("Снять ограничение фоновой работы"))}
    }
    val delivery=remember(tick){GoldBackgroundDelivery.enabled(ctx)}
    val deliveryStatus=remember(tick){GoldBackgroundDelivery.status(ctx)}
    ScmSettingSwitch("Фоновая доставка",deliveryStatus,delivery){value->GoldBackgroundDelivery.setEnabled(ctx,value);tick++}
    if(delivery&&!GoldBackgroundDelivery.running&&goldVault(ctx).read()!=null&&granted)ScmOutline({GoldBackgroundDelivery.startIfEnabled(ctx);tick++},Modifier.fillMaxWidth()){Text(scmTr("Запустить фоновую доставку"))}
    if(delivery)Text(scmTr("Тихое служебное уведомление поддерживает фоновую доставку. Звук личных сообщений настраивается отдельно."),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
    val sound=remember(tick,granted){val channel=ctx.getSystemService(android.app.NotificationManager::class.java).getNotificationChannel(GoldPush.CHANNEL);granted&&channel!=null&&channel.importance!=android.app.NotificationManager.IMPORTANCE_NONE&&channel.sound!=null}
    GoldAccessRow(R.drawable.ic_scm_sound,"Звуковые оповещения","Звук канала уведомлений",sound){runCatching{ctx.startActivity(GoldPush.channelSettings(ctx))};Unit}
    SideEffect{onProgress?.invoke(2+(if(granted)1 else 0)+(if(background)1 else 0)+(if(sound)1 else 0)+(if(mic)1 else 0)+(if(camera)1 else 0)+(if(overlay)1 else 0))}
    return granted
}
@Composable private fun GoldFirstSecuritySetup(token:String,uid:Long,vault:TokenVault,biometricAvailable:Boolean,onComplete:(Boolean,Boolean)->Unit,onLogout:()->Unit){
    val scope=rememberCoroutineScope()
    var pin by remember{mutableStateOf(false)}
    var biometric by remember{mutableStateOf(false)}
    var trusted by remember(token){mutableStateOf(false)}
    var busy by remember(token){mutableStateOf(false)}
    var error by remember(token){mutableStateOf("")}
    val key=remember{runCatching{ScmTrustedDeviceKey.publicKey()}.getOrNull()}
    LaunchedEffect(token,key){
        if(key==null)return@LaunchedEffect
        try{
            val rows=gold("/auth/device/enroll/list",token).rows("devices")
            trusted=rows.any{it.str("fingerprint")==ScmTrustedDeviceKey.fingerprint()}
            if(trusted)vault.rememberTrusted(uid)
        }catch(e:CancellationException){throw e}catch(e:Exception){error=goldError(e)}
    }
    GoldEntryFrame("first_security"){
        ScmBrandHeader("Вход и безопасность")
        ScmSection("Защитите свой аккаунт","Настройте вход на этом телефоне")
        GoldSecuritySwitch(R.drawable.ic_scm_pin,"PIN-код","Запрашивать код при открытии приложения",pin,{pin=it})
        GoldSecuritySwitch(R.drawable.ic_scm_fingerprint,"Биометрия","Вход по отпечатку пальца или другой биометрии устройства",biometric,{biometric=it},biometricAvailable)
        if(!biometricAvailable)Text("Биометрию можно настроить в Android и включить позже.",style=MaterialTheme.typography.bodySmall)
        ScmCard(Modifier.fillMaxWidth()){
            Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                Text("Доверенное устройство",style=MaterialTheme.typography.titleMedium,color=MaterialTheme.colorScheme.secondary)
                Text("Доверенный телефон позволит вам входить без пароля и подтверждать вход с других устройств. Если телефон больше не нужен, его можно удалить в настройках безопасности.",style=MaterialTheme.typography.bodySmall)
                if(trusted)Text("Этот телефон добавлен в доверенные",color=Color(0xFF81E7A8))
                else ScmButton(onClick={
                    busy=true;error=""
                    scope.launch{
                        try{
                            val publicKey=ScmTrustedDeviceKey.publicKey()
                            val ch=gold("/auth/device/enroll/start",token,json("public_key" to publicKey))
                            require(ch.getLong("uid")==uid && ch.str("purpose")=="enroll")
                            val signature=ScmTrustedDeviceKey.sign(uid,ch.str("generation"),ch.str("purpose"),ch.str("request_id"),ch.str("nonce"))
                            val label=(android.os.Build.MANUFACTURER+" "+android.os.Build.MODEL).trim().take(100).ifBlank{"Android"}
                            val result=gold("/auth/device/enroll/complete",token,json("request_id" to ch.str("request_id"),"public_key" to publicKey,"signature" to signature,"label" to label))
                            require(result.str("status")=="trusted")
                            vault.rememberTrusted(uid);trusted=true
                        }catch(e:CancellationException){throw e}catch(e:Exception){error=if(e is ApiError && e.detail=="device_proof_invalid")"Если у вас уже есть доверенный телефон, подтвердите новое устройство на нём." else goldError(e)}finally{busy=false}
                    }
                },modifier=Modifier.fillMaxWidth(),enabled=!busy && key!=null){Text("Сделать устройство доверенным")}
            }
        }
        if(error.isNotBlank())ScmBanner(error,true)
        ScmButton(onClick={onComplete(pin,biometric)},modifier=Modifier.fillMaxWidth(),enabled=trusted&&!busy){Text("Продолжить")}
        ScmOutline(onLogout,Modifier.fillMaxWidth(),!busy){Text("Войти в другой аккаунт")}
    }
}

@Composable private fun GoldSetup(done:()->Unit){
    val ctx=LocalContext.current
    var allowed by remember{mutableStateOf(ScmNotifications.allowed(ctx))}
    var readiness by remember{mutableIntStateOf(2)}
    GoldEntryFrame(footer={
        ScmButton(done,Modifier.fillMaxWidth(),allowed){Text(scmTr("Продолжить"),fontWeight=FontWeight.Bold);Spacer(Modifier.width(8.dp));Icon(painterResource(R.drawable.ic_scm_arrow),null,Modifier.size(18.dp))}
        Text(scmTr("Разрешения: ")+"$readiness из 8",Modifier.fillMaxWidth(),textAlign=TextAlign.Center,color=if(allowed)Color(0xFF81E7A8)else GoldLight,style=MaterialTheme.typography.labelMedium)
        val progress by androidx.compose.animation.core.animateFloatAsState(readiness/8f, androidx.compose.animation.core.tween(if(LocalScmMotion.current)280 else 0), label="setupProgress")
        LinearProgressIndicator(progress={progress},modifier=Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)),color=Color(0xFF58DB83),trackColor=Color(0xFF233D2B))
    }){
        ScmBrandHeader("Первоначальная настройка")
        Text(scmTr("Для корректной работы приложения предоставьте необходимые разрешения"),Modifier.fillMaxWidth(),textAlign=TextAlign.Center,color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
        val ready=GoldPermissionRows{readiness=it}
        SideEffect{allowed=ready}
    }
}
@Composable private fun GoldBalance(data:JSONObject?,failure:String="",stacked:Boolean=false){
    val balance=data?.takeIf{it.has("balance")&&!it.isNull("balance")}?.let{java.text.NumberFormat.getIntegerInstance(java.util.Locale("ru","RU")).format(it.optLong("balance"))}?:if(failure.isBlank())"Загрузка…" else "Недоступно"
    val passes=data?.optJSONArray("passes")?.length()?.toString()?:if(failure.isBlank())"Загрузка…" else "Недоступно"
    BoxWithConstraints(Modifier.fillMaxWidth()){
        val compact=stacked||maxWidth<280.dp||LocalDensity.current.fontScale>1.3f
        if(compact)Column(verticalArrangement=Arrangement.spacedBy(8.dp)){GoldMetric("Баллы",balance,R.drawable.ic_scm_coins,Modifier.fillMaxWidth());GoldMetric("Пропуска",passes,R.drawable.ic_scm_ticket,Modifier.fillMaxWidth())}
        else Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){GoldMetric("Баллы",balance,R.drawable.ic_scm_coins,Modifier.weight(1f));GoldMetric("Пропуска",passes,R.drawable.ic_scm_ticket,Modifier.weight(1f))}
    }
    if(failure.isNotBlank())ScmBanner(if(data!=null)"Последние полученные данные. Обновление временно недоступно." else failure,true)
}
@Composable private fun GoldMetric(label:String,value:String,icon:Int,modifier:Modifier){ScmCard(modifier){Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){if(label=="Баллы")Text("E",color=MaterialTheme.colorScheme.secondary,style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)else ScmGlyph(icon,Modifier.size(27.dp));Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){Text(scmTr(label),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant);Text(value,style=MaterialTheme.typography.titleMedium,color=MaterialTheme.colorScheme.onSurface,fontWeight=FontWeight.Bold)}}}}
internal fun roundRecruitmentFull(row:JSONObject):Boolean {
    if(!row.optBoolean("open"))return false
    val roles=row.optJSONArray("available_roles")
    if(roles!=null)return roles.length()==0
    val cap=row.optJSONObject("capacity")?:return false
    val dealer=cap.optJSONObject("dealer")?:return false
    val sponsor=cap.optJSONObject("sponsor")?:return false
    val guest=cap.optJSONObject("guest")?:return false
    val tickets=cap.optJSONObject("ticket")
    if(listOf(dealer,sponsor,guest).any{!it.has("free")||it.isNull("free")})return false
    val dealerUnavailable=dealer.optInt("free")<=0||(tickets?.has("free")==true&&!tickets.isNull("free")&&tickets.optInt("free")<=0)
    return dealerUnavailable&&sponsor.optInt("free")<=0&&(guest.optInt("free")<=0||row.str("guest_mode")=="none")
}

@Composable internal fun GoldRound(row:JSONObject,token:String?=null,open:()->Unit){
    GoldRoundDashboardCard(row,token,false,open)
}
@Composable private fun GoldRoundLine(icon:Int,text:String){
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){ScmGlyph(icon,Modifier.size(16.dp));Text(scmTr(text),Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)}
}
@Composable internal fun GoldRoundSummary(row:JSONObject){
    val cap=row.optJSONObject("capacity")
    val active=row.optBoolean("open")
    val diamondsOnly=diamondOnlyRound(row)
    val roles=listOf(Triple("dealer","Дилеры",R.drawable.ic_scm_crown),Triple("sponsor","Спонсоры",R.drawable.ic_scm_diamond),Triple("guest","Гости",R.drawable.ic_scm_guests)).filter{roundRoleEnabled(row,it.first)}
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        ScmGoldMedallion(R.drawable.ic_scm_calendar,diameter=40)
        Column(Modifier.weight(1f)){Text(scmTr("Сбор №")+"${row.optInt("slot")}",fontWeight=FontWeight.Bold,color=GoldLight,style=MaterialTheme.typography.titleMedium);Text(scmTr(if(row.optInt("slot")==1)"Дневной" else "Вечерний"),style=MaterialTheme.typography.bodySmall)}
        ScmRoundStatus(active,roundRecruitmentFull(row))
    }
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        ScmGlyph(R.drawable.ic_scm_calendar);Text(scmTr("Начало: ")+"${row.str("time").ifBlank{scmTr("Не назначено")}}",style=MaterialTheme.typography.bodyMedium)
    }
    if(active && cap!=null){
        val counters=roles.mapNotNull{cap.optJSONObject(it.first)}
        if(counters.size==roles.size&&counters.all{it.has("occupied")&&it.has("limit")}){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){ScmGlyph(R.drawable.ic_scm_guests);Text(scmTr("Занято мест: ")+"${counters.sumOf{it.optInt("occupied")}} / ${counters.sumOf{it.optInt("limit")}}",style=MaterialTheme.typography.bodyMedium)}
        }
        if(counters.size==roles.size&&counters.all{it.has("confirmed")&&!it.isNull("confirmed")&&it.has("pending")&&!it.isNull("pending")}){
            Text("Подтверждено: ${counters.sumOf{it.optInt("confirmed")}} · На проверке: ${counters.sumOf{it.optInt("pending")}}",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val mode=when(row.str("guest_mode")){"e","legacy"->"За ебалы";"random"->"Рандомайзер";"none"->"Без гостей";else->"Не указан"}
        if(diamondsOnly){GoldRoundLine(R.drawable.ic_scm_diamond,"Сбор за алмазы");Text(diamondMinimumLabel(row),color=GoldLight,fontWeight=FontWeight.Bold)}else Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){ScmGlyph(R.drawable.ic_scm_settings);Text(scmTr("Режим гостей: ")+"$mode",style=MaterialTheme.typography.bodySmall)}
        HorizontalDivider(color=GoldMid.copy(alpha=.3f))
        Text(scmTr("Свободные места"),color=GoldLight,style=MaterialTheme.typography.labelLarge)
        roles.forEach{(key,label,icon)->
            val counter=cap.optJSONObject(key)
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                ScmGlyph(icon)
                ScmCapacity(label,counter?.takeIf{it.has("occupied")}?.optInt("occupied"),counter?.takeIf{it.has("limit")}?.optInt("limit"),Modifier.weight(1f))
                Text(counter?.takeIf{it.has("free")}?.optInt("free")?.toString()?:"—",color=GoldLight,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleMedium)
            }
        }
        if(!diamondsOnly)cap.optJSONObject("ticket")?.takeIf{it.has("free")}?.let{Text(scmTr("Осталось билетов: ")+"${it.optInt("free")} из ${it.optInt("limit")}",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)}
    }else if(active)Text(scmTr("Данные о местах пока недоступны"),style=MaterialTheme.typography.bodySmall)
}
@Composable private fun GoldRoundGrid(rows:List<JSONObject>,token:String,open:(Int)->Unit){
    if(rows.isEmpty()) ScmBanner("Данные сборов пока недоступны")
    BoxWithConstraints(Modifier.fillMaxWidth()){
        val wide=maxWidth>=680.dp && LocalDensity.current.fontScale<=1.2f
        if(wide) Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
            rows.forEach{r->Column(Modifier.weight(1f)){GoldRound(r,token){open(r.optInt("slot"))}}}
        }else Column(verticalArrangement=Arrangement.spacedBy(10.dp)){rows.forEach{r->GoldRound(r,token){open(r.optInt("slot"))}}}
    }
}

@Composable internal fun GoldAuthContent(busy:Boolean,error:String,challengeCode:String?,onEnter:()->Unit,onReset:()->Unit){
    val authMotion=LocalScmMotion.current&&androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState().value==androidx.lifecycle.Lifecycle.State.RESUMED
    val entrance=remember{androidx.compose.animation.core.Animatable(if(authMotion)0f else 1f)}
    var entranceConsumed by remember{mutableStateOf(false)}
    LaunchedEffect(authMotion){
        if(!authMotion||entranceConsumed){entranceConsumed=true;entrance.snapTo(1f)}
        else{entranceConsumed=true;entrance.animateTo(1f,androidx.compose.animation.core.tween(650))}
    }
    Box(Modifier.fillMaxWidth().graphicsLayer{
        alpha=entrance.value
        translationY=(1f-entrance.value)*8.dp.toPx()
    },contentAlignment=Alignment.Center){
        ScmHeroMark(R.drawable.ic_scm_telegram)
    }
    Text(scmTr("Вход через Telegram"),Modifier.fillMaxWidth(),textAlign=TextAlign.Center,color=MaterialTheme.colorScheme.onSurface,fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.titleLarge)
    ScmCard(Modifier.fillMaxWidth()){
        Column(Modifier.padding(horizontal=12.dp,vertical=9.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
            for((index,entry) in listOf(R.drawable.ic_scm_profile to "Авторизация через SCM Bot",R.drawable.ic_scm_coins to "Проверка регистрации",R.drawable.ic_scm_staff to "Определение вашей роли",R.drawable.ic_scm_refresh to "Загрузка профиля и данных").withIndex()){
                val (icon,label)=entry
                val rowProgress=remember{androidx.compose.animation.core.Animatable(if(authMotion)0f else 1f)}
                var rowConsumed by remember{mutableStateOf(false)}
                LaunchedEffect(authMotion){
                    if(!authMotion||rowConsumed){rowConsumed=true;rowProgress.snapTo(1f)}
                    else{rowConsumed=true;kotlinx.coroutines.delay(100L+index*90L);rowProgress.animateTo(1f,androidx.compose.animation.core.tween(350))}
                }
                Row(Modifier.graphicsLayer{alpha=rowProgress.value;translationY=(1f-rowProgress.value)*6.dp.toPx()},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){ScmGlyph(icon);Text(scmTr(label),Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)}
            }
        }
    }
    if(challengeCode!=null){
        ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
            Text(scmTr("Код подтверждения"),style=MaterialTheme.typography.labelMedium,color=GoldLight)
            Text(challengeCode,style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
            Text(scmTr("Подтвердите вход в SCM Bot и вернитесь сюда."),style=MaterialTheme.typography.bodySmall)
        }}
    }
    ScmButton(onEnter,Modifier.fillMaxWidth(),!busy){
        if(busy){CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp,color=Color(0xFFD4CBA7));Spacer(Modifier.width(8.dp))}
        Text(if(busy)scmTr("Подключение…") else scmTr("Войти через Telegram"),fontWeight=FontWeight.Bold)
    }
    if(error.isNotBlank())ScmBanner(error,true)
    ScmCard(Modifier.fillMaxWidth()){Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
        ScmGlyph(R.drawable.ic_scm_info);Text(scmTr("Доступ только для зарегистрированных пользователей SCM Bot"),Modifier.weight(1f),color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
    }}
    if(challengeCode!=null)ScmOutline(onReset,Modifier.fillMaxWidth(),!busy){Text(scmTr("Начать заново"))}
}

@Composable private fun GoldSecuritySwitch(icon:Int,title:String,subtitle:String,checked:Boolean,onChange:(Boolean)->Unit,enabled:Boolean=true){
    ScmCard(Modifier.fillMaxWidth()){
        Row(Modifier.padding(horizontal=10.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
            ScmGlyph(icon,Modifier.size(28.dp))
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                Text(title,fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.titleSmall)
                Text(subtitle,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ScmLivingSwitch(checked,onChange,enabled=enabled)
        }
    }
}

@Composable private fun GoldPinCells(value:String,onChange:(String)->Unit,label:String,tag:String,enabled:Boolean,focus:FocusRequester){
    val colors=MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){
        Text(label,style=MaterialTheme.typography.titleSmall,textAlign=TextAlign.Center)
        Row(Modifier.widthIn(max=232.dp).fillMaxWidth().testTag(tag).semantics{contentDescription=label},horizontalArrangement=Arrangement.spacedBy(8.dp)){
            repeat(4){i->
                val filled=i<value.length
                val motion=LocalScmMotion.current&&androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState().value==androidx.lifecycle.Lifecycle.State.RESUMED
                val crystal by androidx.compose.animation.core.animateFloatAsState(if(filled)1f else 0f,androidx.compose.animation.core.tween(if(motion&&filled)180 else 0),label="pinCrystal")
                Box(Modifier.weight(1f).aspectRatio(1.25f).clip(RoundedCornerShape(12.dp)).background(colors.surfaceVariant.copy(alpha=.65f)).border(if(i==value.length)2.dp else 1.dp,colors.secondary.copy(alpha=if(i<=value.length)1f else .38f),RoundedCornerShape(12.dp)),contentAlignment=Alignment.Center){
                    if(filled)Box(Modifier.size(11.dp).graphicsLayer{val p=if(motion)crystal else 1f;scaleX=.65f+.35f*p;scaleY=scaleX;rotationZ=45f;alpha=.5f+.5f*p}.clip(RoundedCornerShape(3.dp)).background(colors.secondary))
                }
            }
        }
        Column(Modifier.widthIn(max=280.dp).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(5.dp)){
            listOf(listOf("1","2","3"),listOf("4","5","6"),listOf("7","8","9"),listOf("","0","delete")).forEach{keys->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(7.dp)){
                    keys.forEach{key->
                        if(key.isEmpty())Spacer(Modifier.weight(1f))
                        else ScmOutline(onClick={if(key=="delete")onChange(value.dropLast(1))else if(value.length<4)onChange(value+key)},modifier=Modifier.weight(1f).heightIn(min=48.dp).testTag("scm_pin_key_"+key),enabled=enabled&&(key=="delete"&&value.isNotEmpty()||key!="delete"&&value.length<4)){
                            if(key=="delete")Icon(painterResource(R.drawable.ic_scm_delete),"Удалить цифру",Modifier.size(20.dp))else Text(key,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable internal fun GoldStaffUnlock(identity:StaffIdentity,pending:Boolean,message:String,hasPin:Boolean,biometric:Boolean,deviceSecure:Boolean,foreground:Boolean,submitPin:(StaffIdentity,String,Boolean)->Unit,pinEnabled:Boolean=true,authenticate:(StaffIdentity,Boolean)->Unit){
    var attempted by remember(identity){mutableStateOf(false)}
    var showPin by remember(identity){mutableStateOf(pinEnabled&&(!biometric||!hasPin))}
    var pin by remember(identity,hasPin){mutableStateOf("")}
    var confirm by remember(identity,hasPin){mutableStateOf("")}
    var repeatStep by remember(identity,hasPin){mutableStateOf(false)}
    val pinFocus=remember{FocusRequester()}
    val confirmFocus=remember{FocusRequester()}
    LaunchedEffect(identity,foreground,biometric,hasPin){
        if(foreground&&biometric&&(!pinEnabled||hasPin)&&!attempted&&!pending){attempted=true;authenticate(identity,false)}
    }
    LaunchedEffect(message){if(message.isNotBlank()){showPin=true;pin="";confirm="";repeatStep=false}}
    Box(Modifier.fillMaxWidth().padding(top=8.dp,bottom=8.dp),contentAlignment=Alignment.Center){
        ScmCard(Modifier.widthIn(max=400.dp).fillMaxWidth()){
            Column(Modifier.padding(16.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
                ScmGlyph(R.drawable.ic_scm_lock,Modifier.size(44.dp))
                Text(if(hasPin||!pinEnabled)"Вход в SCM Party" else "Создайте PIN-код",style=MaterialTheme.typography.titleLarge,color=MaterialTheme.colorScheme.secondary,textAlign=TextAlign.Center,fontWeight=FontWeight.Bold)
                if(biometric&&(!pinEnabled||hasPin)){
                    Box(Modifier.size(70.dp).clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceVariant).border(1.dp,MaterialTheme.colorScheme.secondary,RoundedCornerShape(22.dp)).clickable(enabled=!pending){authenticate(identity,false)},contentAlignment=Alignment.Center){
                        ScmGlyph(R.drawable.ic_scm_fingerprint,Modifier.size(46.dp))
                    }
                    Text(scmTr("Прислоните палец"),color=MaterialTheme.colorScheme.secondary,style=MaterialTheme.typography.titleSmall)
                    if(pinEnabled&&!showPin)ScmOutline({showPin=true},Modifier.fillMaxWidth(),!pending){Text(scmTr("Ввести PIN"))}
                }
                if(pinEnabled&&showPin){
                    if(!hasPin)Text(if(repeatStep)"Шаг 2 из 2" else "Шаг 1 из 2 · 4 цифры",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    if(!repeatStep||hasPin){
                        GoldPinCells(pin,{v->pin=v;if(v.length==4&&!pending){if(hasPin){submitPin(identity,v,false);pin=""}else{confirm="";repeatStep=true}}},"Введите PIN-код","scm_pin_input",!pending,pinFocus)
                    }else{
                        Text("PIN-код введён  • • • •",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        GoldPinCells(confirm,{confirm=it},"Повторите PIN-код","scm_pin_confirm",!pending,confirmFocus)
                        if(confirm.length==4&&confirm!=pin)Text("PIN-коды не совпадают",color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.bodySmall)
                        ScmButton({val value=pin;pin="";confirm="";repeatStep=false;submitPin(identity,value,true)},Modifier.fillMaxWidth(),!pending&&validStaffPin(pin)&&pin==confirm){Text("Создать PIN-код")}
                        TextButton(onClick={pin="";confirm="";repeatStep=false},enabled=!pending){Text("Изменить PIN-код")}
                    }
                }
                if(!pinEnabled&&deviceSecure)ScmOutline({authenticate(identity,true)},Modifier.fillMaxWidth(),!pending){Text("Защита устройства")}
                if(pending)LinearProgressIndicator(Modifier.fillMaxWidth())
                if(message.isNotBlank())ScmBanner(message,true)
                if(!hasPin&&pinEnabled)Text("Отключить PIN-код и биометрию можно в разделе: Настройки → Вход и безопасность.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant,textAlign=TextAlign.Center)
            }
        }
    }
}

@Composable internal fun GoldVerifiedContent(name:String,role:String,wallet:JSONObject?,walletError:String="",onEnter:()->Unit){
    ScmHeroMark(R.drawable.ic_scm_check,true)
    Text(scmTr("Авторизация выполнена!"),Modifier.fillMaxWidth(),textAlign=TextAlign.Center,color=GoldLight,fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleLarge)
    Text(scmTr("Профиль загружен:"),Modifier.fillMaxWidth(),textAlign=TextAlign.Center,color=MaterialTheme.colorScheme.onSurfaceVariant)
    val balance=wallet?.takeIf{it.has("balance")&&!it.isNull("balance")}?.let{java.text.NumberFormat.getIntegerInstance(java.util.Locale("ru","RU")).format(it.optLong("balance"))+" Е"}?:if(walletError.isBlank())"Загрузка…" else "Недоступно"
    val passes=wallet?.optJSONArray("passes")?.length()?.let{"$it шт."}?:if(walletError.isBlank())"Загрузка…" else "Недоступно"
    listOf(Triple(R.drawable.ic_scm_profile,"Игрок",name.ifBlank{"—"}),Triple(R.drawable.ic_scm_crown,"Роль",role),Triple(R.drawable.ic_scm_coins,"Ебалы",balance),Triple(R.drawable.ic_scm_ticket,"Пропуски",passes)).forEach{(icon,label,value)->
        ScmCard(Modifier.fillMaxWidth()){
            Row(Modifier.padding(horizontal=12.dp,vertical=9.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                ScmGlyph(icon,Modifier.size(24.dp))
                Text("$label: $value",Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium)
            }
        }
    }
    if(walletError.isNotBlank())ScmBanner("Не удалось обновить баланс. Данные можно повторно загрузить после входа.",true)
    ScmButton(onEnter,Modifier.fillMaxWidth()){Text(scmTr("Войти в приложение"),fontWeight=FontWeight.Bold)}
}


@Composable private fun GoldDeviceRequestPrompt(token:String){
    var request by remember(token){mutableStateOf<JSONObject?>(null)}
    var hidden by remember(token){mutableStateOf(setOf<String>())}
    var code by remember(token){mutableStateOf("")}
    var until by remember(token){mutableLongStateOf(0L)}
    var deadline by remember(token){mutableLongStateOf(0L)}
    var remaining by remember(token){mutableLongStateOf(-1L)}
    var busy by remember(token){mutableStateOf(false)}
    var error by remember(token){mutableStateOf("")}
    val scope=rememberCoroutineScope()
    LaunchedEffect(token){
        while(true){
            try{
                val fingerprint=ScmTrustedDeviceKey.fingerprint()
                val devices=gold("/auth/device/enroll/list",token).optJSONArray("devices")
                val trusted=devices!=null&&(0 until devices.length()).any{devices.optJSONObject(it)?.str("fingerprint")==fingerprint}
                val rows=if(trusted)gold("/auth/security/pending",token).optJSONArray("requests") else null
                val active=(0 until (rows?.length()?:0)).mapNotNull{rows?.optJSONObject(it)}
                hidden=hidden.intersect(active.map{it.str("request_id")}.toSet())
                val next=active.firstOrNull{it.str("request_id") !in hidden && (!it.optBoolean("code_issued")||it.str("request_id")==request?.str("request_id"))}
                if(busy && next?.str("request_id")!=request?.str("request_id")){delay(1000);continue}
                if(next?.str("request_id")!=request?.str("request_id")){code="";error="";until=0L}
                deadline=next?.takeIf{it.has("expires_in")}?.let{android.os.SystemClock.elapsedRealtime()+it.optLong("expires_in").coerceIn(0L,300L)*1000L}?:0L
                request=next
            }catch(e:CancellationException){throw e}catch(_:Exception){request=null;code="";until=0L}
            delay(10000)
        }
    }
    val item=request?:return
    val rid=item.str("request_id")
    if(rid.isBlank()||rid in hidden)return
    LaunchedEffect(rid,deadline){
        remaining=-1L
        if(deadline>0L){
            while(true){
                remaining=((deadline-android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L)+999L)/1000L
                if(remaining==0L){code="";hidden=hidden+rid;break}
                delay(250L)
            }
        }
    }
    LaunchedEffect(rid,until){
        if(until>0){delay((until-android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L));code="";hidden=hidden+rid}
    }
    ScmDialog(onDismissRequest={if(!busy){hidden=hidden+rid;code=""}},title={Text("SCM Security")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Новое устройство запрашивает доступ")
            Text(item.optString("device_label").ifBlank{"Новый телефон"})
            Text("Название сообщено новым устройством и не подтверждает его подлинность.",style=MaterialTheme.typography.bodySmall)
            if(remaining>=0L)Text("Осталось: ${remaining/60}:${(remaining%60).toString().padStart(2,'0')}")
            if(code.isNotBlank())Text("Защитный код: $code",style=MaterialTheme.typography.titleLarge)
            Text("Подтверждайте только собственный вход. Никому не сообщайте код.")
            if(error.isNotBlank())Text(error,color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={
        if(code.isBlank()&&!item.optBoolean("code_issued"))ScmButton(onClick={
            busy=true;error=""
            scope.launch{
                try{
                    val key=ScmTrustedDeviceKey.publicKey()
                    val ch=gold("/auth/security/approval_challenge",token,json("public_key" to key))
                    val sig=ScmTrustedDeviceKey.sign(ch.getLong("uid"),ch.str("generation"),ch.str("purpose"),ch.str("request_id"),ch.str("nonce"))
                    val result=gold("/auth/security/issue",token,json("request_id" to rid,"approval_challenge_id" to ch.str("request_id"),"public_key" to key,"signature" to sig))
                    if(request?.str("request_id")==rid){code=result.str("code");until=android.os.SystemClock.elapsedRealtime()+result.optLong("expires_in").coerceIn(0L,300L)*1000L}
                }catch(e:CancellationException){throw e}catch(e:Exception){error=passwordError(e)}finally{busy=false}
            }
        },enabled=!busy&&remaining!=0L){Text("Добавить устройство")}
    },dismissButton={
        Column{
            TextButton(onClick={
                busy=true;error=""
                scope.launch{
                    try{
                        val key=ScmTrustedDeviceKey.publicKey()
                        val ch=gold("/auth/security/approval_challenge",token,json("public_key" to key))
                        val sig=ScmTrustedDeviceKey.sign(ch.getLong("uid"),ch.str("generation"),ch.str("purpose"),ch.str("request_id"),ch.str("nonce"))
                        val result=gold("/auth/security/deny",token,json("request_id" to rid,"approval_challenge_id" to ch.str("request_id"),"public_key" to key,"signature" to sig))
                        require(result.str("status")=="denied")
                        if(request?.str("request_id")==rid){hidden=hidden+rid;request=null;code="";until=0L}
                    }catch(e:CancellationException){throw e}catch(e:Exception){error=passwordError(e)}finally{busy=false}
                }
            },enabled=!busy){Text("Отклонить запрос")}
            TextButton(onClick={hidden=hidden+rid;code=""},enabled=!busy){Text("Закрыть")}
        }
    })
}

@Composable private fun NoirSettingRow(title:String,subtitle:String,art:Int,onClick:()->Unit){
    Column(Modifier.fillMaxWidth()){
        Row(Modifier.fillMaxWidth().clickable(onClick=onClick).heightIn(min=76.dp).padding(horizontal=6.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(16.dp)){
            Image(painterResource(art),contentDescription=null,modifier=Modifier.size(46.dp))
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)){
                Text(scmTr(title),style=MaterialTheme.typography.titleMedium,color=Color(0xFFF1E8D7))
                Text(scmTr(subtitle),style=MaterialTheme.typography.bodySmall,color=Color(0xFF9AB4A5))
            }
            Text("›",style=MaterialTheme.typography.headlineSmall,color=Color(0xFFD8B77A))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Transparent,Color(0x889B8150),Color.Transparent))))
    }
}

@Composable internal fun ScmCategorySounds(staff:Boolean){
    val ctx=LocalContext.current
    var tick by remember{mutableIntStateOf(0)}
    Column(Modifier.fillMaxWidth().padding(8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
        var previewRingtone by remember{mutableStateOf<android.media.Ringtone?>(null)}
        var previewJob by remember{mutableStateOf<kotlinx.coroutines.Job?>(null)}
        val previewScope=rememberCoroutineScope()
        DisposableEffect(Unit){onDispose{previewJob?.cancel();previewRingtone?.stop()}}
        var expanded by remember{mutableStateOf(false)}
        LaunchedEffect(expanded){if(!expanded){previewJob?.cancel();previewRingtone?.stop();previewRingtone=null}}
        ScmOutline({expanded=!expanded},Modifier.fillMaxWidth()){Text(scmTr(if(expanded)"Скрыть категории" else "Звук и вибрация по категориям"))}
        if(expanded){
            LaunchedEffect(Unit){GoldPush.channels(ctx)}
            val manager=ctx.getSystemService(android.app.NotificationManager::class.java)
            var selectedSound by remember{mutableStateOf<String?>(null)}
            var confirmSoundReset by remember{mutableStateOf(false)}
            ScmOutline({confirmSoundReset=true},Modifier.fillMaxWidth()){Text(scmTr("Восстановить все фирменные мелодии"))}
            if(confirmSoundReset)AlertDialog(onDismissRequest={confirmSoundReset=false},title={Text("Восстановить мелодии SCM?")},text={Text("Все индивидуальные звуки будут заменены фирменными. Системные ограничения уведомлений сохраняются по возможности.")},confirmButton={TextButton(onClick={previewJob?.cancel();previewRingtone?.stop();previewRingtone=null;GoldPush.soundCategories().keys.forEach{GoldPush.resetSound(ctx,it)};tick++;confirmSoundReset=false}){Text("Восстановить")}},dismissButton={TextButton(onClick={confirmSoundReset=false}){Text("Отмена")}})
            GoldPush.soundCategories().filterKeys{staff||it!="staff_receipt"}.forEach{(kind,label)->
                val channel=remember(tick,kind){manager.getNotificationChannel(GoldPush.categoryChannel(ctx,kind))}
                val enabled=channel!=null&&channel.importance!=android.app.NotificationManager.IMPORTANCE_NONE
                val detail=if(!enabled)"Отключено" else (if(channel?.sound!=null)"Звук включён" else "Без звука")+" · "+(if(channel?.shouldVibrate()==true)"Вибрация" else "Без вибрации")
                NoirSettingRow(label,detail,R.drawable.scm_city_notification){previewJob?.cancel();previewRingtone?.stop();previewRingtone=null;selectedSound=if(selectedSound==kind)null else kind}
                if(selectedSound==kind){
                ScmOutline({runCatching{ctx.startActivity(GoldPush.channelSettings(ctx,kind))}},Modifier.fillMaxWidth()){Text(scmTr("Изменить звук и вибрацию"))}
                ScmOutline({previewJob?.cancel();previewRingtone?.stop();previewRingtone=null;GoldPush.resetSound(ctx,kind);tick++},Modifier.fillMaxWidth()){Text(scmTr("Вернуть фирменную мелодию"))}
                val privacy=remember(tick,kind){GoldPush.privacy(ctx,kind)}
                val modes=if(kind=="security")listOf(0,2,3) else listOf(0,1,2,3)
                val labels=listOf("Общая настройка","Полный текст","Без содержимого","Скрыть")
                ScmOutline({GoldPush.setPrivacy(ctx,kind,modes[(modes.indexOf(privacy)+1)%modes.size]);tick++},Modifier.fillMaxWidth()){Text(scmTr("Экран блокировки")+": "+scmTr(labels[privacy]))}
                ScmOutline({
                    previewJob?.cancel()
                    previewRingtone?.stop()
                    previewRingtone=null
                    channel?.sound?.let{uri->
                        runCatching{
                            val ringtone=android.media.RingtoneManager.getRingtone(ctx,uri)
                            ringtone?.let{tone->
                                previewRingtone=tone
                                tone.play()
                                previewJob=previewScope.launch{delay(5000);tone.stop();if(previewRingtone===tone)previewRingtone=null}
                            }
                        }
                    }
                },Modifier.fillMaxWidth()){Text(scmTr("Прослушать мелодию"))}
                ScmOutline({previewJob?.cancel();previewRingtone?.stop();previewRingtone=null;GoldPush.test(ctx,kind,preview=false)},Modifier.fillMaxWidth()){Text(scmTr("Проверить уведомление и вибрацию"))}
                }
            }
        }
    }
}

/** Drag preview uses existing styles; only the released selection is persisted. */
@Composable private fun ScmThemeDrag(style:ScmStyle,onSelect:(ScmStyle)->Unit){
    val styles=ScmStyle.values().toList()
    var preview by remember(style){mutableIntStateOf(styles.indexOf(style).coerceAtLeast(0))}
    var dragging by remember{mutableStateOf(false)}
    val selected=styles[preview]
    val haptic=androidx.compose.ui.platform.LocalHapticFeedback.current
    val motion=LocalScmMotion.current
    val selectLatest by rememberUpdatedState(onSelect)
    fun name(item:ScmStyle)=when(item.name){"WHITE"->"Светлая";"EMERALD"->"Изумрудная";"VIOLET"->"Фиолетовая";"LIQUID_GLASS"->"Жидкое стекло";"DARK","BLACK"->"Тёмная";else->item.name}
    fun glyph(item:ScmStyle)=when(item.name){"WHITE"->"☀";"EMERALD"->"◇";"VIOLET"->"✦";"LIQUID_GLASS"->"◈";else->"☾"}
    val position by androidx.compose.animation.core.animateFloatAsState(preview.toFloat(),if(motion)androidx.compose.animation.core.spring() else androidx.compose.animation.core.snap(),label="lensPosition")
    val stretch by androidx.compose.animation.core.animateFloatAsState(if(motion&&dragging)1.12f else 1f,if(motion)androidx.compose.animation.core.spring() else androidx.compose.animation.core.snap(),label="lensStretch")
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally){
        BoxWithConstraints(Modifier.fillMaxWidth().height(72.dp)){
            val slot=maxWidth/styles.size
            val shape=RoundedCornerShape(40.dp)
            Box(Modifier.fillMaxWidth().height(56.dp).align(Alignment.Center).clip(shape).background(selected.panel).border(1.dp,selected.accent.copy(alpha=.55f),shape))
            Box(Modifier.offset(x=slot*position).width(slot).height(64.dp).align(Alignment.CenterStart).graphicsLayer{scaleX=stretch;scaleY=stretch}.padding(horizontal=3.dp).clip(shape).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(selected.accent.copy(alpha=.55f),selected.accent.copy(alpha=.12f),selected.accent.copy(alpha=.38f)))).border(1.5.dp,selected.accent,shape))
            Row(Modifier.fillMaxSize(),verticalAlignment=Alignment.CenterVertically){
                styles.forEachIndexed{i,item->
                    Box(Modifier.weight(1f).fillMaxHeight().semantics{contentDescription=name(item)}.clickable{preview=i;selectLatest(item)},contentAlignment=Alignment.Center){
                        Text(glyph(item),color=if(i==preview)selected.text else item.accent,style=MaterialTheme.typography.headlineSmall)
                    }
                }
            }
            Box(Modifier.fillMaxSize().pointerInput(styles){
                detectHorizontalDragGestures(onDragStart={dragging=true},onDragCancel={dragging=false;preview=styles.indexOf(style).coerceAtLeast(0)},onDragEnd={dragging=false;selectLatest(styles[preview])}){change,_->
                    change.consume()
                    val next=(change.position.x/size.width*styles.size).toInt().coerceIn(0,styles.lastIndex)
                    if(next!=preview){preview=next;haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)}
                }
            })
        }
        Text(name(selected),color=MaterialTheme.colorScheme.onSurface,style=MaterialTheme.typography.labelLarge)
    }
}

internal val LocalScmFontPercent=compositionLocalOf{100}
internal val LocalScmFontChange=compositionLocalOf<(Int)->Unit>{{}}
@Composable private fun ScmFontSettings(){
    val percent=LocalScmFontPercent.current
    val change=LocalScmFontChange.current
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Text("Размер текста",Modifier.weight(1f))
        Text("$percent%")
    }
    Row(verticalAlignment=Alignment.CenterVertically){
        Text("А",style=MaterialTheme.typography.labelSmall)
        Slider(value=percent.toFloat(),onValueChange={change((kotlin.math.round(it/5f)*5).toInt())},valueRange=90f..115f,steps=4,modifier=Modifier.weight(1f))
        Text("А",style=MaterialTheme.typography.headlineSmall)
    }
    Text("Пример текста SCM Party",style=MaterialTheme.typography.bodyLarge)
    TextButton(onClick={change(100)}){Text("По умолчанию")}
}
