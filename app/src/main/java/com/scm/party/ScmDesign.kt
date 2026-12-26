package com.scm.party

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import org.json.JSONObject

private val LocalScmLight = compositionLocalOf { false }
private val scmDarkGold = Color(0xFFF8E08A)
private val scmDeepGold = Color(0xFFD4AF37)

@Composable
internal fun ScmTheme(light: Boolean, content: @Composable () -> Unit) = ScmTheme(if(light)ScmStyle.WHITE else ScmStyle.EMERALD,content)

@Composable internal fun ScmTheme(style:ScmStyle,content:@Composable ()->Unit){
    val light=style!=ScmStyle.EMERALD
    val scheme = if (style==ScmStyle.WHITE) lightColorScheme(
        primary = Color(0xFF00683E), onPrimary = Color.White,
        primaryContainer = Color(0xFFCEEFDB), onPrimaryContainer = Color(0xFF00351E),
        secondary = Color(0xFF785600), onSecondary = Color.White,
        secondaryContainer = Color(0xFFF7E6AF), onSecondaryContainer = Color(0xFF4C3500),
        background = Color.White, onBackground = Color(0xFF18251E),
        surface = Color(0xFFFFFFFF), onSurface = Color(0xFF18251E),
        surfaceVariant = Color(0xFFE3EBE6), onSurfaceVariant = Color(0xFF42534A),
        outline = Color(0xFF77877D)
    ) else if(style!=ScmStyle.EMERALD) darkColorScheme(primary=style.accent,onPrimary=style.background,primaryContainer=style.own,onPrimaryContainer=style.text,secondary=style.accent,onSecondary=style.background,secondaryContainer=style.panel,onSecondaryContainer=style.text,background=style.background,onBackground=style.text,surface=style.panel,onSurface=style.text,surfaceVariant=style.own,onSurfaceVariant=style.muted,outline=style.accent.copy(alpha=.6f)) else darkColorScheme(
        primary = scmDarkGold, onPrimary = Color(0xFF211600),
        primaryContainer = Color(0xFF10472D), onPrimaryContainer = Color(0xFFB2F5CD),
        secondary = scmDarkGold, onSecondary = Color(0xFF211600),
        secondaryContainer = Color(0xFF403319), onSecondaryContainer = scmDarkGold,
        background = Color(0xFF020805), onBackground = Color(0xFFF8F5EB),
        surface = Color(0xFF0A2119), onSurface = Color(0xFFF8F5EB),
        surfaceVariant = Color(0xFF12372A), onSurfaceVariant = Color(0xFFCEDBD0),
        outline = Color(0xFF827044), error = Color(0xFFFFAAA0), errorContainer = Color(0xFF49231F)
    )
    CompositionLocalProvider(LocalScmLight provides light,LocalScmStyle provides style) {
        val defaults=Typography()
        val type=defaults.copy(
            headlineSmall=defaults.headlineSmall.copy(fontSize=23.sp,lineHeight=29.sp),
            titleLarge=defaults.titleLarge.copy(fontSize=20.sp,lineHeight=25.sp),
            titleMedium=defaults.titleMedium.copy(fontSize=16.sp,lineHeight=21.sp),
            bodyLarge=defaults.bodyLarge.copy(fontSize=15.sp,lineHeight=20.sp),
            bodyMedium=defaults.bodyMedium.copy(fontSize=14.sp,lineHeight=19.sp),
            labelLarge=defaults.labelLarge.copy(fontSize=13.sp,lineHeight=18.sp)
        )
        MaterialTheme(colorScheme = scheme, typography=type, shapes = Shapes(
            small = RoundedCornerShape(9.dp), medium = RoundedCornerShape(11.dp),
            large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(24.dp)
        )) { CompositionLocalProvider(LocalContentColor provides scheme.onSurface) { content() } }
    }
}

@Composable
private fun panelBorder() = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = if (LocalScmLight.current) .42f else .75f))

@Composable
internal fun ScmCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    val light = LocalScmLight.current
    if(LocalScmStyle.current==ScmStyle.LIQUID_GLASS){
        Surface(modifier=modifier.clip(shape).then(scmGlassSurface()).border(1.dp,Color.White.copy(alpha=.35f),shape),shape=shape,color=Color.Transparent,contentColor=c.onSurface){Column(content=content)}
        return
    }
    Surface(modifier = if(light) modifier else modifier.border(1.dp,metalEdge(),shape), shape = shape,
        border = if(light) panelBorder() else null, color = Color.Transparent, contentColor = c.onSurface,shadowElevation=0.dp) {
        Column(Modifier.background(if(light) Brush.verticalGradient(listOf(c.surface.copy(alpha=.96f),c.surface.copy(alpha=.91f))) else Brush.verticalGradient(listOf(Color(0xE5163023),Color(0xDB081710)))).then(if(light)Modifier else Modifier.scmPanelLight()), content = content)
    }
}

@Composable
internal fun ScmButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
                       content: @Composable RowScope.() -> Unit) {
    val c = MaterialTheme.colorScheme
    val light = LocalScmLight.current
    val shape = RoundedCornerShape(11.dp)
    val gradient = enabled && !light
    val interaction = remember { MutableInteractionSource() }
    val pressedModifier = modifier.then(scmPress(interaction)).heightIn(min = 48.dp)
    val glass=LocalScmStyle.current==ScmStyle.LIQUID_GLASS
    val styled = if(glass)pressedModifier.clip(shape).then(scmGlassSurface()).border(1.dp,Color.White.copy(alpha=.42f),shape) else if (gradient) pressedModifier.shadow(3.dp,shape).clip(shape)
        .background(goldFill()).border(1.dp,metalEdge(),shape).then(scmButtonGlint()) else pressedModifier
    Button(onClick = onClick, modifier = styled, enabled = enabled, shape = shape, interactionSource=interaction,
        colors = ButtonDefaults.buttonColors(containerColor = if (gradient||glass) Color.Transparent else c.secondary,
            contentColor = if(glass)c.onSurface else if (light) c.onSecondary else Color(0xFF211600), disabledContainerColor=if(light)c.surfaceVariant else Color(0xFF3E422F),disabledContentColor=if(light)c.onSurfaceVariant.copy(alpha=.65f) else Color(0xFFD4CBA7)),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp), content = content)
}

