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
        val bitmap=requireNotNull(instrumentation.uiAutomation.takeScreenshot()) {
            "System screenshot unavailable for $name"
        }
        try {
            check(File(dir,"$name.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG,100,it)
            }) { "Failed to save screenshot $name" }
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun authorizationUsesRealComponentsAndControls(){
        var taps=0
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            GoldEntryFrame("auth"){ScmBrandHeader("Авторизация");GoldAuthContent(false,"",null,{taps++},{})}
        }}}
        rule.onNodeWithText("Вход через Telegram").assertIsDisplayed()
        rule.onNodeWithText("Перейти в SCM Bot").performScrollTo().assertIsEnabled()
        shot("01-authorization")
        rule.onNodeWithText("Перейти в SCM Bot").performClick()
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

    @Test fun mainTilesAndSettings(){
        var target=""
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            GoldEntryFrame("tiles"){
                ScmBrandHeader("Главная")
                ScmTileGrid(listOf(
                    ScmTileSpec("Сборы","Запись",R.drawable.ic_scm_gold_calendar){target="rounds"},
                    ScmTileSpec("Мероприятия","Анонсы и расписание",R.drawable.ic_scm_gold_calendar){target="events"},
                    ScmTileSpec("Участники","Рейтинг",R.drawable.ic_scm_gold_people){target="people"},
                    ScmTileSpec("Профиль","Настройки",R.drawable.ic_scm_gold_profile){target="profile"}))
                ScmActionTile("Оформление","Gold Emerald",R.drawable.ic_scm_settings){target="appearance"}
            }
        }}}
        rule.onNodeWithText("Сборы").performScrollTo().performClick()
        rule.runOnIdle{assertEquals("rounds",target)}
        shot("04-main-tiles")
        rule.onNodeWithText("Оформление").performScrollTo().performClick()
        rule.runOnIdle{assertEquals("appearance",target)}
    }
    @Test fun staffUnlockSeparateChoices(){
        var chosen=""
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            GoldEntryFrame("staff"){GoldStaffUnlock(StaffIdentity(123,"superadmin","test-session"),false,""){_,credential->chosen=if(credential)"pin" else "biometric"}}
        }}}
        rule.onNodeWithText("Войти по биометрии").performScrollTo().assertIsEnabled()
        shot("05-staff-unlock")
        rule.onNodeWithText("Войти по биометрии").performClick()
        rule.runOnIdle{assertEquals("biometric",chosen)}
        rule.onNodeWithText("Войти по PIN или паролю").performScrollTo().performClick()
        rule.runOnIdle{assertEquals("pin",chosen)}
    }

    @Test fun verifiedProfileFourRows(){
        var entered=0
        rule.setContent{ScmTheme(false){CompositionLocalProvider(LocalScmMotion provides false){
            GoldEntryFrame("verified"){GoldVerifiedContent("SCM Test","Администратор",JSONObject("""{"balance":12500,"passes":[{}, {}, {}]}""")){entered++}}
        }}}
        rule.onNodeWithText("Игрок: SCM Test").assertExists()
        rule.onNodeWithText("Роль: Администратор").assertExists()
        rule.onNodeWithText("Баланс:",substring=true).assertExists()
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
    @Test fun notificationCardOpensExactReceipt(){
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
}
