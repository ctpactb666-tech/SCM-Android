package com.scm.party

// Presentation only: server offers and transactional guards remain authoritative.
internal fun placeCaption(free: Int?): String = when {
    free == null || free < 0 -> "Места уточняются"
    free == 0 -> "Нет свободных мест"
    else -> "Свободно: $free"
}

internal fun paidRoleEnabled(open: Boolean, hasOffer: Boolean, free: Int?, blocked: Boolean): Boolean =
    open && hasOffer && free != 0 && !blocked

internal fun roleAvailability(open: Boolean, free: Int?, hasOffer: Boolean, blocked: Boolean): String = when {
    !open -> "Сбор закрыт"
    free == 0 -> "Нет свободных мест"
    !hasOffer -> "Запись для вашего профиля сейчас недоступна"
    blocked -> "Сначала завершите текущую операцию"
    else -> placeCaption(free)
}

internal fun guestAvailability(mode: String, free: Int?, personalAvailable: Int, blocked: Boolean): String = when {
    mode == "none" -> "Гостевой набор отключён"
    mode == "random" -> "Гости выбираются рандомайзером"
    free == 0 -> "Нет свободных мест"
    personalAvailable <= 0 -> "Запись за Е или пропуск для вашего профиля недоступна"
    blocked -> "Сначала завершите текущую операцию"
    else -> "Доступно для записи за Е / пропуск: $personalAvailable"
}

internal fun guestRoleEnabled(open: Boolean, hasOffer: Boolean, mode: String, free: Int?, personalAvailable: Int, blocked: Boolean): Boolean =
    open && hasOffer && personalAvailable > 0 && free != 0 && mode !in listOf("none", "random") && !blocked
