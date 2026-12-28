package com.scm.party

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class GoldEmeraldUiTest {
    @get:Rule val rule=createComposeRule()

    private fun shot(name:String){
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val dir=File(requireNotNull(ctx.getExternalFilesDir(null)),"ui-audit").apply{mkdirs()}
        // Capture the actual display without Compose's forced redraw (which
        // times out on the CI emulator). Keep all semantic and click checks.
        rule.waitForIdle()
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        // A newly resized emulator display may temporarily have no capture buffer.
        // Retry real display capture; never accept a missing screenshot.
        var captured: Bitmap? = null
        for (attempt in 0 until 8) {
            captured = instrumentation.uiAutomation.takeScreenshot()
            if (captured != null) break
            if (attempt < 7) {
                android.os.SystemClock.sleep(500)
                instrumentation.waitForIdleSync()
            }
        }
        val bitmap=requireNotNull(captured) {
            "System screenshot unavailable after 8 attempts for $name"
        }
        try {
            check(File(dir,"$name.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG,100,it)
            }) { "Failed to save screenshot $name" }
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun viewportTransitionRetainsContent(){
        assertEquals(1,scmViewportTransition(360,840,744,820))
        assertEquals(-1,scmViewportTransition(744,820,360,840))
        assertEquals(1,scmViewportTransition(360,840,840,360))
        assertEquals(0,scmViewportTransition(360,840,360,460))
        assertEquals(0,scmViewportTransition(360,840,380,820))
        var selected by mutableIntStateOf(1)
        rule.setContent{
            ScmTheme(false){
                CompositionLocalProvider(LocalScmMotion provides false){
                    ScmViewportFrame{
                        Column{
                            Text("Выбран сбор №"+selected)
                            ScmButton({selected=2}){Text("Выбрать второй")}
                        }
                    }
                }
            }
        }
        rule.onNodeWithText("Выбрать второй").performClick()
        rule.onNodeWithText("Выбран сбор №2").assertIsDisplayed()
        shot("20-viewport-transition")
    }

    @Test fun wallpaperSettingsUseSingleVideoNotZip(){
        rule.setContent{
            ScmTheme(false){
                Column(Modifier.fillMaxSize()){
                    ScmCitySettings()
                }
            }
        }
        rule.onNodeWithText("Заменить пакет видео").assertDoesNotExist()
        rule.onNodeWithText("Импортировать пакет видео").assertDoesNotExist()
        rule.onNodeWithText("Выбрать своё видео").assertExists()
        rule.onNodeWithText("MP4 H.264 · 1–120 секунд · до 100 МБ · звук видео автоматически отключён").assertExists()
        shot("21-single-video-settings")
    }

    @Test fun cityWallpaperNeverEntersChat(){
        var page by mutableStateOf(ScmPage.HOME)
        var style by mutableStateOf(ScmStyle.EMERALD)
        var chatStyle by mutableStateOf(ScmStyle.WHITE)
        rule.setContent{
            ScmTheme(style){
                CompositionLocalProvider(LocalScmMotion provides false,LocalScmChatStyle provides chatStyle){
                    ScmShell(page,"user",true,false,true,true,{page=it},{},{}){Text("SCM test content")}
                }
            }
        }
        rule.onNodeWithTag("scm_app_city_background").assertExists()
        rule.onNodeWithTag("scm_chat_plain_background").assertDoesNotExist()
        rule.runOnIdle{page=ScmPage.CHAT}
        rule.onNodeWithTag("scm_chat_plain_background").assertExists()
        rule.onNodeWithTag("scm_app_city_background").assertDoesNotExist()
        rule.runOnIdle{chatStyle=ScmStyle.VIOLET;style=ScmStyle.GRAPHITE}
        rule.onNodeWithTag("scm_chat_plain_background").assertExists()
        rule.onNodeWithTag("scm_app_city_background").assertDoesNotExist()
        shot("19-chat-independent-background")
        rule.runOnIdle{page=ScmPage.HOME}
        rule.onNodeWithTag("scm_app_city_background").assertExists()
        rule.onNodeWithTag("scm_chat_plain_background").assertDoesNotExist()
    }

    @Test fun languageChangesLiveWithLongLabelsOnNarrowScreens(){
        assertEquals("Home",ScmTranslation.translate("Главная",ScmLanguage.EN))
        assertEquals("Головна",ScmTranslation.translate("Главная",ScmLanguage.UK))
        assertEquals("Collection #1 starts in 15 min.",ScmTranslation.format("До сбора №%1\$d осталось %2\$d мин.",ScmLanguage.EN,1,15))
        assertEquals("До збору №2 залишилося 5 хв.",ScmTranslation.format("До сбора №%1\$d осталось %2\$d мин.",ScmLanguage.UK,2,5))
        assertEquals("@SCM_TEST_123",ScmTranslation.translate("@SCM_TEST_123",ScmLanguage.EN))
        var language by mutableStateOf(ScmLanguage.EN)
        var selected by mutableIntStateOf(0)
        rule.setContent{
            ScmTheme(false){
                CompositionLocalProvider(LocalScmLanguage provides language){
                    Column(Modifier.width(220.dp)){
                        ScmSection("Управление сборами","Заявки на сборы")
                        ScmTabStrip(listOf("Ожидающие, принятые и отклонённые","Архив чеков"),selected){selected=it}
                    }
                }
            }
        }
        rule.onNodeWithText("Manage collections").assertIsDisplayed()
        rule.onNodeWithText("Receipt archive").assertIsDisplayed().performClick()
        rule.runOnIdle{assertEquals(1,selected);language=ScmLanguage.UK}
        rule.onNodeWithText("Керування зборами").assertIsDisplayed()
        rule.onNodeWithText("Архів чеків").assertIsDisplayed()
        rule.onNodeWithText("Очікують, прийняті та відхилені").assertIsDisplayed()
        rule.onNodeWithText("Manage collections").assertDoesNotExist()
        rule.runOnIdle{language=ScmLanguage.RU}
        rule.onNodeWithText("Управление сборами").assertIsDisplayed()
    }

    @Test fun overlayDemoLocalOnlyAndControls(){
        assertEquals(1f,receiptZoomScale(.5f),0.001f)
        assertEquals(6f,receiptZoomScale(9f),0.001f)
        assertEquals(2.5f,receiptZoomScale(2.5f),0.001f)
        assertEquals("Спонсор · алмазы",receiptType(json("role" to "ruby")))
        assertEquals("01.12.2026 17:39",receiptDate("2026-12-01T17:39:28.927873"))
        val cache=GoldOverlayOffline(1,"demo")
        val fresh=GoldOverlayDemo.roster()
        assertEquals(true,cache.accept(fresh))
        assertEquals(true,cache.mark(1,true))
        val first=cache.queued().single()
        assertEquals(true,cache.accept(fresh))
        assertEquals(true,cache.snapshot!!.rows("participants").first().optBoolean("done"))
        assertEquals(true,cache.mark(1,false))
        cache.acknowledge(first)
        assertEquals(1,cache.pendingCount)
        assertEquals(false,cache.snapshot!!.rows("participants").first().optBoolean("done"))
        assertEquals(false,cache.accept(JSONObject(fresh.toString()).put("round","different")))
        assertEquals(1,cache.pendingCount)
        assertEquals(true,overlayRetryable(java.io.IOException()))
        assertEquals(true,overlayRetryable(ApiError(503,"unavailable")))
        assertEquals(false,overlayRetryable(ApiError(403,"forbidden")))
        assertEquals(false,overlayRetryable(ApiError(404,"not_found")))
        cache.acknowledge(cache.queued().single())
        assertEquals(0,cache.pendingCount)
        val data=GoldOverlayDemo.roster()
        val rows=data.rows("participants")
        assertEquals(12,rows.size)
        assertEquals(4,rows.count{it.str("role")=="donat"})
        assertEquals(4,rows.count{it.str("role")=="ruby"})
        assertEquals(4,rows.count{it.str("role")=="guest"})
        assertEquals(true,GoldOverlayDemo.mark(data,1,true))
        assertEquals(1,rows.count{it.optBoolean("done")})
        assertEquals(false,shortlistText(data,true).lines().contains("SCM_TEST_1"))
        assertEquals(false,GoldOverlayDemo.mark(data,99,true))
        assertEquals(true,GoldOverlayDemo.mark(data,1,false))
        assertEquals(0,rows.count{it.optBoolean("done")})
        assertEquals(0,GoldOverlayDemo.roster().rows("participants").count{it.optBoolean("done")})
        var enabled by mutableStateOf(false)
        var allowed by mutableStateOf(false)
        var taps=0
        rule.setContent{ScmTheme(false){GoldOverlayTestPanel(enabled,allowed){taps++}}}
        rule.onNodeWithText("Запустить тест оверлея").assertIsNotEnabled()
        rule.runOnIdle{enabled=true}
        rule.onNodeWithText("Запустить тест оверлея").assertIsNotEnabled()
        rule.runOnIdle{allowed=true}
        rule.onNodeWithText("Запустить тест оверлея").assertIsEnabled().performClick()
        rule.runOnIdle{assertEquals(1,taps)}
        shot("overlay-test-panel")
    }

    @Test fun authorizationUsesRealComponentsAndControls(){
        var taps=0
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            GoldEntryFrame("auth"){ScmBrandHeader("Авторизация");GoldAuthContent(false,"",null,{taps++},{})}
        }}}
        rule.onNodeWithText("Вход через Telegram").assertIsDisplayed()
        rule.onNodeWithText("Войти через Telegram").performScrollTo().assertIsEnabled()
        shot("01-authorization")
        rule.onNodeWithText("Войти через Telegram").performClick()
        rule.runOnIdle{assertEquals(1,taps)}
    }

    @Test fun permissionRowsAndFixedFooter(){
        var taps=0
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            GoldEntryFrame(footer={ScmButton({taps++},Modifier.fillMaxWidth()){Text("Продолжить")}}){
                ScmBrandHeader("Первоначальная настройка")
                GoldAccessRow(R.drawable.ic_scm_notification,"Уведомления","Сборы и сообщения",true){}
                GoldAccessRow(R.drawable.ic_scm_folder,"Файлы и фото","Системный выбор",true)
                GoldAccessRow(R.drawable.ic_scm_camera,"Камера","Съёмка чека",true)
                GoldAccessRow(R.drawable.ic_scm_battery,"Работа в фоне","Настройки Android",false){}
                GoldAccessRow(R.drawable.ic_scm_sound,"Звуковые оповещения","Системный канал",true){}
            }
        }}}
        rule.onNodeWithText("Продолжить").assertIsDisplayed()
        shot("02-permissions")
        rule.onNodeWithText("Продолжить").performClick()
        rule.runOnIdle{assertEquals(1,taps)}
    }

    @Test fun chatMessageGesturesAndMenu(){
        var menu by mutableStateOf(false)
        var staff by mutableStateOf(false)
        var chosen=""
        val quick=mutableStateOf("👍")
        var input by mutableStateOf("")
        val m=JSONObject("""{"id":42,"nickname":"Игрок","body":"Тестовое сообщение"}""")
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            GoldEntryFrame("chat-gestures"){
                GoldMessageHeader(false,"Игрок","user",false,15f)
                GoldMessageGesture(true,{menu=true},{chosen="reply"},Modifier.fillMaxWidth()){Text("Тестовое сообщение",Modifier.fillMaxWidth().height(64.dp))}
                GoldChatComposer(input,{input=it},15f,false,true,remember{androidx.compose.ui.focus.FocusRequester()}){chosen="send"}
                if(menu)GoldMessageMenu(m,false,staff,false,false,quick,{menu=false},{chosen=it;menu=false},{chosen=it;menu=false})
            }
        }}}
        rule.onNodeWithTag("scm_message_header").assertExists()
        rule.onNodeWithContentDescription("Действия с сообщением").assertDoesNotExist()
        rule.onNodeWithTag("scm_chat_composer").assertExists()
        rule.onNodeWithContentDescription("Отправить").assertIsNotEnabled()
        rule.runOnIdle{input="Тест"}
        rule.onNodeWithContentDescription("Отправить").performClick()
        rule.runOnIdle{assertEquals("send",chosen)}
        rule.onNodeWithTag("scm_message_gesture").performTouchInput{swipeRight()}
        rule.runOnIdle{assertEquals("reply",chosen)}
        rule.onNodeWithTag("scm_message_gesture").performTouchInput{longClick()}
        rule.onNodeWithText("Ответить").assertExists()
        rule.onNodeWithText("Редактировать").assertDoesNotExist()
        rule.onNodeWithText("Удалить сообщение").assertDoesNotExist()
        rule.onNodeWithText("👍").performClick()
        rule.runOnIdle{assertEquals("👍",chosen)}
        rule.onNodeWithTag("scm_message_gesture").performTouchInput{longClick()}
        rule.onNodeWithText("Ещё реакции",substring=true).performClick()
        rule.onNodeWithText("🥰").performScrollTo().performClick()
        rule.runOnIdle{assertEquals("🥰",chosen);staff=true}
        rule.onNodeWithTag("scm_message_gesture").performTouchInput{longClick()}
        rule.onNodeWithText("Закрепить").assertExists()
        rule.onNodeWithText("Удалить сообщение").assertExists()
        shot("17-chat-message-menu")
        rule.onNodeWithText("Ответить").performClick()
        rule.runOnIdle{assertEquals("reply",chosen)}
    }

    @Test fun announcementTitleMatchesBot(){
        assertEquals("Мегапати",announcementTitle(json("title" to "Мегапати","description" to "Мегапати\nУсловия")))
        assertEquals("Розыгрыш",announcementTitle(json("description" to "Розыгрыш\nУсловия")))
    }

    @Test fun receiptFileSignatureDetection(){
        assertEquals("image/jpeg",proofMime(byteArrayOf(0xff.toByte(),0xd8.toByte(),0xff.toByte())))
        assertEquals("application/pdf",proofMime("%PDF-1.7".toByteArray()))
        assertEquals("image/webp",proofMime("RIFF0000WEBP".toByteArray()))
        assertTrue(runCatching{proofMime(byteArrayOf())}.isFailure)
        assertTrue(runCatching{proofMime("invalid".toByteArray())}.isFailure)
    }

    @Test fun participationAmountsRespectCurrency(){
        assertEquals("Алмазы: 200",participationAmountLabel(json("role" to "ruby","amount" to 200,"price" to 0)))
        assertEquals("Алмазы: 350",participationAmountLabel(json("role" to "ruby","diamonds" to 350,"price" to 0)))
        assertEquals("Алмазы: 50",participationAmountLabel(json("role" to "ruby","quantity" to 50,"price" to 0)))
        assertEquals("Денежный перевод не требуется",participationAmountLabel(json("role" to "ruby","price" to 0)))
        assertEquals("Сумма: 250 ₽",participationAmountLabel(json("role" to "donat","price" to 250)))
    }

    @Test fun collectionDashboardRoles(){
        val diamonds=JSONObject("""{"slot":2,"open":true,"diamonds_only":true,"min_diamonds":350,"capacity":{"sponsor":{"limit":8,"free":0},"dealer":{"limit":0},"guest":{"limit":0}}}""")
        check(diamondOnlyRound(diamonds)&&diamondMinimumLabel(diamonds)=="Минимум для участия: 350 алмазов")
        check(!diamondOnlyRound(JSONObject("""{"open":true,"capacity":{"dealer":{"limit":4,"free":0},"sponsor":{"limit":8},"guest":{"limit":0}}}""")))
        var role by mutableStateOf("user")
        var target=""
        var count by mutableIntStateOf(4)
        val r=JSONObject("""{"slot":1,"open":true,"time":"14:00","guest_mode":"e","capacity":{"dealer":{"occupied":3,"limit":5,"free":2},"sponsor":{"occupied":2,"limit":5,"free":3},"guest":{"occupied":7,"limit":10,"free":3}}}""")
        val closed=JSONObject("""{"slot":2,"open":false,"time":"21:00"}""")
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            GoldEntryFrame("dashboard"){GoldRoundDashboard(listOf(r,closed),null,role,count,{target=it.toString()},{target="create"},{target="inbox"},{target="manage"})}
        }}}
        rule.onNodeWithText("Занято мест: 12 / 20").assertExists()
        rule.onNodeWithText("Свободные места").assertExists()
        rule.onNodeWithText("Участвовать").performScrollTo().performClick()
        rule.runOnIdle{assertEquals("1",target)}
        rule.onNodeWithText("Информация").performScrollTo().performClick()
        rule.runOnIdle{assertEquals("2",target)}
        rule.onNodeWithTag("round_quick_0").assertDoesNotExist()
        rule.runOnIdle{role="admin"}
        rule.onNodeWithText("Создать сбор").performScrollTo().performClick()
        rule.runOnIdle{assertEquals("create",target)}
        rule.onNodeWithText("+4").assertExists()
        rule.onNodeWithText("Заявки на сборы").performScrollTo().performClick()
        rule.runOnIdle{assertEquals("inbox",target);count=0;role="superadmin"}
        rule.onNodeWithText("+4").assertDoesNotExist()
        rule.onNodeWithText("Роль: Суперадмин").assertExists()
        rule.onNodeWithText("Управление сборами").performScrollTo()
        shot("16-collection-dashboard")
        rule.onNodeWithText("Управление сборами").performClick()
        rule.runOnIdle{assertEquals("manage",target)}
    }

    @Test fun collectionCardAndSelectedTabs(){
        var tapped=0
        val r=JSONObject("""{"slot":1,"open":true,"time":"14:00","guest_mode":"e","capacity":{"dealer":{"occupied":3,"limit":5,"free":2},"sponsor":{"occupied":2,"limit":5,"free":3},"guest":{"occupied":7,"limit":10,"free":3}}}""")
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            var tab by remember{mutableIntStateOf(0)}
            GoldEntryFrame("collection"){
                ScmSection("Сборы")
                ScmTabStrip(listOf("Актуальные","Архив","Мои"),tab){tab=it}
                GoldRound(r){tapped++}
            }
        }}}
        rule.onNodeWithText("Актуальные").assertIsSelected()
        rule.onNodeWithText("Мои").performClick().assertIsSelected()
        rule.onNodeWithText("Актуальные").performClick()
        rule.onNodeWithText("Участвовать").performScrollTo()
        shot("03-collection")
        rule.onNodeWithText("Участвовать").performClick()
        rule.runOnIdle{assertEquals(1,tapped)}
    }

    @Test fun ratingPodiumAndSearchUseRealRows(){
        val rows=(1..5).map{rank->json("rank" to rank,"name" to "Игрок $rank","total" to (100-rank),"ruby" to rank,"diamonds" to (rank*200),"tickets" to (rank*10),"tag" to "TAG$rank")}
        var query by mutableStateOf("")
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            GoldEntryFrame("rating-test"){
                androidx.compose.material3.OutlinedTextField(query,{query=it},label={Text("Поиск")})
                GoldRatingLeaderboard("all",rows,json("rank" to 4),query)
            }
        }}}
        rule.onNodeWithText("Игрок 1").performScrollTo().assertIsDisplayed()
        // Allow the emulator compositor to present the first frame before the screenshot.
        android.os.SystemClock.sleep(1000)
        shot("rating-podium")
        rule.onNodeWithText("Игрок 4").performScrollTo().assertExists()
        rule.onNodeWithText("Это вы").assertExists()
        assertEquals(800L,ratingCount("ruby",rows[3]));assertEquals(40L,ratingCount("donat",rows[3]))
        rule.runOnIdle{query="TAG5"}
        rule.onNodeWithText("Игрок 5").performScrollTo().assertExists()
        rule.onNodeWithText("Игрок 1").assertDoesNotExist()
        shot("rating-leaderboard")
    }

    @Test fun ratingNarrowPodiumFits(){
        val rows=(1..3).map{rank->json("rank" to rank,"name" to "Игрок $rank","total" to 100-rank)}
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            GoldEntryFrame("rating-narrow"){
                Column(Modifier.width(310.dp)){GoldRatingLeaderboard("all",rows,null,"")}
            }
        }}}
        val second=rule.onNodeWithText("Игрок 2").fetchSemanticsNode().boundsInRoot
        val first=rule.onNodeWithText("Игрок 1").fetchSemanticsNode().boundsInRoot
        val third=rule.onNodeWithText("Игрок 3").fetchSemanticsNode().boundsInRoot
        assertTrue(second.right<=first.left && first.right<=third.left)
        android.os.SystemClock.sleep(1000)
        shot("rating-narrow")
    }

    @Test fun mainTilesAndSettings(){
        assertEquals("Август 2026",SCM_FOUNDATION)
        assertEquals("https://t.me/walt",SCM_WALT_LINK)
        assertEquals("https://t.me/c/3786224111/327246",SCM_MAIN_TOPIC)
        check(SCM_DEFAULT_HISTORY.contains("Уверенно в будущее"))
        check(SCM_DEFAULT_HISTORY.length>1000)
        var target=""
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            GoldEntryFrame("tiles"){
                Row{ScmHeaderActions({target="telegram"},{target="notifications"},{target="overlay"})}
                ScmServerStatus(true)
                ScmServerStatus(false)
                ScmBrandHeader("Главная")
                GoldHomeActions(onEvents={target="events"},onRating={target="people"},onProfile={target="profile"})
                ScmActionTile("Оформление","Gold Emerald",R.drawable.ic_scm_settings){target="appearance"}
            }
        }}}
        rule.onNodeWithText("Подключён").assertDoesNotExist()
        rule.onNodeWithText("Отключён").assertDoesNotExist()
        rule.onNodeWithContentDescription("Сервер подключён").assertExists()
        rule.onNodeWithContentDescription("Сервер отключён").assertExists()
        rule.onNodeWithContentDescription("Оверлей выключен").performScrollTo().performClick()
        rule.runOnIdle{assertEquals("overlay",target)}
        rule.onNodeWithContentDescription("Основной чат SCM в Telegram").assertDoesNotExist()
        rule.onNodeWithContentDescription("Уведомления").performScrollTo().performClick()
        rule.runOnIdle{assertEquals("notifications",target)}
        rule.onNodeWithText("Сборы").assertDoesNotExist()
        rule.onNodeWithText("Мероприятия").performScrollTo().performClick()
        rule.runOnIdle{assertEquals("events",target)}
        rule.onNodeWithText("Рейтинг").performScrollTo().performClick()
        rule.runOnIdle{assertEquals("people",target)}
        rule.onNodeWithText("Мой профиль").performScrollTo().performClick()
        rule.runOnIdle{assertEquals("profile",target)}
        shot("04-main-tiles")
        rule.onNodeWithText("Оформление").performScrollTo().performClick()
        rule.runOnIdle{assertEquals("appearance",target)}
    }
    @Test fun unfoldedNavigationStaysAtBottomAndSwipesBetweenTabs(){
        var selected by mutableStateOf(ScmPage.HOME)
        var sub by mutableStateOf("")
        rule.setContent { ScmTheme(false) {
            val configuration = android.content.res.Configuration(androidx.compose.ui.platform.LocalConfiguration.current).apply {
                screenWidthDp = 744; screenHeightDp = 820
            }
            val fold = remember { FoldStyle(true).apply { expanded = true } }
            CompositionLocalProvider(LocalScmMotion provides false, LocalFoldStyle provides fold,
                androidx.compose.ui.platform.LocalConfiguration provides configuration) {
                ScmShell(selected,"user",true,false,true,true,{selected=it},{},{},routeKey=Triple(selected,sub,0)) { Text("SCM test content") }
            }
        } }
        rule.onNodeWithTag("scm_prism_arc").assertDoesNotExist()
        val nav = rule.onNodeWithTag("scm_floating_navigation").assertIsDisplayed()
        val content = rule.onNodeWithTag("scm_tab_content")
        check(nav.fetchSemanticsNode().boundsInRoot.top >= content.fetchSemanticsNode().boundsInRoot.bottom)
        content.performTouchInput { swipeLeft() }
        rule.onNodeWithTag("scm_nav_COLLECTIONS").assertIsSelected()
        content.performTouchInput { swipeLeft() }
        rule.onNodeWithTag("scm_nav_CHAT").assertIsSelected()
        content.performTouchInput { swipeLeft() }
        rule.onNodeWithTag("scm_nav_CHAT").assertIsSelected()
        nav.performTouchInput { swipeLeft() }
        rule.onNodeWithTag("scm_nav_SETTINGS").assertIsSelected()
        nav.performTouchInput { swipeRight() }
        rule.onNodeWithTag("scm_nav_CHAT").assertIsSelected()
        nav.performTouchInput { swipeRight() }
        rule.onNodeWithTag("scm_nav_COLLECTIONS").assertIsSelected()
        rule.runOnIdle { sub = "detail" }
        content.performTouchInput { swipeRight() }
        rule.onNodeWithTag("scm_nav_COLLECTIONS").assertIsSelected()
    }
    @Test fun floatingNavigationAndBurger(){
        check(collectionWorkAllowed("admin","create")&&collectionWorkAllowed("superadmin","inbox"))
        check(collectionWorkAllowed("admin","receipts")&&collectionWorkAllowed("superadmin","topup"))
        check(!collectionWorkAllowed("user","inbox")&&!collectionWorkAllowed("admin","security")&&!collectionWorkAllowed("superadmin","super"))
        var selected by mutableStateOf(ScmPage.COLLECTIONS)
        var refreshed=false
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            ScmShell(selected,"superadmin",true,false,true,true,{selected=it},{refreshed=true},{},unreadChats=3,onBack={},screenTitle=selected.label,onOverlay={},cinemaToken="ui-test",cinemaForeground=false){Text("SCM test content")}
        }}}
        rule.onNodeWithContentDescription("Сервер подключён").assertExists()
        rule.onNodeWithContentDescription("Оверлей выключен").assertExists()
        rule.onNodeWithContentDescription("Основной чат SCM в Telegram").assertDoesNotExist()
        rule.onNodeWithContentDescription("Уведомления").assertExists()
        rule.onNodeWithTag("scm_floating_navigation").assertExists()
        rule.onNodeWithTag("scm_nav_COLLECTIONS").assertIsSelected()
        rule.onNodeWithTag("scm_secondary_actions").assertDoesNotExist()
        val buttons=listOf(rule.onNodeWithTag("scm_cinema_action"),rule.onNodeWithContentDescription("Оверлей выключен"),
            rule.onNodeWithContentDescription("Уведомления"),rule.onNodeWithContentDescription("Меню"))
            .map{it.assertIsDisplayed().fetchSemanticsNode().boundsInRoot}
        check(buttons.zipWithNext().all{(a,b)->a.right<=b.left+1f && kotlin.math.abs(a.center.y-b.center.y)<=1f}){buttons.toString()}
        check(rule.onNodeWithContentDescription("Сервер подключён").fetchSemanticsNode().boundsInRoot.right<=buttons.first().left+1f)
        shot("collections-actions")
        rule.onNodeWithTag("scm_nav_CHAT").performClick()
        rule.runOnIdle{assertEquals(ScmPage.CHAT,selected)}
        rule.onNodeWithTag("scm_nav_CHAT").assertIsSelected()
        rule.onNodeWithTag("scm_cinema_action").assertDoesNotExist()
        rule.onNodeWithTag("scm_nav_PROFILE").assertDoesNotExist()
        rule.onNodeWithTag("scm_nav_SETTINGS").performClick()
        rule.runOnIdle{assertEquals(ScmPage.SETTINGS,selected)}
        rule.onNodeWithText("Кинотеатр").assertDoesNotExist()
        rule.onNodeWithTag("scm_cinema_action").assertDoesNotExist()
        rule.onNodeWithContentDescription("Оверлей выключен").assertDoesNotExist()
        rule.onNodeWithContentDescription("Уведомления").assertDoesNotExist()
        shot("settings-actions")
        rule.onNodeWithContentDescription("Меню").performClick()
        rule.onNodeWithText("Панель администратора").performClick()
        rule.runOnIdle{assertEquals(ScmPage.STAFF,selected)}
        rule.onNodeWithContentDescription("Меню").performClick()
        rule.onNodeWithText("Обновить данные").performClick()
        rule.runOnIdle{check(refreshed)}
        shot("15-floating-navigation")
    }

    @Test fun localCacheEncryptionAndSessionIsolation(){
        assertEquals("SCM\nParty",scmLiveIconCaption(40,1f))
        assertEquals("SCM Party",scmLiveIconCaption(100,1f))
        assertEquals("SCM\nParty",scmLiveIconCaption(100,1.3f))
        assertEquals("SCM\nParty",scmLiveIconCaption(0,1f))
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val remote=android.widget.RemoteViews(ctx.packageName,R.layout.scm_live_icon)
            remote.setTextViewText(R.id.live_icon_caption,scmLiveIconCaption(40,1f))
            val view=remote.apply(ctx,android.widget.FrameLayout(ctx))
            val density=ctx.resources.displayMetrics.density
            val width=(40*density).toInt();val height=(64*density).toInt()
            view.measure(android.view.View.MeasureSpec.makeMeasureSpec(width,android.view.View.MeasureSpec.EXACTLY),android.view.View.MeasureSpec.makeMeasureSpec(height,android.view.View.MeasureSpec.EXACTLY))
            view.layout(0,0,width,height)
            val caption=view.findViewById<android.widget.TextView>(R.id.live_icon_caption)
            assertEquals("SCM\nParty",caption.text.toString())
            check(caption.lineCount<=2 && (0 until caption.lineCount).all{caption.layout.getEllipsisCount(it)==0})
        }
        val encrypted=ScmCacheCipher.seal("private message","test:1")
        check(!encrypted.contains("private message"))
        assertEquals("private message",ScmCacheCipher.open(encrypted,"test:1"))
        check(runCatching{ScmCacheCipher.open(encrypted,"test:2")}.isFailure)
        val cache=GoldHomeCache(ctx)
        try{
            val rounds=org.json.JSONArray()
                .put(json("slot" to 1,"open" to true,"time" to "18:00","diamonds_only" to true,"available_roles" to org.json.JSONArray()))
                .put(json("slot" to 2,"open" to true,"available_roles" to org.json.JSONArray().put("sponsor")))
            cache.save("test-token",json("profile" to json("uid" to 123,"nickname" to "Tester","tag" to "ABC","role" to "superadmin"),"collections" to rounds))
            val saved=checkNotNull(cache.load("test-token"))
            val cachedRounds=saved.rows("collections")
            check(diamondOnlyRound(cachedRounds.first { it.optInt("slot")==1 }))
            check(!diamondOnlyRound(cachedRounds.first { it.optInt("slot")==2 }))
            check(roundRecruitmentFull(cachedRounds.first { it.optInt("slot")==1 }))
            check(!roundRecruitmentFull(cachedRounds.first { it.optInt("slot")==2 }))
            assertEquals("Tester",saved.str("nickname"))
            check(!saved.has("role")&&!saved.has("balance"))
            check(cache.load("other-token")==null)
        }finally{cache.clear()}
        val uid=java.security.SecureRandom().nextLong().ushr(1).coerceAtLeast(1)
        GoldChatCache(ctx).use{chat->
            try{
                chat.apply(uid,listOf(json("id" to 10,"body" to "private message")),emptyList(),1,1,0,true)
                assertEquals("private message",chat.load(uid).rows.single().str("body"))
                chat.apply(uid,emptyList(),listOf(10L),2,1,0)
                check(chat.load(uid).rows.isEmpty())
            }finally{chat.clear(uid)}
        }
    }

    @Test fun pinEnrollmentProgressiveConfirmation(){
        var submitted=""
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            GoldEntryFrame("pin_enrollment"){GoldStaffUnlock(StaffIdentity(456,"user","test-session"),false,"",false,false,true,true,{_,pin,create->if(create)submitted=pin}){_,_->}}
        }}}
        rule.onNodeWithText("Создайте PIN-код").assertExists()
        rule.onNodeWithTag("scm_pin_confirm").assertDoesNotExist()
        "0123".forEach{rule.onNodeWithTag("scm_pin_key_"+it).performScrollTo().performClick()}
        rule.onNodeWithTag("scm_pin_confirm").assertExists()
        rule.onNodeWithText("Создать PIN-код").assertIsNotEnabled()
        "9999".forEach{rule.onNodeWithTag("scm_pin_key_"+it).performScrollTo().performClick()}
        rule.onNodeWithText("PIN-коды не совпадают").assertExists()
        rule.onNodeWithText("Создать PIN-код").assertIsNotEnabled()
        repeat(4){rule.onNodeWithTag("scm_pin_key_delete").performScrollTo().performClick()}
        "0123".forEach{rule.onNodeWithTag("scm_pin_key_"+it).performScrollTo().performClick()}
        rule.onNodeWithText("Создать PIN-код").performScrollTo().assertIsEnabled()
        shot("22-pin-enrollment")
        rule.onNodeWithText("Создать PIN-код").performClick()
        rule.runOnIdle{assertEquals("0123",submitted)}
    }

    @Test fun staffUnlockSeparateChoices(){
        var chosen=""
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            GoldEntryFrame("staff"){GoldStaffUnlock(StaffIdentity(123,"superadmin","test-session"),false,"",true,true,true,true,{_,pin,_->chosen=pin}){_,credential->chosen=if(credential)"device" else "biometric"}}
        }}}
        rule.onNodeWithText("Прислоните палец").assertExists()
        rule.runOnIdle{assertEquals("biometric",chosen)}
        shot("05-staff-unlock")
        rule.onNodeWithText("Ввести PIN").performScrollTo().performClick()
        rule.onNodeWithText("Одна проверка при входе в приложение").assertDoesNotExist()
        "1234".forEach{rule.onNodeWithTag("scm_pin_key_"+it).performScrollTo().performClick()}
        rule.runOnIdle{assertEquals("1234",chosen)}
        rule.onNodeWithText("Использовать PIN телефона").assertDoesNotExist()
        check(validStaffPin("0123")&&!validStaffPin("123")&&!validStaffPin("12a4"))
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val uid=java.security.SecureRandom().nextLong().ushr(1).coerceAtLeast(1)
        val store=StaffPinStore(ctx)
        check(!store.has(uid))
        check(store.create(uid,"0123")==null)
        check(store.has(uid))
        check(store.create(uid,"9999")!=null)
        check(store.verify(uid,"0123")==null)
        repeat(5){check(store.verify(uid,"9999")!=null)}
        check(StaffPinStore(ctx).verify(uid,"0123")!=null)

    }

    @Test fun eventWizardUsesNativeSteps(){
        var cancelled=false
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            GoldEntryFrame("event-wizard"){
                GoldEventWizard("local-test",onCancel={cancelled=true},onPublished={error("Unexpected publication")})
            }
        }}}
        rule.onNodeWithText("Шаг 1 из 3").assertExists()
        rule.onNodeWithText("Мегапати",useUnmergedTree=false).performScrollTo().performClick()
        rule.onNodeWithText("Далее").performScrollTo().performClick()
        rule.onNodeWithText("Шаг 2 из 3").assertExists()
        rule.onNode(hasText("Реквизиты / телефон") and hasSetTextAction()).performScrollTo().performTextInput("Test")
        rule.onNode(hasText("Банк") and hasSetTextAction()).performScrollTo().performTextInput("Test bank")
        rule.onNodeWithText("Далее").performScrollTo().performClick()
        rule.onNodeWithText("Шаг 3 из 3").assertExists()
        rule.onNode(hasText("Всего вечеринок") and hasSetTextAction()).performScrollTo().performTextInput("30")
        rule.onNodeWithText("Предпросмотр").performScrollTo().assertIsEnabled()
        shot("event-wizard")
        rule.onNodeWithText("Назад").performScrollTo().performClick()
        rule.onNodeWithText("Шаг 2 из 3").assertExists()
        rule.onNodeWithText("Назад").performScrollTo().performClick()
        rule.onNodeWithText("Отмена").performScrollTo().performClick()
        rule.runOnIdle{assertTrue(cancelled)}
    }

    @Test fun profileScreenRowsStayUsable(){
        var selected=""
        val home=json("profile" to json("uid" to 123,"nickname" to "Игрок","tag" to "ABC","role" to "user"))
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            GoldEntryFrame("profile-screen"){
                GoldIdentity("test-token",home,json("uid" to 123),editable=true)
                GoldHomeBalance(json("balance" to 1200,"tickets" to 5,"test_tickets" to 3,"platinum_balance" to 42,"passes" to org.json.JSONArray()),"")
                GoldProfileRow("Мои участия и история","Текущие заявки",R.drawable.scm_city_calendar){selected="history"}
                GoldProfileRow("Мои чеки","Статусы подтверждений",R.drawable.scm_city_receipt){selected="receipts"}
            }
        }}}
        rule.onNodeWithContentDescription("Изменить фото").assertExists().assertHasClickAction()
        rule.onNodeWithText("Тестовые билеты · 3").assertExists()
        rule.onNodeWithText("Мои участия и история").performScrollTo().performClick()
        rule.runOnIdle{assertEquals("history",selected)}
        rule.onNodeWithText("Мои чеки").performScrollTo().performClick()
        rule.runOnIdle{assertEquals("receipts",selected)}
        shot("profile-screen")
    }

    @Test fun verifiedProfileFourRows(){
        var entered=0
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            GoldEntryFrame("verified"){GoldVerifiedContent("SCM Test","Администратор",JSONObject("""{"balance":12500,"passes":[{}, {}, {}]}""")){entered++}}
        }}}
        rule.onNodeWithText("Игрок: SCM Test").assertExists()
        rule.onNodeWithText("Роль: Администратор").assertExists()
        rule.onNodeWithText("Ебалы:",substring=true).assertExists()
        rule.onNodeWithText("Пропуски: 3 шт.").assertExists()
        rule.onNodeWithText("Войти в приложение").performScrollTo()
        shot("06-verified-profile")
        rule.onNodeWithText("Войти в приложение").performClick()
        rule.runOnIdle{assertEquals(1,entered)}
    }

    @Test fun rosterActionsUseAvailableWidth(){
        var action=""
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            GoldEntryFrame("roster"){
                ScmSection("Участники")
                ScmCard(Modifier.fillMaxWidth()){Column(Modifier.padding(10.dp)){
                    ScmParticipant("SCM Test","test1","donat","android",staffRole="user")
                    GoldRosterActions(true,true,{action="remove"},{action="move"})
                }}
            }
        }}}
        rule.onNodeWithText("Удалить").assertIsDisplayed()
        rule.onNodeWithText("Перенести").assertIsDisplayed()
        shot("07-roster-actions")
        rule.onNodeWithText("Перенести").performClick()
        rule.runOnIdle{assertEquals("move",action)}
    }
    @Test fun compactNewReceiptCardShowsExactRoundAndAlternateProfile(){
        kotlinx.coroutines.runBlocking{
            var clock=100L
            val session=ReceiptSessionSnapshots{clock}
            var fetches=0
            suspend fun load():JSONObject=session.staff{fetches++;json("tasks" to org.json.JSONArray(),"count" to fetches)}
            assertEquals(1,load().optInt("count"))
            clock=500L
            assertEquals(1,load().optInt("count"))
            session.invalidate()
            assertEquals(2,load().optInt("count"))
            clock=2500L
            assertEquals(3,load().optInt("count"))
            session.forgetStaff()
            assertEquals(null,session.staff)
            assertEquals(4,load().optInt("count"))
            val anotherSession=ReceiptSessionSnapshots{clock}
            assertEquals(null,anotherSession.staff)
        }

        val original=JSONObject("""{"slot":1,"round":"round-a","uid":123,"id":"staff_receipt:one","view_token":"proof-a","status":"pending"}""")
        val key=receiptCardKey(original)
        assertEquals(key,receiptCardKey(JSONObject(original.toString()).put("telegram_name","Updated name")))
        assertTrue(key!=receiptCardKey(JSONObject(original.toString()).put("uid",-123)))
        assertTrue(key!=receiptCardKey(JSONObject(original.toString()).put("round","round-b")))
        assertTrue(key!=receiptCardKey(JSONObject(original.toString()).put("topup_id",8)))
        assertTrue(key!=receiptCardKey(JSONObject(original.toString()).put("view_token","proof-b")))
        assertTrue(key!=receiptCardKey(JSONObject(original.toString()).put("status","approved")))
        val legacyRow=JSONObject(original.toString()).apply{remove("view_token");put("receipt_token","legacy-a")}
        assertTrue(receiptCardKey(legacyRow)!=receiptCardKey(JSONObject(legacyRow.toString()).put("receipt_token","legacy-b")))

        var clicked=""
        val r=JSONObject("""{"slot":2,"uid":-123,"nick":"Alt","tag":"TAG","telegram_name":"Игрок","game_profile":2,"role":"donat","tickets":4,"price":480,"status":"pending","has_receipt":true}""")
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            GoldEntryFrame("applications"){GoldApplicationCard(r,"admin",true,{clicked="review"},{clicked="preview"},{clicked="warn"},decision={clicked=if(it)"approve" else "reject"})}
        }}}
        rule.onNodeWithText("Сбор №2").assertExists()
        rule.onNodeWithText("На проверке").assertExists()
        rule.onNodeWithText("Игровой профиль: второй").assertExists()
        rule.onNodeWithText("Telegram: Игрок").assertExists()
        rule.onNodeWithText("Принять").assertExists()
        rule.onNodeWithText("Отклонить").assertExists()
        rule.onNodeWithContentDescription("Открыть чек").performScrollTo()
        shot("receipt-review-pending")
        rule.onNodeWithContentDescription("Открыть чек").performClick()
        rule.runOnIdle{assertEquals("review",clicked)}
        rule.onNodeWithText("Принять").performScrollTo().performClick()
        rule.runOnIdle{assertEquals("approve",clicked)}
        rule.onNodeWithText("Отклонить").performScrollTo().performClick()
        rule.runOnIdle{assertEquals("reject",clicked)}
        kotlinx.coroutines.runBlocking{
            val card=JSONObject("""{"slot":2,"round":"round-a","uid":-123,"id":"staff_receipt:one","view_token":"proof-a","status":"pending","role":"ruby","diamonds":200}""")
            val pending=JSONObject("""{"round":"round-a","receipts":[{"uid":-123,"receipt_token":"exact-token"}]}""")
            val queue=json("tasks" to org.json.JSONArray().put(card))
            val calls=mutableListOf<String>()
            val request=staffCardReviewRequest(card){action,_->calls.add(action);if(action=="pending")pending else queue}
            assertEquals(listOf("pending","applications"),calls)
            assertEquals("exact-token",request.str("receipt_token"))
            assertEquals(-123L,request.optLong("uid"))
            var stale=false
            try{
                staffCardReviewRequest(card){action,_->if(action=="pending")pending else json("tasks" to org.json.JSONArray().put(JSONObject(card.toString()).put("view_token","replaced")))}
            }catch(_:StaleReceiptCard){stale=true}
            assertTrue(stale)
        }
    }
    @Test fun receiptViewerOnlyDisplaysMedia(){
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val bitmap=Bitmap.createBitmap(320,180,Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.WHITE)
        val bytes=java.io.ByteArrayOutputStream().use{out->bitmap.compress(Bitmap.CompressFormat.PNG,100,out);out.toByteArray()}
        bitmap.recycle()
        var open by mutableStateOf(true)
        rule.setContent{ScmTheme(false){
            if(open)GoldCardReceiptViewer(ctx,ReceiptBytes(bytes,"image/png")){open=false}
            else Text("Карточка заявки")
        }}
        rule.waitUntil(30000){rule.onAllNodesWithContentDescription("Чек",useUnmergedTree=true).fetchSemanticsNodes().isNotEmpty() || rule.onAllNodesWithText("Не удалось открыть чек").fetchSemanticsNodes().isNotEmpty()}
        rule.onNodeWithText("Не удалось открыть чек").assertDoesNotExist()
        rule.onNodeWithContentDescription("Чек",useUnmergedTree=true).assertIsDisplayed()
        rule.onNodeWithText("Принять").assertDoesNotExist()
        rule.onNodeWithText("Отклонить").assertDoesNotExist()
        shot("receipt-viewer-read-only")
        rule.onNodeWithContentDescription("Закрыть чек").performClick()
        rule.onNodeWithText("Карточка заявки").assertExists()
    }
    @Test fun receiptReviewFiltersSwitch(){
        var selected by mutableStateOf(0)
        rule.setContent{ScmTheme(false){
            GoldEntryFrame("applications"){
                ReceiptReviewFilters(6,4,selected,true){selected=it}
                Text(if(selected==0)"Очередь новых" else "Очередь подтверждённых")
            }
        }}
        rule.onNodeWithText("Новые (6)").assertExists()
        rule.onNodeWithText("Подтверждено (4)").performClick()
        rule.onNodeWithText("Очередь подтверждённых").assertExists()
        rule.onNodeWithText("Новые (6)").performClick()
        rule.onNodeWithText("Очередь новых").assertExists()
        shot("receipt-review-filters")
    }
    @Test fun applicationHistoryCard(){
        var role by mutableStateOf("admin")
        var clicked=""
        var warned by mutableStateOf(false)
        val r=JSONObject("""{"slot":1,"uid":123,"nick":"Игрок","tag":"TAG","role":"donat","tickets":2,"price":220,"status":"approved","has_receipt":true,"reviewer_name":"Модератор SCM","reviewer_role":"admin","approval_id":42,"can_warn":true}""")
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            GoldEntryFrame("applications"){GoldApplicationCard(JSONObject(r.toString()).put("warning_level",if(warned)1 else 0),role,true,{clicked="review"},{clicked="preview"},{clicked="warn";warned=true})}
        }}}
        rule.onNodeWithText("Подтверждено").assertExists()
        rule.onNodeWithText("Подтверждена модератором: Модератор SCM").assertExists()
        rule.onNodeWithText("Выговор").assertDoesNotExist()
        rule.onNodeWithText("Подробнее").performScrollTo().performClick()
        rule.runOnIdle{assertEquals("preview",clicked);role="superadmin"}
        rule.onNodeWithText("Выговор").performScrollTo()
        shot("18-application-history")
        rule.onNodeWithText("Выговор").performClick()
        rule.runOnIdle{assertEquals("warn",clicked)}
        rule.onNodeWithText("Вынесен выговор №1").assertExists()
        rule.onNodeWithText("Выговор").assertDoesNotExist()
    }
    @Test fun notificationCardOpensExactReceipt(){
        assertEquals(ScmCityPhase.NIGHT,scmCityPhase(359))
        assertEquals(ScmCityPhase.DAWN,scmCityPhase(360))
        assertEquals(ScmCityPhase.DAY,scmCityPhase(480))
        assertEquals(ScmCityPhase.SUNSET,scmCityPhase(960))
        assertEquals(ScmCityPhase.NIGHT,scmCityPhase(1080))
        assertEquals(0f,scmDaylight(0).daylight)
        assertEquals(0f,scmDaylight(360).daylight)
        assertEquals(1f,scmDaylight(720).daylight)
        assertEquals(0f,scmDaylight(1080).daylight)
        assertEquals("02.12.2026 17:52",scmMoscowStamp("2026-12-02T14:52:00"))
        assertEquals("draft",ownPaymentState(JSONObject("""{"role":"donat","status":"not_submitted","has_receipt":false}""")))
        assertEquals("draft",ownPaymentState(JSONObject("""{"role":"donat","status":"pending","has_receipt":false}""")))
        assertEquals("review",ownPaymentState(JSONObject("""{"role":"donat","status":"pending","has_receipt":true}""")))
        assertEquals("confirmed",ownPaymentState(JSONObject("""{"role":"donat","status":"approved","has_receipt":true}""")))
        assertEquals("expired",ownPaymentState(JSONObject("""{"role":"donat","status":"not_submitted","has_receipt":false,"payment_state":"expired"}""")))
        assertEquals("rejected",ownPaymentState(JSONObject("""{"role":"ruby","status":"rejected","has_receipt":true}""")))
        val now=1000L
        val readReceipt=JSONObject("""{"kind":"receipt","id":"receipt:1","read":true,"expires":2000}""")
        val freshReceipt=JSONObject("""{"kind":"receipt","id":"receipt:2","read":false,"expires":2000}""")
        val installedUpdate=JSONObject("""{"kind":"update","id":"update:131","version_code":131,"read":false,"expires":2000}""")
        val newerUpdate=JSONObject("""{"kind":"update","id":"update:133","version_code":133,"read":false,"expires":2000}""")
        val staffTask=JSONObject("""{"kind":"staff_receipt","id":"staff_receipt:1","read":true,"expires":2000}""")
        assertEquals(false,goldNoticeVisible(readReceipt,132L,false,now))
        assertEquals(true,goldNoticeVisible(freshReceipt,132L,false,now))
        assertEquals(false,goldNoticeVisible(freshReceipt,132L,false,2000L))
        assertEquals(false,goldNoticeVisible(installedUpdate,132L,false,now))
        assertEquals(true,goldNoticeVisible(newerUpdate,132L,false,now))
        assertEquals(true,goldNoticeVisible(staffTask,132L,true,now))
        assertEquals(false,goldNoticeVisible(staffTask,132L,false,now))
        assertEquals("receipt:2",goldNoticeRoute("receipt",2,"","receipt:2",0,0,9)?.eventId)

        val route=goldNoticeRoute("chat",0,"scm","chat:42",0,0,1)!!
        check(route.kind=="chat"&&route.messageId==42L&&route.room=="scm")
        check(goldNoticeRoute("chat",0,"other","chat:42",0,0,1)?.kind=="notifications")
        check(goldNoticeRoute("staff_receipt",2,"","staff_receipt:abc",-123,0,2)?.staff?.uid==-123L)
        val direct=goldNoticeRoute("staff_receipt",2,"","staff_receipt:abc",-123,77,2)!!.staff!!
        check(direct.slot==2&&direct.uid==-123L&&direct.topupId==77L&&direct.eventId=="staff_receipt:abc")
        val locked=StaffAccess()
        for(staffRole in listOf("admin","superadmin")){
            val identity=staffIdentity(123,staffRole,"session")!!
            check(!locked.allows(identity))
            check(collectionWorkAllowed(staffRole,"receipts")&&collectionWorkAllowed(staffRole,"topup"))
            check(!collectionWorkAllowed(staffRole,"releases")&&!collectionWorkAllowed(staffRole,"security"))
        }
        check(!collectionWorkAllowed("user","receipts")&&!collectionWorkAllowed(null,"receipts"))
        check(goldNoticeRoute("staff_receipt",3,"","staff_receipt:abc",123,0,3)==null)
        val overlayIntent=android.content.Intent().putExtra("scm_notice_kind","staff_receipt").putExtra("scm_staff_receipt",true)
            .putExtra(ScmNotifications.EXTRA_SLOT,2).putExtra("scm_target_uid",-123L)
            .putExtra("scm_topup_id",7L).putExtra("scm_staff_event","staff_receipt:abc")
        val overlayTarget=goldNoticeFromIntent(overlayIntent,8)?.staff
        assertEquals(StaffNoticeTarget(2,-123L,7L,8,"staff_receipt:abc"),overlayTarget)
        val pendingRow=JSONObject("""{"id":"staff_receipt:abc","slot":2,"uid":-123,"target_uid":-123,"topup_id":7,"status":"pending"}""")
        val exact=requireNotNull(overlayTarget)
        assertTrue(staffReceiptMatchesNotice(pendingRow,exact))
        assertEquals(false,staffReceiptMatchesNotice(JSONObject(pendingRow.toString()).put("id","staff_receipt:new"),exact))
        assertEquals(false,staffReceiptMatchesNotice(JSONObject(pendingRow.toString()).put("uid",123).put("target_uid",123),exact))
        assertEquals(false,staffReceiptMatchesNotice(JSONObject(pendingRow.toString()).put("topup_id",8),exact))
        assertEquals(false,staffReceiptMatchesNotice(JSONObject(pendingRow.toString()).put("status","approved"),exact))
        assertEquals(false,staffReceiptMatchesNotice(JSONObject(pendingRow.toString()).put("legacy",true),exact))
        assertEquals(false,staffReceiptMatchesNotice(pendingRow,exact.copy(eventId="")))
        check(collectionWorkAllowed("admin","inbox")&&!collectionWorkAllowed("user","inbox"))
        check(collectionWorkAllowed("admin","topup")&&!collectionWorkAllowed("user","topup"))

        check(goldNoticeRoute("support",0,"support_123","chat:44",0,0,4)?.room=="support_123")
        check(goldNoticeRoute("reminder_10",2,"","event",0,0,5)?.slot==2)
        check(goldNoticeRoute("chat",0,"scm","test:chat",0,0,6)?.kind=="notifications")
        var selected=0L
        var acknowledged=0
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            GoldEntryFrame("notifications"){
                ScmSection("Уведомления")
                GoldNoticeCard(JSONObject("""{"kind":"staff_receipt","slot":2,"target_uid":123,"topup_id":0,"title":"Сбор №2","body":"Проверьте чек","read":false}"""),true,{selected=it.uid}){}
                GoldNoticeCard(JSONObject("""{"kind":"receipt","title":"Заявка подтверждена","body":"Участие принято","read":false}"""),false,{}){acknowledged++}
            }
        }}}
        rule.onNodeWithText("Перейти к проверке").performScrollTo().assertIsEnabled()
        shot("08-notifications")
        rule.onNodeWithText("Перейти к проверке").performClick()
        rule.runOnIdle{assertEquals(123L,selected)}
        rule.onNodeWithText("Прочитано").performScrollTo().performClick()
        rule.runOnIdle{assertEquals(1,acknowledged)}
    }
    @Test fun fullRoundReadOnly(){
        var opened=0
        val r=JSONObject("""{"slot":2,"open":true,"time":"21:00","guest_mode":"e","available_roles":[],"capacity":{"dealer":{"occupied":9,"limit":9,"free":0},"sponsor":{"occupied":10,"limit":10,"free":0},"guest":{"occupied":1,"limit":1,"free":0},"ticket":{"free":0,"limit":20}}}""")
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){GoldEntryFrame("full"){GoldRound(r){opened++}}}}}
        rule.onNodeWithText("Сбор набран").assertExists()
        rule.onNodeWithText("Участвовать").assertDoesNotExist()
        rule.onNodeWithText("Информация и участники").performScrollTo()
        shot("09-full-round")
        rule.onNodeWithText("Информация и участники").performClick()
        rule.runOnIdle{assertEquals(1,opened)}
    }
    @Test fun staffModesSeparate(){
        check(validStaffTime("00:00") && validStaffTime("23:59") && !validStaffTime("29:00") && !validStaffTime("24:00"))
        check(validGuestEditor("random","5","") && !validGuestEditor("random","0",""))
        check(validGuestEditor("e","5","200") && !validGuestEditor("e","5","0"))
        check(staffWizardFieldEnabled("test","ruby","none","max_ruby"))
        check(!staffWizardFieldEnabled("test","ruby","none","max_donat"))
        check(!staffWizardFieldEnabled("test","donat","none","max_ruby"))
        check(staffWizardFieldEnabled("test","both","e","max_ruby"))
        var selected=""
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            var advanced by remember{mutableStateOf(false)}
            GoldEntryFrame("staff-modes"){GoldStaffMenu("superadmin",advanced,{if(it=="super")advanced=true else selected=it},{advanced=false})}
        }}}
        rule.onNodeWithText("Управление сборами").assertExists()
        rule.onNodeWithText("Модерация чата").assertExists()
        rule.onNodeWithText("Список Е-баллов").performScrollTo().performClick()
        rule.runOnIdle{assertEquals("points",selected)}
        rule.onNodeWithText("Уведомления").assertExists()
        rule.onNodeWithText("Релизы приложения").assertDoesNotExist()
        rule.onNodeWithText("Режим суперадминистратора").assertDoesNotExist()
        rule.onNodeWithText("Суперадмин").performScrollTo().performClick()
        rule.onNodeWithText("Дисциплина").performScrollTo().performClick()
        rule.runOnIdle{assertEquals("discipline",selected)}
        rule.onNodeWithText("Релизы приложения").performScrollTo()
        shot("10-staff-modes")
        rule.onNodeWithText("Релизы приложения").performClick()
        rule.runOnIdle{assertEquals("releases",selected)}
    }
}
