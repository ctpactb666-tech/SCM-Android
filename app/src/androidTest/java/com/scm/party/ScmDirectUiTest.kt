package com.scm.party

import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Rule
import org.junit.Test
import java.util.UUID
import java.io.File

class ScmDirectUiTest{
    @get:Rule val rule=createComposeRule()
    @Test fun encryptedVideoRendersOnFirstTap(){
        val inst=InstrumentationRegistry.getInstrumentation()
        val ctx=inst.targetContext
        val media=ScmDirectDraft(ctx,851,UUID.randomUUID())
        // Nine second portrait H.264 test card, no remote URL or unencrypted file.
        val data=android.util.Base64.decode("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",android.util.Base64.DEFAULT)
        val id=UUID.randomUUID()
        val file=ScmDirectDraft.Entry(id,"portrait.mp4",data.size.toLong(),"video/mp4")
        try{
            media.startTransfer(file)
            check(media.acceptBlock(id,0,data))
            rule.setContent{ScmTheme(false){ScmDraftPreview(media,file,true)}}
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
            rule.setContent{ScmTheme(false){Column(Modifier.fillMaxSize().safeDrawingPadding()){ScmPrivateConversation(ctx,851L,dialog){}}}}
            rule.waitUntil(10000){rule.onAllNodesWithText("Как дела?").fetchSemanticsNodes().isNotEmpty()}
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