@Composable
internal fun ScmOutline(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
                        content: @Composable RowScope.() -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val light=LocalScmLight.current
    val shape=RoundedCornerShape(11.dp)
    val base=modifier.then(scmPress(interaction)).heightIn(min=48.dp)
    val glass=LocalScmStyle.current==ScmStyle.LIQUID_GLASS
    val styled=if(glass)base.clip(shape).then(scmGlassSurface()) else if(!light&&enabled)base.clip(shape).background(Brush.verticalGradient(listOf(Color(0xFF173E24),Color(0xFF08180D)))).border(1.dp,metalEdge(),shape)else base
    OutlinedButton(onClick = onClick, modifier = styled, enabled = enabled, interactionSource=interaction,
        shape = shape, border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = if(enabled) .65f else .22f)),
        colors = ButtonDefaults.outlinedButtonColors(containerColor=if(glass)Color.Transparent else if(light)MaterialTheme.colorScheme.surface.copy(alpha=.90f) else Color.Transparent,contentColor = MaterialTheme.colorScheme.secondary), contentPadding=PaddingValues(horizontal=10.dp,vertical=7.dp), content = content)
}

@Composable
internal fun ScmGlyph(icon: Int, modifier: Modifier = Modifier) {
    val cityIcon=when(icon){
        R.drawable.ic_scm_crown->R.drawable.scm_city_crown
        R.drawable.ic_scm_receipt->R.drawable.scm_city_receipt
        R.drawable.ic_scm_notification->R.drawable.scm_city_notification
        R.drawable.ic_scm_calendar, R.drawable.ic_scm_gold_calendar->R.drawable.scm_city_calendar
        R.drawable.ic_scm_diamond->R.drawable.scm_city_diamond
        R.drawable.ic_scm_guests->R.drawable.scm_city_guests
        R.drawable.ic_scm_ticket->R.drawable.scm_city_ticket
        R.drawable.ic_scm_lock->R.drawable.scm_city_lock
        R.drawable.scm_city_permissions->R.drawable.scm_city_permissions
        R.drawable.ic_scm_palette->R.drawable.scm_city_appearance
        R.drawable.ic_scm_language->R.drawable.scm_city_language
        R.drawable.ic_scm_download->R.drawable.scm_city_updates
        R.drawable.ic_scm_info->R.drawable.scm_city_about
        R.drawable.ic_scm_chat->R.drawable.scm_city_chat
        R.drawable.ic_scm_settings->R.drawable.scm_city_settings
        R.drawable.ic_scm_ranking->R.drawable.scm_city_ranking
        R.drawable.ic_scm_profile, R.drawable.ic_scm_gold_profile->R.drawable.scm_city_profile
        else->null
    }
    if(cityIcon!=null)ScmCityIcon(cityIcon,modifier.then(Modifier.size(22.dp)))
    else Icon(painterResource(icon), null, modifier.then(Modifier.size(22.dp)).then(if(LocalScmLight.current) Modifier else Modifier.scmMetalIcon()), tint = if(LocalScmLight.current) MaterialTheme.colorScheme.secondary else Color.White)
}

