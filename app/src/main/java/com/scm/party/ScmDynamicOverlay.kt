package com.scm.party

import android.Manifest
import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.content.res.ColorStateList
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.*
import android.widget.*
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import org.json.JSONObject
import java.util.UUID
import kotlin.math.abs

/** User-started overlay. Three independent touchable windows; never covers the entire game. */
@SuppressLint("SetTextI18n","ClickableViewAccessibility")
internal class ScmDynamicOverlay:Service(){
    companion object{@Volatile var running=false;private set}
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private lateinit var wm:WindowManager
    private val prefs by lazy{getSharedPreferences("scm_dynamic_overlay",MODE_PRIVATE)}
    private var token=""
    private var actor=0L
    private var role="user"
    private var verified=false
    private var engine:ScmPttEngine?=null
    private var authJob:Job?=null
    private var dataJob:Job?=null
    private var chatLiveJob:Job?=null
    private var chatSocketActive=false
    private var lastChatRefresh=0L
    private var handle:DockTab?=null
    private var handleParams:WindowManager.LayoutParams?=null
    private var panel:LinearLayout?=null
    private var panelParams:WindowManager.LayoutParams?=null
    private var ptt:ImageView?=null
    private var speakerBadge:TextView?=null
    private var badgeParams:WindowManager.LayoutParams?=null
    private var badgeHide:Job?=null
    private var closingPanel:View?=null
    private var pttParams:WindowManager.LayoutParams?=null
    private var edge="top"
    private var along=.5f
    private var px=.88f
    private var py=.72f
    private var tab="radio"
    private var expanded=false
    private var openRequested=false
    private var dockOnly=false
    private var bubbleX=.5f
    private var bubbleY=.04f
    private var editPosition=false
    private var pttFixJob:Job?=null
    private var cancelPttGesture:(()->Unit)?=null
    private var volume=75
    private var size=42
    private var alphaPercent=90
    private var panelAlpha=100
    private var gestureWidth=0
    private var gestureHeight=0
    private var bubbleSize=48
    private var bubbleAlpha=75
    private var panelWidth=100
    private var panelHeight=100
    private var expectedRound=""
    private var mutedTarget=""
    private var slot=1
    private var roster:JSONObject?=null
    private var applications:List<JSONObject>?=null
    private var applicationFilter=0
    private var messages=emptyList<JSONObject>()
    private var messageInput:EditText?=null
    private var chatMessagesView:LinearLayout?=null
    private var chatDraft=""
    private var sendingChat=false
    private var pendingChatBody=""
    private var pendingChatKey=""
    private var chatSendButton:View?=null
    private var error=""
    private var hiding=false
    private var restoreExpanded=false
    private var viewportJob:Job?=null
    private var viewportSignature=""
    private var loadedPositionKey=""
    private val displayManager by lazy{getSystemService(android.hardware.display.DisplayManager::class.java)}
    private var speakerStatus:TextView?=null
    private var scrollPosition=0
    private var renderedTab=""
    private var renderedTest=false
    private var renderedRadioKey=""
    private var pttStyleKey=""
    private var panelRevision=0L
    private var connectionLabel:TextView?=null
    private var bodyScroll:ScrollView?=null
    private var adjustingVolume=false
    private var deferredRadioRender=false
    private val gold=0xFFFFD24D.toInt()
    private val emerald=0xFF00D06A.toInt()
    private val ink=0xFF0A160D.toInt()
    private val textColor=0xFFF0E9D7.toInt()
    private val dim=0xFF93A99B.toInt()
    private val staff get()=verified&&isStaffRole(role)
    private fun dp(value:Int)=(value*resources.displayMetrics.density+.5f).toInt()
    private fun orientationKey():String{val(w,h)=metrics();return (if(w>h)"landscape" else "portrait")+(if(w/resources.displayMetrics.density>=600f)"_wide" else "_compact")}
    private fun positionKey(key:String)="${actor}_${orientationKey()}_${key}"
    private fun loadPosition(){
        val next=orientationKey()
        if(loadedPositionKey==next)return
        // The first visit to a new Fold posture inherits the last visible dock.
        edge=prefs.getString(positionKey("edge"),edge)?.takeIf{it in listOf("top","bottom","left","right")}?:edge
        along=prefs.getFloat(positionKey("along"),along).coerceIn(0f,1f)
        px=prefs.getFloat(positionKey("px"),px).coerceIn(0f,1f)
        py=prefs.getFloat(positionKey("py"),py).coerceIn(0f,1f)
        bubbleX=prefs.getFloat(positionKey("bubble_x"),bubbleX).coerceIn(0f,1f)
        bubbleY=prefs.getFloat(positionKey("bubble_y"),bubbleY).coerceIn(0f,1f)
        loadedPositionKey=next
    }
    private fun savePosition(){prefs.edit().putString(positionKey("edge"),edge).putFloat(positionKey("along"),along).putFloat(positionKey("px"),px).putFloat(positionKey("py"),py).putFloat(positionKey("bubble_x"),bubbleX).putFloat(positionKey("bubble_y"),bubbleY).apply()}
    private fun store(){prefs.edit().putInt("volume_$actor",volume).putInt("size_$actor",size).putInt("alpha_$actor",alphaPercent).putInt("gesture_width_$actor",gestureWidth).putInt("gesture_height_$actor",gestureHeight).putInt("bubble_size_$actor",bubbleSize).putInt("bubble_alpha_$actor",bubbleAlpha).putInt("panel_alpha_$actor",panelAlpha).putInt("panel_width_$actor",panelWidth).putInt("panel_height_$actor",panelHeight).apply()}
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onCreate(){super.onCreate();running=true;wm=getSystemService(WindowManager::class.java);val filter=IntentFilter().apply{addAction(Intent.ACTION_SCREEN_OFF);addAction(Intent.ACTION_SCREEN_ON);addAction(Intent.ACTION_USER_PRESENT)}
        displayManager.registerDisplayListener(displayListener,android.os.Handler(android.os.Looper.getMainLooper()))
        if(Build.VERSION.SDK_INT>=33)registerReceiver(screen,filter,Context.RECEIVER_NOT_EXPORTED)else @Suppress("DEPRECATION") registerReceiver(screen,filter)
    }
    private val displayListener=object:android.hardware.display.DisplayManager.DisplayListener{
        override fun onDisplayAdded(id:Int){scheduleViewport()}
        override fun onDisplayRemoved(id:Int){scheduleViewport()}
        override fun onDisplayChanged(id:Int){if(id==android.view.Display.DEFAULT_DISPLAY||id==handle?.display?.displayId)scheduleViewport()}
    }
    private fun scheduleViewport(){
        viewportJob?.cancel()
        viewportJob=scope.launch{
            // The cover and inner display can report successive intermediate sizes.
            delay(100)
            restoreWindows()
            relayoutViewport()
            delay(250)
            restoreWindows()
            relayoutViewport()
            // Some foldable display transitions settle after the initial callbacks.
            delay(650)
            restoreWindows()
            relayoutViewport()
        }
    }
    private fun relayoutViewport(){
        if(hiding||actor<=0||!valid())return
        val b=safeBounds()
        val signature=b.toString()+":"+resources.displayMetrics.densityDpi+":"+resources.configuration.fontScale
        if(signature==viewportSignature)return
        val oldWidth=panelParams?.width?:handleParams?.width?:0
        viewportSignature=signature
        // Cancel pending as well as active transmission before changing the input surface.
        cancelPttGesture?.invoke()
        engine?.up()
        adjustingVolume=false;deferredRadioRender=false
        loadPosition()
        if(edge in listOf("left","right"))dockOnly=false
        dockHandle();positionPanel();placePtt()
        if(expanded){
            render()
            if(getSharedPreferences("scm_appearance",MODE_PRIVATE).getBoolean("motion",true)){
                panel?.apply{
                    animate().cancel()
                    translationX=0f;translationY=0f
                    scaleX=.92f;scaleY=.92f
                    rotation=if((panelParams?.width?:0)>=oldWidth)-3f else 3f
                    alpha=.82f
                    animate().scaleX(1f).scaleY(1f).rotation(0f).alpha(1f)
                        .setDuration(320L).setInterpolator(android.view.animation.DecelerateInterpolator()).start()
                }
            }
        }
    }
    private fun restoreWindows(){
        if(!hiding)return
        if(!valid()){stopSelf();return}
        if(!getSystemService(android.os.PowerManager::class.java).isInteractive||getSystemService(KeyguardManager::class.java).isKeyguardLocked)return
        hiding=false;viewportSignature="";loadPosition();showWindows()
        if(restoreExpanded||openRequested){restoreExpanded=false;openRequested=false;openPanel()}
    }
    private val screen=object:BroadcastReceiver(){
        override fun onReceive(context:Context?,intent:Intent?){
            when(intent?.action){
                Intent.ACTION_SCREEN_OFF->{
                    if(!hiding)restoreExpanded=expanded
                    engine?.cancelTest();engine?.up();hiding=true;removeWindows()
                }
                Intent.ACTION_SCREEN_ON,Intent.ACTION_USER_PRESENT->{restoreWindows();scheduleViewport()}
            }
        }
    }
    private fun valid()=token.isNotBlank()&&goldVault(this).read()==token&&Settings.canDrawOverlays(this)
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action=="stop"){stopSelf();return START_NOT_STICKY}
        if(intent?.action=="open")openRequested=true
        if(engine!=null||authJob?.isActive==true){
            if(openRequested&&engine!=null&&!hiding){openRequested=false;if(expanded){dockOnly=false;positionPanel();render()}else openPanel()}
            if(intent?.action=="show_roster"&&staff&&intent.getLongExtra("actor",0)==actor){
                val requested=intent.getIntExtra("slot",0)
                if(requested in 1..2){panelRevision++;slot=requested;expectedRound=intent.getStringExtra("round").orEmpty();tab="roster";roster=null;dockOnly=false;if(!hiding){if(expanded){positionPanel();render()}else openPanel();scope.launch{loadData(waitForLock=true)}}}
            }
            return START_NOT_STICKY
        }
        token=goldVault(this).read().orEmpty()
        if(!valid()||ContextCompat.checkSelfPermission(this,Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){stopSelf();return START_NOT_STICKY}
        val nm=getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("scm_dynamic","SCM · Игровой оверлей и рация",NotificationManager.IMPORTANCE_LOW))
        val stop=PendingIntent.getService(this,891,Intent(this,ScmDynamicOverlay::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notice=Notification.Builder(this,"scm_dynamic").setSmallIcon(R.drawable.ic_scm_notification).setContentTitle("SCM Dynamic Overlay").setContentText("Рация · управление игровым оверлеем").setOngoing(true).setVisibility(Notification.VISIBILITY_SECRET).addAction(Notification.Action.Builder(null,"Закрыть",stop).build()).build()
        try{if(Build.VERSION.SDK_INT>=29)startForeground(891,notice,ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)else startForeground(891,notice)}catch(_:Exception){stopSelf();return START_NOT_STICKY}
        authJob=scope.launch{
            while(isActive&&valid()){
                try{
                    val identity=goldAction(token,"chat","profile")
                    val uid=identity.optLong("uid")
                    if(uid<=0||actor!=0L&&actor!=uid){stopSelf();return@launch}
                    val initial=actor==0L
                    val nextRole=identity.str("role")
                    val changedRole=role!=nextRole||!verified
                    actor=uid;role=nextRole;verified=true
                    if(!staff){chatDraft="";roster=null;applications=null;messages=emptyList();if(tab in listOf("chat","roster","applications"))tab="radio"}
                    if(initial){
                        volume=prefs.getInt("volume_$actor",75).coerceIn(0,100);size=prefs.getInt("size_$actor",42).coerceIn(32,64);alphaPercent=prefs.getInt("alpha_$actor",90).coerceIn(25,100);gestureWidth=prefs.getInt("gesture_width_$actor",0).coerceIn(0,100);gestureHeight=prefs.getInt("gesture_height_$actor",0).coerceIn(0,95);bubbleSize=prefs.getInt("bubble_size_$actor",48).coerceIn(32,80);bubbleAlpha=prefs.getInt("bubble_alpha_$actor",75).coerceIn(25,100);panelAlpha=prefs.getInt("panel_alpha_$actor",100).coerceIn(65,100);panelWidth=prefs.getInt("panel_width_$actor",100).coerceIn(70,100);panelHeight=prefs.getInt("panel_height_$actor",100).coerceIn(70,100);loadPosition()
                        engine=ScmPttEngine(this@ScmDynamicOverlay,token,scope,::radioChanged){stopSelf()}.also{it.volume(volume)}
                        showWindows();engine?.connect();if(openRequested&&!hiding){openRequested=false;openPanel()}
                    }else if(changedRole&&expanded)render()
                }catch(e:CancellationException){throw e}catch(e:ApiError){if(e.status==401||e.status==403){stopSelf();return@launch};restrict()}catch(_:Exception){restrict()}
                delay(30000)
            }
            stopSelf()
        }
        dataJob=scope.launch{
            while(isActive){delay(2000);if(!valid()){stopSelf();break};if(hiding)restoreWindows();if(expanded&&!dockOnly&&staff&&tab in listOf("roster","chat","applications")){
                if(tab=="chat"&&chatSocketActive&&android.os.SystemClock.elapsedRealtime()-lastChatRefresh<12000L)continue
                if(tab!="chat"){delay(2000);if(!expanded||dockOnly||!staff)continue}
                loadData()
            }}
        }
        return START_NOT_STICKY
    }
    private fun restrict(){cancelPttGesture?.invoke();engine?.up();panelRevision++;chatLiveJob?.cancel();chatLiveJob=null;chatSocketActive=false;pendingChatBody="";pendingChatKey="";verified=false;role="user";chatDraft="";messageInput=null;roster=null;applications=null;messages=emptyList();if(tab in listOf("chat","roster","applications"))tab="radio";if(expanded)render()}
    private fun safeBounds():Rect{
        if(Build.VERSION.SDK_INT>=30){
            val m=wm.currentWindowMetrics
            val i=m.windowInsets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            return Rect(m.bounds.left+i.left,m.bounds.top+i.top,m.bounds.right-i.right,m.bounds.bottom-i.bottom)
        }
        @Suppress("DEPRECATION") val dm=android.util.DisplayMetrics().also{wm.defaultDisplay.getMetrics(it)}
        return Rect(0,0,dm.widthPixels,dm.heightPixels)
    }
    private fun metrics():Pair<Int,Int>{val b=safeBounds();return b.width().coerceAtLeast(1) to b.height().coerceAtLeast(1)}
    private inner class DockTab:View(this@ScmDynamicOverlay){
        private val logo=ContextCompat.getDrawable(this@ScmDynamicOverlay,R.drawable.scm_logo)?.mutate()
        override fun onDraw(canvas:Canvas){
            super.onDraw(canvas)
            val radius=minOf(width,height)/2f
            val clip=android.graphics.Path().apply{addCircle(width/2f,height/2f,radius,android.graphics.Path.Direction.CW)}
            canvas.save()
            canvas.clipPath(clip)
            logo?.setBounds(0,0,width,height)
            logo?.draw(canvas)
            canvas.restore()
        }
    }
    private inner class VoiceMeter:View(this@ScmDynamicOverlay){
        private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=emerald;strokeCap=Paint.Cap.ROUND}
        override fun onDraw(canvas:Canvas){
            super.onDraw(canvas)
            val level=engine?.voiceLevel()?:0f
            val factors=floatArrayOf(.35f,.7f,1f,.72f,.42f)
            paint.strokeWidth=dp(2).toFloat()
            for(i in factors.indices){
                val x=width*(i+1)/6f
                val half=height*(.06f+level*factors[i]*.39f)
                canvas.drawLine(x,height/2f-half,x,height/2f+half,paint)
            }
            if(isAttachedToWindow&&isShown)postInvalidateDelayed(65)
        }
    }
    private fun dockShape():GradientDrawable{
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(0xFF1E392A.toInt(),0xFF091710.toInt())).apply{shape=GradientDrawable.OVAL;setStroke(dp(1),gold)}
    }
    private fun layoutParams(w:Int,h:Int,focusable:Boolean=false)=WindowManager.LayoutParams(w,h,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or (if(focusable)0 else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE),PixelFormat.TRANSLUCENT).apply{gravity=Gravity.TOP or Gravity.LEFT;softInputMode=WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE;if(Build.VERSION.SDK_INT>=30){setFitInsetsTypes(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout());setFitInsetsIgnoringVisibility(false)}}
    private fun shape(color:Int=ink,r:Int=12,stroke:Int=gold)=GradientDrawable().apply{setColor(color);cornerRadius=dp(r).toFloat();setStroke(dp(1),stroke)}
    private fun label(s:String,size:Float=13f,color:Int=textColor)=TextView(this).apply{text=s;textSize=size;setTextColor(color);includeFontPadding=false;setPadding(dp(5),dp(4),dp(5),dp(4))}
    private fun button(s:String,action:()->Unit)=Button(this).apply{text=s;textSize=12f;isAllCaps=false;minHeight=dp(34);minimumHeight=dp(34);minWidth=0;minimumWidth=0;setTextColor(gold);setPadding(dp(7),dp(3),dp(7),dp(3));background=android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x336DDEA6),shape(0xFF152A20.toInt(),9,0xFF345443.toInt()),null);setOnClickListener{action()}}
    private fun iconAction(res:Int,description:String,action:()->Unit)=iconView(res,34,gold).apply{
        contentDescription=description;isClickable=true;isFocusable=true;setPadding(dp(9),dp(9),dp(9),dp(9));background=android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x336DDEA6),shape(0xFF17251C.toInt(),10,0xFF506044.toInt()),null);setOnClickListener{action()}
    }
    private fun row()=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
    private fun column()=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
    private fun iconView(res:Int,size:Int,color:Int)=ImageView(this).apply{setImageResource(res);imageTintList=ColorStateList.valueOf(color);scaleType=ImageView.ScaleType.FIT_CENTER;layoutParams=LinearLayout.LayoutParams(dp(size),dp(size))}
    private fun panelBackground():GradientDrawable{
        val alpha=(255*panelAlpha/100).coerceIn(0,255)
        return GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf((alpha shl 24) or 0x102B18,(alpha shl 24) or 0x070E09)).apply{cornerRadius=dp(16).toFloat();setStroke(dp(1),gold)}
    }
    private fun space(parent:LinearLayout,height:Int=5){parent.addView(View(this),LinearLayout.LayoutParams(-1,dp(height)))}
    private fun divider(parent:LinearLayout){parent.addView(View(this).apply{setBackgroundColor(0xFF355141.toInt())},LinearLayout.LayoutParams(-1,dp(1)).apply{topMargin=dp(5);bottomMargin=dp(5)})}
    private fun navItem(key:String,name:String,stacked:Boolean=false):LinearLayout{
        val selected=tab==key;val tint=if(selected)0xFFE5FFE9.toInt() else textColor
        val res=when(key){"radio"->R.drawable.ic_scm_radio_signal;"roster"->R.drawable.ic_scm_guests;"applications"->R.drawable.ic_scm_receipt;"chat"->R.drawable.ic_scm_chat;"identity"->R.drawable.ic_scm_moderation;else->R.drawable.ic_scm_settings}
        return row().apply{
            gravity=Gravity.CENTER;orientation=if(stacked)LinearLayout.VERTICAL else LinearLayout.HORIZONTAL;setPadding(dp(3),dp(3),dp(3),dp(3));background=if(selected)GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(0xFF148B3D.toInt(),0xFF064B22.toInt())).apply{cornerRadius=dp(9).toFloat();setStroke(dp(1),emerald)}else shape(0xFF101D15.toInt(),9,0xFF29382D.toInt());contentDescription=name;isSelected=selected;isClickable=true;isFocusable=true
            addView(iconView(res,if(stacked)18 else 17,if(selected)0xFF94FFBA.toInt() else gold));addView(label(name,10f,tint).apply{gravity=Gravity.CENTER;setPadding(if(stacked)0 else dp(3),if(stacked)dp(1) else 0,0,0);maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END})
            setOnClickListener{select(key)}
        }
    }
    private fun place(view:View?,p:WindowManager.LayoutParams?){if(view!=null&&p!=null)runCatching{wm.updateViewLayout(view,p)}}
    private fun add(view:View,p:WindowManager.LayoutParams){
        try{wm.addView(view,p)}catch(e:Exception){
            android.util.Log.w("SCM_OVERLAY","Window attach failed during display transition",e)
            if(!valid()){stopSelf();return}
            scope.launch{
                if(!hiding)restoreExpanded=expanded
                hiding=true;engine?.up();removeWindows();delay(350);restoreWindows()
            }
        }
    }
    private fun showWindows(){
        if(hiding||!valid()||actor<=0)return
        viewportSignature=safeBounds().toString()+":"+resources.displayMetrics.densityDpi+":"+resources.configuration.fontScale
        if(handle==null){
            handle=DockTab().apply{alpha=.75f;contentDescription="Развернуть или переместить оверлей SCM"}
            handleParams=layoutParams(dp(52),dp(52));dockHandle();add(handle!!,handleParams!!)
            var sx=0f;var sy=0f;var moving=false
            handle!!.setOnTouchListener{v,e->when(e.actionMasked){
                MotionEvent.ACTION_DOWN->{sx=e.rawX;sy=e.rawY;moving=false;true}
                MotionEvent.ACTION_MOVE->{if(abs(e.rawX-sx)+abs(e.rawY-sy)>dp(8))moving=true;if(moving){val(w,h)=metrics();val bounds=safeBounds();bubbleX=((e.rawX-bounds.left)/w).coerceIn(0f,1f);bubbleY=((e.rawY-bounds.top)/h).coerceIn(0f,1f);dockHandle();positionPanel();placePtt()};true}
                MotionEvent.ACTION_UP->{if(moving)savePosition()else{v.performClick();if(expanded&&dockOnly){dockOnly=false;positionPanel();render();scope.launch{loadData(waitForLock=true)}}else if(expanded)closePanel(true)else openPanel()};true}
                MotionEvent.ACTION_CANCEL->{savePosition();true}
                else->false
            }}
        }
        if(ptt==null){
            ptt=ImageView(this).apply{scaleType=ImageView.ScaleType.FIT_CENTER;setImageResource(R.drawable.ic_scm_radio_mic);setPadding(dp(10),dp(10),dp(10),dp(10));contentDescription="Удерживайте для передачи голоса";background=shape(ink,50,emerald)}
            pttParams=layoutParams(dp(size),dp(size));placePtt();add(ptt!!,pttParams!!)
            var startX=0f;var startY=0f;var originX=0f;var originY=0f
            var dragging=false;var pressed=false
            var talkJob:Job?=null
            cancelPttGesture={pressed=false;dragging=false;talkJob?.cancel();talkJob=null;engine?.up()}
            val slop=android.view.ViewConfiguration.get(this).scaledTouchSlop
            ptt!!.setOnTouchListener{v,e->when(e.actionMasked){
                MotionEvent.ACTION_DOWN->{
                    talkJob?.cancel();engine?.up()
                    startX=e.rawX;startY=e.rawY;originX=px;originY=py
                    dragging=editPosition;pressed=true
                    if(!dragging&&pttFixJob?.isActive!=true)talkJob=scope.launch{
                        delay(450)
                        if(pressed&&!dragging&&ptt===v&&!hiding)engine?.down()
                    }
                    true
                }
                MotionEvent.ACTION_MOVE->{
                    if(!pressed)return@setOnTouchListener true
                    if(!dragging&&(abs(e.rawX-startX)>slop||abs(e.rawY-startY)>slop)){
                        dragging=true;talkJob?.cancel();engine?.up()
                    }
                    if(dragging){
                        val(w,h)=metrics()
                        px=(originX+(e.rawX-startX)/w).coerceIn(0f,1f)
                        py=(originY+(e.rawY-startY)/h).coerceIn(0f,1f)
                        placePtt()
                    }
                    true
                }
                MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{
                    val wasPressed=pressed
                    pressed=false;talkJob?.cancel();engine?.up()
                    if(dragging&&wasPressed){
                        savePosition()
                        pttFixJob?.cancel()
                        pttFixJob=scope.launch{delay(2000);if(ptt===v)radioChanged()}
                    }else if(wasPressed&&e.actionMasked==MotionEvent.ACTION_UP)v.performClick()
                    dragging=false;true
                }
                MotionEvent.ACTION_POINTER_DOWN->{cancelPttGesture?.invoke();true}
                else->true
            }}

        }
        radioChanged()
    }
    private fun dockHandle(){
        val p=handleParams?:return;val(w,h)=metrics()
        val d=dp(bubbleSize).coerceAtMost(minOf(w,h))
        p.x=(w*bubbleX-d/2).toInt().coerceIn(0,w-d);p.y=(h*bubbleY-d/2).toInt().coerceIn(0,h-d);p.width=d;p.height=d
        handle?.apply{alpha=bubbleAlpha/100f;invalidate()};place(handle,p)
    }
    private fun placePtt(){
        val p=pttParams?:return;val(w,h)=metrics()
        val d=dp(size).coerceAtMost(minOf(w,h))
        p.width=d;p.height=d
        fun x(v:Float)=(w*v-d/2).toInt().coerceIn(0,w-d)
        fun y(v:Float)=(h*v-d/2).toInt().coerceIn(0,h-d)
        val candidates=listOf(x(px) to y(py),x(.94f) to y(.75f),x(.06f) to y(.75f),x(.94f) to y(.2f),x(.06f) to y(.2f),x(.5f) to y(.96f),x(.5f) to y(.04f))
        val blocked=listOfNotNull(handleParams,panelParams).map{Rect(it.x,it.y,it.x+it.width,it.y+it.height)}
        val chosen=candidates.firstOrNull{(a,b)->blocked.none{Rect.intersects(it,Rect(a,b,a+d,b+d))}}
        p.x=chosen?.first?:x(px);p.y=chosen?.second?:y(py)
        ptt?.alpha=alphaPercent/100f;ptt?.visibility=if(chosen==null&&expanded)View.INVISIBLE else View.VISIBLE
        place(ptt,p);positionBadge()
    }
    private fun positionBadge(){
        val b=badgeParams?:return;val p=pttParams?:return;val(w,h)=metrics()
        b.width=minOf(dp(180),w);b.height=dp(32).coerceAtMost(h)
        b.x=(p.x+p.width/2-b.width/2).coerceIn(0,w-b.width)
        b.y=if(p.y>=b.height+dp(6))p.y-b.height-dp(6) else (p.y+p.height+dp(6)).coerceAtMost(h-b.height)
        place(speakerBadge,b)
    }
    private fun removeBadge(){badgeHide?.cancel();speakerBadge?.let{runCatching{wm.removeViewImmediate(it)}};speakerBadge=null;badgeParams=null}
    private fun updateBadge(){
        if(expanded||hiding){removeBadge();return}
        val e=engine?:return
        val value=if(e.testMode)e.testStatus else if(e.speaker.isNotBlank())"Говорит: "+e.speaker else ""
        if(value.isBlank()){
            if(speakerBadge!=null&&badgeHide?.isActive!=true)badgeHide=scope.launch{delay(1200);speakerBadge?.let{runCatching{wm.removeViewImmediate(it)}};speakerBadge=null;badgeParams=null}
            return
        }
        badgeHide?.cancel()
        if(speakerBadge==null){
            speakerBadge=label(value,11f,emerald).apply{gravity=Gravity.CENTER;maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END;background=shape(0xF5102017.toInt(),12,emerald)}
            badgeParams=layoutParams(dp(180),dp(32)).apply{flags=flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE}
            positionBadge();add(speakerBadge!!,badgeParams!!)
        }else speakerBadge?.text=value
    }
    private fun radioChanged(){
        val e=engine
        val color=when{e?.testMode==true->gold;e==null||!e.connected||!e.mic->dim;e.speakerId==e.ownId&&e.ownId.isNotBlank()->gold;e.speakerId.isNotBlank()->0xFFEB7772.toInt();else->emerald}
        ptt?.apply{
            val styleKey="$color:$alphaPercent:"+resources.displayMetrics.densityDpi+":"+System.identityHashCode(this)
            if(pttStyleKey!=styleKey){
                pttStyleKey=styleKey
                background=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(0xFF244C37.toInt(),0xFF071710.toInt())).apply{shape=GradientDrawable.OVAL;setStroke(dp(2),color)}
                imageTintList=ColorStateList.valueOf(color)
                alpha=alphaPercent/100f
            }
            contentDescription=if(editPosition)"Переместить микрофон" else if(e?.testMode==true)e.testStatus else if(e?.speaker?.isNotBlank()==true)"Говорит: "+e.speaker else "Удерживайте для передачи голоса"
        }
        speakerStatus?.text=if(e?.speaker?.isNotBlank()==true)"Говорит: "+e.speaker else e?.status.orEmpty()
        connectionLabel?.apply{text=if(e?.connected==true)"● Рация онлайн" else "○ Рация офлайн";setTextColor(if(e?.connected==true)emerald else dim)}
        updateBadge()
        val memberKey=e?.members?.sortedBy{it.str("user_id")}?.map{m->listOf(m.str("user_id"),m.str("name"),m.str("role"),m.optBoolean("mic_enabled",true),m.optLong("muted_until")>System.currentTimeMillis()/1000)}
        val key=listOf(e?.connected,e?.status,e?.active,e?.speakerId,e?.mic,e?.sound,e?.testMode,e?.testStatus,memberKey).joinToString("|")
        if(expanded&&!dockOnly&&tab=="radio"&&key!=renderedRadioKey){renderedRadioKey=key;if(adjustingVolume)deferredRadioRender=true else render()}
    }
    private inner class ResizePanel:LinearLayout(this@ScmDynamicOverlay){
        private var resizing=false
        private var startX=0f
        private var startY=0f
        private var startW=0
        private var startH=0
        override fun dispatchTouchEvent(event:MotionEvent):Boolean{
            if(event.actionMasked==MotionEvent.ACTION_POINTER_DOWN&&event.pointerCount==2&&!resizing){
                val cancel=MotionEvent.obtain(event)
                cancel.action=MotionEvent.ACTION_CANCEL
                super.dispatchTouchEvent(cancel);cancel.recycle()
                resizing=true
                startX=abs(event.getX(0)-event.getX(1))
                startY=abs(event.getY(0)-event.getY(1))
                startW=panelParams?.width?:width
                startH=panelParams?.height?:height
                return true
            }
            if(resizing){
                if(event.actionMasked==MotionEvent.ACTION_MOVE&&event.pointerCount==2){
                    val(w,h)=metrics()
                    val dx=abs(event.getX(0)-event.getX(1))-startX
                    val dy=abs(event.getY(0)-event.getY(1))-startY
                    gestureWidth=((startW+dx)/w*100).toInt().coerceIn(35,100)
                    gestureHeight=((startH+dy)/h*100).toInt().coerceIn(25,95)
                    positionPanel()
                }
                if(event.actionMasked==MotionEvent.ACTION_UP||event.actionMasked==MotionEvent.ACTION_CANCEL){
                    resizing=false;store();render()
                }
                return true
            }
            return super.dispatchTouchEvent(event)
        }
    }
    private fun openPanel(compactDock:Boolean=false){
        if(!valid()||panel!=null)return
        closingPanel?.let{it.animate().cancel();runCatching{wm.removeViewImmediate(it)}};closingPanel=null
        val root=ResizePanel().apply{orientation=LinearLayout.VERTICAL;background=panelBackground();setPadding(dp(9),dp(9),dp(9),dp(9));clipChildren=true;clipToPadding=true}
        panelRevision++;panel=root;expanded=true;dockOnly=false;removeBadge();handle?.invalidate();panelParams=layoutParams(dp(300),dp(350),staff&&tab=="chat");positionPanel();render();add(root,panelParams!!)
        root.translationX=when(edge){"left"->-dp(40).toFloat();"right"->dp(40).toFloat();else->0f};root.translationY=when(edge){"top"->-dp(40).toFloat();"bottom"->dp(40).toFloat();else->0f}
        root.alpha=0f;root.animate().alpha(1f).translationX(0f).translationY(0f).setDuration(180).start()
        if(!dockOnly)scope.launch{loadData(waitForLock=true)}
    }
    private fun positionPanel(){
        val p=panelParams?:return;val(w,h)=metrics()
        val b=handleParams?:return
        val gap=dp(7)
        val compact=w/resources.displayMetrics.density<600f&&h>=w
        val pw=(if(gestureWidth>0)w*gestureWidth/100 else dp(if(compact)365 else 560)*panelWidth/100).coerceIn(1,w)
        val desired=(if(gestureHeight>0)h*gestureHeight/100 else minOf(dp(420),(h*.67f).toInt())*panelHeight/100).coerceAtLeast(1)
        val above=(b.y-gap).coerceAtLeast(0)
        val below=(h-b.y-b.height-gap).coerceAtLeast(0)
        val down=below>=above
        val ph=desired.coerceAtMost(if(gestureHeight>0)h else maxOf(above,below).coerceAtLeast(1))
        p.width=pw;p.height=ph;p.x=(b.x+b.width/2-pw/2).coerceIn(0,w-pw)
        p.y=(if(down)b.y+b.height+gap else b.y-gap-ph).coerceIn(0,h-ph)
        panel?.background=panelBackground()
        p.flags=WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or (if(staff&&tab=="chat"&&!dockOnly)0 else WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
        place(panel,p);placePtt()
    }
    private fun closePanel(animate:Boolean=false){
        adjustingVolume=false;deferredRadioRender=false
        chatLiveJob?.cancel();chatLiveJob=null;chatSocketActive=false
        val old=panel?:return;panelRevision++;if(staff)chatDraft=messageInput?.text?.toString()?:chatDraft;chatMessagesView=null;chatSendButton=null;expanded=false;dockOnly=false;panel=null;panelParams=null;messageInput=null;bodyScroll=null;speakerStatus=null;connectionLabel=null;renderedTab="";renderedRadioKey="";scrollPosition=0;mutedTarget="";roster=null;applications=null;messages=emptyList()
        handle?.invalidate();placePtt();updateBadge()
        if(animate){closingPanel=old;old.animate().alpha(0f).translationX(if(edge=="left")-dp(35).toFloat() else if(edge=="right")dp(35).toFloat() else 0f).translationY(if(edge=="top")-dp(35).toFloat() else if(edge=="bottom")dp(35).toFloat() else 0f).setDuration(150).withEndAction{runCatching{wm.removeViewImmediate(old)};if(closingPanel===old)closingPanel=null}.start()}else runCatching{wm.removeViewImmediate(old)}
    }
    private fun select(name:String){if(name in listOf("chat","roster","applications")&&!staff)return;panelRevision++;chatLiveJob?.cancel();chatLiveJob=null;chatSocketActive=false;if(name!="radio")engine?.cancelTest();dockOnly=false;tab=name;error="";scrollPosition=0;mutedTarget="";positionPanel();render();scope.launch{loadData(waitForLock=true)}}
    private fun render(){
        val window=panel?:return
        if(!staff&&tab in listOf("chat","roster","applications"))tab="radio"
        val oldInput=messageInput
        val hadFocus=oldInput?.hasFocus()==true
        if(staff)chatDraft=oldInput?.text?.toString()?:chatDraft
        val cursor=oldInput?.selectionStart?:chatDraft.length
        val draft=if(staff)chatDraft else ""
        val testing=engine?.testMode==true
        if(renderedTab==tab&&renderedTest==testing)scrollPosition=bodyScroll?.scrollY?:scrollPosition else scrollPosition=0
        renderedTab=tab;renderedTest=testing
        window.removeAllViews();messageInput=null;chatMessagesView=null;chatSendButton=null
        val density=resources.displayMetrics.density
        val fontScale=resources.configuration.fontScale.coerceAtLeast(1f)
        val panelW=panelParams?.width?:dp(300)
        val panelH=panelParams?.height?:dp(350)
        val widthDp=(panelW/density).toInt()
        val heightDp=(panelH/density).toInt()
        val whole=ScmOverlayGeometry.scrollWholePanel(heightDp,fontScale)&&!dockOnly
        val outer=if(whole)ScrollView(this).apply{isFillViewport=false;isVerticalScrollBarEnabled=true}else null
        val root=if(outer!=null)column().also{outer.addView(it);window.addView(outer,LinearLayout.LayoutParams(-1,0,1f))}else window
        val top=row()
        val availableWidth=panelW
        top.addView(iconView(R.drawable.ic_scm_crown,32,gold).apply{background=shape(0xFF14251A.toInt(),9,gold);setPadding(dp(5),dp(5),dp(5),dp(5))})
        val title=column();title.addView(label("SCM Party",15f,gold).apply{typeface=Typeface.DEFAULT_BOLD;maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END})
        if(widthDp>=440*fontScale&&!dockOnly)title.addView(label("Игровой оверлей",10f,dim))
        connectionLabel=label(if(engine?.connected==true)"● Рация онлайн" else "○ Рация офлайн",10f,if(engine?.connected==true)emerald else dim).apply{maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END}
        if(widthDp<440*fontScale)title.addView(connectionLabel!!)
        top.addView(title,LinearLayout.LayoutParams(0,-2,1f))
        if(widthDp>=440*fontScale)top.addView(connectionLabel!!)
        top.addView(iconAction(R.drawable.ic_scm_settings,"Настройки оверлея"){select("settings")})
        top.addView(button("Выход"){stopSelf()}.apply{contentDescription="Закрыть оверлей полностью";setTextColor(0xFFFFB4AC.toInt())})
        top.addView(iconAction(R.drawable.ic_scm_overlay_close,"Свернуть оверлей"){closePanel(true)})
        root.addView(top);divider(root)
        val nav=column()
        val tabs=mutableListOf("radio" to "Рация")
        if(staff){tabs.add("roster" to "Сборы");tabs.add("applications" to "Заявки")}
        tabs.add("identity" to "Авторизация")
        if(staff)tabs.add("chat" to "Чат")
        run{
            val navRows=ScmOverlayGeometry.navigationRows(widthDp,heightDp,tabs.size,fontScale,dockOnly)
            val splitRows=navRows==2
            if(splitRows){
                tabs.chunked((tabs.size+1)/2).forEach{group->
                    val strip=row()
                    group.forEach{(key,name)->strip.addView(navItem(key,name,true),LinearLayout.LayoutParams(0,dp((42*fontScale).toInt()),1f).apply{rightMargin=dp(3)})}
                    nav.addView(strip);space(nav,3)
                }
            }else{
                val strip=row()
                val horizontal=HorizontalScrollView(this).apply{isHorizontalScrollBarEnabled=false;isFillViewport=true}
                var active:View?=null
                tabs.forEach{(key,name)->
                    val item=navItem(key,name,!dockOnly)
                    if(key==tab)active=item
                    strip.addView(item,if(navRows==1&&!dockOnly)LinearLayout.LayoutParams(0,dp((42*fontScale).toInt()),1f) else LinearLayout.LayoutParams(dp((if(dockOnly)112*fontScale else 96*fontScale).toInt()),dp((42*fontScale).toInt())))
                }
                horizontal.addView(strip);nav.addView(horizontal)
                horizontal.post{active?.let{horizontal.scrollTo((it.left-horizontal.width/2+it.width/2).coerceAtLeast(0),0)}}
            }
        }
        if(dockOnly){root.addView(nav);bodyScroll=null;speakerStatus=null;return}
        val area=column()
        root.addView(nav);space(root,5)
        val sc=outer?:ScrollView(this).apply{isFillViewport=false;clipToPadding=true;isVerticalScrollBarEnabled=true}
        bodyScroll=sc
        if(whole)root.addView(area)else{sc.addView(area);root.addView(sc,LinearLayout.LayoutParams(-1,0,1f))}
        val pinRadio=!whole&&ScmOverlayGeometry.pinRadioControls(heightDp,fontScale,ScmOverlayGeometry.splitRadioControls(widthDp,fontScale))
        if(error.isNotBlank())area.addView(label(error,12f,0xFFFFB4AC.toInt()))
        when(tab){
            "radio"->{renderRadio(area);if(!pinRadio)renderRadioControls(area)}
            "settings"->renderSettings(area)
            "themes"->renderThemes(area)
            "identity"->renderIdentity(area)
            "roster"->if(staff)renderRoster(area)
            "applications"->if(staff)renderApplications(area)
            "chat"->if(staff){renderChatMessages(area);val composer=column();renderChatComposer(composer,draft);if(!whole&&heightDp>=260*fontScale)root.addView(composer)else area.addView(composer)}
        }
        if(tab=="radio"&&pinRadio){
            val footer=column();renderRadioControls(footer);root.addView(footer,LinearLayout.LayoutParams(-1,-2))
        }
        if(tab=="chat"&&staff&&chatLiveJob?.isActive!=true)startChatLive()
        if(tab!="chat")sc.post{sc.scrollTo(0,scrollPosition)}
        if(hadFocus&&tab=="chat")messageInput?.apply{requestFocus();setSelection(cursor.coerceIn(0,text.length))}
    }
    private fun renderRadio(area:LinearLayout){
        val e=engine?:return
        val header=row();header.addView(iconView(R.drawable.ic_scm_radio_signal,18,emerald));header.addView(label("Рация (общий канал)",13f,gold).apply{typeface=Typeface.DEFAULT_BOLD},LinearLayout.LayoutParams(0,-2,1f));header.addView(button(if(e.active)"Выйти" else "Войти"){e.toggle()},LinearLayout.LayoutParams(-2,dp(32)));area.addView(header)
        speakerStatus=label(if(e.speaker.isNotBlank())"Говорит: "+e.speaker else e.status,12f,if(e.connected)emerald else dim).also{area.addView(it)}
        if(e.testMode){
            val test=column().apply{background=shape(0xFF1D3626.toInt(),10,gold);setPadding(dp(6),dp(6),dp(6),dp(6))}
            test.addView(label("Локальная проверка голоса",13f,gold).apply{typeface=Typeface.DEFAULT_BOLD})
            test.addView(label(e.testStatus,12f,emerald))
            test.addView(label("Удерживайте микрофон, говорите, затем отпустите. В эфир ничего не передаётся.",11f,textColor))
            test.addView(button("Завершить проверку"){e.toggleTest()},LinearLayout.LayoutParams(-1,dp(34)))
            if(ptt?.visibility!=View.VISIBLE)test.addView(button("Свернуть для проверки"){closePanel(true)})
            area.addView(test);space(area)
        }
        val membersHeader=row();membersHeader.addView(iconView(R.drawable.ic_scm_guests,17,gold));membersHeader.addView(label("Участники эфира ("+e.members.size+")",12f,gold));area.addView(membersHeader)
        for(m in e.members.sortedWith(compareBy<JSONObject>{it.str("name").lowercase(java.util.Locale.ROOT)}.thenBy{it.str("user_id")})){
            val uid=m.str("user_id");val muted=m.optLong("muted_until")>System.currentTimeMillis()/1000
            val talking=uid==e.speakerId&&uid.isNotBlank()
            val state=when{muted->"Заглушён";talking->"Говорит";!m.optBoolean("mic_enabled",true)->"Микрофон выключен";else->"Слушает"}
            val r=row().apply{background=shape(if(talking)0xFF173B27.toInt() else if(muted)0xFF2D1C19.toInt() else 0xFF101D16.toInt(),9,if(talking)0xFF3E8D58.toInt() else if(muted)0xFF95665B.toInt() else 0xFF25392D.toInt());setPadding(dp(5),dp(3),dp(5),dp(3));minimumHeight=dp(42)}
            r.addView(iconView(when(m.str("role")){"superadmin"->R.drawable.ic_scm_crown;"admin"->R.drawable.ic_scm_staff;else->R.drawable.ic_scm_profile},21,if(talking)emerald else gold))
            r.addView(iconView(if(muted||!m.optBoolean("mic_enabled",true))R.drawable.ic_scm_mute else R.drawable.ic_scm_radio_mic,16,if(muted)0xFFFF8B80.toInt() else if(talking)emerald else dim))
            val who=column()
            who.addView(label(m.str("name"),12f,if(talking)emerald else textColor).apply{maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END})
            val staffLabel=when(m.str("role")){"superadmin"->"Администратор";"admin"->"Модератор";else->""}
            who.addView(label(listOf(staffLabel,state).filter{it.isNotBlank()}.joinToString(" · "),11f,if(talking)emerald else if(muted)0xFFFFB4AC.toInt() else dim))
            r.addView(who,LinearLayout.LayoutParams(0,-2,1f))
            if(talking)r.addView(VoiceMeter().apply{contentDescription="Уровень голоса"},LinearLayout.LayoutParams(dp(35),dp(22)))
            val canModerate=staff&&uid.isNotBlank()&&uid!=actor.toString()&&m.str("role")!="superadmin"&&(role=="superadmin"||m.str("role")!="admin")
            if(canModerate)r.addView(iconView(R.drawable.ic_scm_more,36,gold).apply{
                contentDescription="Управление участником "+m.str("name")
                setPadding(dp(8),dp(8),dp(8),dp(8))
                background=shape(if(mutedTarget==uid)0xFF214C33.toInt() else 0xFF152A20.toInt(),8,0xFF345443.toInt())
                setOnClickListener{mutedTarget=if(mutedTarget==uid)"" else uid;render()}
            })
            area.addView(r,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(4)})
            if(canModerate&&mutedTarget==uid){
                val menu=column().apply{background=shape(0xFF14291D.toInt(),9,0xFF6D6948.toInt());setPadding(dp(6),dp(4),dp(6),dp(4))}
                if(muted)menu.addView(button("Снять заглушение"){e.moderate(uid,false);mutedTarget="";render()})
                else{
                    menu.addView(label("Заглушить микрофон на:",12f,gold))
                    val narrow=(panelParams?.width?:dp(300))<dp(420)||edge in listOf("left","right")
                    listOf(10,15,20,30,60).chunked(if(narrow)3 else 5).forEach{group->
                        val times=row()
                        group.forEach{n->times.addView(button("$n мин"){e.moderate(uid,true,n);mutedTarget="";render()},LinearLayout.LayoutParams(0,dp(36),1f).apply{rightMargin=dp(2)})}
                        menu.addView(times);space(menu,2)
                    }
                }
                area.addView(menu,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(5)})
            }
        }
        if(!e.testMode)area.addView(button("Проверка микрофона"){e.toggleTest()},LinearLayout.LayoutParams(-1,dp(34)))
    }
    private fun slider(area:LinearLayout,name:String,value:Int,max:Int,offset:Int=0,finished:()->Unit={},changed:(Int)->Unit){
        val title=label("$name: "+(value+offset),12f,dim);area.addView(title)
        val seek=SeekBar(this).apply{this.max=max;progress=value;contentDescription=name;progressTintList=ColorStateList.valueOf(emerald);thumbTintList=ColorStateList.valueOf(emerald);progressBackgroundTintList=ColorStateList.valueOf(0xFF30463A.toInt())}
        seek.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{override fun onProgressChanged(bar:SeekBar?,p:Int,fromUser:Boolean){if(fromUser){title.text="$name: "+(p+offset);changed(p)}};override fun onStartTrackingTouch(bar:SeekBar?){};override fun onStopTrackingTouch(bar:SeekBar?){finished()} });area.addView(seek)
    }
    private fun renderRadioControls(area:LinearLayout){
        val e=engine?:return
        divider(area)
        val controls=row().apply{gravity=Gravity.CENTER_VERTICAL}
        val split=ScmOverlayGeometry.splitRadioControls(((panelParams?.width?:dp(300))/resources.displayMetrics.density).toInt(),resources.configuration.fontScale)
        val mic=Switch(this).apply{isChecked=e.mic;contentDescription="Микрофон";thumbTintList=ColorStateList.valueOf(emerald);setOnCheckedChangeListener{_,v->e.mic(v)}}
        controls.addView(iconView(R.drawable.ic_scm_radio_mic,23,if(e.mic)emerald else dim));controls.addView(label("Микрофон",11f,textColor));controls.addView(mic)
        val volumeRow=if(split)row()else controls
        volumeRow.addView(iconView(R.drawable.ic_scm_sound,32,if(e.sound)gold else dim).apply{setPadding(dp(6),dp(6),dp(6),dp(6));contentDescription=if(e.sound)"Выключить звук" else "Включить звук";isClickable=true;setOnClickListener{e.sound(!e.sound)}})
        if(split)volumeRow.addView(label("Громкость",11f,textColor))
        val percent=label("$volume%",11f,gold)
        val seek=SeekBar(this).apply{max=100;progress=volume;contentDescription="Громкость";progressTintList=ColorStateList.valueOf(emerald);thumbTintList=ColorStateList.valueOf(emerald)}
        seek.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
            override fun onProgressChanged(bar:SeekBar?,p:Int,fromUser:Boolean){if(fromUser){volume=p;percent.text="$p%";e.volume(p)}}
            override fun onStartTrackingTouch(bar:SeekBar?){adjustingVolume=true}
            override fun onStopTrackingTouch(bar:SeekBar?){adjustingVolume=false;store();if(deferredRadioRender){deferredRadioRender=false;render()}}
        })
        volumeRow.addView(seek,LinearLayout.LayoutParams(0,dp(40),1f));volumeRow.addView(percent);area.addView(controls)
        if(split)area.addView(volumeRow)
    }
    private fun renderIdentity(area:LinearLayout){
        val card=column().apply{background=shape(0xFF13271B.toInt(),10,gold);setPadding(dp(8),dp(8),dp(8),dp(8))}
        val title=row();title.addView(iconView(R.drawable.ic_scm_lock,24,gold));title.addView(label("Авторизация SCM",14f,gold));card.addView(title)
        card.addView(label(if(verified)"Аккаунт проверен" else "Проверка аккаунта…",12f,if(verified)emerald else dim))
        card.addView(label(when(role){"superadmin"->"Администратор";"admin"->"Модератор";else->"Участник"},12f,textColor))
        card.addView(label(if(engine?.connected==true)"Рация подключена" else "Рация не подключена",12f,dim))
        card.addView(button("Открыть SCM Party"){
            packageManager.getLaunchIntentForPackage(packageName)?.let{startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}
            closePanel(true)
        })
        area.addView(card)
    }
    private fun renderThemes(area:LinearLayout){
        area.addView(label("Темы Overplay",14f,gold))
        area.addView(label("Выберите внешний вид игрового оверлея. Настройки основного приложения не изменяются.",12f,dim))
        space(area)
        area.addView(button("Изумруд и золото · Активна ✓"){prefs.edit().putString("theme_$actor","emerald_gold").apply()})
        area.addView(label("Другие темы появятся в следующих обновлениях.",11f,dim))
        space(area)
        area.addView(button("Назад к настройкам"){select("settings")})
    }
    private fun renderSettings(area:LinearLayout){
        area.addView(button("Темы"){select("themes")})
        space(area)
        area.addView(label("Плавающий микрофон",14f,gold))
        area.addView(label("Чтобы переместить микрофон, зажмите и потяните его прямо на экране.",11f,dim))
        slider(area,"Размер микрофона (32–64 dp)",size-32,32,32){size=it+32;placePtt();store()}
        slider(area,"Прозрачность микрофона (%)",alphaPercent-25,75,25){alphaPercent=it+25;placePtt();store()}
        area.addView(button(if(engine?.noise==true)"Шумоподавление ✓" else "Шумоподавление ×"){engine?.let{it.noise=!it.noise};render()})
        slider(area,"Ширина панели (%)",panelWidth-70,30,70,finished={render()}){gestureWidth=0;panelWidth=it+70;positionPanel();store()}
        slider(area,"Высота панели (%)",panelHeight-70,30,70,finished={render()}){gestureHeight=0;panelHeight=it+70;positionPanel();store()}
        slider(area,"Прозрачность панели (%)",panelAlpha-65,35,65){panelAlpha=it+65;positionPanel();store()}
        slider(area,"Размер кнопки SCM (32–80 dp)",bubbleSize-32,48,32){bubbleSize=it+32;dockHandle();positionPanel();placePtt();store()}
        slider(area,"Прозрачность кнопки SCM (%)",bubbleAlpha-25,75,25){bubbleAlpha=it+25;dockHandle();store()}
        area.addView(label("Зажмите и переместите логотип SCM в любую точку экрана.",12f,dim))
        area.addView(button("Сбросить положение"){edge="top";along=.5f;bubbleX=.5f;bubbleY=.04f;px=.88f;py=.72f;savePosition();dockHandle();placePtt();positionPanel();render()})
    }
    private fun renderApplications(area:LinearLayout){
        val title=row();title.addView(iconView(R.drawable.ic_scm_receipt,20,gold));title.addView(label("Заявки на сборы",14f,gold).apply{typeface=Typeface.DEFAULT_BOLD});area.addView(title)
        val filters=row()
        listOf("Новые","Подтверждённые").forEachIndexed{i,name->
            filters.addView(button(name){applicationFilter=i;render()}.apply{if(i==applicationFilter){setTextColor(emerald);background=shape(0xFF145637.toInt(),7,emerald)}},LinearLayout.LayoutParams(0,dp(34),1f).apply{rightMargin=dp(2)})
        }
        area.addView(filters);space(area)
        val data=applications
        if(data==null){area.addView(label("Загрузка заявок…",12f,dim));return}
        area.addView(label("Новые: "+data.count{it.str("status")=="pending"}+" · Подтверждённые: "+data.count{it.str("status")=="approved"},11f,emerald))
        val filtered=data.filter{it.str("status")==(if(applicationFilter==0)"pending" else "approved")}
        if(filtered.isEmpty())area.addView(label("Нет заявок в этой категории",12f,dim))
        for(item in filtered){
            val state=item.str("status")
            val tint=when(state){"approved"->emerald;"rejected"->0xFFFFB4AC.toInt();else->gold}
            val card=column().apply{background=shape(0xFF14251C.toInt(),8,0xFF344A3B.toInt());setPadding(dp(6),dp(4),dp(6),dp(4))}
            val top=row();top.addView(iconView(R.drawable.ic_scm_profile,20,gold));top.addView(label(item.str("nickname").ifBlank{item.str("nick")}.ifBlank{"Участник"},12f,textColor),LinearLayout.LayoutParams(0,-2,1f));top.addView(label(when(state){"approved"->"Принята";"rejected"->"Отклонена";"pending"->"Новая";else->"На проверке"},10f,tint));card.addView(top)
            card.addView(label("Сбор №"+item.optInt("slot")+" · "+roleLabel(item.str("role")),11f,dim))
            if(item.str("tag").isNotBlank())card.addView(label("Тег: "+item.str("tag"),11f,dim))
            if(item.str("reviewer_name").isNotBlank())card.addView(label("Проверил: "+item.str("reviewer_name"),11f,textColor))
            val target=staffApplicationTarget(item)
            if(state=="pending"&&target.uid!=0L&&target.slot in 1..2&&target.eventId.startsWith("staff_receipt:")){
                card.addView(button("Открыть заявку"){
                    if(staff){
                        val intent=Intent(this,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                            .putExtra("scm_notice_kind","staff_receipt").putExtra("scm_staff_receipt",true).putExtra(ScmNotifications.EXTRA_SLOT,target.slot)
                            .putExtra("scm_target_uid",target.uid).putExtra("scm_topup_id",target.topupId).putExtra("scm_staff_event",target.eventId)
                        startActivity(intent);closePanel(true)
                    }
                },LinearLayout.LayoutParams(-1,dp(36)))
            }
            area.addView(card,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(4)})
        }
        area.addView(label("Заявка открывается карточкой в SCM Party. Чек можно увеличить, решение принять прямо из карточки.",11f,dim))
        area.addView(button("Открыть SCM Party"){
            packageManager.getLaunchIntentForPackage(packageName)?.let{startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))}
            closePanel(true)
        })
    }
    private fun renderRoster(area:LinearLayout){
        val title=row();title.addView(iconView(R.drawable.ic_scm_calendar,20,gold));title.addView(label("Списки участников",13f,gold).apply{typeface=Typeface.DEFAULT_BOLD});area.addView(title)
        val slots=row()
        for(n in 1..2)slots.addView(button("Сбор №$n"){panelRevision++;slot=n;expectedRound="";roster=null;render();scope.launch{loadData(waitForLock=true)}}.apply{if(n==slot){setTextColor(emerald);background=shape(0xFF145637.toInt(),7,emerald)}},LinearLayout.LayoutParams(0,dp(34),1f).apply{rightMargin=if(n==1)dp(4)else 0})
        area.addView(slots);space(area)
        val data=roster
        if(data==null||data.str("status")!="active"){area.addView(label(if(data==null)"Загрузка списка…" else "Нет активного списка сбора №$slot",12f,dim));return}
        val people=data.rows("participants")
        area.addView(label("Добавлено: "+people.count{it.optBoolean("done")}+" / "+people.size,11f,emerald))
        var lastRole:String?=null
        for(m in people.sortedBy{when(it.str("role")){"donat"->0;"ruby"->1;"guest"->2;else->3}}){
            val role=m.str("role")
            if(role!=lastRole){
                lastRole=role
                val heading=when(role){"donat"->"Дилеры";"ruby"->"Спонсоры";"guest"->"Гости";else->"Участники"}
                area.addView(label("$heading · "+people.count{it.str("role")==role},13f,gold))
            }
            val done=m.optBoolean("done")
            val r=row().apply{background=shape(0xFF101D16.toInt(),8,0xFF294737.toInt());setPadding(dp(4),dp(3),dp(4),dp(3));alpha=if(done).48f else 1f}
            r.addView(iconView(if(done)R.drawable.ic_scm_check else R.drawable.ic_scm_profile,19,if(done)emerald else gold))
            val who=column()
            who.addView(label(m.str("nick"),12f,textColor).apply{maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END})
            val quantity=when(role){"donat"->"Билеты: "+m.optInt("tickets");"ruby"->"Алмазы: "+m.optInt("diamonds");else->""}
            if(quantity.isNotBlank())who.addView(label(quantity,10f,gold))
            who.addView(label(m.str("tag"),10f,dim).apply{maxLines=1;ellipsize=android.text.TextUtils.TruncateAt.END})
            r.addView(who,LinearLayout.LayoutParams(0,-2,1f))
            r.addView(iconView(R.drawable.ic_scm_overlay_copy,32,if(done)dim else gold).apply{
                contentDescription="Скопировать тег";isEnabled=!done;isClickable=!done;setPadding(dp(7),dp(7),dp(7),dp(7))
                setOnClickListener{if(staff&&!done)shortlistCopy(this@ScmDynamicOverlay,m.str("tag"))}
            })
            r.addView(CheckBox(this).apply{
                buttonTintList=ColorStateList.valueOf(emerald);isChecked=done;contentDescription="Участник добавлен"
                setOnCheckedChangeListener{_,v->if(staff)scope.launch{
                    try{goldAction(token,"collections","shortlist_mark",json("slot" to slot,"round" to data.str("round"),"uid" to m.optLong("uid"),"done" to v));loadData()}
                    catch(e:CancellationException){throw e}
                    catch(e:Exception){error=goldError(e);render()}
                }}
            })
            area.addView(r,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(3)})
        }
    }
    private fun renderChatMessages(area:LinearLayout){
        chatMessagesView=column()
        area.addView(chatMessagesView)
        refreshChatMessages()
    }
    private fun refreshChatMessages(){
        val area=chatMessagesView?:return
        val sc=bodyScroll
        val atBottom=sc==null||!sc.canScrollVertically(1)
        val oldY=sc?.scrollY?:0
        area.removeAllViews()
        val title=row();title.addView(iconView(R.drawable.ic_scm_chat,20,gold));title.addView(label("SCM Чат",14f,gold));area.addView(title)
        if(messages.isEmpty())area.addView(label("Нет сообщений",12f,dim))
        for(m in messages.sortedBy{it.optLong("id")}){
            val own=m.optLong("uid")==actor&&actor>0
            val bubble=column().apply{background=shape(if(own)0xFF214C33.toInt() else 0xFF15251B.toInt(),9,0xFF354D3C.toInt());setPadding(dp(6),dp(4),dp(6),dp(4))}
            bubble.addView(label(m.str("nickname"),11f,gold).apply{typeface=Typeface.DEFAULT_BOLD})
            bubble.addView(label(m.str("body"),12f,textColor).apply{setTextIsSelectable(true)})
            area.addView(bubble,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(4);if(own)leftMargin=dp(18)else rightMargin=dp(18)})
        }
        sc?.post{if(atBottom)sc.scrollTo(0,((sc.getChildAt(0)?.height?:0)-sc.height).coerceAtLeast(0))else sc.scrollTo(0,oldY)}
    }
    private fun renderChatComposer(area:LinearLayout,draft:String){
        val compose=row().apply{background=shape(0xFF15291D.toInt(),9,0xFF41644A.toInt());setPadding(dp(4),dp(3),dp(4),dp(3))}
        val input=EditText(this).apply{hint="Сообщение…";setTextColor(textColor);setHintTextColor(dim);textSize=13f;maxLines=3;setText(draft);background=null}
        messageInput=input;compose.addView(input,LinearLayout.LayoutParams(0,-2,1f))
        val send=iconView(R.drawable.ic_scm_send,40,emerald).apply{contentDescription="Отправить сообщение";isClickable=true;isEnabled=!sendingChat;setPadding(dp(8),dp(8),dp(8),dp(8));background=shape(0xFF164C30.toInt(),8,emerald)}
        chatSendButton=send;compose.addView(send);area.addView(compose)
        send.setOnClickListener{
            val body=input.text.toString().trim();if(!staff||body.isBlank()||sendingChat)return@setOnClickListener
            val submitted=input.text.toString()
            if(pendingChatBody!=body||pendingChatKey.isBlank()){pendingChatBody=body;pendingChatKey=UUID.randomUUID().toString().replace("-","")}
            val key=pendingChatKey
            sendingChat=true;send.isEnabled=false
            scope.launch{
                try{
                    goldAction(token,"chat","send",json("room" to "scm","body" to body,"client_key" to key))
                    pendingChatBody="";pendingChatKey=""
                    if(messageInput?.text?.toString()==submitted)messageInput?.setText("")
                    if(chatDraft==submitted)chatDraft=""
                    error=""
                    loadData()
                }
                catch(e:CancellationException){throw e}
                catch(e:Exception){error=goldError(e);if(expanded&&tab=="chat")render()}
                finally{sendingChat=false;chatSendButton?.isEnabled=true}
            }
        }
    }
    private fun startChatLive(){
        if(!expanded||!staff||tab!="chat")return
        chatLiveJob=scope.launch{
            var backoff=1500L
            while(isActive&&expanded&&staff&&tab=="chat"){
                val socket=runCatching{GoldChatLive(token)}.getOrNull()
                if(socket!=null){
                    try{
                        for(signal in socket.changes){
                            if(!expanded||!staff||tab!="chat")break
                            backoff=1500L
                            chatSocketActive=true
                            loadData(waitForLock=true)
                        }
                    }finally{socket.close();chatSocketActive=false}
                }
                delay(backoff)
                backoff=(backoff*2).coerceAtMost(15000L)
            }
        }
    }
    private val loading=kotlinx.coroutines.sync.Mutex()
    private suspend fun loadData(waitForLock:Boolean=false){
        if(!expanded||dockOnly||!staff||tab !in listOf("roster","applications","chat"))return
        val selected=tab;val selectedSlot=slot;val revision=panelRevision
        fun current()=ScmOverlayGeometry.acceptsRefresh(expanded,dockOnly,staff,tab,slot,panelRevision,selected,selectedSlot,revision)
        if(waitForLock)loading.lock()else if(!loading.tryLock())return
        try{
            if(!current())return
            when(selected){
                "roster"->{val value=goldAction(token,"collections","shortlist",json("slot" to selectedSlot));if(current()&&(error.isNotBlank()||roster?.toString()!=value.toString())){error="";roster=value;render();if(expectedRound.isNotBlank()&&value.str("status")=="active"&&value.str("round")==expectedRound){GoldOverlayAuto.markOpened(this,actor,selectedSlot,expectedRound);expectedRound=""}}}
                "applications"->{val value=goldAction(token,"receipts","applications").rows("tasks");if(current()&&(error.isNotBlank()||applications?.toString()!=value.toString())){error="";applications=value;render()}}
                "chat"->{val value=goldAction(token,"chat","messages",json("room" to "scm","limit" to 30)).rows("messages");lastChatRefresh=android.os.SystemClock.elapsedRealtime();if(current()){if(error.isNotBlank()){error="";messages=value;render()}else if(messages.toString()!=value.toString()){messages=value;refreshChatMessages()}}}
            }
        }catch(e:CancellationException){throw e}catch(e:ApiError){if(e.status==401||e.status==403)restrict()else if(current()){val next=goldError(e);if(error!=next){error=next;render()}}}catch(e:Exception){if(current()){val next=goldError(e);if(error!=next){error=next;render()}}}finally{loading.unlock()}
    }
    private fun removeWindows(){cancelPttGesture?.invoke();cancelPttGesture=null;closePanel();removeBadge();closingPanel?.let{it.animate().cancel();runCatching{wm.removeViewImmediate(it)}};closingPanel=null;handle?.let{runCatching{wm.removeViewImmediate(it)}};ptt?.let{runCatching{wm.removeViewImmediate(it)}};handle=null;handleParams=null;ptt=null;pttParams=null}
    override fun onConfigurationChanged(newConfig:Configuration){super.onConfigurationChanged(newConfig);scheduleViewport()}
    override fun onDestroy(){running=false;runCatching{displayManager.unregisterDisplayListener(displayListener)};engine?.disconnect();engine=null;scope.cancel();removeWindows();runCatching{unregisterReceiver(screen)};stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy()}
}
