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
            rule.onNodeWithContentDescription("Прикрепить").performClick()
            rule.onNodeWithText("Аудио").assertIsDisplayed()
            rule.onNodeWithText("Снять видео").assertIsDisplayed()
            rule.onNodeWithText("Файл").assertIsDisplayed()
            capture("direct-attachments.png")
        }finally{history.clearRoom(room)}
    }
}