@Composable
internal fun ScmActionTile(title: String, subtitle: String, icon: Int, enabled: Boolean = true, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val shape = MaterialTheme.shapes.medium
    val light = LocalScmLight.current
    val glass=LocalScmStyle.current==ScmStyle.LIQUID_GLASS
    Surface(onClick = onClick, enabled = enabled, interactionSource=interaction,
        modifier = Modifier.fillMaxWidth().then(scmPress(interaction)).then(if(glass)Modifier.clip(shape).then(scmGlassSurface()).border(1.dp,Color.White.copy(alpha=.3f),shape) else if(light)Modifier else Modifier.border(1.dp,metalEdge(),shape)), shape = shape,
        border = if(light&&!glass)panelBorder() else null, color = if(glass)Color.Transparent else c.surface.copy(alpha=.94f), contentColor = c.onSurface) {
        Row(Modifier.then(if(light)Modifier else Modifier.background(emeraldFill()).scmPanelLight()).heightIn(min=48.dp).padding(horizontal=10.dp,vertical=7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ScmGoldMedallion(icon,diameter=34)
            Column(Modifier.weight(1f)) {
                Text(scmTr(title), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall, color=if(enabled)c.onSurface else c.onSurfaceVariant)
                if(subtitle.isNotBlank())Text(scmTr(subtitle), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
            Icon(painterResource(R.drawable.ic_scm_arrow), null, Modifier.size(20.dp), tint = if (enabled) c.secondary else c.onSurfaceVariant.copy(alpha = .38f))
        }
    }
}

private fun pageIcon(page: ScmPage) = when (page) {
    ScmPage.HOME -> R.drawable.ic_scm_home
    ScmPage.COLLECTIONS -> R.drawable.ic_scm_calendar
    ScmPage.CHAT -> R.drawable.ic_scm_chat
    ScmPage.NOTIFICATIONS -> R.drawable.ic_scm_notification
    ScmPage.PROFILE -> R.drawable.ic_scm_profile
    ScmPage.SETTINGS -> R.drawable.ic_scm_settings
    ScmPage.STAFF -> R.drawable.ic_scm_staff
}

@Composable
internal fun ScmNavIcon(page:ScmPage,unreadChats:Int,selected:Boolean,iconDp:Int=23){
    BadgedBox(badge={if(page==ScmPage.CHAT&&unreadChats>0)Badge(containerColor=GoldMid,contentColor=Color(0xFF211600)){Text(if(unreadChats>99)"99+" else unreadChats.toString())}}){
        val cityIcon=when(page){
            ScmPage.HOME->R.drawable.scm_city_home
            ScmPage.COLLECTIONS->R.drawable.scm_city_collections
            ScmPage.CHAT->R.drawable.scm_city_chat
            ScmPage.SETTINGS->R.drawable.scm_city_settings
            else->null
        }
        if(cityIcon!=null)ScmCityIcon(cityIcon,Modifier.size(iconDp.dp).then(scmSelectedIcon(selected)))
        else Icon(painterResource(pageIcon(page)),null,Modifier.size(iconDp.dp))
    }
}

internal const val SCM_MAIN_TOPIC = "https://t.me/c/3786224111/327246"

private fun openScmMainTopic(ctx:android.content.Context){
    // Prefer Telegram's private topic deep link; retain the exact HTTPS link as fallback.
    val links=listOf("tg://privatepost?channel=3786224111&post=327246",SCM_MAIN_TOPIC)
    for(link in links){
        try{
            ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(link)))
            return
        }catch(_:android.content.ActivityNotFoundException){}catch(_:SecurityException){}
    }
    android.widget.Toast.makeText(ctx,"Не удалось открыть группу SCM в Telegram",android.widget.Toast.LENGTH_SHORT).show()
}

internal fun scmStackHeaderActions(widthDp:Int,fontScale:Float,hasOverlay:Boolean):Boolean {
    val reserved=if(hasOverlay)196 else 152
    return widthDp < reserved+ (160*fontScale.coerceAtLeast(1f)).toInt()
}

@Composable
private fun ScmHeaderButton(onClick:()->Unit, description:String, icon:Int, framed:Boolean = false,alert:Boolean=false){
    val shape=RoundedCornerShape(11.dp)
    val interaction=remember{MutableInteractionSource()}
    IconButton(onClick=onClick,modifier=Modifier.size(48.dp),interactionSource=interaction){
        Box(Modifier.size(28.dp).then(scmPress(interaction)).then(if(framed) Modifier.clip(shape)
            .background(Brush.verticalGradient(listOf(if(alert)Color(0xFF902525) else Color(0xFF075239),if(alert)Color(0xFF350909) else Color(0xFF031C12))))
            .border(1.dp,metalEdge(),shape) else Modifier),contentAlignment=Alignment.Center){
            Icon(painterResource(icon),description,Modifier.size(22.dp),tint=if(alert)Color(0xFFFF7777) else MaterialTheme.colorScheme.secondary)
        }
    }
}

@Composable internal fun ScmHeaderActions(onTelegram:()->Unit,onNotifications:()->Unit,onOverlay:(()->Unit)?=null,unreadNotices:Boolean=false){
    if(onOverlay!=null){
        var active by remember{mutableStateOf(ScmDynamicOverlay.running)}
        LaunchedEffect(Unit){while(true){active=ScmDynamicOverlay.running;kotlinx.coroutines.delay(750)}}
        val interaction=remember{MutableInteractionSource()}
        val shape=RoundedCornerShape(10.dp)
        IconButton(onClick=onOverlay,modifier=Modifier.size(48.dp),interactionSource=interaction){
            Box(Modifier.size(32.dp).then(scmPress(interaction)).clip(shape)
                .background(if(active)Color(0xFF176345) else Color.Transparent)
                .border(1.dp,if(active)Color(0xFF66DCA0) else MaterialTheme.colorScheme.secondary.copy(alpha=.45f),shape),contentAlignment=Alignment.Center){
                Icon(painterResource(R.drawable.ic_scm_header_overlay),if(active)"Оверлей включён" else "Оверлей выключен",Modifier.size(25.dp),tint=MaterialTheme.colorScheme.secondary)
                if(active)Box(Modifier.align(Alignment.BottomEnd).padding(3.dp).size(5.dp).background(Color(0xFF75FFAA),CircleShape))
            }
        }
    }
    ScmHeaderButton(onNotifications,if(unreadNotices)"Есть непрочитанные уведомления" else "Уведомления",R.drawable.ic_scm_notification,alert=unreadNotices)
}

@Composable
internal fun ScmServerStatus(online:Boolean){
    val glow=if(online)Color(0xFF35D477) else Color(0xFFFF595E)
    Box(Modifier.size(44.dp).background(Brush.radialGradient(listOf(glow.copy(alpha=.45f),Color.Transparent)),CircleShape)
        .semantics { contentDescription=if(online)"Сервер подключён" else "Сервер отключён" },contentAlignment=Alignment.Center){
        Image(painterResource(R.drawable.scm_logo),null,Modifier.size(34.dp).clip(CircleShape).border(1.dp,glow,CircleShape))
    }
}

@Composable
private fun ScmBurgerMenu(page:ScmPage,role:String?,busy:Boolean,canRefresh:Boolean,unreadChats:Int,onPage:(ScmPage)->Unit,onRefresh:()->Unit,onStaffMode:(Boolean)->Unit){
    var menuOpen by remember { mutableStateOf(false) }
    val colors=MaterialTheme.colorScheme
    Box {
        IconButton(onClick={menuOpen=true}){
            BadgedBox(badge={if(unreadChats>0)Badge(containerColor=GoldMid,contentColor=Color(0xFF211600)){Text(if(unreadChats>99)"99+" else unreadChats.toString())}}){
                Icon(painterResource(R.drawable.ic_scm_header_menu),"Меню",Modifier.size(22.dp),tint=colors.secondary)
            }
        }
        DropdownMenu(expanded=menuOpen,onDismissRequest={menuOpen=false},containerColor=colors.surface){
            DropdownMenuItem(text={Text(scmTr("Панель администратора"))},leadingIcon={ScmGlyph(R.drawable.ic_scm_staff)},onClick={menuOpen=false;onStaffMode(false)})
            if(role=="superadmin")DropdownMenuItem(text={Text(scmTr("Панель суперадмина"))},leadingIcon={ScmGlyph(R.drawable.ic_scm_crown)},onClick={menuOpen=false;onStaffMode(true)})
            HorizontalDivider(color=colors.secondary.copy(alpha=.3f))
            DropdownMenuItem(text={Text(scmTr("Обновить данные"),color=colors.onSurface)},leadingIcon={ScmGlyph(R.drawable.ic_scm_refresh)},enabled=canRefresh&&!busy,onClick={menuOpen=false;onRefresh()})
        }
    }
}

// Child gestures (sliders, galleries, scrolling lists) keep priority. A drag changes
// the section only after release and only if it crosses the navigation threshold.
internal val LocalChatListSwipe = compositionLocalOf<Modifier> { Modifier }

private fun Modifier.scmTabSwipe(page: ScmPage, enabled: Boolean, onPage: (ScmPage) -> Unit): Modifier =
    if (!enabled) this else pointerInput(page, onPage) {
        var distance = 0f
        detectHorizontalDragGestures(
            onDragStart = { distance = 0f },
            onDragCancel = { distance = 0f },
            onDragEnd = { adjacentMainPage(page, distance / density)?.let(onPage) }
        ) { change, amount ->
            change.consume()
            distance += amount
        }
    }

@Composable
internal fun ScmFloatingNavigation(page:ScmPage,busy:Boolean,unreadChats:Int,onPage:(ScmPage)->Unit,swipeEnabled:Boolean=true){
    val latestOnPage = rememberUpdatedState(onPage)
    val stableOnPage = remember { { target: ScmPage -> latestOnPage.value(target) } }
    val colors=MaterialTheme.colorScheme
    val light=LocalScmLight.current
    val glass=LocalScmStyle.current==ScmStyle.LIQUID_GLASS
    val shape=RoundedCornerShape(if(glass)22.dp else 14.dp)
    val pages=mainNavigation()
    val selectedIndex=pages.indexOfFirst{page==it||(page==ScmPage.NOTIFICATIONS&&it==ScmPage.SETTINGS)}
    val position by androidx.compose.animation.core.animateFloatAsState(selectedIndex.coerceAtLeast(0).toFloat(),
        if(glass&&LocalScmMotion.current)androidx.compose.animation.core.spring(dampingRatio=.82f,stiffness=380f) else androidx.compose.animation.core.snap(),label="glassLensPosition")
    Box(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=2.dp),contentAlignment=Alignment.Center){
        Box(Modifier.fillMaxWidth().testTag("scm_floating_navigation")
            .scmTabSwipe(page,swipeEnabled&&!busy,stableOnPage)
            .clip(shape).then(if(glass)scmGlassSurface().border(1.dp,Color.White.copy(alpha=.32f),shape) else Modifier.background(Brush.verticalGradient(if(light)listOf(colors.surface.copy(alpha=.88f),colors.surfaceVariant.copy(alpha=.78f)) else listOf(Color(0xE0123021),Color(0xD0081B11)))))
            .padding(horizontal=4.dp,vertical=1.dp)){
            if(glass&&selectedIndex>=0&&pages.isNotEmpty()){
                BoxWithConstraints(Modifier.matchParentSize()){
                    val cellWidth=(maxWidth-3.dp*(pages.size-1))/pages.size
                    val lensShape=RoundedCornerShape(17.dp)
                    Box(Modifier.offset(x=(cellWidth+3.dp)*position.coerceIn(0f,(pages.size-1).toFloat()))
                        .width(cellWidth.coerceAtLeast(0.dp)).fillMaxHeight().clip(lensShape)
                        .then(scmGlassSurface()).background(colors.secondary.copy(alpha=.12f))
                        .border(1.dp,Color.White.copy(alpha=.45f),lensShape))
                }
            }
            Row(Modifier.fillMaxWidth().selectableGroup(),horizontalArrangement=Arrangement.spacedBy(3.dp),verticalAlignment=Alignment.CenterVertically){
            pages.forEach{item->
                val selected=page==item||(page==ScmPage.NOTIFICATIONS&&item==ScmPage.SETTINGS)
                val cellShape=RoundedCornerShape(if(glass)17.dp else 9.dp)
                val tint=if(selected)colors.secondary else colors.secondary.copy(alpha=.82f)
                Column(Modifier.weight(1f).clip(cellShape)
                    .background(if(glass)Color.Transparent else if(selected)colors.secondary.copy(alpha=if(light).16f else .14f) else Color.Transparent)
                    .selectable(selected=selected,enabled=!busy,role=Role.Tab,onClick={onPage(item)})
                    .testTag("scm_nav_"+item.name).heightIn(min=48.dp).padding(horizontal=2.dp,vertical=2.dp),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                    CompositionLocalProvider(LocalContentColor provides tint){ScmNavIcon(item,unreadChats,selected)}
                    Text(scmTr(item.label),color=if(selected)colors.secondary else colors.onSurfaceVariant,style=MaterialTheme.typography.labelSmall,
                        textAlign=TextAlign.Center,softWrap=true)
                }
            }
        }
        }
    }
}

