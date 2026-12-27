package com.scm.party

import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import java.util.UUID
import java.io.File

class ScmDirectUiTest{
    @get:Rule val rule=createComposeRule()
    @Test fun jumpInBothChatDirections(){
        val reversed=androidx.compose.runtime.mutableStateOf(false)
        val count=androidx.compose.runtime.mutableIntStateOf(60)
        val recording=androidx.compose.runtime.mutableStateOf(false)
        rule.setContent{ScmTheme(false){
            androidx.compose.runtime.key(reversed.value){
                val reverse=reversed.value
                val list=androidx.compose.foundation.lazy.rememberLazyListState(if(reverse)0 else 59)
                val scroll=rememberJumpScroll(reverse)
                Box(Modifier.fillMaxSize().safeDrawingPadding()){
                    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize().jumpScroll(scroll).testTag("timeline"),
                        state=list,reverseLayout=reverse){
                        items(count.intValue,key={if(reverse)count.intValue-1-it else it}){i->
                            androidx.compose.material3.Text("Строка "+i,Modifier.height(72.dp))
                        }
                    }
                    ScmJumpButton(list,scroll,reverse,!recording.value,(count.intValue-1 downTo 0).map{it to true})
                }
            }
        }}
        for(reverse in listOf(false,true)){
            rule.runOnIdle{reversed.value=reverse;count.intValue=60}
            val timeline=rule.onNodeWithTag("timeline")
            val jump=rule.onNodeWithContentDescription("К последнему сообщению")
            jump.assertDoesNotExist()
            timeline.performTouchInput{swipe(center.copy(y=height*.12f),center.copy(y=height*.88f),900)}
            rule.waitForIdle()
            jump.assertDoesNotExist()
            timeline.performTouchInput{swipe(center.copy(y=height*.78f),center.copy(y=height*.48f),900)}
            jump.assertIsDisplayed()
            rule.runOnIdle{recording.value=true}
            jump.assertDoesNotExist()
            rule.runOnIdle{recording.value=false;count.intValue=61}
            rule.onNodeWithText("1").assertIsDisplayed()
            jump.performClick()
            rule.waitForIdle()
            jump.assertDoesNotExist()
        }
    }
    @Test fun unfoldKeepsContent(){
        check(foldChange(360,360)==0 && foldChange(360,720)==1 && foldChange(720,360)==-1)
        check(foldChange(360,395)==0 && foldChange(700,840)==0)
        val width=androidx.compose.runtime.mutableIntStateOf(360)
        var page=ScmPage.HOME
        var remembered:Any?=null
        rule.setContent{
            val config=android.content.res.Configuration(androidx.compose.ui.platform.LocalConfiguration.current)
            config.screenWidthDp=width.intValue
            config.screenHeightDp=820
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalConfiguration provides config){
                ScmTheme(false){
                    ScmFoldFrame(true,hingeCapabilityOverride=true){
                        val same=androidx.compose.runtime.remember{Any()}
                        androidx.compose.runtime.SideEffect{remembered=same}
                        ScmShell(ScmPage.HOME,"user",true,false,true,true,{page=it},{},{},unreadChats=2){
                            androidx.compose.material3.Text("SCM Party")
                        }
                    }
                }
            }
        }
        rule.onNodeWithTag("scm_prism_arc").assertDoesNotExist()
        val instance=rule.runOnIdle{checkNotNull(remembered)}
        rule.runOnIdle{width.intValue=720}
        rule.onNodeWithTag("scm_prism_arc").assertDoesNotExist()
        val bar = rule.onNodeWithTag("scm_floating_navigation").assertIsDisplayed()
        val body = rule.onNodeWithTag("scm_tab_content").fetchSemanticsNode().boundsInRoot
        check(bar.fetchSemanticsNode().boundsInRoot.top >= body.bottom)
        rule.onNodeWithTag("scm_nav_CHAT").assertIsDisplayed().performClick()
        rule.runOnIdle{check(page==ScmPage.CHAT && instance===remembered)}
        captureCinema("prism-open")
        rule.runOnIdle{width.intValue=360}
        rule.onNodeWithTag("scm_prism_arc").assertDoesNotExist()
        rule.onNodeWithTag("scm_floating_navigation").assertIsDisplayed()
        rule.runOnIdle{check(instance===remembered)}
    }
    @Test fun ordinaryDeviceHidesPrism(){
        val width=androidx.compose.runtime.mutableIntStateOf(360)
        rule.setContent{
            val config=android.content.res.Configuration(androidx.compose.ui.platform.LocalConfiguration.current)
            config.screenWidthDp=width.intValue
            config.screenHeightDp=820
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalConfiguration provides config){
                ScmTheme(false){
                    ScmFoldFrame(true,hingeCapabilityOverride=false){
                        FoldPreferences(true)
                        androidx.compose.material3.Text("SCM Party")
                    }
                }
            }
        }
        rule.onNodeWithText("Призма").assertDoesNotExist()
        rule.runOnIdle{width.intValue=720}
        rule.onNodeWithText("Призма").assertDoesNotExist()
        rule.onNodeWithText("SCM Party").assertIsDisplayed()
    }
    @Test fun outgoingReceipts(){
        rule.setContent{ScmTheme(false){Row{
            listOf("pending","sent","delivered","read").forEach{ScmReceiptMark(it)}
        }}}
        listOf("Ожидает отправки","Отправлено","Доставлено","Прочитано").forEach{
            rule.onNodeWithContentDescription(it).assertIsDisplayed()
        }
    }
    @Test fun studioProfileAndPreview(){
        check(directSnippet(" Аня\n  привет ",40)=="Аня привет")
        check(directSnippet("💚💚💚",2)=="💚💚…")
        val item=json("sku" to "dragon","style" to "dragon","title" to "Дракон","motion" to false)
        val person=json("uid" to 802,"nickname" to "Тест SCM","showcase" to item)
        rule.setContent{ScmTheme(false){ShowcaseProfile("",person,"scm",803L,false,{},{},null)}}
        rule.onNodeWithText("Тест SCM").assertExists()
        rule.onNodeWithText("Написать").assertExists()
        rule.onNodeWithText("Витрина подарков").assertDoesNotExist()
        rule.onNodeWithText("Отправить подарок").assertDoesNotExist()
    }
    @Test fun retiredCurrencyIsNotShownEvenFromOldCache(){
        rule.setContent{ScmTheme(false){
            GoldHomeBalance(json("balance" to 123,"platinum_balance" to 456,"tickets" to 2),"")
        }}
        rule.onNodeWithText("Золотые Е").assertExists()
        rule.onNodeWithText("Билеты").assertExists()
        rule.onNodeWithText("Платиновые Е").assertDoesNotExist()
        rule.onNodeWithText("456").assertDoesNotExist()
    }
    @Test fun unifiedChats(){
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        var opened:ScmPrivateDialog?=null
        val dialogs=listOf(ScmPrivateDialog(UUID.randomUUID(),852,100,"Собеседник"))
        rule.setContent{ScmTheme(false){Column(Modifier.fillMaxSize()){
            ScmPrivateChatList(ctx,851L,dialogs,false,{},{opened=it})
        }}}
        listOf("Все","Группы","Личные","Непрочитанные").forEach{rule.onNodeWithText(it).assertDoesNotExist()}
        rule.onNodeWithText("Кинотеатр").assertDoesNotExist()
        rule.onNodeWithText("Пользователи").assertDoesNotExist()
        rule.onNodeWithTag("scm_archive_badge",useUnmergedTree=true).assertIsDisplayed()
        rule.onNodeWithTag("scm_group_badge",useUnmergedTree=true).assertIsDisplayed()
        captureCinema("chat-list")
        rule.onNodeWithTag("scm_people_search").performClick()
        rule.onNodeWithText("Поиск пользователей").assertIsDisplayed()
        rule.onNodeWithText("Собеседник").assertExists()
        rule.onNodeWithText("К чатам").performClick()
        rule.onNodeWithContentDescription("Новое сообщение").assertIsDisplayed().performClick()
        rule.onNodeWithText("Новое сообщение").assertIsDisplayed()
        rule.onNodeWithTag("directory_avatar_852",useUnmergedTree=true).performTouchInput{click()}
        rule.onNodeWithText("Профиль участника").assertIsDisplayed()
        rule.onNodeWithText("Назад").performClick()
        rule.onNodeWithText("К чатам").performClick()
        rule.onNodeWithText("Общий чат SCM").assertIsDisplayed()
        rule.onNodeWithText("Собеседник").assertIsDisplayed()
        val room=dialogs.first().room
        rule.runOnIdle{ScmDirectDelivery.markUnread(ctx,851L,room);ScmDirectDelivery.markUnread(ctx,851L,room)}
        rule.onNodeWithText("2").assertIsDisplayed()
        rule.onNodeWithTag("peer_avatar_852").performTouchInput{click()}
        rule.onNodeWithText("Профиль участника").assertIsDisplayed()
        rule.runOnIdle{check(opened==null && ScmDirectDelivery.unread(ctx,851L,room)==2)}
        rule.onNodeWithText("Назад").performClick()
        rule.onNodeWithText("Собеседник").performTouchInput{click()}
        rule.runOnIdle{check(opened?.room==room)}
        rule.onNodeWithText("2").assertDoesNotExist()
        rule.onNodeWithText("Архив чатов").performClick()
        rule.onNodeWithText("Архив пуст").assertExists()
    }
    @Test fun privateAvatarSurvivesHistoryUpdates(){
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val directory=ScmPrivateDirectory(ctx,Long.MAX_VALUE-119L)
        val d=directory.open(852,"Анна","")
        try{
            val version="ab".repeat(16)
            directory.setAvatar(d.room,d.peer,version)
            directory.upsert(d.copy(updatedMillis=d.updatedMillis+1))
            val saved=directory.list().first{it.room==d.room}
            check(saved.person().str("avatar_version")==version && saved.updatedMillis==d.updatedMillis+1)
            directory.setAvatar(d.room,d.peer,"")
            check(directory.list().first{it.room==d.room}.avatarVersion.isBlank())
        }finally{directory.remove(d.room)}
        directory.setAvatar(d.room,d.peer,"ab".repeat(16))
        check(directory.list().none{it.room==d.room})
    }
    @Test fun cinemaBrowserLaunchVisible(){
        rule.setContent{ScmTheme(false){
            androidx.compose.ui.window.Dialog(onDismissRequest={},properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)){
                androidx.compose.material3.Surface(Modifier.fillMaxSize()){
                    Column(Modifier.fillMaxSize().safeDrawingPadding()){
                        CinemaSources(false){error("No movie selected")}
                    }
                }
            }
        }}
        rule.onNodeWithText("Браузер").performClick()
        val launch=rule.onNodeWithText("▶ В кинозал").assertIsDisplayed()
        val rect=launch.fetchSemanticsNode().boundsInWindow
        val height=InstrumentationRegistry.getInstrumentation().targetContext.resources.displayMetrics.heightPixels
        check(rect.top>0 && rect.bottom<height*.55f)
        android.os.SystemClock.sleep(2800)
        captureCinema("cinema-browser")
        rule.onNodeWithText("Закрыть").performClick()
        rule.onNodeWithText("Браузер").assertIsDisplayed()
    }
    @Suppress("SetJavaScriptEnabled")
    @Test fun cinemaFindsPublicStreamsBehindLocalPlayer(){
        val inst=InstrumentationRegistry.getInstrumentation()
        val result=java.util.concurrent.atomic.AtomicReference<org.json.JSONObject>()
        lateinit var web:android.webkit.WebView
        inst.runOnMainSync{
            web=android.webkit.WebView(inst.targetContext)
            web.settings.javaScriptEnabled=true
            web.webViewClient=object:android.webkit.WebViewClient(){
                override fun shouldInterceptRequest(view:android.webkit.WebView,request:android.webkit.WebResourceRequest):android.webkit.WebResourceResponse{
                    return android.webkit.WebResourceResponse("text/plain","utf-8","fixture".byteInputStream())
                }
                override fun onPageFinished(view:android.webkit.WebView,url:String){
                    readCinemaPage(view){result.set(it)}
                }
            }
            web.loadDataWithBaseURL("https://cinema.example.org/", """
                <html><body>
                <video preload="none"></video>
                <script>
                  document.querySelector('video').src=URL.createObjectURL(new Blob(['fixture']));
                </script>
                <img src="/master.m3u8"><img src="/watch.mpd">
                <img src="/chunk.m4s"><img src="/private.m3u8?token=redacted">
                </body></html>
            """.trimIndent(),"text/html","UTF-8",null)
        }
        try{
            rule.waitUntil(15000){result.get()!=null}
            val data=requireNotNull(result.get())
            check(data.optBoolean("local") && data.optBoolean("player")){data.toString()}
            check(cinemaPageLinks(data).toSet()==setOf("https://cinema.example.org/master.m3u8","https://cinema.example.org/watch.mpd")){data.toString()}
            check(cinemaPageLinks(data.put("protectedMedia",true)).isEmpty())
        }finally{inst.runOnMainSync{web.destroy()}}
    }
    @Test fun cinemaMessagesAndSource(){
        check(!validMovie("https://example.org/v.mp4?access_token=secret"))
        check(!validMovie("file:///video"))
        check(cinemaSource("https://drive.google.com/file/d/abc/view?resourcekey=test").getQueryParameter("resourcekey")=="test")
        val info=org.json.JSONObject("""{"chat":[{"id":7,"name":"Иван","body":"Смотрим вместе"}]}""")
        var sent=false
        rule.setContent{ScmTheme(false){CinemaChat(info,"Привет",{},{sent=true},false,Modifier.fillMaxSize())}}
        rule.onNodeWithText("Смотрим вместе").assertIsDisplayed()
        rule.onNodeWithContentDescription("Отправить").assertIsDisplayed().performClick()
        rule.runOnIdle{check(sent)}
    }
    private fun testCard()=android.util.Base64.decode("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",android.util.Base64.DEFAULT)
    private fun captureCinema(name:String){
        rule.waitForIdle()
        val inst=InstrumentationRegistry.getInstrumentation()
        inst.waitForIdleSync()
        android.os.SystemClock.sleep(400)
        val shot=checkNotNull(inst.uiAutomation.takeScreenshot())
        try{
            val dir=File(requireNotNull(inst.targetContext.getExternalFilesDir(null)),"ui-audit").apply{mkdirs()}
            File(dir,name+".png").outputStream().use{shot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
        }finally{shot.recycle()}
    }
    private fun assertComposerAboveKeyboard(view:android.view.View,checkInlineVideo:Boolean=false){
        var keyboardBottom=0
        rule.waitUntil(5000){
            keyboardBottom=androidx.core.view.ViewCompat.getRootWindowInsets(view)
                ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())?.bottom?:0
            keyboardBottom>0
        }
        rule.waitForIdle()
        android.os.SystemClock.sleep(350)
        val shot=requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
        val screenHeight=shot.height
        val screenWidth=shot.width
        shot.recycle()
        val location=IntArray(2)
        rule.runOnIdle{view.getLocationOnScreen(location)}
        if(checkInlineVideo){
            val frame=rule.onNodeWithTag("cinema_frame",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
            check(frame.height>0f && frame.width>0f && frame.top+location[1]>=0 &&
                frame.bottom+location[1]<=screenHeight-keyboardBottom+2 &&
                frame.left+location[0]>=0 && frame.right+location[0]<=screenWidth+2){
                "Video must stay on screen while typing: frame=$frame origin=${location.contentToString()} keyboardTop=${screenHeight-keyboardBottom}"
            }
        }
        for(node in listOf(rule.onNodeWithTag("cinema_input"),rule.onNodeWithContentDescription("Отправить"))){
            val bounds=node.fetchSemanticsNode().boundsInRoot
            check(bounds.top+location[1]>=0 && bounds.bottom+location[1]<=screenHeight-keyboardBottom+2){
                "Composer must be above keyboard: bounds=$bounds origin=${location[1]} keyboardTop=${screenHeight-keyboardBottom}"
            }
        }
    }
    @Test fun cinemaSettingsDuringBroadcast(){
        val room=CinemaState().apply{
            show=true
            info=org.json.JSONObject("""{"state":"playing","staff":true,"host":false,"starts":17,"title":"Большое путешествие по ночному городу","url":"https://example.org/movie.mp4"}""")
        }
        rule.setContent{ScmTheme(false){ScmCinema("test","moderator",room,false)}}
        rule.onNodeWithContentDescription("Пауза").assertDoesNotExist()
        if(rule.onAllNodesWithContentDescription("Развернуть").fetchSemanticsNodes().isNotEmpty())
            rule.onNodeWithContentDescription("Развернуть").performClick()
        rule.onNodeWithTag("cinema_mini_open").performClick()
        val composer=rule.onNodeWithTag("cinema_input")
        composer.performClick()
        composer.performTextInput("Смотрим")
        rule.waitForIdle()
        android.os.SystemClock.sleep(650)
        rule.onNodeWithContentDescription("Отправить").assertIsDisplayed().assertIsEnabled()
        composer.assertIsDisplayed()
        captureCinema("cinema-typing")
        // Exercise the collapse action without injecting a coordinate into the IME window.
        rule.onNodeWithContentDescription("Свернуть чат").assertIsDisplayed().assertHasClickAction().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.waitForIdle()
        rule.onNodeWithTag("cinema_input").assertDoesNotExist()
        rule.onNodeWithContentDescription("Меню кинозала").performClick()
        rule.onNodeWithText("Завершить сеанс для всех").assertDoesNotExist()
        rule.onNodeWithText("Настройки трансляции").assertIsDisplayed().performClick()
        rule.waitUntil(10000){rule.onAllNodesWithText("Источник видео").fetchSemanticsNodes().isNotEmpty()}
        rule.onNodeWithText("Завершить сеанс").assertDoesNotExist()
        captureCinema("cinema-settings")
        rule.onNodeWithText("Google Диск").performScrollTo().performClick()
        rule.onNodeWithText("Подключить Google Диск").performScrollTo().assertIsDisplayed()
        captureCinema("cinema-drive")
        rule.onNodeWithText("Назад").performScrollTo().performClick()
        rule.runOnIdle{room.info=org.json.JSONObject(room.info.toString()).put("staff",false)}
        rule.onNodeWithContentDescription("Меню кинозала").performClick()
        rule.onNodeWithText("Настройки трансляции").assertDoesNotExist()
    }
    @Test fun cinemaPlaybackModes(){
        val inst=InstrumentationRegistry.getInstrumentation()
        val ctx=inst.targetContext
        val file=File(ctx.cacheDir,"test-clip.mp4").apply{writeBytes(testCard())}
        val info=org.json.JSONObject("""{"title":"Тест","state":"paused","seconds":2,"host":true,"viewers":4,"chat":[{"id":2,"name":"Макс","body":"Где это снято?"},{"id":1,"name":"Аня","body":"Вот это вид!"}]}""").put("url",android.net.Uri.fromFile(file).toString())
        var command=""
        val draft=androidx.compose.runtime.mutableStateOf("")
        var cinemaView:android.view.View?=null
        try{
            rule.setContent{ScmTheme(false){
                CinemaDialog(onDismissRequest={}){
                    val view=androidx.compose.ui.platform.LocalView.current
                    androidx.compose.runtime.SideEffect{cinemaView=view}
                    CinemaScreen(info,0L,true,false,true,"",draft.value,{draft.value=it},{},{cmd,_->command=cmd},{},{},{})
                }
            }}
            rule.waitUntil(20000){rule.onAllNodesWithTag("cinema_frame",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
            if(rule.onAllNodesWithContentDescription("Свернуть").fetchSemanticsNodes().isNotEmpty())rule.onNodeWithContentDescription("Свернуть").performClick()
            rule.onNodeWithText("Чат кинозала").assertIsDisplayed()
            rule.onNodeWithContentDescription("Меню кинозала").assertIsDisplayed()
            rule.onNodeWithText("Смотрят 4 человека").assertIsDisplayed()
            captureCinema("cinema-playback")
            if(ctx.resources.configuration.orientation==android.content.res.Configuration.ORIENTATION_PORTRAIT){
                val composer=rule.onNodeWithTag("cinema_input")
                composer.performClick().performTextInput("На Алтае")
                rule.waitForIdle()
                android.os.SystemClock.sleep(650)
                composer.assertIsDisplayed().assertTextContains("На Алтае")
                rule.onNodeWithContentDescription("Отправить").assertIsDisplayed().assertIsEnabled()
                captureCinema("cinema-portrait-keyboard")
                val frame=rule.onNodeWithTag("cinema_frame",useUnmergedTree=true)
                val view=requireNotNull(cinemaView)
                val location=IntArray(2)
                rule.runOnIdle{view.getLocationOnScreen(location)}
                val insets=androidx.core.view.ViewCompat.getRootWindowInsets(view)
                android.util.Log.i("SCM_CINEMA_AUDIT","frame=${frame.fetchSemanticsNode().boundsInRoot} root=${view.width}x${view.height} origin=${location.contentToString()} ime=${insets?.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime())}")
                frame.assertIsDisplayed()
                assertComposerAboveKeyboard(view,checkInlineVideo=true)
                // Keyboard geometry is asserted above; test the collapse action separately.
                rule.onNodeWithContentDescription("Скрыть чат").assertIsDisplayed().assertHasClickAction().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
                rule.waitForIdle()
                rule.onNodeWithTag("cinema_input").assertDoesNotExist()
                rule.onNodeWithContentDescription("Меню кинозала").performClick()
                rule.onNodeWithTag("cinema_menu_chat").assertIsDisplayed().performClick()
                rule.onNodeWithText("Чат кинозала").assertIsDisplayed()
                composer.assertTextContains("На Алтае")
            }
            rule.onNodeWithContentDescription("Развернуть").performClick()
            rule.onNodeWithText("Чат кинозала").assertDoesNotExist()
            val chip=rule.onNodeWithTag("cinema_mini_open")
            val bounds=rule.onNodeWithTag("cinema_frame",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
            val miniBounds=chip.fetchSemanticsNode().boundsInRoot
            check(miniBounds.center.y>bounds.top+bounds.height*.70f)
            check(miniBounds.right<=bounds.right-4 && miniBounds.bottom<=bounds.bottom-2)
            captureCinema("cinema-toolbar")
            chip.performClick()
            rule.onNodeWithContentDescription("Свернуть чат").assertIsDisplayed()
            captureCinema("cinema-mini")
            val panel=rule.onNodeWithTag("cinema_mini_panel",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
            check(if(bounds.width>bounds.height)panel.center.x>bounds.center.x else panel.center.y>bounds.center.y)
            rule.onNodeWithTag("cinema_input").performTouchInput{click()}.performTextInput(" Смотрим")
            assertComposerAboveKeyboard(requireNotNull(cinemaView))
            captureCinema("cinema-mini-keyboard")
            rule.onNodeWithContentDescription("Свернуть чат").performClick()
            rule.onNodeWithTag("cinema_frame",useUnmergedTree=true).assertIsDisplayed()
            rule.onNodeWithContentDescription("Продолжить").performClick()
            rule.runOnIdle{check(command=="resume")}
            rule.onNodeWithContentDescription("Свернуть").performClick()
            rule.onNodeWithText("Чат кинозала").assertIsDisplayed()
        }finally{file.delete()}
    }
    @Test fun encryptedVideoRendersOnFirstTap(){
        val inst=InstrumentationRegistry.getInstrumentation()
        val ctx=inst.targetContext
        val media=ScmDirectDraft(ctx,851,UUID.randomUUID())
        // Nine second portrait H.264 test card, no remote URL or unencrypted file.
        val data=testCard()
        val id=UUID.randomUUID()
        val file=ScmDirectDraft.Entry(id,"portrait.mp4",data.size.toLong(),"video/mp4")
        try{
            media.startTransfer(file)
            check(media.acceptBlock(id,0,data))
            val sent=androidx.compose.runtime.mutableStateOf(false)
            rule.setContent{ScmTheme(false){
                if(sent.value)ScmDraftPreview(media,file,large=true,autoplay=true)
                else ScmVideoTray(media,listOf(file)){}
            }}
            captureCinema("draft-video")
            rule.onNodeWithTag("direct_video_preview",useUnmergedTree=true).performTouchInput{click()}
            rule.waitUntil(20000){rule.onAllNodesWithTag("direct_video_frame",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty()}
            rule.onNodeWithText("Пауза").assertIsDisplayed()
            android.os.SystemClock.sleep(450)
            val shot=checkNotNull(inst.uiAutomation.takeScreenshot())
            try{
                val dir=File(requireNotNull(ctx.getExternalFilesDir(null)),"ui-audit").apply{mkdirs()}
                File(dir,"direct-playing.png").outputStream().use{shot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}
                val center=shot.getPixel(shot.width/2,shot.height/2)
                check(android.graphics.Color.red(center)>140&&android.graphics.Color.green(center)>70){"Missing video test card"}
            }finally{shot.recycle()}
            rule.onNodeWithText("Пауза").performClick()
            rule.onNodeWithText("Смотреть").assertIsDisplayed()
            rule.onNodeWithText("Закрыть").performClick()
            rule.runOnIdle{sent.value=true}
            rule.waitUntil(20000){rule.onAllNodesWithContentDescription("Включить звук").fetchSemanticsNodes().isNotEmpty()}
            rule.onNodeWithContentDescription("Включить звук").performClick()
            rule.onNodeWithContentDescription("Выключить звук").assertIsDisplayed()
            rule.onNodeWithTag("direct_inline_frame",useUnmergedTree=true).performTouchInput{click()}
            rule.waitUntil(20000){rule.onAllNodesWithText("Пауза").fetchSemanticsNodes().isNotEmpty()}
            rule.onNodeWithText("Закрыть").performClick()
            rule.waitUntil(20000){rule.onAllNodesWithContentDescription("Включить звук").fetchSemanticsNodes().isNotEmpty()}
            rule.runOnIdle{sent.value=false}
            rule.waitForIdle()
        }finally{media.delete(id)}
    }
    @Test fun directInputAndAttachments(){
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val ctx=instrumentation.targetContext
        val room=UUID.randomUUID()
        val history=ScmPrivateHistory(ctx,851)
        val dialog=ScmPrivateDialog(room,852,100,"Собеседник")
        val dir=File(requireNotNull(ctx.getExternalFilesDir(null)),"ui-audit").apply{mkdirs()}
        fun capture(name:String){
            rule.waitForIdle()
            rule.mainClock.advanceTimeBy(600)
            rule.waitForIdle()
            instrumentation.waitForIdleSync()
            android.os.SystemClock.sleep(350)
            val image=checkNotNull(instrumentation.uiAutomation.takeScreenshot())
            try{File(dir,name).outputStream().use{image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}}finally{image.recycle()}
        }
        try{
            history.save(ScmPrivateMessage(UUID.randomUUID(),room,852,System.currentTimeMillis()-5000,"Как дела?",null))
            history.save(ScmPrivateMessage(UUID.randomUUID(),room,851,System.currentTimeMillis(),"Всё хорошо!",null))
            check(history.page(room).map{it.text}==listOf("Всё хорошо!","Как дела?"))
            rule.setContent{ScmTheme(false){Column(Modifier.fillMaxSize().safeDrawingPadding()){ScmPrivateConversation(ctx,851L,dialog){}}}}
            try{
                rule.waitUntil(25000){rule.onAllNodesWithText("Как дела?").fetchSemanticsNodes().isNotEmpty()}
            }catch(t:Throwable){
                capture("history-failure.png")
                android.util.Log.e("ScmHistoryTest",rule.onRoot().printToString())
                throw t
            }
            rule.onNodeWithText("Сообщение").assertIsDisplayed()
            capture("direct.png")
            rule.onNodeWithContentDescription("Эмодзи").performClick()
            rule.onAllNodesWithText("😂").onFirst().performClick()
            rule.onNodeWithTag("chat_send").assertIsDisplayed()
            capture("direct-emoji.png")
            rule.onNodeWithTag("chat_send").performClick()
            rule.waitUntil(10000){history.page(room,limit=1).firstOrNull()?.text=="😂"}
            rule.waitForIdle()
            rule.waitUntil(10000){rule.onAllNodesWithTag("chat_send").fetchSemanticsNodes().isEmpty()&&rule.onAllNodesWithText("😂").fetchSemanticsNodes().size==1}
            rule.waitForIdle()
            rule.onNodeWithText("Мой код").assertDoesNotExist()
            rule.onNodeWithText("😂").assertIsDisplayed()
            capture("direct-sent.png")
            rule.onNodeWithContentDescription("Прикрепить").performClick()
            rule.onNodeWithText("Аудио").assertIsDisplayed()
            rule.onNodeWithText("Снять видео").assertIsDisplayed()
            rule.onNodeWithText("Файл").assertIsDisplayed()
            capture("direct-attachments.png")
        }finally{history.clearRoom(room)}
    }
}
