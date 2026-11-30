package com.scm.party

// Dashboard reads only. Never replay a mutation because of a network failure.
internal enum class ConnectionState { SIGNED_OUT, CHECKING, ONLINE, PAIRING, RETRY, THROTTLED, FORBIDDEN, SECURITY, UNAVAILABLE }
internal fun dashboardFailure(status: Int): ConnectionState = when (status) {
    401 -> ConnectionState.SIGNED_OUT
    403 -> ConnectionState.FORBIDDEN
    409 -> ConnectionState.PAIRING
    429 -> ConnectionState.THROTTLED
    408, 425, in 500..599 -> ConnectionState.RETRY
    else -> ConnectionState.UNAVAILABLE
}
internal fun refreshInterval(state: ConnectionState, failures: Int): Long? = when (state) {
    ConnectionState.ONLINE -> 30_000L
    ConnectionState.PAIRING -> 5_000L
    ConnectionState.CHECKING -> 5_000L
    ConnectionState.RETRY -> (5_000L shl (failures - 1).coerceIn(0, 4)).coerceAtMost(60_000L)
    ConnectionState.THROTTLED -> 60_000L
    else -> null
}
internal fun connectionMessage(state: ConnectionState): String = when(state) {
    ConnectionState.SIGNED_OUT -> "Войдите в SCM"
    ConnectionState.CHECKING -> "Проверяем сохранённый сеанс"
    ConnectionState.ONLINE -> "Данные SCM загружены"
    ConnectionState.PAIRING -> "Ожидаем подтверждение в Telegram"
    ConnectionState.RETRY -> "Нет связи с сервером SCM"
    ConnectionState.THROTTLED -> "Сервер просит повторить позднее"
    ConnectionState.FORBIDDEN -> "Доступ запрещён"
    ConnectionState.SECURITY -> "Не удалось проверить защищённое соединение"
    ConnectionState.UNAVAILABLE -> "Не удалось получить данные SCM"
}