@Composable
internal fun ScmShell(page: ScmPage, role: String?, connected: Boolean, busy: Boolean, canRefresh: Boolean, serverOnline: Boolean,
                      onPage: (ScmPage) -> Unit, onRefresh: () -> Unit, onNotifications: () -> Unit,
                      unreadChats: Int = 0, onStaffMode:(Boolean)->Unit={onPage(ScmPage.STAFF)}, routeKey: Any? = page, onBack: (() -> Unit)? = null, screenTitle: String? = null, onOverlay:(()->Unit)?=null, unreadNotices:Boolean=false, cinemaToken:String?=null, cinemaForeground:Boolean=true, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ctx=LocalContext.current
    val configuration = LocalConfiguration.current
    val wide = useSideNavigation(configuration.screenWidthDp, configuration.screenHeightDp)
    val chatKeyboard = page==ScmPage.CHAT && WindowInsets.ime.getBottom(LocalDensity.current)>0
    val cinema=remember(cinemaToken){CinemaState()}
    val showActions=connected && page!=ScmPage.CHAT && page!=ScmPage.SETTINGS && page!=ScmPage.NOTIFICATIONS
    val route = routeKey as? Triple<*,*,*>
    val rootTab = page in mainNavigation() && (route == null ||
        (route.first == page && route.second == "" && route.third == 0))
    val swipeEnabled = connected && !busy && rootTab && !cinema.show &&
        WindowInsets.ime.getBottom(LocalDensity.current) == 0
    val latestOnPage = rememberUpdatedState(onPage)
    val stableOnPage = remember { { target: ScmPage -> latestOnPage.value(target) } }
    // Keep independent scroll positions across root-tab changes and viewport reflows.
    val homeScroll = rememberScrollState()
    val collectionsScroll = rememberScrollState()
    val settingsScroll = rememberScrollState()
    val listSwipe = Modifier.scmTabSwipe(page,swipeEnabled && page==ScmPage.CHAT,stableOnPage)
    val compactChat = connected && page==ScmPage.CHAT && (chatKeyboard || (wide && configuration.screenHeightDp<480))
    Box(Modifier.fillMaxSize()) {
    // Chat has its own existing colour theme, never a city image or video.
    if(page==ScmPage.CHAT){
        val chatStyle=LocalScmChatStyle.current?:LocalScmStyle.current
        Box(Modifier.matchParentSize().background(chatStyle.background).testTag("scm_chat_plain_background"))
    }else{
        ScmCityBackground(Modifier.matchParentSize().testTag("scm_app_city_background"),city=true,animate=true)
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        if(!compactChat && !(connected && page==ScmPage.CHAT && (routeKey as? Triple<*,*,*>)?.second!="support")) Surface(color = Color.Transparent,contentColor=colors.onSurface) {
            BoxWithConstraints(Modifier.fillMaxWidth() .testTag("scm_transparent_header")){
            val staffMenu=connected&&isStaffRole(role)
            val fontScale=androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceIn(1f,2f)
            val requiredWidth=if(cinemaToken!=null){
                (if(onBack!=null&&staffMenu)400f else 352f)+104f*(fontScale-1f)
            }else if(onBack!=null&&staffMenu)330f else 280f
            val collections=page==ScmPage.COLLECTIONS
            val stackActions=showActions&&!collections&&maxWidth.value<requiredWidth
            val compactCinema=collections&&maxWidth.value<requiredWidth
            Column(Modifier.fillMaxWidth().padding(horizontal=6.dp)){
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if(onBack!=null)IconButton(onClick=onBack,modifier=Modifier.size(48.dp)){Icon(painterResource(R.drawable.ic_scm_back),"Назад",Modifier.size(22.dp),tint=colors.secondary)}
                    else if(staffMenu)ScmBurgerMenu(page,role,busy,canRefresh,unreadChats,onPage,onRefresh,onStaffMode) else Spacer(Modifier.size(44.dp))
                    Box(Modifier.weight(1f),contentAlignment=Alignment.CenterStart){ScmServerStatus(serverOnline)}
                    if(showActions&&!stackActions&&cinemaToken!=null)CinemaButton(cinema,compactCinema)
                    if(showActions && !stackActions)ScmHeaderActions({openScmMainTopic(ctx)},onNotifications,onOverlay,unreadNotices)
                    if(staffMenu&&onBack!=null)ScmBurgerMenu(page,role,busy,canRefresh,unreadChats,onPage,onRefresh,onStaffMode)
                    if(!connected)IconButton(enabled = !busy && canRefresh, onClick = onRefresh) {
                        Icon(painterResource(R.drawable.ic_scm_refresh), "Обновить данные", tint = if (!busy && canRefresh) colors.secondary else colors.onSurface.copy(alpha = .38f))
                    }
                }
                if(stackActions) Row(Modifier.fillMaxWidth().testTag("scm_secondary_actions"),horizontalArrangement=Arrangement.End,verticalAlignment=Alignment.CenterVertically){
                    if(cinemaToken!=null)Box(Modifier.weight(1f,fill=false)){CinemaButton(cinema)}
                    ScmHeaderActions({openScmMainTopic(ctx)},onNotifications,onOverlay,unreadNotices)
                }
                if(screenTitle!=null&&(!connected||onBack!=null))Text(scmTr(screenTitle),Modifier.fillMaxWidth().padding(bottom=2.dp),style=MaterialTheme.typography.titleSmall,fontWeight=FontWeight.Bold,color=colors.onSurface,textAlign=TextAlign.Center,maxLines=2)
            }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = colors.secondary)
        Box(Modifier.weight(1f).fillMaxWidth().testTag("scm_tab_content")
            // Chat conversations own horizontal gestures; use the bottom menu there.
            .scmTabSwipe(page,swipeEnabled && page!=ScmPage.CHAT,stableOnPage), contentAlignment = Alignment.TopCenter) {
            key(page,routeKey) {
                val scroll = if (rootTab) when(page) {
                    ScmPage.HOME -> homeScroll
                    ScmPage.COLLECTIONS -> collectionsScroll
                    ScmPage.SETTINGS -> settingsScroll
                    else -> rememberScrollState()
                } else rememberScrollState()
                CompositionLocalProvider(LocalChatListSwipe provides listSwipe) {
                Column(Modifier.widthIn(max = 960.dp).fillMaxWidth().then(scmReveal(routeKey)).then(if(page==ScmPage.CHAT && connected) Modifier.fillMaxHeight() else Modifier.verticalScroll(scroll))
                    .padding(horizontal = if(compactChat)8.dp else if (wide) 24.dp else 12.dp, vertical = if(compactChat)4.dp else 7.dp),
                    verticalArrangement = Arrangement.spacedBy(if(page==ScmPage.CHAT)4.dp else 7.dp), content = content)
                }
            }
        }
        if (connected && !chatKeyboard) ScmFloatingNavigation(page,busy,unreadChats,onPage,swipeEnabled)
    }
    if(cinemaToken!=null && showActions)ScmCinema(cinemaToken,role,cinema,cinemaForeground)
    }
}

