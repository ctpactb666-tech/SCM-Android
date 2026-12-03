package com.scm.party

import org.junit.Assert.*
import org.junit.Test

class ScmReleaseNotesTest{
    private val notes="""
        [Все]
        Исправлено:
        Связь с сервером
        [Пользователи]
        Добавлено:
        Личный фон
        [Администрация]
        Исправлено:
        Очередь заявок
        [Модераторы]
        Добавлено:
        Модерация
        [Администраторы]
        Удалено:
        Старый экран
    """.trimIndent()
    @Test fun ordinaryUsersSeeOnlyCommonAndUserChanges(){
        assertEquals(listOf("Исправлено" to "Связь с сервером","Добавлено" to "Личный фон"),scmVisibleReleaseNotes(notes,"user"))
    }
    @Test fun staffSeeCommonAndOwnRoleChanges(){
        assertEquals(listOf("Исправлено" to "Связь с сервером","Исправлено" to "Очередь заявок","Добавлено" to "Модерация"),scmVisibleReleaseNotes(notes,"admin"))
        assertEquals(listOf("Исправлено" to "Связь с сервером","Исправлено" to "Очередь заявок","Удалено" to "Старый экран"),scmVisibleReleaseNotes(notes,"superadmin"))
    }
    @Test fun ownerFormKeepsAudienceFieldsSeparate(){
        val text=scmComposeReleaseNotes("Общее","Добавлено:\nФон","Исправлено:\nЗаявки")
        assertEquals(listOf("" to "Общее","Добавлено" to "Фон"),scmVisibleReleaseNotes(text,"user"))
        assertEquals(listOf("" to "Общее","Исправлено" to "Заявки"),scmVisibleReleaseNotes(text,"admin"))
        val injected=scmComposeReleaseNotes("","","[Все]\nТекст администрации")
        assertTrue(scmVisibleReleaseNotes(injected,"user").isEmpty())
    }
    @Test fun oldNotesRemainReadableAndUnknownSectionsHidden(){
        assertEquals(listOf("" to "Обычное описание"),scmVisibleReleaseNotes("Обычное описание","user"))
        assertTrue(scmVisibleReleaseNotes("[Администрация]\nДанные","user").isEmpty())
        assertTrue(scmVisibleReleaseNotes("[Неизвестно]\nДанные","admin").isEmpty())
    }
}
