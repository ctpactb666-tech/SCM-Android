package com.scm.party

import android.app.*
import android.content.*
import android.graphics.Color
import androidx.compose.ui.graphics.toArgb
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.*
import kotlinx.coroutines.*
import org.json.JSONObject

/** Explicitly started, staff-only, read/check/copy overlay. Never injects input into games. */
internal class GoldRosterOverlay:Service(){
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var session:String?=null
    private var actor=0L
    private var slot=0
    private var round=""
    private var list:JSONObject?=null
    private var job:Job?=null
    private var demoMode=false
    private var requireActive=false
    private var offline:GoldOverlayOffline?=null
    private var connected=false
    private var lastVerified=0L
    private var minimized=false
    private var controlsExpanded=false
    private var filter=0 // all, remaining, completed
    private var dockRight=true
    private var expandedX=0
    private var expandedY=0
    private var widthDp=300
    private var heightDp=390
    private var textPercent=100
    private val scaledTexts=mutableListOf<Pair<TextView,Float>>()
    private val scaledCards=mutableListOf<LinearLayout>()
    private val scaledButtons=mutableListOf<Button>()
    private val scaledChecks=mutableListOf<CheckBox>()
    private val displayPrefs by lazy{getSharedPreferences("scm_overlay_display",Context.MODE_PRIVATE)}
    private fun saveDisplay(){displayPrefs.edit().putInt("width_$actor",widthDp).putInt("height_$actor",heightDp).putInt("text_$actor",textPercent).putBoolean("dock_$actor",dockRight).apply()}
    private var window:View?=null
    private var params:WindowManager.LayoutParams?=null
    private var content:LinearLayout?=null
    private var progress:TextView?=null
    private var scroll:ScrollView?=null
    private var savedScroll=0
    private lateinit var wm:WindowManager
    private val appearance by lazy{getSharedPreferences("scm_appearance",Context.MODE_PRIVATE)}
    private var style=ScmStyle.EMERALD
    private fun tr(value:String)=ScmTranslation.translate(value,ScmTranslation.saved(this))
    private val gold get()=style.accent.toArgb()
    private val ink get()=style.panel.toArgb()
    private val ground get()=style.background.toArgb()
    private val foregroundText get()=style.text.toArgb()
    private val muted get()=style.muted.toArgb()
    private val themeListener=SharedPreferences.OnSharedPreferenceChangeListener{_,key->
        if(key=="style"||key=="language"){style=ScmStyle.from(appearance.getString("style",null));fill()}
    }
    private val screenReceiver=object:BroadcastReceiver(){override fun onReceive(context:Context?,intent:Intent?){if(intent?.action==Intent.ACTION_SCREEN_OFF)stopSelf()}}
    override fun onBind(intent:Intent?)=null
    override fun onCreate(){
        super.onCreate()
        wm=getSystemService(WindowManager::class.java)
        style=ScmStyle.from(appearance.getString("style",null));appearance.registerOnSharedPreferenceChangeListener(themeListener)
        if(Build.VERSION.SDK_INT>=33)registerReceiver(screenReceiver,IntentFilter(Intent.ACTION_SCREEN_OFF),Context.RECEIVER_NOT_EXPORTED)
        else @Suppress("DEPRECATION") registerReceiver(screenReceiver,IntentFilter(Intent.ACTION_SCREEN_OFF))
    }
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action=="stop"){stopSelf();return START_NOT_STICKY}
        if(intent==null||!Settings.canDrawOverlays(this)){stopSelf();return START_NOT_STICKY}
        val token=goldVault(this).read()
        val demo=intent.action==GoldOverlayDemo.ACTION
        val auto=intent.getBooleanExtra("automatic",false)
        val s=if(demo)1 else intent.getIntExtra("slot",0);val key=if(demo)"demo" else intent.getStringExtra("round").orEmpty()
        val uid=intent.getLongExtra("actor",0)
        if(token.isNullOrBlank()||!GoldOverlayPreference.enabled(this,uid)||s !in 1..2||key.length !in 1..128){stopSelf();return START_NOT_STICKY}
        if(auto&&window!=null&&actor==uid&&slot==s&&round==key)return START_NOT_STICKY
        requireActive=intent.getBooleanExtra("require_active",false)
        val manager=getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("scm_roster_overlay","SCM · Игровой список",NotificationManager.IMPORTANCE_LOW).apply{lockscreenVisibility=Notification.VISIBILITY_SECRET})
        val stop=PendingIntent.getService(this,8101,Intent(this,GoldRosterOverlay::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notice=Notification.Builder(this,"scm_roster_overlay").setSmallIcon(R.drawable.ic_scm_notification).setContentTitle("SCM Party").setContentText(if(demo)"Тест игрового оверлея" else "Игровой список открыт").setOngoing(true).setVisibility(Notification.VISIBILITY_SECRET).addAction(Notification.Action.Builder(null,"Закрыть",stop).build()).build()
        try{startForeground(8100,notice)}catch(_:Exception){stopSelf();return START_NOT_STICKY}
        job?.cancel();removeWindow();session=token;actor=uid;slot=s;round=key;demoMode=demo;list=null;offline=if(demo)null else GoldOverlayOffline(s,key);connected=false;lastVerified=0L;minimized=false;savedScroll=0;controlsExpanded=false;filter=0
        dockRight=displayPrefs.getBoolean("dock_$actor",true)
        widthDp=displayPrefs.getInt("width_$actor",300).coerceIn(210,500);heightDp=displayPrefs.getInt("height_$actor",390).coerceIn(230,650);textPercent=displayPrefs.getInt("text_$actor",100).coerceIn(80,150)
        job=scope.launch{
            try{
                if(demoMode){
                    list=GoldOverlayDemo.roster();connected=true;showWindow()
                    while(isActive){delay(1000);if(!allowed()){stopSelf();return@launch}}
                }
                val cache=offline?:return@launch
                while(isActive){
                    if(!allowed()||offlineExpired()){stopSelf();return@launch}
                    val previous=list?.toString();val wasConnected=connected;val previousPending=cache.pendingCount
                    try{
                        val identity=goldAction(token,"chat","profile")
                        if(!allowed()||identity.optLong("uid")!=actor||!isStaffRole(identity.str("role"))){stopSelf();return@launch}
                        val server=goldAction(token,"collections","shortlist",json("slot" to slot,"round" to round))
                        if(!allowed()||(requireActive&&server.str("status")!="active")||!cache.accept(server)){stopSelf();return@launch}
                        list=cache.snapshot
                        lastVerified=SystemClock.elapsedRealtime();connected=true
                        if(window==null)showWindow()
                        else if(previous!=list?.toString()||!wasConnected||previousPending!=cache.pendingCount)fill()
                        // Idempotent absolute marks, after checking the exact roster and actor.
                        for(mark in cache.queued()){
                            if(!allowed()){stopSelf();return@launch}
                            if(!cache.queued().contains(mark))continue
                            try{
                                goldAction(token,"collections","shortlist_mark",json("slot" to slot,"round" to round,"uid" to mark.uid,"done" to mark.done))
                                cache.acknowledge(mark)
                            }catch(e:ApiError){
                                if(e.status!=409||e.detail!="stale_selection")throw e
                                val fresh=goldAction(token,"collections","shortlist",json("slot" to slot,"round" to round))
                                if(!allowed()||!cache.accept(fresh)){stopSelf();return@launch}
                                list=cache.snapshot
                                if(cache.queued().contains(mark))throw e
                                Toast.makeText(this@GoldRosterOverlay,"Участник больше не входит в список",Toast.LENGTH_SHORT).show()
                            }
                        }
                        if(previousPending!=cache.pendingCount||previous!=list?.toString()||!wasConnected)fill()
                    }catch(e:CancellationException){throw e}catch(e:Exception){
                        if(!overlayRetryable(e)){stopSelf();return@launch}
                        connected=false
                        if(window!=null&&wasConnected)fill()
                    }
                    val pause=if(!connected)5 else 2
                    for(i in 0 until pause){delay(1000);if(!allowed()||offlineExpired()){stopSelf();return@launch};if(connected&&cache.pendingCount>0)break}
                }
            }finally{stopSelf(startId)}
        }
        return START_NOT_STICKY
    }
    private fun offlineExpired()=lastVerified>0&&SystemClock.elapsedRealtime()-lastVerified>=2*60*60*1000L
    private fun allowed()=GoldOverlayPreference.enabled(this,actor)&&Settings.canDrawOverlays(this)&&session!=null&&goldVault(this).read()==session&&!getSystemService(KeyguardManager::class.java).isKeyguardLocked
    private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
    private fun border(bg:Int,r:Int=12)=GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,if(style==ScmStyle.EMERALD)intArrayOf(if(bg==ink)0xFF1C3C26.toInt() else bg,bg,ground) else intArrayOf(bg,bg)).apply{cornerRadius=dp(r).toFloat();setStroke(dp(1),gold)}
    private fun label(text:String,size:Float=14f,color:Int=foregroundText)=TextView(this).apply{this.text=tr(text);textSize=size;setTextColor(color);setPadding(dp(4),dp(4),dp(4),dp(4))}
    private fun scaledDp(n:Int)=dp((n*textPercent/100f).toInt().coerceAtLeast(1))
    private fun scaledLabel(text:String,size:Float,color:Int=foregroundText)=label(text,size*textPercent/100f,color).also{scaledTexts.add(it to size);it.includeFontPadding=false;it.setPadding(scaledDp(2),scaledDp(1),scaledDp(2),scaledDp(1))}
    private fun applyCardScale(){
        scaledTexts.forEach{(view,size)->view.textSize=size*textPercent/100f;view.setPadding(scaledDp(2),scaledDp(1),scaledDp(2),scaledDp(1))}
        scaledCards.forEach{view->view.setPadding(scaledDp(5),scaledDp(3),scaledDp(5),scaledDp(3));(view.layoutParams as? LinearLayout.LayoutParams)?.let{it.bottomMargin=scaledDp(4);view.layoutParams=it}}
        scaledButtons.forEach{view->view.textSize=11f*textPercent/100f;view.minHeight=scaledDp(34).coerceAtLeast(dp(32));view.minimumHeight=view.minHeight;view.minWidth=0;view.minimumWidth=0;view.setPadding(scaledDp(9),scaledDp(3),scaledDp(9),scaledDp(3))}
        scaledChecks.forEach{view->val scale=(textPercent/100f).coerceIn(.8f,1.3f);view.scaleX=scale;view.scaleY=scale}
    }
    private fun button(text:String,action:()->Unit)=Button(this).apply{this.text=tr(text);isAllCaps=false;textSize=12f;setTextColor(gold);background=border(ink,10);minHeight=dp(32);minimumHeight=dp(32);minWidth=0;minimumWidth=0;setPadding(dp(5),dp(2),dp(5),dp(2));setOnClickListener{action()}}
    private fun control(icon:Int,description:String,destructive:Boolean=false,action:()->Unit)=ImageButton(this).apply{
        setImageResource(icon);contentDescription=tr(description);setColorFilter(if(destructive)0xFFFFB4AC.toInt() else gold)
        background=border(if(destructive)0xFF451F22.toInt() else ink,9);scaleType=ImageView.ScaleType.CENTER_INSIDE
        setPadding(dp(7),dp(7),dp(7),dp(7));setOnClickListener{action()}
    }
    private fun bounds():Pair<Int,Int>{
        if(Build.VERSION.SDK_INT>=30){
            val m=wm.currentWindowMetrics
            val i=m.windowInsets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            return (m.bounds.width()-i.left-i.right).coerceAtLeast(1) to (m.bounds.height()-i.top-i.bottom).coerceAtLeast(1)
        }
        @Suppress("DEPRECATION") val dm=android.util.DisplayMetrics().also{wm.defaultDisplay.getMetrics(it)}
        return dm.widthPixels to dm.heightPixels
    }
    private fun sizeWindow(){
        val p=params?:return
        val (w,h)=bounds()
        p.width=ScmOverlayGeometry.rosterExtent(w,dp(if(minimized)36 else widthDp),if(minimized)0 else dp(8))
        p.height=ScmOverlayGeometry.rosterExtent(h,dp(if(minimized)36 else heightDp),if(minimized)0 else dp(8))
        p.x=p.x.coerceIn(0,(w-p.width).coerceAtLeast(0));p.y=p.y.coerceIn(0,(h-p.height).coerceAtLeast(0))
        window?.let{try{wm.updateViewLayout(it,p)}catch(_:Exception){stopSelf()}}
    }
    private fun drag(v:View,tap:()->Unit){
        var sx=0f;var sy=0f;var x=0;var y=0;var moving=false
        v.setOnTouchListener{_,event->
            val p=params?:return@setOnTouchListener false
            when(event.actionMasked){
                MotionEvent.ACTION_DOWN->{sx=event.rawX;sy=event.rawY;x=p.x;y=p.y;moving=false;true}
                MotionEvent.ACTION_MOVE->{val dx=event.rawX-sx;val dy=event.rawY-sy;if(kotlin.math.abs(dx)+kotlin.math.abs(dy)>dp(7))moving=true;if(moving){p.x=x+dx.toInt();p.y=y+dy.toInt();sizeWindow()};true}
                MotionEvent.ACTION_UP->{if(!moving){v.performClick();tap()}else if(minimized){dockRight=p.x+p.width/2>=bounds().first/2;dock();saveDisplay()};true}
                MotionEvent.ACTION_CANCEL->true
                else->false
            }
        }
    }
    private fun dock(){
        val p=params?:return
        p.x=if(dockRight)(bounds().first-dp(36)).coerceAtLeast(0) else 0
        sizeWindow()
    }
    private fun minimize(){
        val p=params?:return
        expandedX=p.x;expandedY=p.y
        savedScroll=scroll?.scrollY?:0
        dockRight=p.x+p.width/2>=bounds().first/2
        minimized=true;dock();saveDisplay();fill()
    }
    private fun expand(){
        val p=params?:return
        minimized=false;p.x=expandedX;p.y=expandedY
        sizeWindow();fill()
    }
    private fun showWindow(){
        if(!allowed()){stopSelf();return}
        val root=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;background=border(ground);setPadding(dp(5),dp(5),dp(5),dp(5))}
        content=root
        val p=WindowManager.LayoutParams(dp(widthDp),dp(heightDp),WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT).apply{gravity=Gravity.TOP or Gravity.LEFT;x=dp(10);y=dp(90);title="SCM roster";if(Build.VERSION.SDK_INT>=30){setFitInsetsTypes(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout());setFitInsetsIgnoringVisibility(false)}}
        params=p;window=root
        try{wm.addView(root,p);sizeWindow();fill();if(!demoMode)GoldOverlayAuto.markOpened(this,actor,slot,round)}catch(_:Exception){stopSelf()}
    }
    private fun fill(){
        val windowRoot=content?:return
        if(!minimized)savedScroll=scroll?.scrollY?:savedScroll
        windowRoot.removeAllViews();scroll=null;progress=null;scaledTexts.clear();scaledCards.clear();scaledButtons.clear();scaledChecks.clear()
        val root=windowRoot
        if(minimized){
            root.background=null;root.setPadding(0,0,0,0)
            val badge=ImageView(this).apply{
                setImageResource(R.drawable.scm_logo)
                scaleType=ImageView.ScaleType.CENTER_CROP
                background=GradientDrawable().apply{shape=GradientDrawable.OVAL;setColor(ink);setStroke(dp(1),gold)}
                outlineProvider=ViewOutlineProvider.BACKGROUND;clipToOutline=true
                alpha=if(connected||demoMode).88f else .62f
                contentDescription=tr(if(demoMode)"Развернуть тестовый игровой список" else if(!connected)"Развернуть игровой список, нет связи" else "Развернуть игровой список")
            }
            root.addView(badge,LinearLayout.LayoutParams(-1,-1));drag(badge){expand()}
            return
        }
        root.background=border(ground);root.setPadding(dp(5),dp(5),dp(5),dp(5))
        val d=list?:return
        val height=(params?.height?:dp(heightDp))/resources.displayMetrics.density
        val whole=ScmOverlayGeometry.rosterWholeScroll(height.toInt(),resources.configuration.fontScale)
        val wholeScroll=if(whole)ScrollView(this).apply{isFillViewport=true} else null
        val panel=if(wholeScroll!=null)LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}.also{
            wholeScroll.addView(it,FrameLayout.LayoutParams(-1,-2))
            root.addView(wholeScroll,LinearLayout.LayoutParams(-1,-1))
        }else root
        val rows=d.rows("participants")
        val bar=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
        val title=label(if(demoMode)"ТЕСТ SCM" else tr("Сбор №")+slot,13f,gold).apply{maxLines=2}
        bar.addView(title,LinearLayout.LayoutParams(0,-2,1f));drag(title){controlsExpanded=!controlsExpanded;fill()};title.contentDescription=ScmTranslation.format(this,"Сбор №%1\$d. Нажмите для настройки размера текста; удерживайте и перетаскивайте для перемещения окна",slot)
        bar.addView(control(R.drawable.ic_scm_overlay_minus,"Уменьшить окно"){widthDp=(widthDp-25).coerceAtLeast(210);heightDp=(heightDp-35).coerceAtLeast(230);sizeWindow();saveDisplay();fill()},LinearLayout.LayoutParams(dp(32),dp(36)))
        bar.addView(control(R.drawable.ic_scm_overlay_plus,"Увеличить окно"){widthDp=(widthDp+25).coerceAtMost(500);heightDp=(heightDp+35).coerceAtMost(650);sizeWindow();saveDisplay();fill()},LinearLayout.LayoutParams(dp(32),dp(36)))
        bar.addView(control(R.drawable.ic_scm_overlay_minimize,"Свернуть к краю экрана"){minimize()},LinearLayout.LayoutParams(dp(32),dp(36)))
        bar.addView(control(R.drawable.ic_scm_overlay_close,"Закрыть оверлей",true){stopSelf()},LinearLayout.LayoutParams(dp(32),dp(36)))
        panel.addView(bar)
        if(demoMode)panel.addView(label("Учебный список · без изменений на сервере",10f,muted))
        else panel.addView(label(if(!connected)ScmTranslation.format(this,"Нет связи · сохранённый список · к отправке: %1\$d",offline?.pendingCount?:0) else if((offline?.pendingCount?:0)>0)ScmTranslation.format(this,"Синхронизация · к отправке: %1\$d",offline?.pendingCount?:0) else "Синхронизировано",10f,if(!connected)gold else muted))
        if(controlsExpanded){
        val scaleRow=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
        val scaleValue=label("Aa $textPercent%",11f,gold)
        scaleRow.addView(scaleValue,LinearLayout.LayoutParams(dp(70),-2))
        val seek=SeekBar(this).apply{max=70;progress=textPercent-80;contentDescription=tr("Размер текста списка");progressTintList=android.content.res.ColorStateList.valueOf(gold);thumbTintList=android.content.res.ColorStateList.valueOf(gold)}
        seek.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{
            override fun onProgressChanged(bar:SeekBar?,value:Int,fromUser:Boolean){if(!fromUser)return;textPercent=value+80;scaleValue.text="Aa $textPercent%";applyCardScale()}
            override fun onStartTrackingTouch(bar:SeekBar?){}
            override fun onStopTrackingTouch(bar:SeekBar?){saveDisplay()}
        })
        scaleRow.addView(seek,LinearLayout.LayoutParams(0,dp(32),1f));panel.addView(scaleRow)
        }
        val completed=rows.count{it.optBoolean("done")}
        progress=label(ScmTranslation.format(this,"Добавлено: %1\$d / %2\$d",completed,rows.size),12f,gold).also{panel.addView(it)}
        val meter=ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply{max=rows.size.coerceAtLeast(1);progress=completed;progressTintList=android.content.res.ColorStateList.valueOf(gold);contentDescription=ScmTranslation.format(this@GoldRosterOverlay,"Добавлено: %1\$d / %2\$d",completed,rows.size)}
        panel.addView(meter,LinearLayout.LayoutParams(-1,dp(5)))
        val filters=LinearLayout(this).apply{orientation=LinearLayout.HORIZONTAL}
        listOf("Все","Осталось","Готово").forEachIndexed{i,name->
            filters.addView(button(name){filter=i;savedScroll=0;scroll?.scrollTo(0,0);fill()}.apply{
                alpha=if(filter==i)1f else .8f;isSelected=filter==i;contentDescription=tr(name)
                if(filter==i){setTextColor(ground);background=GradientDrawable().apply{setColor(gold);cornerRadius=dp(8).toFloat()}}
                textSize=11f
            },LinearLayout.LayoutParams(0,dp(34),1f))
        }
        panel.addView(filters)
        val sv=wholeScroll?:ScrollView(this);scroll=sv
        val body=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL}
        val visible=rows.filter{filter==0||(filter==1&&!it.optBoolean("done"))||(filter==2&&it.optBoolean("done"))}
        if(visible.isEmpty())body.addView(label("Нет участников в этой категории",12f,gold))
        for(kind in listOf("donat","ruby","guest")){
            val group=visible.filter{it.str("role")==kind};if(group.isEmpty())continue
            val all=rows.filter{it.str("role")==kind}
            val heading=tr(when(kind){"donat"->"ДИЛЕРЫ";"ruby"->"СПОНСОРЫ";else->"ГОСТИ"})
            val headingRow=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL;background=border(ink,8);setPadding(dp(6),dp(3),dp(6),dp(3))}
            val emblem=ImageView(this).apply{setImageResource(when(kind){"donat"->R.drawable.ic_scm_ticket;"ruby"->R.drawable.ic_scm_crown;else->R.drawable.ic_scm_guests});setColorFilter(gold);contentDescription=null}
            headingRow.addView(emblem,LinearLayout.LayoutParams(dp(19),dp(19)))
            headingRow.addView(scaledLabel("$heading  ${all.count{it.optBoolean("done")}} / ${all.size}",12f,gold).apply{setTypeface(typeface,android.graphics.Typeface.BOLD)},LinearLayout.LayoutParams(0,-2,1f))
            body.addView(headingRow,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(4);topMargin=dp(5)})
            for(r in group){
            val done=r.optBoolean("done")
            val row=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL;background=border(ink,10);alpha=if(done).42f else 1f;setPadding(dp(5),dp(2),dp(5),dp(2))}
            val top=LinearLayout(this).apply{gravity=Gravity.CENTER_VERTICAL}
            val names=LinearLayout(this).apply{orientation=LinearLayout.VERTICAL
                addView(scaledLabel(r.str("nick"),14f,gold).apply{setTypeface(typeface,android.graphics.Typeface.BOLD)})
                addView(scaledLabel(r.str("tag").ifBlank{"Тег не указан"},13f))
                addView(scaledLabel(shortlistRoleDetails(r),12f,if(style==ScmStyle.EMERALD&&r.str("role")=="ruby")0xFF9EDAFF.toInt() else muted))
            }
            top.addView(names,LinearLayout.LayoutParams(0,-2,1f))
            val cb=CheckBox(this).apply{isChecked=done;contentDescription=tr("Добавлен: ")+r.str("nick");buttonTintList=android.content.res.ColorStateList.valueOf(gold);setOnCheckedChangeListener{_,value->mark(r,value)}}
            top.addView(cb);scaledChecks.add(cb);row.addView(top)
            row.addView(button(if(done)"✓ Добавлен" else "Копировать тег"){
                if(!allowed()){stopSelf();return@button}
                if(!r.optBoolean("done"))shortlistCopy(this,r.str("tag"))
            }.apply{isEnabled=!done&&r.str("tag").isNotBlank()&&r.str("tag")!="—";val icon=getDrawable(if(done)R.drawable.ic_scm_check else R.drawable.ic_scm_overlay_copy)?.mutate();icon?.setTint(gold);icon?.setBounds(0,0,dp(14),dp(14));setCompoundDrawables(icon,null,null,null);compoundDrawablePadding=dp(4);scaledButtons.add(this)},LinearLayout.LayoutParams(-2,-2).apply{gravity=Gravity.END})
            body.addView(row,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(4)});scaledCards.add(row)
        }
        }
        applyCardScale();if(whole){panel.addView(body,LinearLayout.LayoutParams(-1,-2))}else{sv.addView(body);panel.addView(sv,LinearLayout.LayoutParams(-1,0,1f))};sv.post{sv.scrollTo(0,savedScroll)}
        val resize=label("⠿  Размер · Aa",11f,gold).apply{gravity=Gravity.CENTER;contentDescription=tr("Потяните, чтобы изменить ширину и высоту окна");val icon=getDrawable(R.drawable.ic_scm_overlay_resize)?.mutate();icon?.setTint(gold);icon?.setBounds(0,0,dp(13),dp(13));setCompoundDrawables(icon,null,null,null);compoundDrawablePadding=dp(4)}
        var sx=0f;var sy=0f;var startWidth=0;var startHeight=0
        resize.setOnTouchListener{view,event->when(event.actionMasked){
            MotionEvent.ACTION_DOWN->{sx=event.rawX;sy=event.rawY;startWidth=widthDp;startHeight=heightDp;true}
            MotionEvent.ACTION_MOVE->{val density=resources.displayMetrics.density;widthDp=(startWidth+((event.rawX-sx)/density).toInt()).coerceIn(210,500);heightDp=(startHeight+((event.rawY-sy)/density).toInt()).coerceIn(230,650);sizeWindow();true}
            MotionEvent.ACTION_UP->{saveDisplay();if(kotlin.math.abs(event.rawX-sx)+kotlin.math.abs(event.rawY-sy)<dp(7)){controlsExpanded=!controlsExpanded};view.performClick();fill();true}
            MotionEvent.ACTION_CANCEL->{saveDisplay();fill();true}
            else->false
        }}
        panel.addView(resize,LinearLayout.LayoutParams(-1,dp(24)))
    }
    private fun mark(row:JSONObject,value:Boolean){
        if(!allowed()||offlineExpired())return
        if(demoMode){list?.let{GoldOverlayDemo.mark(it,row.optLong("uid"),value)};if(!minimized)fill();return}
        val cache=offline?:return
        if(cache.mark(row.optLong("uid"),value)){list=cache.snapshot;if(!minimized)fill()}
    }
    override fun onConfigurationChanged(newConfig:android.content.res.Configuration){super.onConfigurationChanged(newConfig);if(minimized)dock() else sizeWindow();fill()}
    private fun removeWindow(){window?.let{runCatching{wm.removeViewImmediate(it)}};window=null;content=null;params=null;scroll=null;scaledTexts.clear();scaledCards.clear();scaledButtons.clear();scaledChecks.clear()}
    override fun onDestroy(){appearance.unregisterOnSharedPreferenceChangeListener(themeListener);scope.cancel();removeWindow();runCatching{unregisterReceiver(screenReceiver)};stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy()}
}