@Composable
internal fun ScmSection(title: String, subtitle: String = "") {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(scmTr(title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        if (subtitle.isNotBlank()) Text(scmTr(subtitle), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun ScmBanner(message: String, failure: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.medium, color = if (failure) Color(0xFF301B16) else colors.primaryContainer,
        contentColor = if (failure) Color(0xFFFFDAD2) else colors.onPrimaryContainer, modifier = Modifier.fillMaxWidth(),border=BorderStroke(1.dp,if(failure)Color(0xFFAD7049)else Color(0xFF39774D))) {
        Row(Modifier.padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
            Icon(painterResource(if(failure)R.drawable.ic_scm_warning else R.drawable.ic_scm_info),null,Modifier.size(21.dp),tint=if(failure)Color(0xFFFFBD90)else Color(0xFF89E9A5))
            Text(scmTr(message), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun ScmBalance(data: JSONObject) {
    val c = MaterialTheme.colorScheme
    ScmCard(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Surface(shape = RoundedCornerShape(50), color = c.secondaryContainer) { Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) { ScmGlyph(R.drawable.ic_scm_coins) } }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(scmTr("Ебалы"), style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                Text(if (data.isNull("balance")) "Недоступен" else "${data.optString("balance")} Е", style = MaterialTheme.typography.headlineMedium, color = c.secondary, fontWeight = FontWeight.Bold)
                Text(scmTr("Общий баланс Android и Telegram"), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
internal fun ScmProfile(data: JSONObject, token: String?) {
    val c = MaterialTheme.colorScheme
    ScmCard(Modifier.fillMaxWidth()) { Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        ScmAvatar(token, data.avatarRef(), 76.dp, R.drawable.scm_logo)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            ScmName(data.optString("nickname").ifBlank { "Участник SCM" }, data.optString("role"))
            Text(data.optString("tag"), color = c.secondary)
            ScmPill(staffRoleLabel(data.optString("role")))
            Text(scmTr("Активный профиль: ")+"${data.optString("active_nickname")} · ${data.optString("active_tag")}", style = MaterialTheme.typography.bodySmall)
        }
    } }
}

@Composable
internal fun ScmPill(label: String, positive: Boolean = false) {
    val c = MaterialTheme.colorScheme
    Surface(color = if (positive) c.primaryContainer else c.secondaryContainer, contentColor = if(positive) c.onPrimaryContainer else c.onSecondaryContainer, shape = RoundedCornerShape(50)) {
        Text(scmTr(label), Modifier.padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun ScmRoundStatus(open: Boolean, full:Boolean=false) {
    val c = MaterialTheme.colorScheme
    val statusColor by animateColorAsState(if(full) Color(0xFF473A13) else if (open) c.primaryContainer else c.surfaceVariant, tween(if(LocalScmMotion.current)180 else 0), label = "roundStatus")
    val statusText by animateColorAsState(if(full) GoldLight else if (open) c.onPrimaryContainer else c.onSurfaceVariant, tween(if(LocalScmMotion.current)180 else 0), label = "roundStatusText")
    Surface(color = statusColor, shape = RoundedCornerShape(50), contentColor = statusText) {
        Text(scmTr(if(full) "Сбор набран" else if (open) "Идёт набор" else "Закрыт"), Modifier.padding(horizontal = 9.dp, vertical = 5.dp), style = MaterialTheme.typography.labelSmall,fontWeight=FontWeight.SemiBold)
    }
}

@Composable
internal fun ScmRoundHeader(item: JSONObject) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ScmGlyph(R.drawable.ic_scm_crown)
        Text(scmTr("Сбор №")+"${item.optInt("slot")}", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        ScmRoundStatus(item.optBoolean("open"))
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ScmGlyph(R.drawable.ic_scm_calendar)
        Text(scmTr("Начало: ")+"${item.optString("time").ifBlank { "Не назначено" }}", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun ScmFreePlaces(item: JSONObject, compact: Boolean = false) {
    if (!item.optBoolean("open")) return
    val places = item.optJSONObject("places")
    val c = MaterialTheme.colorScheme
    if (places == null) {
        Text(scmTr("Свободные места: данные недоступны"), style = MaterialTheme.typography.bodySmall)
        return
    }
    Text(scmTr("Свободные места"), style = MaterialTheme.typography.labelLarge, color = c.secondary)
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        val categories = listOf(Triple("dealer", "Дилеры", R.drawable.ic_scm_crown),
            Triple("guest", "Гости", R.drawable.ic_scm_guests), Triple("ruby", "За алмазы", R.drawable.ic_scm_diamond))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (compact && useCompactPlaces(maxWidth.value.toInt(), LocalDensity.current.fontScale)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    for ((key, label, icon) in categories) {
                        val free = places.optInt(key, -1)
                        Surface(Modifier.weight(1f), shape = MaterialTheme.shapes.small, color = c.surfaceVariant) {
                            Column(Modifier.padding(horizontal = 4.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                ScmGlyph(icon)
                                Text(scmTr(label), style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
                                Text(placeCountLabel(free), fontWeight = FontWeight.Bold, color = if (free > 0) c.primary else c.onSurfaceVariant, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            } else Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                for ((key, label, icon) in categories) {
                    val free = places.optInt(key, -1)
                    Surface(shape = MaterialTheme.shapes.small, color = c.surfaceVariant) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ScmGlyph(icon)
                            Text(scmTr(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Text(placeCountLabel(free), color = if (free > 0) c.primary else c.onSurfaceVariant, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        if (places.has("tickets")) Text(scmTr("Осталось билетов: ")+"${places.optInt("tickets")}", style = MaterialTheme.typography.bodySmall)
        if (places.optInt("dealer_seats") > places.optInt("dealer")) Text(scmTr("Дилерские места ограничены остатком билетов"), style = MaterialTheme.typography.bodySmall)
        val guestMode = places.optString("guest_mode")
        if (guestMode in listOf("e", "legacy")) Text(scmTr("Из них за Е / пропуск: ")+"${places.optInt("paid_guest")}", style = MaterialTheme.typography.bodySmall)
        if (guestMode == "random") Text(scmTr("Гости: рандомайзер"), style = MaterialTheme.typography.bodySmall)
        if (guestMode == "none") Text(scmTr("Гостевой набор отключён"), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun ScmName(name: String, staffRole: String?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (isStaffRole(staffRole)) Icon(
            painterResource(if (staffRole == "superadmin") R.drawable.ic_scm_crown else R.drawable.ic_scm_staff),
            contentDescription = staffRoleLabel(staffRole), modifier = Modifier.size(20.dp),
            tint = GoldMid)
        Text(name.ifBlank { "Участник" }, modifier = Modifier.weight(1f, fill = false), fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable internal fun ScmCopyText(value:String,label:String,modifier:Modifier=Modifier){
    val ctx=LocalContext.current
    if(value.isNotBlank()&&value!="—")Text(value,modifier.clickable{
        val clipboard=ctx.getSystemService(android.content.ClipboardManager::class.java)
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(label,value))
        android.widget.Toast.makeText(ctx,"Скопировано: $label",android.widget.Toast.LENGTH_SHORT).show()
    }.padding(vertical=4.dp),color=GoldLight,style=MaterialTheme.typography.bodyMedium)
}

@Composable internal fun ScmTelegramContact(username:String,uid:Long){
    val ctx=LocalContext.current
    val handle=username.trim().removePrefix("@").takeIf{it.matches(Regex("[A-Za-z0-9_]{5,32}"))}
    fun open(uri:String){
        try{ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(uri)))}
        catch(_:Exception){android.widget.Toast.makeText(ctx,"Не удалось открыть Telegram. Скопируйте ID или имя.",android.widget.Toast.LENGTH_SHORT).show()}
    }
    if(handle!=null)ScmCopyText("@"+handle,"Telegram")
    if(uid>0)ScmOutline({open("tg://user?id=$uid")},Modifier.fillMaxWidth()){Text(scmTr("Открыть личный чат по Telegram ID"))}
    if(handle!=null)ScmOutline({open("https://t.me/$handle")},Modifier.fillMaxWidth()){Text(scmTr("Открыть по @username"))}
    if(uid>0||handle!=null)Text(scmTr("Если Telegram не находит аккаунт, попробуйте другой способ. Имя пользователя может измениться; открытие по ID зависит от Telegram."),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun ScmParticipant(name: String, tag: String, role: String, source: String, staffRole: String? = null, avatarRef: String? = null, token: String? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ScmAvatar(token, avatarRef, 40.dp, when(role) {
            "donat" -> R.drawable.ic_scm_crown; "ruby" -> R.drawable.ic_scm_diamond; else -> R.drawable.ic_scm_profile
        })
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                Icon(painterResource(when(role){"donat"->R.drawable.ic_scm_crown;"ruby"->R.drawable.ic_scm_diamond;else->R.drawable.ic_scm_profile}),null,Modifier.size(16.dp),tint=if(role=="ruby")Color(0xFF84DFFF)else GoldMid)
                Text(scmTr(roleLabel(role)), style=MaterialTheme.typography.labelMedium,color=if(role=="ruby")Color(0xFF84DFFF)else GoldLight)
            }
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
                ScmCopyText(name,"Игровой ник",Modifier.weight(1f,false))
                
            }
            ScmCopyText(tag,"Игровой тег")
            when(staffRole){
                "admin","superadmin"->Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){
                    ScmGlyph(if(staffRole=="superadmin")R.drawable.ic_scm_crown else R.drawable.ic_scm_staff,Modifier.size(14.dp))
                    Text(if(staffRole=="superadmin")"Администратор" else "Модератор",style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.secondary)
                }
            }
        }
        if(source in listOf("android", "telegram"))ScmPill(sourceLabel(source), source == "android")
    }
}

@Composable
internal fun ScmHomeRounds(data: JSONObject, onOpen: (Int) -> Unit) {
    val rounds = data.optJSONArray("collections").objects()
    if (rounds.isEmpty()) Text(scmTr("Данные сборов пока недоступны"))
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (useRoundColumns(maxWidth.value.toInt())) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            rounds.forEach { item -> ScmRoundPreview(item, Modifier.weight(1f), onOpen) }
        } else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            rounds.forEach { item -> ScmRoundPreview(item, Modifier.fillMaxWidth(), onOpen) }
        }
    }
}

@Composable
private fun ScmRoundPreview(item: JSONObject, modifier: Modifier, onOpen: (Int) -> Unit) {
    val slot = item.optInt("slot")
    ScmCard(modifier) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ScmRoundHeader(item)
            ScmFreePlaces(item, compact = true)
            val own = item.optJSONArray("own_entries")?.length() ?: 0
            Text(if (own > 0) "Есть ваша заявка" else "Нет вашей заявки", style = MaterialTheme.typography.bodySmall)
            item.optJSONArray("roster")?.let { Text(scmTr("Участников в списке: ")+"${it.length()}", style = MaterialTheme.typography.labelMedium) }
            ScmButton(onClick = { onOpen(slot) }, modifier = Modifier.fillMaxWidth()) { Text(scmTr("Открыть сбор")) }
        }
    }
}

@Composable
internal fun ScmDialog(onDismissRequest: () -> Unit, confirmButton: @Composable () -> Unit,
                       dismissButton: (@Composable () -> Unit)? = null,
                       title: (@Composable () -> Unit)? = null, text: (@Composable () -> Unit)? = null, wide: Boolean = false) {
    val c = MaterialTheme.colorScheme
    val width = dialogWidth(LocalConfiguration.current.screenWidthDp, wide).dp
    AlertDialog(onDismissRequest = onDismissRequest, confirmButton = confirmButton, dismissButton = dismissButton,
        modifier = Modifier.width(width).heightIn(max=(LocalConfiguration.current.screenHeightDp*.88f).dp).then(scmReveal(Unit,5f)).then(if(LocalScmStyle.current==ScmStyle.LIQUID_GLASS)Modifier.clip(MaterialTheme.shapes.large).background(Color(0xD91B292D)).then(scmGlassSurface()).border(1.dp,Color.White.copy(alpha=.38f),MaterialTheme.shapes.large)else Modifier.border(1.dp,metalEdge(),MaterialTheme.shapes.large)), properties = DialogProperties(usePlatformDefaultWidth = false),
        title = title, text = text, shape = MaterialTheme.shapes.large,
        containerColor = if(LocalScmStyle.current==ScmStyle.LIQUID_GLASS)Color.Transparent else c.surface, titleContentColor = c.secondary, textContentColor = c.onSurface, tonalElevation = 0.dp)
}

@Composable
internal fun ScmRoleCard(title: String, subtitle: String, availability: String, icon: Int,
                         available: Boolean, content: @Composable ColumnScope.() -> Unit) {
    val c = MaterialTheme.colorScheme
    val glass=LocalScmStyle.current==ScmStyle.LIQUID_GLASS
    Surface(modifier = Modifier.fillMaxWidth().then(if(glass)Modifier.clip(MaterialTheme.shapes.medium).then(scmGlassSurface()).border(1.dp,Color.White.copy(alpha=.28f),MaterialTheme.shapes.medium)else Modifier), shape = MaterialTheme.shapes.medium,
        color = if(glass)Color.Transparent else c.surface, contentColor=c.onSurface,border = if(glass)null else panelBorder()) {
        Column(Modifier.then(if(glass)Modifier else Modifier.background(emeraldFill()).scmPanelLight()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(shape = MaterialTheme.shapes.small, color = c.secondaryContainer) {
                    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { ScmGlyph(icon) }
                }
                Column(Modifier.weight(1f)) {
                    Text(scmTr(title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if(subtitle.isNotBlank())Text(scmTr(subtitle), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
            }
            Text(scmTr(availability), color = if (available) c.primary else c.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
            content()
        }
    }
}

@Composable
internal fun ScmReceiptStatus(status: String) {
    val c = MaterialTheme.colorScheme
    val positive = status in listOf("approved", "redeemed_e", "not_required")
    Surface(shape = MaterialTheme.shapes.small,
        color = if (status == "rejected") c.errorContainer else if (positive) c.primaryContainer else c.secondaryContainer,
        contentColor = if (status == "rejected") c.onErrorContainer else if (positive) c.onPrimaryContainer else c.onSecondaryContainer) {
        Text(scmTr(receiptLabel(status)), Modifier.padding(horizontal = 12.dp, vertical = 7.dp), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun ScmStaffTabs(receipts: Boolean, participantCount: Int, receiptCount: Int, busy: Boolean, onSelect: (Boolean) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (review in listOf(false, true)) {
            val label = if (review) "Чеки ($receiptCount)" else "Участники ($participantCount)"
            if (review == receipts) ScmButton(onClick = { onSelect(review) }, enabled = !busy, modifier = Modifier.weight(1f)) { Text(scmTr(label)) }
            else ScmOutline(onClick = { onSelect(review) }, enabled = !busy, modifier = Modifier.weight(1f)) { Text(scmTr(label)) }
        }
    }
    if (receipts) Text(scmTr("Проверка заявок и докупок"), color = c.secondary, style = MaterialTheme.typography.labelLarge)
}

@Composable
internal fun ScmSettingSwitch(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ScmCard(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(scmTr(title), fontWeight = FontWeight.SemiBold)
                if(subtitle.isNotBlank())Text(scmTr(subtitle), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ScmLivingSwitch(checked,onChange)
        }
    }
}

/** Actions use the original server snapshots and are composed only while expanded. */
@Composable
internal fun ScmParticipantActions(participant: JSONObject, busy: Boolean, content: @Composable ColumnScope.() -> Unit) {
    if (!hasParticipantActions(participant.optJSONObject("review") != null, participant.optJSONObject("transfer") != null, participant.optJSONObject("removal") != null)) return
    var expanded by remember(participant) { mutableStateOf(false) }
    ScmOutline(onClick = { expanded = !expanded }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
        Text(if (expanded) "Скрыть действия" else "Действия участника")
    }
    if (expanded) Column(Modifier.fillMaxWidth().then(scmReveal(Unit,6f)), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

/** Decorative edge: no hit targets, no clipping of content, respects system bars. */
@Composable internal fun ScmWindowEdge(modifier:Modifier=Modifier){
    if(LocalScmStyle.current==ScmStyle.EMERALD)Box(modifier.safeDrawingPadding().padding(2.dp).border(.75.dp,metalEdge(),RoundedCornerShape(15.dp)))
}

/** Shared switch retains Material toggle semantics and disabled behavior. */
@Composable internal fun ScmLivingSwitch(checked:Boolean,onChange:(Boolean)->Unit,enabled:Boolean=true){
    val motion=LocalScmMotion.current
    val palette=MaterialTheme.colorScheme
    val accent=if(LocalScmStyle.current==ScmStyle.EMERALD)GoldLight else palette.primary
    val glow by animateColorAsState(if(checked)accent else palette.outline,tween(if(motion)180 else 0),label="livingGlassColor")
    val lens by androidx.compose.animation.core.animateFloatAsState(if(checked)1f else .78f,tween(if(motion)180 else 0),label="livingGlassLens")
    Switch(checked=checked,onCheckedChange=onChange,enabled=enabled,
        colors=SwitchDefaults.colors(checkedThumbColor=accent,checkedTrackColor=palette.primaryContainer,checkedBorderColor=glow,uncheckedThumbColor=palette.onSurfaceVariant,uncheckedTrackColor=palette.surfaceVariant,uncheckedBorderColor=palette.outline),
        thumbContent={Box(Modifier.size((12f*lens).dp).clip(CircleShape).background(Brush.radialGradient(listOf(Color.White.copy(alpha=if(enabled).85f else .20f),glow.copy(alpha=if(enabled).45f else .12f)))))})
}

/** Continuous settings retain their original range and callback. */
@Composable internal fun ScmLivingSlider(value:Float,onValueChange:(Float)->Unit,valueRange:ClosedFloatingPointRange<Float>,enabled:Boolean=true){
    val palette=MaterialTheme.colorScheme
    Slider(value=value,onValueChange=onValueChange,valueRange=valueRange,enabled=enabled,colors=SliderDefaults.colors(thumbColor=palette.secondary,activeTrackColor=palette.primary,inactiveTrackColor=palette.surfaceVariant))
}
